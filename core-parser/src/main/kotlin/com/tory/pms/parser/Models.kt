package com.tory.pms.parser

enum class DiscountType {
    PERCENT,
    FIXED_AMOUNT,
    FREE_DELIVERY,
    UNKNOWN
}

data class MerchantRule(
    val id: String,
    val displayName: String,
    val displayNameFa: String,
    val packageNames: List<String>,
    val senderPatterns: List<String>,
    val keywords: List<String>,
    val deepLink: String = "",
    val affiliateTemplate: String = "",
    val defaultCurrency: String = "TOMAN"
)

data class ParsedPromo(
    val dedupHash: String,
    val merchantId: String,
    val merchantName: String,
    val merchantNameFa: String,
    val targetPackage: String?,
    val deepLink: String,
    val code: String,
    val discountType: DiscountType,
    val discountValue: Long,
    val currency: String,
    val maxCap: Long?,
    val minOrder: Long?,
    val rawExpiryText: String?,
    val receivedAtMs: Long,
    val used: Boolean = false,
    val score: Double = 0.0
)
