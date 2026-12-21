package com.tory.pms.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.databinding.ItemPromoBinding
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo
import java.util.Locale

class PromoAdapter(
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
            val isFa = Locale.getDefault().language == "fa"
            val nowMs = System.currentTimeMillis()
            val isActive = promo.isActive(nowMs)

            b.merchantTitle.text = if (isFa) promo.merchantNameFa else promo.merchantName
            b.discountBadge.text = when (promo.discountType) {
                DiscountType.PERCENT -> "${promo.discountValue}% OFF"
                DiscountType.FIXED_AMOUNT -> "%,d %s".format(promo.discountValue, promo.currency)
                DiscountType.FREE_DELIVERY -> if (isFa) "ارسال رایگان" else "FREE DELIVERY"
                DiscountType.UNKNOWN -> "PROMO"
            }

            val statusText = formatExpiryStatus(promo.expiresAtMs, nowMs, isFa)
            val metaParts = buildList {
                statusText?.let { add(it) }
                promo.maxCap?.let { add(if (isFa) "سقف %,d".format(it) else "Max %,d".format(it)) }
                promo.minOrder?.let { add(if (isFa) "حداقل %,d".format(it) else "Min %,d".format(it)) }
                if (statusText == null && promo.rawExpiryText != null) add(promo.rawExpiryText!!)
                if (promo.used) add(if (isFa) "استفاده‌شده" else "Used")
            }
            b.metaText.text = metaParts.joinToString(" • ").ifEmpty {
                if (isFa) "تاریخ انقضا نامشخص" else "Expiry unknown"
            }
            b.codeText.text = promo.code
            b.root.alpha = if (promo.used || !isActive) 0.50f else 1f
            b.btnUseCode.setOnClickListener { onUseClick(promo) }
            b.btnMarkUsed.setOnClickListener { onMarkUsedClick(promo) }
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
