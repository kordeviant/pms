package com.tory.pms.ui

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat
import com.tory.pms.R
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.parser.PromoCategory
import java.util.Locale
import kotlin.math.abs

/**
 * Shared UI helpers for strict VALUE-only coloring, consistent Persian digits,
 * brand palette, compact formatting, and human-friendly expiry labels.
 */
object PromoUiHelper {

    enum class ValueTier { BLAZING, HOT, GOOD, COOL }

    data class TierColors(
        val bar: Int,
        val bg: Int,
        val stroke: Int,
        val text: Int
    )

    fun localizeDigits(input: String, isFa: Boolean): String {
        if (!isFa) return input
        val sb = StringBuilder(input.length)
        for (c in input) {
            sb.append(if (c in '0'..'9') ('۰' + (c - '0')) else c)
        }
        return sb.toString()
    }

    fun formatNumber(value: Long, isFa: Boolean): String =
        localizeDigits(String.format(Locale.US, "%,d", value), isFa)

    /**
     * Color strictly represents MONETARY VALUE (independent of expiry countdown!).
     */
    fun valueTier(promo: ParsedPromo, isActive: Boolean): ValueTier {
        if (!isActive || promo.used) return ValueTier.COOL
        val toman = effectiveTomanValue(promo)
        val pct = if (promo.discountType == DiscountType.PERCENT) promo.discountValue else 0L
        val isHypeOnly = promo.discountType == DiscountType.PERCENT && pct >= 90L && promo.maxCap == null
        return when {
            !isHypeOnly && (toman >= 500_000L || pct >= 45L) -> ValueTier.BLAZING
            !isHypeOnly && (toman >= 150_000L || pct >= 25L) -> ValueTier.HOT
            toman >= 50_000L || pct >= 10L || promo.freeDelivery || isHypeOnly -> ValueTier.GOOD
            else -> ValueTier.COOL
        }
    }

    fun effectiveTomanValue(promo: ParsedPromo): Long = when {
        promo.discountType == DiscountType.FIXED_AMOUNT && promo.currency == "TOMAN" -> promo.discountValue
        promo.discountType == DiscountType.FIXED_AMOUNT && promo.currency == "RIAL" -> promo.discountValue / 10L
        promo.maxCap != null -> promo.maxCap!!
        else -> 0L
    }

    /** Sort key purely for VALUE mode (higher Toman / % ranks first regardless of expiry). */
    fun valueSortKey(promo: ParsedPromo): Double {
        val toman = effectiveTomanValue(promo)
        if (toman > 0L) return 1_000.0 + (toman / 1_000.0)
        return when (promo.discountType) {
            DiscountType.PERCENT -> if (promo.discountValue >= 90L) 30.0 else promo.discountValue.toDouble()
            DiscountType.FREE_DELIVERY -> 20.0
            else -> 5.0
        }
    }

    fun tierColors(ctx: Context, tier: ValueTier): TierColors = when (tier) {
        ValueTier.BLAZING -> TierColors(
            ContextCompat.getColor(ctx, R.color.heat_blazing_bar),
            ContextCompat.getColor(ctx, R.color.heat_blazing_bg),
            ContextCompat.getColor(ctx, R.color.heat_blazing_stroke),
            ContextCompat.getColor(ctx, R.color.heat_blazing_text)
        )
        ValueTier.HOT -> TierColors(
            ContextCompat.getColor(ctx, R.color.heat_hot_bar),
            ContextCompat.getColor(ctx, R.color.heat_hot_bg),
            ContextCompat.getColor(ctx, R.color.heat_hot_stroke),
            ContextCompat.getColor(ctx, R.color.heat_hot_text)
        )
        ValueTier.GOOD -> TierColors(
            ContextCompat.getColor(ctx, R.color.heat_good_bar),
            ContextCompat.getColor(ctx, R.color.heat_good_bg),
            ContextCompat.getColor(ctx, R.color.heat_good_stroke),
            ContextCompat.getColor(ctx, R.color.heat_good_text)
        )
        ValueTier.COOL -> TierColors(
            ContextCompat.getColor(ctx, R.color.heat_cool_bar),
            ContextCompat.getColor(ctx, R.color.heat_cool_bg),
            ContextCompat.getColor(ctx, R.color.heat_cool_stroke),
            ContextCompat.getColor(ctx, R.color.heat_cool_text)
        )
    }

    fun formatValueSplit(promo: ParsedPromo, isFa: Boolean): Pair<String, String> = when (promo.discountType) {
        DiscountType.PERCENT -> {
            val main = if (isFa) "٪${localizeDigits(promo.discountValue.toString(), true)}" else "${promo.discountValue}%"
            val sub = promo.maxCap?.let {
                (if (isFa) "تا " else "≤") + formatCompactToman(it, isFa)
            } ?: (if (isFa) "تخفیف" else "OFF")
            main to sub
        }
        DiscountType.FIXED_AMOUNT -> {
            if (promo.currency == "TOMAN") {
                formatTomanSplit(promo.discountValue, isFa)
            } else {
                formatNumber(promo.discountValue, isFa) to promo.currency
            }
        }
        DiscountType.FREE_DELIVERY -> (if (isFa) "رایگان" else "FREE") to (if (isFa) "ارسال" else "DELIVERY")
        DiscountType.UNKNOWN -> (if (isFa) "پیشنهاد" else "DEAL") to ""
    }

