package com.tory.pms.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoTileBinding
import com.tory.pms.parser.ParsedPromo

/**
 * Stitch Screen 1 — Top Deals rows inside a sleek grouped rounded card.
 * #1 item gets the signature Electric Indigo filled button; #2/#3 get subtle elevated buttons.
 */
class PromoTileAdapter(
    private val isUnlocked: (String) -> Boolean,
    private val onCardClick: (ParsedPromo) -> Unit,
    private val onActionClick: (ParsedPromo) -> Unit
) : RecyclerView.Adapter<PromoTileAdapter.Holder>() {

    private var items: List<ParsedPromo> = emptyList()

    fun submitList(list: List<ParsedPromo>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemPromoTileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position], position == 0, position == items.lastIndex)
    }

    inner class Holder(private val b: ItemPromoTileBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(promo: ParsedPromo, isFirst: Boolean, isLast: Boolean) {
            val ctx = b.root.context
            val isFa = LanguageManager.isPersian(ctx)
            val nowMs = System.currentTimeMillis()
            val isActive = promo.isActive(nowMs)
            val unlocked = isUnlocked(promo.dedupHash)

            val tier = PromoUiHelper.valueTier(promo, isActive)
            val colors = PromoUiHelper.tierColors(ctx, tier)

            (b.valueDot.background as? GradientDrawable)?.mutate()?.let {
                (it as GradientDrawable).setColor(colors.bar)
                b.valueDot.background = it
            }

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            b.merchantTitle.text = brand
            b.brandAvatar.text = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"

            val (numText, unitText) = PromoUiHelper.formatValueSplit(promo, isFa)
            b.discountValueText.text = if (unitText.isNotEmpty()) "$numText $unitText" else numText

            b.expiryText.text = PromoUiHelper.formatExpiry(promo, nowMs, isFa)
            val expHrs = promo.expiresAtMs?.let { (it - nowMs) / 3_600_000L }
            b.expiryText.setTextColor(
                when {
                    !isActive -> ContextCompat.getColor(ctx, R.color.pms_rose_text)
                    expHrs != null && expHrs <= 24L -> ContextCompat.getColor(ctx, R.color.heat_hot_text)
                    else -> ContextCompat.getColor(ctx, R.color.pms_muted)
                }
            )

            // Signature Stitch look: #1 uses Electric Indigo solid, #2/#3 use elevated hairline pill
            val pillBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 11f * ctx.resources.displayMetrics.density
                if (isFirst) {
                    setColor(ContextCompat.getColor(ctx, R.color.pms_primary))
                } else {
                    setColor(ContextCompat.getColor(ctx, R.color.pms_card_elevated))
                    setStroke(
                        (1 * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(1),
                        ContextCompat.getColor(ctx, R.color.pms_card_stroke)
                    )
                }
            }
            b.actionPill.background = pillBg
            b.actionPill.setTextColor(
                ContextCompat.getColor(ctx, if (isFirst) R.color.pms_on_primary else R.color.pms_text)
            )
            b.actionPill.text = ctx.getString(if (unlocked) R.string.btn_short_copy else R.string.btn_short_reveal)
            b.rowDivider.visibility = if (isLast) View.GONE else View.VISIBLE
            b.root.alpha = if (promo.used || !isActive) 0.56f else 1f

            b.root.setOnClickListener { onCardClick(promo) }
            b.actionPill.setOnClickListener { onActionClick(promo) }
        }
    }
}
