package com.tory.pms.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.tory.pms.PmsApplication
import com.tory.pms.R
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.databinding.ActivityMainBinding
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.sms.SmsInboxBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: PmsApplication
    private lateinit var adapter: PromoAdapter
    private var selectedMerchantId: String? = null

    private val smsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) runInboxScan()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as PmsApplication

        adapter = PromoAdapter(
            onUseClick = { promo -> handleUseCode(promo) },
            onMarkUsedClick = { promo ->
                app.repository.markUsed(promo.dedupHash, !promo.used)
                reloadPromos()
            }
        )
        binding.promoRecycler.layoutManager = LinearLayoutManager(this)
        binding.promoRecycler.adapter = adapter

        setupMerchantChips()
        binding.chipActiveOnly.setOnCheckedChangeListener { _, _ -> reloadPromos() }

        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = reloadPromos()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnScan.setOnClickListener {
            if (!SmsInboxBridge.isInboxScanSupported) {
                Toast.makeText(this, R.string.scan_unavailable_store, Toast.LENGTH_LONG).show()
                startActivity(Intent(this, SettingsActivity::class.java))
            } else if (SmsInboxBridge.hasReadSmsPermission(this)) {
                runInboxScan()
            } else {
                smsPermLauncher.launch(SmsInboxBridge.READ_SMS_PERMISSION)
            }
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        reloadPromos()
    }

    override fun onResume() {
        super.onResume()
        reloadPromos()
    }

    private fun setupMerchantChips() {
        val isFa = Locale.getDefault().language == "fa"
        val group = binding.merchantChipGroup
        group.removeAllViews()

        val allChip = Chip(this).apply {
            text = getString(R.string.filter_all)
            isCheckable = true
            isChecked = true
            setOnClickListener {
                selectedMerchantId = null
                reloadPromos()
            }
        }
        group.addView(allChip)

        for (rule in app.catalog.rules) {
            val chip = Chip(this).apply {
                text = if (isFa) rule.displayNameFa else rule.displayName
                isCheckable = true
                setOnClickListener {
                    selectedMerchantId = rule.id
                    reloadPromos()
                }
            }
            group.addView(chip)
        }
    }

    private fun reloadPromos() {
        val query = binding.searchInput.text?.toString().orEmpty()
        val activeOnly = binding.chipActiveOnly.isChecked
        val items = app.repository.search(query, selectedMerchantId, activeOnly)
        adapter.submitList(items)
        binding.emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun runInboxScan() {
        lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                SmsInboxBridge.scanInbox(app)
            }
            Toast.makeText(this@MainActivity, getString(R.string.scan_done, added), Toast.LENGTH_SHORT).show()
            reloadPromos()
        }
    }

    private fun handleUseCode(promo: ParsedPromo) {
        lifecycleScope.launch {
            // Policy-safe ad gate: always times out cleanly (2.5s) and never blocks the user's code.
            app.adGate.requestGate(
                activityContext = this@MainActivity,
                config = app.adConfig,
                preferredFormat = AdFormat.REWARDED,
                onHouseAdFallback = {
                    Toast.makeText(this@MainActivity, R.string.house_ad_fallback, Toast.LENGTH_SHORT).show()
                }
            )
            app.prefs.lastAdShownAtMs = app.adGate.currentLastShown()

            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Promo Code", promo.code))
            Toast.makeText(this@MainActivity, getString(R.string.copied_toast, promo.code), Toast.LENGTH_SHORT).show()

            openMerchantApp(promo)
        }
    }

    private fun openMerchantApp(promo: ParsedPromo) {
        val pkg = promo.targetPackage
        if (!pkg.isNullOrBlank()) {
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                startActivity(it)
                return
            }
        }
        if (promo.deepLink.isNotBlank()) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(promo.deepLink))) }
        }
    }
}
