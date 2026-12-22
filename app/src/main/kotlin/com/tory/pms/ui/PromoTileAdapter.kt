package com.tory.pms.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tory.pms.R
import com.tory.pms.databinding.ItemPromoTileBinding
import com.tory.pms.parser.ParsedPromo

/**
 * Clean, spacious 3-up horizontal hero card adapter.
 * Color is strictly driven by VALUE tier; tapping opens the Detail Bottom Sheet (or ad-gated reveal).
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

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val b = ItemPromoTileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val dm = parent.resources.displayMetrics
        val parentWidth = if (parent.width > 0) parent.width else dm.widthPixels - (28 * dm.density).toInt()
        val gapPx = (8 * dm.density).toInt()
        val tileWidth = ((parentWidth - gapPx * 2) / 3).coerceAtLeast((96 * dm.density).toInt())
        val lp = (b.root.layoutParams as? ViewGroup.MarginLayoutParams)
            ?: ViewGroup.MarginLayoutParams(tileWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.width = tileWidth
        lp.marginEnd = gapPx
        b.root.layoutParams = lp
        return Holder(b)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    inner class Holder(private val b: ItemPromoTileBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(promo: ParsedPromo) {
            val ctx = b.root.context
            val isFa = LanguageManager.isPersian(ctx)
            val nowMs = System.currentTimeMillis()
            val isActive = promo.isActive(nowMs)
            val unlocked = isUnlocked(promo.dedupHash)

            val tier = PromoUiHelper.valueTier(promo, isActive)
            val colors = PromoUiHelper.tierColors(ctx, tier)
            b.valueBar.setBackgroundColor(colors.bar)
            b.cardRoot.setCardBackgroundColor(colors.bg)
            b.cardRoot.strokeColor = colors.stroke
            b.discountValueText.setTextColor(colors.text)

            val brand = if (isFa) promo.merchantNameFa else promo.merchantName
            b.merchantTitle.text = brand
            b.brandAvatar.text = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
            val avatarBg = (b.brandAvatar.background as? GradientDrawable)?.mutate() as? GradientDrawable
            if (avatarBg != null) {
                avatarBg.setColor(PromoUiHelper.brandColor(promo.merchantId))
                b.brandAvatar.background = avatarBg
            }

            val (numText, unitText) = PromoUiHelper.formatValueSplit(promo, isFa)
            b.discountValueText.text = numText
            b.discountUnitText.text = unitText

            b.expiryText.text = PromoUiHelper.formatExpiry(promo, nowMs, isFa)
            val expHrs = promo.expiresAtMs?.let { (it - nowMs) / 3_600_000L }
            b.expiryText.setTextColor(
                when {
                    !isActive -> ContextCompat.getColor(ctx, R.color.pms_rose_text)
                    expHrs != null && expHrs <= 24L -> ContextCompat.getColor(ctx, R.color.heat_blazing_text)
                    else -> ContextCompat.getColor(ctx, R.color.pms_muted)
                }
            )

            val pillBg = (b.actionPill.background as? GradientDrawable)?.mutate() as? GradientDrawable
            val pillColor = if (tier == PromoUiHelper.ValueTier.COOL) {
                ContextCompat.getColor(ctx, R.color.pms_primary)
            } else {
                colors.bar
            }
            if (pillBg != null) {
                pillBg.setColor(pillColor)
                b.actionPill.background = pillBg
            }
            b.actionPill.text = ctx.getString(if (unlocked) R.string.btn_short_copy else R.string.btn_short_reveal)
            b.root.alpha = if (promo.used || !isActive) 0.56f else 1f

            b.root.setOnClickListener { onCardClick(promo) }
            b.actionPill.setOnClickListener { onActionClick(promo) }
        }
    }
}