    fun formatValuePill(promo: ParsedPromo, isFa: Boolean): String = when (promo.discountType) {
        DiscountType.PERCENT -> if (isFa) "٪${localizeDigits(promo.discountValue.toString(), true)}" else "${promo.discountValue}% OFF"
        DiscountType.FIXED_AMOUNT -> if (promo.currency == "TOMAN") formatCompactToman(promo.discountValue, isFa)
        else "${formatNumber(promo.discountValue, isFa)} ${promo.currency}"
        DiscountType.FREE_DELIVERY -> if (isFa) "ارسال رایگان" else "FREE"
        DiscountType.UNKNOWN -> if (isFa) "پیشنهاد" else "DEAL"
    }

    fun formatCompactToman(value: Long, isFa: Boolean): String {
        val raw = when {
            value >= 1_000_000L -> {
                val m = value / 1_000_000.0
                val s = if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.1f", m)
                if (isFa) "$s م" else "${s}M"
            }
            value >= 1_000L -> {
                val k = value / 1_000L
                if (isFa) "$k هـ" else "${k}K"
            }
            else -> if (isFa) "$value ت" else value.toString()
        }
        return localizeDigits(raw, isFa)
    }

    private fun formatTomanSplit(value: Long, isFa: Boolean): Pair<String, String> = when {
        value >= 1_000_000L -> {
            val m = value / 1_000_000.0
            val s = if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.1f", m)
            localizeDigits(s, isFa) to (if (isFa) "میلیون تومان" else "M Toman")
        }
        value >= 1_000L -> {
            val k = value / 1_000L
            localizeDigits(k.toString(), isFa) to (if (isFa) "هزار تومان" else "K Toman")
        }
        else -> localizeDigits(value.toString(), isFa) to (if (isFa) "تومان" else "Toman")
    }

    fun formatExpiry(promo: ParsedPromo, nowMs: Long, isFa: Boolean): String {
        promo.expiresAtMs?.let { exp ->
            val diff = exp - nowMs
            if (diff < 0L) return if (isFa) "منقضی‌شده" else "Expired"
            val hrs = diff / 3_600_000L
            val label = when {
                hrs < 1L -> if (isFa) "کمتر از ۱ ساعت" else "<1h left"
                hrs <= 24L -> if (isFa) "$hrs ساعت مانده" else "${hrs}h left"
                hrs <= 72L -> if (isFa) "${hrs / 24L} روز مانده" else "${hrs / 24L}d left"
                else -> if (isFa) "${hrs / 24L} روز مانده" else "${hrs / 24L}d left"
            }
            return localizeDigits(label, isFa)
        }
        if (!promo.isActive(nowMs)) return if (isFa) "قدیمی" else "Older"
        val ageDays = ((nowMs - promo.receivedAtMs) / 86_400_000L).coerceAtLeast(0L)
        return when {
            ageDays == 0L -> if (isFa) "امروز" else "Today"
            ageDays == 1L -> if (isFa) "دیروز" else "Yesterday"
            else -> localizeDigits(if (isFa) "$ageDays روز پیش" else "${ageDays}d ago", isFa)
        }
    }

    fun categoryLabel(category: PromoCategory, isFa: Boolean): String? = when (category) {
        PromoCategory.RIDE -> if (isFa) "سفر" else "Ride"
        PromoCategory.FOOD -> if (isFa) "غذا" else "Food"
        PromoCategory.SUPERMARKET -> if (isFa) "سوپرمارکت" else "Grocery"
        PromoCategory.SHOPPING -> if (isFa) "خرید" else "Shopping"
        PromoCategory.TRAVEL -> if (isFa) "سفر و بلیت" else "Travel"
        PromoCategory.ENTERTAINMENT -> if (isFa) "سرگرمی" else "Media"
        PromoCategory.TELECOM -> if (isFa) "موبایل" else "Telecom"
        PromoCategory.FINTECH -> null
        PromoCategory.GENERAL -> null
    }

    fun maskCode(code: String): String =
        if (code.length <= 2) "••••" else code.take(2) + "•".repeat((code.length - 2).coerceIn(4, 7))

    fun brandColor(merchantId: String): Int = when (merchantId) {
        "digikala" -> Color.parseColor("#EF4056")
        "snapp" -> Color.parseColor("#00B862")
        "snappfood" -> Color.parseColor("#E6007E")
        "okala" -> Color.parseColor("#E11D48")
        "tapsi" -> Color.parseColor("#EA580C")
        "digipay" -> Color.parseColor("#2563EB")
        "technolife" -> Color.parseColor("#1D4ED8")
        "basalam" -> Color.parseColor("#EA580C")
        "torob" -> Color.parseColor("#DC2626")
        "filimo" -> Color.parseColor("#D97706")
        "banimode" -> Color.parseColor("#059669")
        "divar" -> Color.parseColor("#B91C1C")
        else -> fallbackPalette[abs(merchantId.hashCode()) % fallbackPalette.size]
    }

    private val fallbackPalette = intArrayOf(
        Color.parseColor("#0F766E"),
        Color.parseColor("#4F46E5"),
        Color.parseColor("#7C3AED"),
        Color.parseColor("#0284C7"),
        Color.parseColor("#BE185D"),
        Color.parseColor("#0891B2")
    )
}
