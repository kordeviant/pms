package com.tory.pms.ui

import android.content.Context
import android.content.res.Resources
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.tory.pms.storage.AppPreferences
import java.util.TimeZone

/**
 * Smart preferred-language resolver:
 * - Honors explicit user choice ("fa" / "en") from Settings.
 * - In "auto" mode: checks (1) system preferred locale list, (2) enabled Persian keyboard IME,
 *   and (3) Asia/Tehran timezone — so Iranian users with English OS still get Persian automatically.
 */
object LanguageManager {
    const val MODE_AUTO = "auto"
    const val MODE_FA = "fa"
    const val MODE_EN = "en"

    fun apply(context: Context, prefs: AppPreferences = AppPreferences(context)) {
        val tag = resolveEffectiveLanguageTag(context, prefs.languageMode)
        val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        if (current != tag) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }

    fun setMode(context: Context, mode: String, prefs: AppPreferences = AppPreferences(context)) {
        prefs.languageMode = mode
        apply(context, prefs)
    }

    fun resolveEffectiveLanguageTag(context: Context, mode: String): String = when (mode) {
        MODE_FA -> "fa"
        MODE_EN -> "en"
        else -> if (prefersPersian(context)) "fa" else "en"
    }

    fun isPersian(context: Context): Boolean {
        val locales = context.resources.configuration.locales
        return if (!locales.isEmpty) {
            locales[0].language.equals("fa", ignoreCase = true)
        } else {
            prefersPersian(context)
        }
    }

    private fun prefersPersian(context: Context): Boolean {
        // 1. Check full OS preferred locales list (e.g. [en-US, fa-IR])
        val sysLocales = Resources.getSystem().configuration.locales
        for (i in 0 until sysLocales.size()) {
            if (sysLocales[i].language.equals("fa", ignoreCase = true)) return true
        }

        // 2. Check enabled keyboards/IMEs for Persian layout (no extra permission required)
        val hasPersianIme = runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.any { imi ->
                imm.getEnabledInputMethodSubtypeList(imi, true).any { subtype ->
                    subtype.locale.startsWith("fa", ignoreCase = true) ||
                        subtype.languageTag.startsWith("fa", ignoreCase = true)
                }
            }
        }.getOrDefault(false)
        if (hasPersianIme) return true

        // 3. Check Tehran timezone
        return TimeZone.getDefault().id.equals("Asia/Tehran", ignoreCase = true)
    }
}
