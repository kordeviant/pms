package com.tory.pms.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoRowBinding
import com.tory.pms.parser.ParsedPromo

/**
 * Clean, scannable vertical deal row shown beneath the 3-up horizontal showcase rail.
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
        holder.bind(items[position])
    }

    inner class Holder(private val b: ItemPromoRowBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(promo: ParsedPromo) {
            val ctx = b.root.context
            val isFa = LanguageManager.isPersian(ctx)
            val nowMs = System.currentTimeMillis()
            val isActive = promo.isActive(nowMs)
            val unlocked = isUnlocked(promo.dedupHash)

            val tier = PromoUiHelper.valueTier(promo, isActive)
            val colors = PromoUiHelper.tierColors(ctx, tier)
            b.rowValueBar.setBackgroundColor(colors.bar)

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            val cat = PromoUiHelper.categoryLabel(promo.category, isFa)
            b.rowTitle.text = if (cat != null) "$brand · $cat" else brand

            b.rowAvatar.text = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
            val avatarBg = (b.rowAvatar.background as? GradientDrawable)?.mutate() as? GradientDrawable
            if (avatarBg != null) {
                avatarBg.setColor(PromoUiHelper.brandColor(promo.merchantId))
                b.rowAvatar.background = avatarBg
            }

            val expiry = PromoUiHelper.formatExpiry(promo, nowMs, isFa)
            val subParts = buildList {
                add(expiry)
                promo.minOrder?.let {
                    add((if (isFa) "حداقل " else "Min ") + PromoUiHelper.formatCompactToman(it, isFa))
                }
                if (promo.used) add(ctx.getString(R.string.status_used))
            }
            b.rowSubtitle.text = subParts.joinToString(" • ")

            val pillBg = (b.rowValuePill.background as? GradientDrawable)?.mutate() as? GradientDrawable
            if (pillBg != null) {
                pillBg.setColor(colors.bg)
                b.rowValuePill.background = pillBg
            }
            b.rowValuePill.text = PromoUiHelper.formatValuePill(promo, isFa)
            b.rowValuePill.setTextColor(colors.text)

            b.rowStatusText.text = if (unlocked) promo.code else ctx.getString(R.string.tap_reveal_ad)
            b.rowStatusText.setTextColor(
                ContextCompat.getColor(ctx, if (unlocked) R.color.pms_primary_dark else R.color.pms_muted)
            )
            b.root.alpha = if (promo.used || !isActive) 0.56f else 1f
            b.root.setOnClickListener { onRowClick(promo) }
        }
    }
}
