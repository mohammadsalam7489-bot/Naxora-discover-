package com.example.data.local

import com.example.model.PricingTier
import com.example.model.TrustStatus
import com.example.model.WebsiteCategory
import com.example.model.WebsiteEntry

private const val DELIM = "||"

fun WebsiteEntity.toDomain(): WebsiteEntry = WebsiteEntry(
    id = id,
    name = name,
    officialUrl = officialUrl,
    domain = domain,
    category = WebsiteCategory.fromId(categoryId),
    subcategory = subcategory,
    description = description,
    features = featuresDelimited.split(DELIM).filter { it.isNotBlank() },
    pricing = PricingTier.entries.firstOrNull { it.name == pricingName } ?: PricingTier.UNKNOWN,
    pricingNote = pricingNote,
    languages = languagesDelimited.split(DELIM).filter { it.isNotBlank() },
    trustStatus = TrustStatus.fromString(trustStatusName),
    lastVerifiedDate = lastVerifiedDate,
    keywords = keywordsDelimited.split(DELIM).filter { it.isNotBlank() },
    accentHex = accentHex,
    verificationSource = verificationSource,
    departmentOrAgency = departmentOrAgency,
    reviewer = reviewer,
    iconKey = iconKey,
    isEnabled = isEnabled
)

fun WebsiteEntry.toEntity(): WebsiteEntity = WebsiteEntity(
    id = id,
    name = name,
    officialUrl = officialUrl,
    domain = domain,
    categoryId = category.id,
    subcategory = subcategory,
    description = description,
    featuresDelimited = features.joinToString(DELIM),
    pricingName = pricing.name,
    pricingNote = pricingNote,
    languagesDelimited = languages.joinToString(DELIM),
    trustStatusName = trustStatus.name,
    lastVerifiedDate = lastVerifiedDate,
    keywordsDelimited = keywords.joinToString(DELIM),
    accentHex = accentHex,
    verificationSource = verificationSource,
    departmentOrAgency = departmentOrAgency,
    reviewer = reviewer,
    iconKey = iconKey,
    isEnabled = isEnabled
)
