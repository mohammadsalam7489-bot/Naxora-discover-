package com.example.model

enum class WebsiteCategory(
    val id: String,
    val displayName: String,
    val shortDesc: String
) {
    AI_TOOLS("ai_tools", "AI Tools", "Assistants, writing & smart tools"),
    ENTERTAINMENT("entertainment", "Entertainment", "Movies, music, radio & comics"),
    GOVERNMENT_SERVICES("government_services", "Government", "PAN, Aadhaar, tax, PF & passports"),
    GAMING("gaming", "Gaming", "Browser games, chess, PC & indie"),
    EDUCATION("education", "Education", "Courses, coding, STEM & languages"),
    IMAGE_DESIGN("image_design", "Image & Design", "BG remover, logos, posters & UI"),
    AUDIO_MUSIC("audio_music", "Audio & Music", "Vocal remover, stems & sound"),
    VIDEO_EDITING("video_editing", "Video Editing", "AI video, captions & trimming"),
    DOCUMENTS_PDF("documents_pdf", "Documents & PDF", "Edit, merge & convert PDFs"),
    WEB_APP_DEV("web_app_dev", "Web & App Dev", "AI site builders, code & hosting"),
    PRODUCTIVITY("productivity", "Productivity", "Resumes, notes & diagrams"),
    SHOPPING("shopping", "Shopping", "E-commerce, deals & verified stores"),
    OTHER_SERVICES("other_services", "Other Online Services", "Transfers, security & utilities");

    companion object {
        fun fromId(id: String): WebsiteCategory =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OTHER_SERVICES
    }
}

enum class PricingTier(val label: String) {
    FREE("Free"),
    FREEMIUM("Free + Paid"),
    FREE_TRIAL("Free Trial"),
    PAID("Paid"),
    OFFICIAL_FREE("Official / Govt"),
    UNKNOWN("Check Site");

    companion object {
        fun fromString(raw: String): PricingTier {
            val normalized = raw.trim().lowercase()
            return when {
                normalized.contains("official") || normalized.contains("govt") -> OFFICIAL_FREE
                normalized == "free" -> FREE
                normalized.contains("freemium") || normalized.contains("free +") || normalized.contains("free tier") -> FREEMIUM
                normalized.contains("trial") -> FREE_TRIAL
                normalized.contains("paid") || normalized.contains("subscription") -> PAID
                else -> UNKNOWN
            }
        }
    }
}

enum class TrustStatus(val label: String) {
    OFFICIAL("Official Portal"),
    VERIFIED("Verified"),
    AI_DISCOVERED_REACHABLE("Discovered • Live"),
    UNVERIFIED("Unverified • Review");

    companion object {
        fun fromString(raw: String): TrustStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNVERIFIED
    }
}

data class WebsiteEntry(
    val id: String,
    val name: String,
    val officialUrl: String,
    val domain: String,
    val category: WebsiteCategory,
    val subcategory: String,
    val description: String,
    val features: List<String>,
    val pricing: PricingTier,
    val pricingNote: String,
    val languages: List<String>,
    val trustStatus: TrustStatus,
    val lastVerifiedDate: String,
    val keywords: List<String> = emptyList(),
    val accentHex: Long = 0xFF00E5FF,
    val matchReason: String = "",
    val relevanceScore: Int = 100,
    val verificationSource: String = "Curated Directory",
    val departmentOrAgency: String = "",
    val reviewer: String = "WebNexus Review",
    val iconKey: String = "",
    val isEnabled: Boolean = true
)

enum class SortOption(val label: String) {
    RELEVANCE("Best Match"),
    TRUST("Most Trusted"),
    FREE_FIRST("Free First"),
    NAME("A–Z")
}

enum class PricingFilter(val label: String) {
    ALL("All Pricing"),
    FREE_ONLY("Free & Official"),
    FREEMIUM("Free Tier")
}

data class DiscoverySearchResult(
    val query: String,
    val understoodIntent: String,
    val detectedLanguage: String,
    val primaryCategory: WebsiteCategory,
    val results: List<WebsiteEntry>,
    val relatedSearches: List<String>,
    val usedAiSearch: Boolean,
    val fromCache: Boolean
)
