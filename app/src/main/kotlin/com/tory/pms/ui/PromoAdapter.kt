package com.tory.pms.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoBinding
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo
import java.util.Locale
import kotlin.math.abs

class PromoAdapter(
    private val isUnlocked: (String) -> Boolean,
    private val onCardClick: (ParsedPromo) -> Unit,
    private val onRevealClick: (ParsedPromo) -> Unit,
    private val onUseClick: (ParsedPromo) -> Unit,
    private val onMarkUsedClick: (ParsedPromo, Boolean) -> Unit
) : RecyclerView.Adapter<PromoAdapter.Holder>() {

    private var items: List<ParsedPromo> = emptyList()

    private enum class HeatLevel { BLAZING, HOT, GOOD, COOL }

    fun submitList(list: List<ParsedPromo>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPromoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        // Compute exact tile width so 3 promo cards fit neatly side-by-side in the horizontal list
        val dm = parent.resources.displayMetrics
        val parentWidth = if (parent.width > 0) parent.width else dm.widthPixels - (28 * dm.density).toInt()
        val gapPx = (8 * dm.density).toInt()
        val tileWidth = ((parentWidth - gapPx * 3) / 3).coerceAtLeast((96 * dm.density).toInt())
        val lp = (binding.root.layoutParams as? ViewGroup.MarginLayoutParams)
            ?: ViewGroup.MarginLayoutParams(tileWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.width = tileWidth
        lp.marginEnd = gapPx
        binding.root.layoutParams = lp
        return Holder(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    inner class Holder(private val b: ItemPromoBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(promo: ParsedPromo) {
            val ctx = b.root.context
            val isFa = LanguageManager.isPersian(ctx)
            val nowMs = System.currentTimeMillis()
            val isActive = promo.isActive(nowMs)
            val unlocked = isUnlocked(promo.dedupHash)

            val heat = computeHeat(promo, isActive)
            val (barRes, bgRes, strokeRes, textRes) = when (heat) {
                HeatLevel.BLAZING -> listOf(R.color.heat_blazing_bar, R.color.heat_blazing_bg, R.color.heat_blazing_stroke, R.color.heat_blazing_text)
                HeatLevel.HOT -> listOf(R.color.heat_hot_bar, R.color.heat_hot_bg, R.color.heat_hot_stroke, R.color.heat_hot_text)
                HeatLevel.GOOD -> listOf(R.color.heat_good_bar, R.color.heat_good_bg, R.color.heat_good_stroke, R.color.heat_good_text)
                HeatLevel.COOL -> listOf(R.color.heat_cool_bar, R.color.heat_cool_bg, R.color.heat_cool_stroke, R.color.heat_cool_text)
            }

            val barColor = ContextCompat.getColor(ctx, barRes)
            val accentText = ContextCompat.getColor(ctx, textRes)
            b.heatBar.setBackgroundColor(barColor)
            b.cardRoot.setCardBackgroundColor(ContextCompat.getColor(ctx, bgRes))
            b.cardRoot.strokeColor = ContextCompat.getColor(ctx, strokeRes)
            b.discountBadge.setTextColor(accentText)
            b.heatIcon.text = when (heat) {
                HeatLevel.BLAZING -> "🔥"
                HeatLevel.HOT -> "⚡"
                HeatLevel.GOOD -> ""
                HeatLevel.COOL -> ""
            }

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            b.merchantTitle.text = brand

            val avatarChar = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
            b.brandAvatar.text = avatarChar
            val avatarBg = (b.brandAvatar.background as? GradientDrawable)?.mutate() as? GradientDrawable
            if (avatarBg != null) {
                avatarBg.setColor(brandColor(promo.merchantId))
                b.brandAvatar.background = avatarBg
            }

            // Compact high-impact discount label
            b.discountBadge.text = when (promo.discountType) {
                DiscountType.PERCENT -> if (isFa) "٪${promo.discountValue}" else "${promo.discountValue}%"
                DiscountType.FIXED_AMOUNT -> formatCompactAmount(promo.discountValue, promo.currency, isFa)
                DiscountType.FREE_DELIVERY -> if (isFa) "ارسال رایگان" else "FREE"
                DiscountType.UNKNOWN -> if (isFa) "تخفیف" else "DEAL"
            }

            // Concise TIME URGENCY micro-line (separate axis from value heat color!)
            b.categoryAndExpiry.text = buildMicroMeta(promo, nowMs, isActive, isFa)
            val expHoursLeft = promo.expiresAtMs?.let { (it - nowMs) / 3_600_000L }
            b.categoryAndExpiry.setTextColor(
                when {
                    !isActive -> ContextCompat.getColor(ctx, R.color.pms_rose_text)
                    expHoursLeft != null && expHoursLeft <= 24L -> ContextCompat.getColor(ctx, R.color.heat_blazing_text)
                    expHoursLeft != null && expHoursLeft <= 72L -> ContextCompat.getColor(ctx, R.color.heat_hot_text)
                    else -> ContextCompat.getColor(ctx, R.color.pms_muted)
                }
            )

            // Ad-gated compact code chip
            if (unlocked) {
                b.codeText.text = promo.code
                b.btnUseCode.text = ctx.getString(R.string.btn_short_copy)
                b.codeText.setOnClickListener { onCardClick(promo) }
            } else {
                b.codeText.text = maskCode(promo.code)
                b.btnUseCode.text = ctx.getString(R.string.btn_short_reveal)
                b.codeText.setOnClickListener { onRevealClick(promo) }
            }

            // Color CTA button to match heat intensity for hot/blazing deals (crisp white text!)
            val ctaColor = when (heat) {
                HeatLevel.BLAZING -> ContextCompat.getColor(ctx, R.color.heat_blazing_bar)
                HeatLevel.HOT -> ContextCompat.getColor(ctx, R.color.heat_hot_bar)
                HeatLevel.GOOD, HeatLevel.COOL -> ContextCompat.getColor(ctx, R.color.pms_primary)
            }
            b.btnUseCode.backgroundTintList = ColorStateList.valueOf(ctaColor)

            b.root.alpha = if (promo.used || !isActive) 0.55f else 1f

            b.cbUsed.setOnCheckedChangeListener(null)
            b.cbUsed.isChecked = promo.used
            b.cbUsed.text = ctx.getString(if (promo.used) R.string.cb_short_used else R.string.cb_short_unused)
            b.cbUsed.setOnCheckedChangeListener { _, checked ->
                onMarkUsedClick(promo, checked)
            }

            b.root.setOnClickListener { onCardClick(promo) }
            b.btnUseCode.setOnClickListener { onUseClick(promo) }
        }

        private fun computeHeat(promo: ParsedPromo, isActive: Boolean): HeatLevel {
            if (!isActive || promo.used) return HeatLevel.COOL
            // Purely VALUE / COST heat — independent of expiry urgency (3M Toman is ALWAYS blazing!)
            val tomanValue = when {
                promo.discountType == DiscountType.FIXED_AMOUNT && promo.currency == "TOMAN" -> promo.discountValue
                promo.discountType == DiscountType.FIXED_AMOUNT && promo.currency == "RIAL" -> promo.discountValue / 10L
                promo.maxCap != null -> promo.maxCap!!
                else -> 0L
            }
            val pct = if (promo.discountType == DiscountType.PERCENT) promo.discountValue else 0L
            val isHypeOnly = promo.discountType == DiscountType.PERCENT && pct >= 90L && promo.maxCap == null
            return when {
                !isHypeOnly && (tomanValue >= 500_000L || pct >= 45L) -> HeatLevel.BLAZING
                !isHypeOnly && (tomanValue >= 150_000L || pct >= 25L) -> HeatLevel.HOT
                tomanValue >= 50_000L || pct >= 10L || promo.freeDelivery || isHypeOnly -> HeatLevel.GOOD
                else -> HeatLevel.COOL
            }
        }

        private fun formatCompactAmount(value: Long, currency: String, isFa: Boolean): String {
            if (currency != "TOMAN") return "%,d %s".format(value, currency)
            return when {
                value >= 1_000_000L -> {
                    val m = value / 1_000_000.0
                    val s = if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.1f", m)
                    if (isFa) "$s م ت" else "${s}M"
                }
                value >= 1_000L -> {
                    val k = value / 1_000L
                    if (isFa) "$k هـ ت" else "${k}K"
                }
                else -> value.toString()
            }
        }

        private fun buildMicroMeta(promo: ParsedPromo, nowMs: Long, isActive: Boolean, isFa: Boolean): String {
            promo.expiresAtMs?.let { exp ->
                val diff = exp - nowMs
                if (diff < 0L) return if (isFa) "منقضی" else "Expired"
                val hrs = diff / 3_600_000L
                return when {
                    hrs < 1L -> if (isFa) "⏰ <۱ ساعت" else "⏰ <1h"
                    hrs <= 24L -> if (isFa) "⏰ $hrs ساعت" else "⏰ ${hrs}h"
                    hrs <= 72L -> if (isFa) "⏳ ${hrs / 24L} روز" else "⏳ ${hrs / 24L}d"
                    else -> if (isFa) "${hrs / 24L} روز" else "${hrs / 24L}d"
                }
            }
            promo.maxCap?.let {
                return (if (isFa) "تا " else "≤") + formatCompactAmount(it, promo.currency, isFa)
            }
            return if (!isActive) (if (isFa) "قدیمی" else "Old") else (if (isFa) "تازه" else "New")
        }

        private fun maskCode(code: String): String =
            if (code.length <= 2) "••••" else code.take(2) + "•••"

        private fun brandColor(merchantId: String): Int = when (merchantId) {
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
            else -> palette[abs(merchantId.hashCode()) % palette.size]
        }
    }

    companion object {
        private val palette = intArrayOf(
            Color.parseColor("#0F766E"),
            Color.parseColor("#4F46E5"),
            Color.parseColor("#7C3AED"),
            Color.parseColor("#0284C7"),
            Color.parseColor("#C026D3"),
            Color.parseColor("#0891B2")
        )
    }
}
