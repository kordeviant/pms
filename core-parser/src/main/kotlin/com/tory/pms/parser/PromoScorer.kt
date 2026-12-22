package com.tory.pms.parser

import kotlin.math.max
import kotlin.math.min

class PromoScorer {
    fun score(promo: ParsedPromo, nowMs: Long = System.currentTimeMillis()): Double {
        // Value heat (primary axis): huge monetary deals (e.g. 1M, 3M Toman) MUST clearly outrank smaller ones
        // regardless of whether they are expiring soon.
        var s = when (promo.discountType) {
            DiscountType.PERCENT -> {
                val base = if (promo.discountValue >= 90L && promo.maxCap == null) 35.0
                else promo.discountValue.toDouble() * 1.4
                val capBonus = promo.maxCap?.let { capScore(it, promo.currency) * 0.65 } ?: 0.0
                base + capBonus
            }
            DiscountType.FIXED_AMOUNT -> capScore(promo.discountValue, promo.currency)
            DiscountType.FREE_DELIVERY -> 25.0
            DiscountType.UNKNOWN -> 10.0
        }

        // Recency decay (mild, never drowns out a 3M deal): decays over 30 days
        val ageHours = max(0.0, (nowMs - promo.receivedAtMs) / 3_600_000.0)
        val freshnessBonus = max(0.0, 20.0 - (ageHours / 36.0))
        s += freshnessBonus

        // Time urgency (secondary axis / tie-breaker): demote expired heavily, slight nudge if expiring soon
        val exp = promo.expiresAtMs
        if (exp != null) {
            val hoursLeft = (exp - nowMs) / 3_600_000.0
            when {
                hoursLeft < 0.0 -> s -= 300.0
                hoursLeft <= 48.0 -> s += 12.0
                else -> s += 3.0
            }
        }

        if (promo.used) s -= 200.0
        return s
    }

    private fun capScore(amount: Long, currency: String): Double = when (currency) {
        "TOMAN" -> when {
            amount <= 300_000L -> amount / 3_000.0                          // 0..100
            amount <= 1_500_000L -> 100.0 + (amount - 300_000L) / 24_000.0  // 100..150
            else -> min(210.0, 150.0 + (amount - 1_500_000L) / 50_000.0)    // 150..210 (3M clearly > 1M!)
        }
        "RIAL" -> capScore(amount / 10L, "TOMAN")
        "AED", "OMR", "USD" -> min(200.0, amount * 4.5)
        else -> min(120.0, amount / 1_500.0)
    }
}
