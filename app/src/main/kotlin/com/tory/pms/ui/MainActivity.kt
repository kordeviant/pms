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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tory.pms.PmsApplication
import com.tory.pms.R
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.databinding.ActivityMainBinding
import com.tory.pms.parser.JalaliCalendar
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.sms.SmsInboxBridge
import com.tory.pms.storage.PromoEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: PmsApplication
    private lateinit var adapter: PromoAdapter
    private var selectedMerchantId: String? = null
    private var reloadJob: Job? = null
    private var askedSmsOnce = false

    private val smsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        updatePermissionPrompt()
        if (granted) triggerAutoSync()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as PmsApplication

        adapter = PromoAdapter(
            isUnlocked = { hash -> app.prefs.isPromoUnlocked(hash) },
            onCardClick = { promo -> showOriginalSmsDialog(promo) },
            onRevealClick = { promo ->
                ensureUnlockedThen(promo) {
                    reloadPromos()
                }
            },
            onUseClick = { promo -> handleUseCode(promo) },
            onMarkUsedClick = { promo, isUsed ->
                lifecycleScope.launch(Dispatchers.IO) {
                    app.repository.markUsed(promo.dedupHash, isUsed)
                    PromoEvents.notifyDataChanged()
                }
            }
        )
        binding.promoRecycler.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.promoRecycler.adapter = adapter

        setupMerchantChips()
        binding.chipActiveOnly.setOnCheckedChangeListener { _, _ -> reloadPromos() }

        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = reloadPromos()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnGrantSms.setOnClickListener {
            if (SmsInboxBridge.isInboxScanSupported) {
                smsPermLauncher.launch(SmsInboxBridge.READ_SMS_PERMISSION)
            } else {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        observeEvents()
        reloadPromos()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionPrompt()
        com.tory.pms.bg.PromoWatcherService.syncState(this)
        if (SmsInboxBridge.isInboxScanSupported) {
            if (SmsInboxBridge.hasReadSmsPermission(this)) {
                triggerAutoSync()
            } else if (!askedSmsOnce) {
                askedSmsOnce = true
                smsPermLauncher.launch(SmsInboxBridge.READ_SMS_PERMISSION)
            }
        }
    }

    private fun observeEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PromoEvents.dataRevision.collect { reloadPromos() }
                }
                launch {
                    PromoEvents.syncStatus.collect { status ->
                        if (status.syncing && status.total > 0) {
                            binding.syncBanner.visibility = View.VISIBLE
                            binding.syncStatusText.text = getString(
                                R.string.sync_progress_text,
                                status.scanned,
                                status.total,
                                status.added
                            )
                            val pct = (status.scanned * 100 / status.total).coerceIn(0, 100)
                            binding.syncProgress.progress = pct
                        } else {
                            binding.syncBanner.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun updatePermissionPrompt() {
        val needsSms = SmsInboxBridge.isInboxScanSupported && !SmsInboxBridge.hasReadSmsPermission(this)
        binding.btnGrantSms.visibility = if (needsSms) View.VISIBLE else View.GONE
    }

    private fun triggerAutoSync() {
        app.appScope.launch {
            SmsInboxBridge.syncInbox(app, forceFull = false)
        }
    }

    private fun setupMerchantChips() {
        val isFa = LanguageManager.isPersian(this)
        val group = binding.merchantChipGroup
        group.removeAllViews()

        val bgColors = androidx.core.content.ContextCompat.getColorStateList(this, R.color.pms_chip_bg_selector)
        val textColors = androidx.core.content.ContextCompat.getColorStateList(this, R.color.pms_chip_text_selector)
        val strokeColor = androidx.core.content.ContextCompat.getColorStateList(this, R.color.pms_card_stroke)

        fun styleChip(chip: Chip) {
            chip.chipBackgroundColor = bgColors
            chip.setTextColor(textColors)
            chip.chipStrokeColor = strokeColor
            chip.chipStrokeWidth = resources.displayMetrics.density
            chip.checkedIconTint = androidx.core.content.ContextCompat.getColorStateList(this, R.color.pms_on_primary)
        }

        val allChip = Chip(this).apply {
            text = getString(R.string.filter_all)
            isCheckable = true
            isChecked = true
            styleChip(this)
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
                styleChip(this)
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
        val merchantId = selectedMerchantId
        reloadJob?.cancel()
        reloadJob = lifecycleScope.launch {
            val (items, stats) = withContext(Dispatchers.IO) {
                val all = app.repository.getAllSorted()
                val nowMs = System.currentTimeMillis()
                val activeUnused = all.filter { !it.used && it.isActive(nowMs) }
                val normQuery = com.tory.pms.parser.DigitNormalizer.normalize(query).lowercase()
                val filtered = all.filter { promo ->
                    if (activeOnly && (!promo.isActive(nowMs) || promo.used)) return@filter false
                    val merchantMatch = merchantId.isNullOrBlank() || promo.merchantId == merchantId
                    if (!merchantMatch) return@filter false
                    if (normQuery.isBlank()) return@filter true
                    promo.merchantName.lowercase().contains(normQuery) ||
                        com.tory.pms.parser.DigitNormalizer.normalize(promo.merchantNameFa).lowercase().contains(normQuery) ||
                        promo.code.lowercase().contains(normQuery) ||
                        (promo.rawExpiryText?.lowercase()?.contains(normQuery) == true)
                }.sortedByDescending { it.score }
                filtered to computeDashboardStats(activeUnused)
            }
            updateDashboard(stats)
            adapter.submitList(items)
            binding.emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private data class CompanyStat(
        val merchantId: String,
        val label: String,
        val count: Int,
        val totalToman: Long
    )

    private data class DashboardStats(
        val totalCount: Int,
        val totalToman: Long,
        val byCompany: List<CompanyStat>
    )

    private fun computeDashboardStats(activeUnused: List<ParsedPromo>): DashboardStats {
        val isFa = LanguageManager.isPersian(this)
        var totalToman = 0L
        val grouped = activeUnused.groupBy { it.merchantId }
        val companyStats = grouped.map { (id, list) ->
            val sumToman = list.sumOf { p ->
                when {
                    p.discountType == com.tory.pms.parser.DiscountType.FIXED_AMOUNT && p.currency == "TOMAN" ->
                        p.discountValue
                    p.discountType == com.tory.pms.parser.DiscountType.PERCENT && p.maxCap != null ->
                        p.maxCap!!
                    else -> 0L
                }
            }
            totalToman += sumToman
            val sample = list.first()
            CompanyStat(
                merchantId = id,
                label = if (isFa) sample.merchantNameFa else sample.merchantName,
                count = list.size,
                totalToman = sumToman
            )
        }.sortedWith(compareByDescending<CompanyStat> { it.totalToman }.thenByDescending { it.count })
        return DashboardStats(activeUnused.size, totalToman, companyStats)
    }

    private fun updateDashboard(stats: DashboardStats) {
        val isFa = LanguageManager.isPersian(this)
        binding.dashboardTotalValue.text = getString(R.string.dashboard_value_fmt, stats.totalToman)
        binding.dashboardTotalCount.text = getString(R.string.dashboard_count_fmt, stats.totalCount)

        val strip = binding.dashboardCompanyStrip
        strip.removeAllViews()
        val dp8 = (8 * resources.displayMetrics.density).toInt()
        val dp10 = (10 * resources.displayMetrics.density).toInt()
        val dp6 = (6 * resources.displayMetrics.density).toInt()

        for (cs in stats.byCompany.take(10)) {
            val shortVal = formatCompactAmount(cs.totalToman, isFa)
            val tv = android.widget.TextView(this).apply {
                text = getString(R.string.dashboard_company_fmt, cs.label, cs.count, shortVal)
                setBackgroundResource(R.drawable.bg_stat_chip)
                setTextColor(android.graphics.Color.WHITE)
                textSize = 11.5f
                setPadding(dp10, dp6, dp10, dp6)
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp8 }
                setOnClickListener {
                    selectedMerchantId = if (selectedMerchantId == cs.merchantId) null else cs.merchantId
                    reloadPromos()
                }
            }
            strip.addView(tv)
        }
    }

    private fun formatCompactAmount(toman: Long, isFa: Boolean): String = when {
        toman >= 1_000_000L -> {
            val m = toman / 1_000_000.0
            val num = if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.1f", m)
            if (isFa) "$num م ت" else "${num}M"
        }
        toman >= 1_000L -> {
            val k = toman / 1_000L
            if (isFa) "$k هزار ت" else "${k}K"
        }
        else -> if (isFa) "درصدی/سایر" else "Promo"
    }

    private fun showOriginalSmsDialog(promo: ParsedPromo) {
        val isFa = LanguageManager.isPersian(this)
        val unlocked = app.prefs.isPromoUnlocked(promo.dedupHash)
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                SmsInboxBridge.lookupOriginalMessage(this@MainActivity, promo.receivedAtMs, promo.code)
            }
            val dateStr = formatDate(promo.receivedAtMs, isFa)
            val senderLabel = found?.first ?: (if (isFa) promo.merchantNameFa else promo.merchantName)
            val shownCode = if (unlocked) promo.code else "••••••"
            val rawBody = found?.second ?: getString(R.string.sms_not_found)
            // Keep SMS dialog consistent with the ad gate: redact exact code until revealed via ad
            val bodyText = if (unlocked || found == null) {
                rawBody
            } else {
                rawBody.replace(promo.code, "••••••", ignoreCase = true) +
                    "\n\n" + getString(R.string.code_hidden_hint)
            }
            val header = getString(R.string.sms_dialog_meta, senderLabel, dateStr, shownCode)
            val message = "$header\n\n$bodyText"

            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(if (isFa) promo.merchantNameFa else promo.merchantName)
                .setMessage(message)
                .setPositiveButton(if (unlocked) R.string.btn_use_code else R.string.btn_ad_reveal_code) { _, _ ->
                    if (unlocked) {
                        copyAndOpen(promo)
                    } else {
                        ensureUnlockedThen(promo) {
                            reloadPromos()
                            showOriginalSmsDialog(promo)
                        }
                    }
                }
                .setNegativeButton(R.string.btn_close, null)
                .show()
        }
    }

    private fun ensureUnlockedThen(promo: ParsedPromo, onUnlocked: () -> Unit) {
        if (app.prefs.isPromoUnlocked(promo.dedupHash)) {
            onUnlocked()
            return
        }
        lifecycleScope.launch {
            var needsHouseDialog = false
            val res = app.adGate.requestGate(
                activityContext = this@MainActivity,
                config = app.adConfig,
                preferredFormat = AdFormat.REWARDED,
                onHouseAdFallback = { needsHouseDialog = true }
            )
            app.prefs.lastAdShownAtMs = app.adGate.currentLastShown()

            if (res is com.tory.pms.ads.api.AdResult.RewardEarned ||
                res is com.tory.pms.ads.api.AdResult.Shown
            ) {
                app.prefs.markPromoUnlocked(promo.dedupHash)
                onUnlocked()
            } else if (needsHouseDialog && app.adConfig.houseAdEnabled) {
                showHouseAdDialog(promo, onUnlocked)
            } else {
                // ads_disabled or frequency_capped — never trap the user's own code
                app.prefs.markPromoUnlocked(promo.dedupHash)
                onUnlocked()
            }
        }
    }

    private fun showHouseAdDialog(promo: ParsedPromo, onComplete: () -> Unit) {
        val view = layoutInflater.inflate(R.layout.dialog_house_ad, null)
        val titleTv = view.findViewById<android.widget.TextView>(R.id.houseAdTitle)
        val subTv = view.findViewById<android.widget.TextView>(R.id.houseAdSubtitle)
        val progress = view.findViewById<com.google.android.material.progressindicator.LinearProgressIndicator>(R.id.houseAdProgress)
        val btnVisit = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnHouseAdVisit)
        val btnContinue = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnHouseAdContinue)

        val cfg = app.adConfig
        titleTv.text = cfg.houseAdTitle
        subTv.text = cfg.houseAdSubtitle

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(view)
            .setCancelable(false)
            .create()

        btnVisit.setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cfg.houseAdUrl))) }
        }
        btnContinue.setOnClickListener {
            dialog.dismiss()
            app.prefs.markPromoUnlocked(promo.dedupHash)
            onComplete()
        }

        val totalSec = cfg.houseAdCountdownSeconds.coerceAtLeast(1)
        lifecycleScope.launch {
            for (remaining in totalSec downTo 1) {
                btnContinue.text = getString(R.string.ad_wait_fmt, remaining)
                progress.progress = ((totalSec - remaining) * 100) / totalSec
                kotlinx.coroutines.delay(1_000L)
            }
            progress.progress = 100
            btnContinue.text = getString(R.string.ad_continue_unlock)
            btnContinue.isEnabled = true
        }

        dialog.show()
    }

    private fun formatDate(epochMs: Long, isFa: Boolean): String {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply { timeInMillis = epochMs }
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val hh = cal.get(Calendar.HOUR_OF_DAY)
        val mm = cal.get(Calendar.MINUTE)
        return if (isFa) {
            val j = JalaliCalendar.gregorianToJalali(gy, gm, gd)
            String.format(Locale.US, "%04d/%02d/%02d %02d:%02d", j.year, j.month, j.day, hh, mm)
        } else {
            String.format(Locale.US, "%04d-%02d-%02d %02d:%02d", gy, gm, gd, hh, mm)
        }
    }

    private fun handleUseCode(promo: ParsedPromo) {
        ensureUnlockedThen(promo) {
            reloadPromos()
            copyAndOpen(promo)
        }
    }

    private fun copyAndOpen(promo: ParsedPromo) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Promo Code", promo.code))
        Toast.makeText(this@MainActivity, getString(R.string.copied_toast, promo.code), Toast.LENGTH_SHORT).show()
        openMerchantApp(promo)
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
