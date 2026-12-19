package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "websites")
data class WebsiteEntity(
    @PrimaryKey val id: String,
    val name: String,
    val officialUrl: String,
    val domain: String,
    val categoryId: String,
    val subcategory: String,
    val description: String,
    val featuresDelimited: String,
    val pricingName: String,
    val pricingNote: String,
    val languagesDelimited: String,
    val trustStatusName: String,
    val lastVerifiedDate: String,
    val keywordsDelimited: String,
    val accentHex: Long,
    val verificationSource: String = "Curated Directory",
    val departmentOrAgency: String = "",
    val reviewer: String = "WebNexus Review",
    val iconKey: String = "",
    val isEnabled: Boolean = true
)
