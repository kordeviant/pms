package com.tory.pms.parser

import kotlin.math.max
import kotlin.math.min

class PromoScorer {
    fun score(promo: ParsedPromo, nowMs: Long = System.currentTimeMillis()): Double {
        var s = when (promo.discountType) {
            DiscountType.PERCENT -> {
                // Demote vague "90%..99% sale hype" when no cap/fixed code amount is confirmed
                if (promo.discountValue >= 90L && promo.maxCap == null) 35.0
                else promo.discountValue.toDouble() * 1.4
            }
            DiscountType.FIXED_AMOUNT -> when (promo.currency) {
                "TOMAN" -> min(120.0, promo.discountValue / 2500.0)
                "RIAL" -> min(120.0, promo.discountValue / 25000.0)
                "AED", "OMR", "USD" -> min(120.0, promo.discountValue * 4.0)
                else -> min(80.0, promo.discountValue / 1000.0)
            }
            DiscountType.FREE_DELIVERY -> 25.0
            DiscountType.UNKNOWN -> 10.0
        }

        // Bonus for higher cap on percentage discounts
        val cap = promo.maxCap
        if (promo.discountType == DiscountType.PERCENT && cap != null && cap > 0) {
            s += min(25.0, cap / 10_000.0)
        }

        // Recency decay: fresh SMS scores higher, decays over 30 days
        val ageHours = max(0.0, (nowMs - promo.receivedAtMs) / 3_600_000.0)
        val freshnessBonus = max(0.0, 30.0 - (ageHours / 24.0))
        s += freshnessBonus

        // Active-window intelligence: strongly demote expired promos, boost expiring-soon active ones
        val exp = promo.expiresAtMs
        if (exp != null) {
            val hoursLeft = (exp - nowMs) / 3_600_000.0
            when {
                hoursLeft < 0.0 -> s -= 200.0
                hoursLeft <= 48.0 -> s += 15.0
                else -> s += 5.0
            }
        }

        // Strong penalty for already-used codes
        if (promo.used) s -= 100.0

        return s
    }
}
