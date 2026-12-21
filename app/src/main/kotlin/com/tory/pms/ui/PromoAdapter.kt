package com.tory.pms.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoBinding
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.parser.PromoCategory

class PromoAdapter(
    private val onCardClick: (ParsedPromo) -> Unit,
    private val onUseClick: (ParsedPromo) -> Unit,
    private val onMarkUsedClick: (ParsedPromo) -> Unit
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

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            val catLabel = categoryLabel(promo.category, isFa)
            b.merchantTitle.text = if (catLabel != null) "$brand · $catLabel" else brand

            b.discountBadge.text = when (promo.discountType) {
                DiscountType.PERCENT -> if (isFa) "٪${promo.discountValue} تخفیف" else "${promo.discountValue}% OFF"
                DiscountType.FIXED_AMOUNT -> {
                    val unit = if (isFa && promo.currency == "TOMAN") "تومان" else promo.currency
                    "%,d %s".format(promo.discountValue, unit)
                }
                DiscountType.FREE_DELIVERY -> if (isFa) "ارسال رایگان" else "FREE DELIVERY"
                DiscountType.UNKNOWN -> if (isFa) "تخفیف" else "PROMO"
            }

            val statusText = formatExpiryStatus(promo.expiresAtMs, nowMs, isFa)
            val metaParts = buildList {
                if (promo.used) add("✓ ${ctx.getString(R.string.status_used)}")
                statusText?.let { add(it) }
                promo.maxCap?.let { add(if (isFa) "سقف %,d".format(it) else "Max %,d".format(it)) }
                promo.minOrder?.let { add(if (isFa) "حداقل %,d".format(it) else "Min %,d".format(it)) }
                promo.scopeTags.forEach { add(it) }
                if (statusText == null && promo.rawExpiryText != null) add(promo.rawExpiryText!!)
            }
            b.metaText.text = metaParts.joinToString(" • ").ifEmpty {
                if (isFa) "تاریخ انقضا نامشخص" else "Expiry unknown"
            }
            b.codeText.text = promo.code
            b.root.alpha = if (promo.used || !isActive) 0.55f else 1f
            b.btnMarkUsed.text = ctx.getString(if (promo.used) R.string.btn_undo_used else R.string.btn_mark_used)
            b.root.setOnClickListener { onCardClick(promo) }
            b.btnUseCode.setOnClickListener { onUseClick(promo) }
            b.btnMarkUsed.setOnClickListener { onMarkUsedClick(promo) }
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
}
