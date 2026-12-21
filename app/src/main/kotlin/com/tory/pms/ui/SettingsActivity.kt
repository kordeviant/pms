package com.tory.pms.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tory.pms.BuildConfig
import com.tory.pms.PmsApplication
import com.tory.pms.R
import com.tory.pms.databinding.ActivitySettingsBinding
import com.tory.pms.sms.SmsInboxBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var app: PmsApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as PmsApplication

        when (app.prefs.languageMode) {
            LanguageManager.MODE_FA -> binding.radioLangFa.isChecked = true
            LanguageManager.MODE_EN -> binding.radioLangEn.isChecked = true
            else -> binding.radioLangAuto.isChecked = true
        }
        binding.languageRadioGroup.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.radioLangFa -> LanguageManager.MODE_FA
                R.id.radioLangEn -> LanguageManager.MODE_EN
                else -> LanguageManager.MODE_AUTO
            }
            LanguageManager.setMode(this, mode, app.prefs)
        }

        binding.switchBgAlerts.isChecked = app.prefs.backgroundAlertsEnabled
        binding.switchBgAlerts.setOnCheckedChangeListener { _, isChecked ->
            app.prefs.backgroundAlertsEnabled = isChecked
            com.tory.pms.bg.PromoWatcherService.syncState(this)
        }

        binding.switchOverlay.isChecked = app.prefs.overlayBubbleEnabled
        binding.switchOverlay.setOnCheckedChangeListener { _, isChecked ->
            app.prefs.overlayBubbleEnabled = isChecked
            if (isChecked && !Settings.canDrawOverlays(this)) {
                openOverlayPermissionSettings()
            }
        }

        binding.btnUsageAccess.setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }
        binding.btnNotifListener.setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        binding.btnOverlayPerm.setOnClickListener { openOverlayPermissionSettings() }
        binding.btnRescanAll.visibility = if (SmsInboxBridge.isInboxScanSupported) View.VISIBLE else View.GONE
        binding.btnRescanAll.setOnClickListener {
            Toast.makeText(this, R.string.rescan_started, Toast.LENGTH_SHORT).show()
            app.appScope.launch {
                SmsInboxBridge.syncInbox(app, forceFull = true)
            }
            finish()
        }
        binding.btnClearData.setOnClickListener {
            app.repository.deleteAll()
            app.prefs.lastInboxScanAtMs = 0L
            com.tory.pms.storage.PromoEvents.notifyDataChanged()
            Toast.makeText(this, "Deleted all saved promos", Toast.LENGTH_SHORT).show()
        }

        val aiTag = app.aiModel?.modelVersion ?: "off"
        binding.versionInfoText.text = getString(
            R.string.version_info,
            "${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})",
            BuildConfig.GIT_COMMIT,
            "${BuildConfig.AD_PROVIDER_ID} • AI: $aiTag"
        )
    }

    override fun onResume() {
        super.onResume()
        com.tory.pms.bg.PromoWatcherService.syncState(this)
    }

    private fun openOverlayPermissionSettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }
}
