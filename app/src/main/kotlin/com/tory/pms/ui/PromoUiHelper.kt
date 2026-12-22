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
 * Shared UI helpers for strict VALUE-only coloring, brand palette, compact formatting, and expiry labels.
 */
object PromoUiHelper {

    enum class ValueTier { BLAZING, HOT, GOOD, COOL }

    data class TierColors(
        val bar: Int,
        val bg: Int,
        val stroke: Int,
        val text: Int
    )

    /**
     * Color strictly represents MONETARY VALUE (independent of expiry countdown!).
     * E.g. 3M Toman or >=500K is ALWAYS crimson BLAZING even if it expires in 20 days.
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
            val main = if (isFa) "٪${promo.discountValue}" else "${promo.discountValue}%"
            val sub = promo.maxCap?.let {
                (if (isFa) "تا " else "≤") + formatCompactToman(it, isFa)
            } ?: (if (isFa) "تخفیف" else "OFF")
            main to sub
        }
        DiscountType.FIXED_AMOUNT -> {
            if (promo.currency == "TOMAN") {
                val (num, unit) = formatTomanSplit(promo.discountValue, isFa)
                num to unit
            } else {
                "%,d".format(promo.discountValue) to promo.currency
            }
        }
        DiscountType.FREE_DELIVERY -> (if (isFa) "رایگان" else "FREE") to (if (isFa) "ارسال" else "DELIVERY")
        DiscountType.UNKNOWN -> (if (isFa) "پیشنهاد" else "DEAL") to ""
    }

    fun formatValuePill(promo: ParsedPromo, isFa: Boolean): String = when (promo.discountType) {
        DiscountType.PERCENT -> if (isFa) "٪${promo.discountValue} تخفیف" else "${promo.discountValue}% OFF"
        DiscountType.FIXED_AMOUNT -> if (promo.currency == "TOMAN") formatCompactToman(promo.discountValue, isFa) else "%,d %s".format(promo.discountValue, promo.currency)
        DiscountType.FREE_DELIVERY -> if (isFa) "ارسال رایگان" else "FREE"
        DiscountType.UNKNOWN -> if (isFa) "پیشنهاد" else "DEAL"
    }

    fun formatCompactToman(value: Long, isFa: Boolean): String = when {
        value >= 1_000_000L -> {
            val m = value / 1_000_000.0
            val s = if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.1f", m)
            if (isFa) "$s م ت" else "${s}M"
        }
        value >= 1_000L -> {
            val k = value / 1_000L
            if (isFa) "$k هـ ت" else "${k}K"
        }
        else -> if (isFa) "$value ت" else value.toString()
    }

    private fun formatTomanSplit(value: Long, isFa: Boolean): Pair<String, String> = when {
        value >= 1_000_000L -> {
            val m = value / 1_000_000.0
            val s = if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.1f", m)
            s to (if (isFa) "میلیون تومان" else "M Toman")
        }
        value >= 1_000L -> {
            val k = value / 1_000L
            k.toString() to (if (isFa) "هزار تومان" else "K Toman")
        }
        else -> value.toString() to (if (isFa) "تومان" else "Toman")
    }

    fun formatExpiry(promo: ParsedPromo, nowMs: Long, isFa: Boolean): String {
        promo.expiresAtMs?.let { exp ->
            val diff = exp - nowMs
            if (diff < 0L) return if (isFa) "منقضی‌شده" else "Expired"
            val hrs = diff / 3_600_000L
            return when {
                hrs < 1L -> if (isFa) "⏰ کمتر از ۱ ساعت" else "⏰ <1h left"
                hrs <= 24L -> if (isFa) "⏰ $hrs ساعت مانده" else "⏰ ${hrs}h left"
                hrs <= 72L -> if (isFa) "⏳ ${hrs / 24L} روز مانده" else "⏳ ${hrs / 24L}d left"
                else -> if (isFa) "${hrs / 24L} روز مانده" else "${hrs / 24L}d left"
            }
        }
        return if (!promo.isActive(nowMs)) (if (isFa) "قدیمی" else "Older") else (if (isFa) "بدون تاریخ" else "No date")
    }

    fun categoryLabel(category: PromoCategory, isFa: Boolean): String? = when (category) {
        PromoCategory.RIDE -> if (isFa) "سفر" else "Ride"
        PromoCategory.FOOD -> if (isFa) "غذا" else "Food"
        PromoCategory.SUPERMARKET -> if (isFa) "سوپرمارکت" else "Grocery"
        PromoCategory.SHOPPING -> if (isFa) "خرید" else "Shopping"
        PromoCategory.TRAVEL -> if (isFa) "بلیت و سفر" else "Travel"
        PromoCategory.ENTERTAINMENT -> if (isFa) "سرگرمی" else "Media"
        PromoCategory.TELECOM -> if (isFa) "اینترنت/موبایل" else "Telecom"
        PromoCategory.FINTECH -> if (isFa) "مالی و اقساط" else "Fintech"
        PromoCategory.GENERAL -> null
    }

    fun maskCode(code: String): String =
        if (code.length <= 2) "••••" else code.take(2) + "•".repeat((code.length - 2).coerceIn(4, 7))

    fun brandColor(merchantId: String): Int = when (merchantId) {
        "digikala" -> Color.parseColor("#EF4056")
        "snapp" -> Color.parseColor("#00C86B")
        "snappfood" -> Color.parseColor("#E6007E")
        "okala" -> Color.parseColor("#E11D48")
        "tapsi" -> Color.parseColor("#FF5722")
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
        Color.parseColor("#C026D3"),
        Color.parseColor("#0891B2")
    )
}
