package com.tory.pms.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoBinding
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.parser.PromoCategory
import kotlin.math.abs

class PromoAdapter(
    private val isUnlocked: (String) -> Boolean,
    private val onCardClick: (ParsedPromo) -> Unit,
    private val onRevealClick: (ParsedPromo) -> Unit,
    private val onUseClick: (ParsedPromo) -> Unit,
    private val onMarkUsedClick: (ParsedPromo, Boolean) -> Unit
) : RecyclerView.Adapter<PromoAdapter.Holder>() {

    private var items: List<ParsedPromo> = emptyList()

    fun submitList(list: List<ParsedPromo>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPromoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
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

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            b.merchantTitle.text = brand

            val avatarChar = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
            b.brandAvatar.text = avatarChar
            val avatarBg = (b.brandAvatar.background as? GradientDrawable)?.mutate() as? GradientDrawable
            if (avatarBg != null) {
                avatarBg.setColor(brandColor(promo.merchantId))
                b.brandAvatar.background = avatarBg
            }

            val catLabel = categoryLabel(promo.category, isFa)
            val statusText = formatExpiryStatus(promo.expiresAtMs, nowMs, isFa)
            val subParts = buildList {
                catLabel?.let { add(it) }
                if (statusText != null) add(statusText)
                else if (promo.rawExpiryText != null) add(promo.rawExpiryText!!)
                else if (!isActive) add(if (isFa) "احتمالاً منقضی (>۱۴ روز)" else "Likely expired (>14d)")
                else add(if (isFa) "تاریخ نامشخص (تازه)" else "Recent • no date")
            }
            b.categoryAndExpiry.text = subParts.joinToString(" • ")
            val subColor = when {
                !isActive -> ContextCompat.getColor(ctx, R.color.pms_rose_text)
                promo.expiresAtMs != null -> ContextCompat.getColor(ctx, R.color.pms_emerald_text)
                else -> ContextCompat.getColor(ctx, R.color.pms_muted)
            }
            b.categoryAndExpiry.setTextColor(subColor)

            val pillBg = (b.discountBadge.background as? GradientDrawable)?.mutate() as? GradientDrawable
            when (promo.discountType) {
                DiscountType.PERCENT -> {
                    b.discountBadge.text = if (isFa) "٪${promo.discountValue} تخفیف" else "${promo.discountValue}% OFF"
                    pillBg?.setColor(ContextCompat.getColor(ctx, R.color.pms_badge_bg))
                    b.discountBadge.setTextColor(ContextCompat.getColor(ctx, R.color.pms_badge_text))
                }
                DiscountType.FIXED_AMOUNT -> {
                    val unit = if (isFa && promo.currency == "TOMAN") "تومان" else promo.currency
                    b.discountBadge.text = "%,d %s".format(promo.discountValue, unit)
                    pillBg?.setColor(ContextCompat.getColor(ctx, R.color.pms_emerald_bg))
                    b.discountBadge.setTextColor(ContextCompat.getColor(ctx, R.color.pms_emerald_text))
                }
                DiscountType.FREE_DELIVERY -> {
                    b.discountBadge.text = if (isFa) "ارسال رایگان" else "FREE DELIVERY"
                    pillBg?.setColor(ContextCompat.getColor(ctx, R.color.pms_blue_bg))
                    b.discountBadge.setTextColor(ContextCompat.getColor(ctx, R.color.pms_blue_text))
                }
                DiscountType.UNKNOWN -> {
                    b.discountBadge.text = if (isFa) "پیشنهاد" else "PROMO"
                    pillBg?.setColor(ContextCompat.getColor(ctx, R.color.pms_blue_bg))
                    b.discountBadge.setTextColor(ContextCompat.getColor(ctx, R.color.pms_blue_text))
                }
            }
            if (pillBg != null) b.discountBadge.background = pillBg

            val metaParts = buildList {
                promo.maxCap?.let { add(if (isFa) "سقف %,d ت".format(it) else "Max %,d".format(it)) }
                promo.minOrder?.let { add(if (isFa) "حداقل خرید %,d ت".format(it) else "Min %,d".format(it)) }
                promo.scopeTags.forEach { add(it) }
            }
            if (metaParts.isNotEmpty()) {
                b.metaText.visibility = View.VISIBLE
                b.metaText.text = metaParts.joinToString("  •  ")
            } else {
                b.metaText.visibility = View.GONE
            }

            // Ad-gated code box: mask code until user watches an ad / sponsor card
            if (unlocked) {
                b.codeText.text = promo.code
                b.codeHintText.text = ctx.getString(R.string.tap_sms_short)
                b.btnUseCode.text = ctx.getString(R.string.btn_use_code)
                b.codeBox.setOnClickListener { onCardClick(promo) }
            } else {
                b.codeText.text = maskCode(promo.code)
                b.codeHintText.text = ctx.getString(R.string.tap_reveal_ad)
                b.btnUseCode.text = ctx.getString(R.string.btn_reveal_and_copy)
                b.codeBox.setOnClickListener { onRevealClick(promo) }
            }

            b.root.alpha = if (promo.used || !isActive) 0.58f else 1f

            b.cbUsed.setOnCheckedChangeListener(null)
            b.cbUsed.isChecked = promo.used
            b.cbUsed.text = ctx.getString(if (promo.used) R.string.status_used else R.string.status_unused)
            b.cbUsed.setTextColor(
                ContextCompat.getColor(ctx, if (promo.used) R.color.pms_primary_dark else R.color.pms_muted)
            )
            b.cbUsed.setOnCheckedChangeListener { _, checked ->
                onMarkUsedClick(promo, checked)
            }

            b.root.setOnClickListener { onCardClick(promo) }
            b.btnUseCode.setOnClickListener { onUseClick(promo) }
        }

        private fun maskCode(code: String): String {
            if (code.length <= 2) return "••••"
            val prefix = code.take(2)
            return prefix + "•".repeat((code.length - 2).coerceIn(4, 8))
        }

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

        private fun categoryLabel(category: PromoCategory, isFa: Boolean): String? = when (category) {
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

        private fun formatExpiryStatus(expiresAtMs: Long?, nowMs: Long, isFa: Boolean): String? {
            expiresAtMs ?: return null
            val diffMs = expiresAtMs - nowMs
            if (diffMs < 0L) return if (isFa) "منقضی‌شده" else "Expired"
            val hoursLeft = diffMs / 3_600_000L
            return when {
                hoursLeft < 1L -> if (isFa) "فعال • کمتر از ۱ ساعت" else "Active • <1h left"
                hoursLeft < 24L -> if (isFa) "فعال • $hoursLeft ساعت مانده" else "Active • ${hoursLeft}h left"
                else -> {
                    val daysLeft = hoursLeft / 24L
                    if (isFa) "فعال • $daysLeft روز مانده" else "Active • ${daysLeft}d left"
                }
            }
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
