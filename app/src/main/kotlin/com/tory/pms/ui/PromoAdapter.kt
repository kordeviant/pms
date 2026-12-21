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
            b.merchantTitle.text = if (isFa) promo.merchantNameFa else promo.merchantName
            b.discountBadge.text = when (promo.discountType) {
                DiscountType.PERCENT -> "${promo.discountValue}% OFF"
                DiscountType.FIXED_AMOUNT -> "%,d %s".format(promo.discountValue, promo.currency)
                DiscountType.FREE_DELIVERY -> if (isFa) "ارسال رایگان" else "FREE DELIVERY"
                DiscountType.UNKNOWN -> "PROMO"
            }

            val metaParts = buildList {
                promo.maxCap?.let { add("Max %,d".format(it)) }
                promo.minOrder?.let { add("Min %,d".format(it)) }
                promo.rawExpiryText?.let { add(it) }
                if (promo.used) add(if (isFa) "استفاده‌شده" else "Used")
            }
            b.metaText.text = metaParts.joinToString(" • ").ifEmpty { "Hot score: %.0f".format(promo.score) }
            b.codeText.text = promo.code
            b.root.alpha = if (promo.used) 0.55f else 1f
            b.btnUseCode.setOnClickListener { onUseClick(promo) }
            b.btnMarkUsed.setOnClickListener { onMarkUsedClick(promo) }
        }
    }
}
