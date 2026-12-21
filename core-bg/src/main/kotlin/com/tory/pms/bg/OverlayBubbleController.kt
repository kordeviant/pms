package com.tory.pms.bg

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo

/**
 * Opt-in floating overlay pill (OFF by default).
 * Never displays ads directly over third-party apps; tapping opens PromoManagementSystem.
 */
object OverlayBubbleController {
    private var currentView: LinearLayout? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun canDrawOverlays(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun showBubble(context: Context, promo: ParsedPromo, autoDismissMs: Long = 10_000L) {
        if (!canDrawOverlays(context)) return
        val appCtx = context.applicationContext
        mainHandler.post {
            dismiss(appCtx)
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val labelText = when (promo.discountType) {
                DiscountType.PERCENT -> "${promo.discountValue}% ${promo.merchantName}"
                else -> "Promo: ${promo.merchantName}"
            }

            val container = LinearLayout(appCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Color.parseColor("#1E293B"))
                val padH = dp(appCtx, 14)
                val padV = dp(appCtx, 10)
                setPadding(padH, padV, padH, padV)
                elevation = dp(appCtx, 6).toFloat()
            }

            val text = TextView(appCtx).apply {
                this.text = "$labelText  •  Tap"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }
            val close = TextView(appCtx).apply {
                this.text = "  ✕"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setOnClickListener { dismiss(appCtx) }
            }

            container.addView(text)
            container.addView(close)
            container.setOnClickListener {
                dismiss(appCtx)
                val intent = Intent(PromoNotifier.ACTION_REVEAL_PROMO).apply {
                    component = ComponentName(appCtx.packageName, BgDeps.launchActivityClassName)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(PromoNotifier.EXTRA_PROMO_HASH, promo.dedupHash)
                }
                appCtx.startActivity(intent)
            }

            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(appCtx, 16)
                y = dp(appCtx, 96)
            }

            runCatching {
                wm.addView(container, params)
                currentView = container
                mainHandler.postDelayed({ dismiss(appCtx) }, autoDismissMs)
            }
        }
    }

    fun dismiss(context: Context) {
        val v = currentView ?: return
        val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeView(v) }
        currentView = null
    }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
