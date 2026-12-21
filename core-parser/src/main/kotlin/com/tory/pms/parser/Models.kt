package com.tory.pms.parser

enum class DiscountType {
    PERCENT,
    FIXED_AMOUNT,
    FREE_DELIVERY,
    UNKNOWN
}

enum class PromoCategory {
    RIDE,
    FOOD,
    SUPERMARKET,
    SHOPPING,
    TRAVEL,
    ENTERTAINMENT,
    TELECOM,
    FINTECH,
    GENERAL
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
    val defaultCurrency: String = "TOMAN",
    val defaultCategory: PromoCategory = PromoCategory.GENERAL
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
    val expiresAtMs: Long? = null,
    val expiryConfidence: ExpiryConfidence = ExpiryConfidence.UNKNOWN,
    val category: PromoCategory = PromoCategory.GENERAL,
    val freeDelivery: Boolean = false,
    val maxUses: Int? = null,
    val scopeTags: List<String> = emptyList(),
    val brandSource: String = "unknown",
    val receivedAtMs: Long,
    val used: Boolean = false,
    val score: Double = 0.0
) {
    fun isActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = expiresAtMs
        if (exp != null) return exp >= nowMs
        // Undated promo SMS older than 14 days are overwhelmingly expired in practice
        return (nowMs - receivedAtMs) <= UNKNOWN_EXPIRY_TTL_MS
    }

    companion object {
        const val UNKNOWN_EXPIRY_TTL_MS: Long = 14L * 86_400_000L
    }
}
