package com.example.data.ai

import android.util.Log
import com.example.model.PricingTier
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiWebsiteSearch"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class CatalogMatchPick(
    val id: String,
    val matchReason: String,
    val relevanceScore: Int
)

data class AiDiscoveredSiteRaw(
    val name: String,
    val officialUrl: String,
    val categoryId: String,
    val subcategory: String,
    val description: String,
    val features: List<String>,
    val pricing: String,
    val pricingNote: String,
    val languages: List<String>,
    val matchReason: String,
    val relevanceScore: Int
)

data class AiSearchPayload(
    val understoodIntent: String,
    val detectedLanguage: String,
    val primaryCategory: WebsiteCategory,
    val catalogMatches: List<CatalogMatchPick>,
    val discoveredSites: List<AiDiscoveredSiteRaw>,
    val relatedSearches: List<String>
)

data class GovtAiMatchPayload(
    val understoodIntent: String,
    val detectedLanguage: String,
    val matchedRecords: List<CatalogMatchPick>
)

class AiWebsiteSearchService {

    private val searchResponseSchema = Schema.obj(
        properties = mapOf(
            "understoodIntent" to Schema.string(
                description = "Plain-language 1-sentence summary of what the user wants to accomplish"
            ),
            "detectedLanguage" to Schema.string(
                description = "Language of the user query, e.g. English, Hindi, Hinglish, Spanish"
            ),
            "primaryCategoryId" to Schema.enumeration(
                values = WebsiteCategory.entries.map { it.id },
                description = "Best matching category ID"
            ),
            "catalogMatches" to Schema.array(
                description = "Matching website IDs from the provided curated catalog, ranked most useful first",
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string(description = "Exact ID from the curated catalog"),
                        "matchReason" to Schema.string(description = "Short friendly explanation of why this site helps with the user's task"),
                        "relevanceScore" to Schema.integer(description = "Score from 1 to 100")
                    )
                )
            ),
            "discoveredSites" to Schema.array(
                description = "Additional real, trustworthy official websites ONLY when the curated catalog has fewer than 3 strong matches",
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Website or platform name"),
                        "officialUrl" to Schema.string(description = "Official https URL (never invent or guess obscure URLs)"),
                        "categoryId" to Schema.enumeration(
                            values = WebsiteCategory.entries.map { it.id }
                        ),
                        "subcategory" to Schema.string(description = "Short subcategory label"),
                        "description" to Schema.string(description = "Clear 1-2 sentence description for non-technical users"),
                        "features" to Schema.array(
                            items = Schema.string(),
                            description = "3 to 4 key capabilities"
                        ),
                        "pricing" to Schema.enumeration(
                            values = listOf("Free", "Freemium", "Free Trial", "Paid", "Official / Govt", "Check Site")
                        ),
                        "pricingNote" to Schema.string(description = "Concise verified pricing note"),
                        "languages" to Schema.array(
                            items = Schema.string(),
                            description = "Supported languages if known"
                        ),
                        "matchReason" to Schema.string(description = "Why this site fits the task"),
                        "relevanceScore" to Schema.integer(description = "Score from 1 to 100")
                    )
                )
            ),
            "relatedSearches" to Schema.array(
                items = Schema.string(),
                description = "3 to 4 related natural-language task suggestions"
            )
        )
    )

    private val govtSearchResponseSchema = Schema.obj(
        properties = mapOf(
            "understoodIntent" to Schema.string(
                description = "Plain-language 1-sentence summary of the government service the user needs"
            ),
            "detectedLanguage" to Schema.string(
                description = "Detected language such as English, Hindi, or Hinglish"
            ),
            "matchedRecords" to Schema.array(
                description = "Approved government record IDs ONLY from the provided list; empty if none genuinely matches",
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string(description = "Exact ID from the approved government directory"),
                        "matchReason" to Schema.string(description = "Short explanation of how this official portal helps"),
                        "relevanceScore" to Schema.integer(description = "Score from 1 to 100")
                    )
                )
            )
        )
    )

    private val systemPrompt = content {
        text(
            """
            You are WebNexus AI, an intelligent website discovery engine.
            Your job is to understand any user's task in natural language—including English, Hindi, Hinglish, or other languages—without requiring technical terms, and match them to the most accurate, trustworthy websites.

            Strict Rules:
            1. ALWAYS search and prioritize the provided Curated Catalog first. Return matching catalog IDs in `catalogMatches` ranked by usefulness for the user's exact need.
            2. GOVERNMENT SAFETY RULE: For ANY government task (such as PAN card, Aadhaar, Passport, Voter ID, DigiLocker, Driving Licence, EPFO, e-Shram, PM-KISAN, Scholarships, CPGRAMS, Consumer Helpline, Cybercrime, RTI, GST, India Post, IRCTC, UMANG, myScheme, Ration card, Pension, or any state/central civic service), ONLY return matching records from `catalogMatches`. NEVER generate, guess, or include ANY government, .gov, .nic, identity, tax, or civic URL in `discoveredSites`—leave `discoveredSites` completely empty for government queries.
            3. ONLY populate `discoveredSites` for non-government queries when the Curated Catalog has fewer than 3 strong matches or covers a non-government niche not in the catalog.
            4. Never invent fake URLs, broken links, or spammy ad-heavy clones. Every URL in `discoveredSites` must be a real, well-known, authoritative non-government `https://` website.
            5. Keep descriptions, `matchReason`, and `pricingNote` crystal clear for non-technical users.
            """.trimIndent()
        )
    }

    private val govtSystemPrompt = content {
        text(
            """
            You are the Government Services directory matcher for WebNexus.
            Your ONLY job is to understand the user's natural-language query (English, Hindi, or Hinglish) and return matching approved record IDs from the provided Official Government Directory.
            Strict Rules:
            1. You MUST NOT generate, rewrite, guess, or suggest any URLs or external websites. Return ONLY exact `id` values from the provided directory.
            2. If none of the approved records genuinely fits the user's request, return an EMPTY `matchedRecords` list. Never force an unrelated portal.
            3. Keep `matchReason` concise and plain-language.
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel, schema: Schema = searchResponseSchema) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val govtPrimaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW, govtSearchResponseSchema),
            systemInstruction = govtSystemPrompt
        )
    }

    private val govtFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL, govtSearchResponseSchema),
            systemInstruction = govtSystemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        val message = e.message.orEmpty().lowercase()
        if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
            return false
        }
        if (e is UnknownException) {
            return true
        }
        if (e is ServerException) {
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure (${e.javaClass.simpleName}); falling back")
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun searchWebsites(
        query: String,
        catalog: List<WebsiteEntry>
    ): AiSearchPayload {
        val catalogDigest = buildString {
            catalog.forEach { site ->
                append(site.id)
                append(" | ")
                append(site.name)
                append(" | ")
                append(site.category.id)
                append(" | ")
                append(site.subcategory)
                append(" | ")
                append(site.pricing.label)
                append(" | ")
                append(site.description)
                append('\n')
            }
        }

        val userPrompt = """
            User query: "$query"

            Curated Verified Website Catalog (id | name | categoryId | subcategory | pricing | description):
            $catalogDigest

            Return up to 6 total best websites (prioritizing catalogMatches first, and for non-government queries always try to include 2-3 trustworthy `discoveredSites` that add new options for the user's topic).
        """.trimIndent()

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(userPrompt).collect { chunk ->
                val text = chunk.text
                if (!text.isNullOrEmpty()) {
                    buffer.append(text)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI search returned an empty response.")
        }

        return parseAiResponse(rawJson)
    }

    suspend fun matchApprovedGovtServices(
        query: String,
        approvedDirectory: List<WebsiteEntry>
    ): GovtAiMatchPayload {
        val digest = buildString {
            approvedDirectory.filter { it.isEnabled }.forEach { site ->
                append(site.id)
                append(" | ")
                append(site.name)
                append(" | ")
                append(site.subcategory)
                append(" | ")
                append(site.description)
                append(" | keywords: ")
                append(site.keywords.joinToString(", "))
                append('\n')
            }
        }

        val prompt = """
            User request: "$query"

            Approved Official Government Services Directory (id | name | subcategory | description | keywords):
            $digest

            Return ONLY matching `id` values from this list (up to 5). If nothing genuinely matches, return an empty list.
        """.trimIndent()

        val rawJson = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                val buffer = StringBuilder()
                govtPrimaryModel.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            withTimeout(FALLBACK_TIMEOUT_MS) {
                val buffer = StringBuilder()
                govtFallbackModel.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            withTimeout(FALLBACK_TIMEOUT_MS) {
                val buffer = StringBuilder()
                govtFallbackModel.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Government directory matcher returned an empty response.")
        }

        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("matchedRecords")
        val matches = if (arr != null) {
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val id = obj.optString("id").trim()
                if (id.isBlank()) return@mapNotNull null
                CatalogMatchPick(
                    id = id,
                    matchReason = obj.optString("matchReason"),
                    relevanceScore = obj.optInt("relevanceScore", 90).coerceIn(1, 100)
                )
            }
        } else emptyList()

        return GovtAiMatchPayload(
            understoodIntent = root.optString("understoodIntent").ifBlank { "Matching verified government services" },
            detectedLanguage = root.optString("detectedLanguage").ifBlank { "English" },
            matchedRecords = matches
        )
    }

    private fun parseAiResponse(jsonString: String): AiSearchPayload {
        val root = JSONObject(jsonString)
        val understoodIntent = root.optString("understoodIntent").ifBlank {
            "Matching websites for your task"
        }
        val detectedLanguage = root.optString("detectedLanguage").ifBlank { "English" }
        val primaryCategory = WebsiteCategory.fromId(root.optString("primaryCategoryId"))

        val catalogMatchesArr = root.optJSONArray("catalogMatches")
        val catalogMatches = if (catalogMatchesArr != null) {
            (0 until catalogMatchesArr.length()).mapNotNull { idx ->
                val obj = catalogMatchesArr.optJSONObject(idx) ?: return@mapNotNull null
                val id = obj.optString("id").trim()
                if (id.isBlank()) return@mapNotNull null
                CatalogMatchPick(
                    id = id,
                    matchReason = obj.optString("matchReason"),
                    relevanceScore = obj.optInt("relevanceScore", 90).coerceIn(1, 100)
                )
            }
        } else emptyList()

        val discoveredArr = root.optJSONArray("discoveredSites")
        val discoveredSites = if (discoveredArr != null) {
            (0 until discoveredArr.length()).mapNotNull { idx ->
                val obj = discoveredArr.optJSONObject(idx) ?: return@mapNotNull null
                val name = obj.optString("name").trim()
                val url = obj.optString("officialUrl").trim()
                if (name.isBlank() || url.isBlank()) return@mapNotNull null
                val featuresArr = obj.optJSONArray("features")
                val features = if (featuresArr != null) {
                    (0 until featuresArr.length()).mapNotNull { i ->
                        featuresArr.optString(i).takeIf { it.isNotBlank() }
                    }.take(4)
                } else emptyList()
                val langsArr = obj.optJSONArray("languages")
                val languages = if (langsArr != null) {
                    (0 until langsArr.length()).mapNotNull { i ->
                        langsArr.optString(i).takeIf { it.isNotBlank() }
                    }
                } else listOf("English")

                AiDiscoveredSiteRaw(
                    name = name,
                    officialUrl = url,
                    categoryId = obj.optString("categoryId"),
                    subcategory = obj.optString("subcategory").ifBlank { "Online Tool" },
                    description = obj.optString("description"),
                    features = features,
                    pricing = obj.optString("pricing"),
                    pricingNote = obj.optString("pricingNote").ifBlank { "Check website for details" },
                    languages = languages,
                    matchReason = obj.optString("matchReason"),
                    relevanceScore = obj.optInt("relevanceScore", 80).coerceIn(1, 100)
                )
            }
        } else emptyList()

        val relatedArr = root.optJSONArray("relatedSearches")
        val relatedSearches = if (relatedArr != null) {
            (0 until relatedArr.length()).mapNotNull { idx ->
                relatedArr.optString(idx).trim().takeIf { it.isNotBlank() }
            }.take(4)
        } else emptyList()

        return AiSearchPayload(
            understoodIntent = understoodIntent,
            detectedLanguage = detectedLanguage,
            primaryCategory = primaryCategory,
            catalogMatches = catalogMatches,
            discoveredSites = discoveredSites,
            relatedSearches = relatedSearches
        )
    }

    companion object {
        fun mapDiscoveredToEntry(
            raw: AiDiscoveredSiteRaw,
            cleanUrl: String,
            domain: String,
            trustStatus: TrustStatus
        ): WebsiteEntry {
            val id = "ai_" + domain.replace(Regex("[^a-z0-9]"), "_")
            val category = WebsiteCategory.fromId(raw.categoryId)
            val accent = when (category) {
                WebsiteCategory.AI_TOOLS -> 0xFF00E5FF
                WebsiteCategory.ENTERTAINMENT -> 0xFFFF3D5A
                WebsiteCategory.GOVERNMENT_SERVICES -> 0xFFFFC857
                WebsiteCategory.GAMING -> 0xFF7C4DFF
                WebsiteCategory.EDUCATION -> 0xFF22E58A
                WebsiteCategory.IMAGE_DESIGN -> 0xFF9D6BFF
                WebsiteCategory.AUDIO_MUSIC -> 0xFF7C4DFF
                WebsiteCategory.VIDEO_EDITING -> 0xFFFF5C7A
                WebsiteCategory.DOCUMENTS_PDF -> 0xFFE53935
                WebsiteCategory.WEB_APP_DEV -> 0xFF00B8D4
                WebsiteCategory.PRODUCTIVITY -> 0xFF9D6BFF
                WebsiteCategory.SHOPPING -> 0xFFFF9900
                WebsiteCategory.OTHER_SERVICES -> 0xFF00E5FF
            }
            return WebsiteEntry(
                id = id,
                name = raw.name,
                officialUrl = cleanUrl,
                domain = domain,
                category = category,
                subcategory = raw.subcategory,
                description = raw.description,
                features = raw.features,
                pricing = PricingTier.fromString(raw.pricing),
                pricingNote = raw.pricingNote,
                languages = raw.languages,
                trustStatus = trustStatus,
                lastVerifiedDate = "Checked today",
                accentHex = accent,
                matchReason = raw.matchReason,
                relevanceScore = raw.relevanceScore
            )
        }
    }
}
