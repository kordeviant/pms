package com.tory.pms.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoRowBinding
import com.tory.pms.parser.ParsedPromo

/**
 * Stitch Screen 1 — Clean grouped deal rows separated by subtle 1dp hairlines.
 */
class PromoRowAdapter(
    private val isUnlocked: (String) -> Boolean,
    private val onRowClick: (ParsedPromo) -> Unit
) : RecyclerView.Adapter<PromoRowAdapter.Holder>() {

    private var items: List<ParsedPromo> = emptyList()

    fun submitList(list: List<ParsedPromo>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemPromoRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position], position == items.lastIndex)
    }

    inner class Holder(private val b: ItemPromoRowBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(promo: ParsedPromo, isLast: Boolean) {
            val ctx = b.root.context
            val isFa = LanguageManager.isPersian(ctx)
            val nowMs = System.currentTimeMillis()
            val isActive = promo.isActive(nowMs)
            val unlocked = isUnlocked(promo.dedupHash)

            val tier = PromoUiHelper.valueTier(promo, isActive)
            val colors = PromoUiHelper.tierColors(ctx, tier)

            (b.rowValueDot.background as? GradientDrawable)?.mutate()?.let {
                (it as GradientDrawable).setColor(colors.bar)
                b.rowValueDot.background = it
            }

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            b.rowTitle.text = brand
            b.rowAvatar.text = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"

            val expiry = PromoUiHelper.formatExpiry(promo, nowMs, isFa)
            val subParts = buildList {
                add(expiry)
                promo.minOrder?.let {
                    add((if (isFa) "حداقل " else "Min ") + PromoUiHelper.formatCompactToman(it, isFa))
                }
                if (promo.used) add(ctx.getString(R.string.status_used))
            }
            b.rowSubtitle.text = subParts.joinToString(" • ")

            b.rowValuePill.text = PromoUiHelper.formatValuePill(promo, isFa)
            b.rowValuePill.setTextColor(ContextCompat.getColor(ctx, R.color.pms_text))

            b.rowStatusText.text = if (unlocked) promo.code else ctx.getString(R.string.tap_unlock_short)
            b.rowStatusText.setTextColor(
                ContextCompat.getColor(ctx, if (unlocked) R.color.pms_primary_dark else R.color.pms_muted)
            )
            b.rowDivider.visibility = if (isLast) View.GONE else View.VISIBLE
            b.root.alpha = if (promo.used || !isActive) 0.56f else 1f
            b.root.setOnClickListener { onRowClick(promo) }
        }
    }
}
