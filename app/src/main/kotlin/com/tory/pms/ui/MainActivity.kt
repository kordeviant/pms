package com.tory.pms.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.tory.pms.PmsApplication
import com.tory.pms.R
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdResult
import com.tory.pms.databinding.ActivityMainBinding
import com.tory.pms.parser.DigitNormalizer
import com.tory.pms.parser.JalaliCalendar
import com.tory.pms.parser.ParsedPromo
import com.tory.pms.sms.SmsInboxBridge
import com.tory.pms.storage.PromoEvents
import com.tory.pms.update.AppUpdateBridge
import com.tory.pms.update.AppUpdateChecker
import com.tory.pms.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class MainActivity : AppCompatActivity() {

    private enum class SortMode { VALUE, EXPIRY }

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: PmsApplication
    private lateinit var tileAdapter: PromoTileAdapter
    private lateinit var rowAdapter: PromoRowAdapter
    private var selectedMerchantId: String? = null
    private var sortMode: SortMode = SortMode.VALUE
    private var reloadJob: Job? = null
    private var askedSmsOnce = false
    private var pendingUpdate: UpdateInfo? = null
    private var updateDownloading = false

    private val smsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        updatePermissionPrompt()
        if (granted) {
            triggerAutoSync()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SmsInboxBridge.isInboxScanSupported) {
            showRestrictedSettingsGuide()
        }
    }

    private fun showRestrictedSettingsGuide() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.restricted_sms_title)
            .setMessage(R.string.restricted_sms_body)
            .setPositiveButton(R.string.restricted_sms_open_settings) { _, _ ->
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
                runCatching { startActivity(intent) }
            }
            .setNegativeButton(R.string.btn_close, null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as PmsApplication

        tileAdapter = PromoTileAdapter(
            isUnlocked = { hash -> app.prefs.isPromoUnlocked(hash) },
            onCardClick = { promo -> showDetailBottomSheet(promo) },
            onActionClick = { promo -> handleUseCode(promo) }
        )
        binding.promoCarousel.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.promoCarousel.adapter = tileAdapter

        rowAdapter = PromoRowAdapter(
            isUnlocked = { hash -> app.prefs.isPromoUnlocked(hash) },
            onRowClick = { promo -> showDetailBottomSheet(promo) }
        )
        binding.promoRecycler.layoutManager = LinearLayoutManager(this)
        binding.promoRecycler.adapter = rowAdapter

        setupSortBar()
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
        checkForAppUpdate()
    }

    private fun checkForAppUpdate() {
        if (!AppUpdateBridge.isSupported) return
        binding.btnUpdateDismiss.setOnClickListener {
            binding.updateBanner.visibility = View.GONE
        }
        binding.btnUpdateNow.setOnClickListener {
            val info = pendingUpdate ?: return@setOnClickListener
            startUpdateFlow(info)
        }
        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) { AppUpdateChecker.checkForUpdate() } ?: return@launch
            pendingUpdate = info
            if (info.forceUpdate) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(getString(R.string.update_required_title, info.versionName))
                    .setMessage(info.changelog)
                    .setCancelable(false)
                    .setPositiveButton(R.string.update_btn_now) { _, _ -> startUpdateFlow(info) }
                    .show()
            } else {
                binding.updateTitle.text = getString(R.string.update_available_title, info.versionName)
                binding.updateChangelog.text = info.changelog
                binding.updateBanner.visibility = View.VISIBLE
            }
        }
    }

    private fun startUpdateFlow(info: UpdateInfo) {
        if (updateDownloading) return
        if (!AppUpdateBridge.canInstallPackages(this)) {
            Toast.makeText(this, R.string.update_perm_needed, Toast.LENGTH_LONG).show()
            AppUpdateBridge.openInstallPermissionSettings(this)
            return
        }
        updateDownloading = true
        binding.btnUpdateNow.isEnabled = false
        binding.updateProgress.visibility = View.VISIBLE
        binding.updateProgress.progress = 0
        binding.updateBanner.visibility = View.VISIBLE

        lifecycleScope.launch {
            val outcome = AppUpdateBridge.downloadVerifyAndInstall(this@MainActivity, info) { pct ->
                binding.updateProgress.progress = pct
                binding.updateTitle.text = getString(R.string.update_downloading, pct)
            }
            updateDownloading = false
            binding.btnUpdateNow.isEnabled = true
            binding.updateProgress.visibility = View.GONE
            binding.updateTitle.text = getString(R.string.update_available_title, info.versionName)

            when (outcome) {
                AppUpdateBridge.InstallOutcome.InstallerLaunched -> Unit
                AppUpdateBridge.InstallOutcome.NeedsInstallPermission -> {
                    Toast.makeText(this@MainActivity, R.string.update_perm_needed, Toast.LENGTH_LONG).show()
                    AppUpdateBridge.openInstallPermissionSettings(this@MainActivity)
                }
                AppUpdateBridge.InstallOutcome.InvalidSignatureHash ->
                    Toast.makeText(this@MainActivity, R.string.update_hash_failed, Toast.LENGTH_LONG).show()
                AppUpdateBridge.InstallOutcome.DownloadFailed ->
                    Toast.makeText(this@MainActivity, R.string.update_download_failed, Toast.LENGTH_LONG).show()
            }
        }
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

    private fun setupSortBar() {
        updateSortBarUi()
        binding.btnSortValue.setOnClickListener {
            if (sortMode != SortMode.VALUE) {
                sortMode = SortMode.VALUE
                updateSortBarUi()
                reloadPromos()
            }
        }
        binding.btnSortExpiry.setOnClickListener {
            if (sortMode != SortMode.EXPIRY) {
                sortMode = SortMode.EXPIRY
                updateSortBarUi()
                reloadPromos()
            }
        }
    }

    private fun updateSortBarUi() {
        val activeColor = ContextCompat.getColor(this, R.color.pms_primary)
        val activeText = ContextCompat.getColor(this, R.color.pms_on_primary)
        val inactiveText = ContextCompat.getColor(this, R.color.pms_muted)

        fun applyPill(tv: TextView, active: Boolean) {
            if (active) {
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 11f * resources.displayMetrics.density
                    setColor(activeColor)
                }
                tv.background = bg
                tv.setTextColor(activeText)
            } else {
                tv.background = null
                tv.setTextColor(inactiveText)
            }
        }

        applyPill(binding.btnSortValue, sortMode == SortMode.VALUE)
        applyPill(binding.btnSortExpiry, sortMode == SortMode.EXPIRY)
    }

    private fun observeEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { PromoEvents.dataRevision.collect { reloadPromos() } }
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

        val bgColors = ContextCompat.getColorStateList(this, R.color.pms_chip_bg_selector)
        val textColors = ContextCompat.getColorStateList(this, R.color.pms_chip_text_selector)
        val strokeColor = ContextCompat.getColorStateList(this, R.color.pms_card_stroke)
        val iconTint = ContextCompat.getColorStateList(this, R.color.pms_on_primary)

        fun styleChip(chip: Chip) {
            chip.chipBackgroundColor = bgColors
            chip.setTextColor(textColors)
            chip.chipStrokeColor = strokeColor
            chip.chipStrokeWidth = resources.displayMetrics.density
            chip.checkedIconTint = iconTint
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
        val mode = sortMode
        reloadJob?.cancel()
        reloadJob = lifecycleScope.launch {
            val (sorted, stats) = withContext(Dispatchers.IO) {
                val all = app.repository.getAllSorted()
                val nowMs = System.currentTimeMillis()
                val activeUnused = all.filter { !it.used && it.isActive(nowMs) }
                val normQuery = DigitNormalizer.normalize(query).lowercase()
                val filtered = all.filter { promo ->
                    if (activeOnly && (!promo.isActive(nowMs) || promo.used)) return@filter false
                    val merchantMatch = merchantId.isNullOrBlank() || promo.merchantId == merchantId
                    if (!merchantMatch) return@filter false
                    if (normQuery.isBlank()) return@filter true
                    promo.merchantName.lowercase().contains(normQuery) ||
                        DigitNormalizer.normalize(promo.merchantNameFa).lowercase().contains(normQuery) ||
                        promo.code.lowercase().contains(normQuery) ||
                        (promo.rawExpiryText?.lowercase()?.contains(normQuery) == true)
                }
                val ordered = sortPromos(filtered, mode, nowMs)
                ordered to computeDashboardStats(activeUnused)
            }
            updateDashboard(stats)
            tileAdapter.submitList(sorted.take(12))
            rowAdapter.submitList(sorted)
            binding.emptyView.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
            binding.promoCarousel.visibility = if (sorted.isEmpty()) View.GONE else View.VISIBLE
            binding.allDealsHeader.visibility = if (sorted.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun sortPromos(list: List<ParsedPromo>, mode: SortMode, nowMs: Long): List<ParsedPromo> = when (mode) {
        SortMode.VALUE -> list.sortedWith(
            compareBy<ParsedPromo> { it.used }
                .thenBy { !it.isActive(nowMs) }
                .thenByDescending { PromoUiHelper.valueSortKey(it) }
                .thenByDescending { it.receivedAtMs }
        )
        SortMode.EXPIRY -> list.sortedWith(
            compareBy<ParsedPromo> { it.used }
                .thenBy { !it.isActive(nowMs) }
                .thenBy { it.expiresAtMs ?: Long.MAX_VALUE }
                .thenByDescending { PromoUiHelper.valueSortKey(it) }
        )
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
            val sumToman = list.sumOf { PromoUiHelper.effectiveTomanValue(it) }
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
            val shortVal = if (cs.totalToman > 0L) PromoUiHelper.formatCompactToman(cs.totalToman, isFa)
            else (if (isFa) "درصدی" else "% off")
            val tv = TextView(this).apply {
                text = getString(R.string.dashboard_company_fmt, cs.label, cs.count, shortVal)
                setBackgroundResource(R.drawable.bg_stat_chip)
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setPadding(dp10, dp6, dp10, dp6)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp8 }
                setOnClickListener {
                    selectedMerchantId = if (selectedMerchantId == cs.merchantId) null else cs.merchantId
                    reloadPromos()
                }
            }
            strip.addView(tv)
        }
    }

    private fun showDetailBottomSheet(promo: ParsedPromo) {
        val isFa = LanguageManager.isPersian(this)
        val nowMs = System.currentTimeMillis()
        val unlocked = app.prefs.isPromoUnlocked(promo.dedupHash)
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_promo_detail, null)
        dialog.setContentView(view)

        val avatar = view.findViewById<TextView>(R.id.sheetAvatar)
        val brandTv = view.findViewById<TextView>(R.id.sheetBrand)
        val metaLine = view.findViewById<TextView>(R.id.sheetMetaLine)
        val valuePill = view.findViewById<TextView>(R.id.sheetValuePill)
        val detailsTv = view.findViewById<TextView>(R.id.sheetDetails)
        val codeBox = view.findViewById<LinearLayout>(R.id.sheetCodeBox)
        val codeText = view.findViewById<TextView>(R.id.sheetCodeText)
        val codeHint = view.findViewById<TextView>(R.id.sheetCodeHint)
        val smsBodyTv = view.findViewById<TextView>(R.id.sheetSmsBody)
        val cbUsed = view.findViewById<CheckBox>(R.id.sheetCbUsed)
        val btnAction = view.findViewById<MaterialButton>(R.id.sheetBtnAction)

        val brand = if (isFa) promo.merchantNameFa else promo.merchantName
        brandTv.text = brand
        avatar.text = brand.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        (avatar.background as? GradientDrawable)?.mutate()?.let {
            (it as GradientDrawable).setColor(PromoUiHelper.brandColor(promo.merchantId))
            avatar.background = it
        }

        val cat = PromoUiHelper.categoryLabel(promo.category, isFa)
        val exp = PromoUiHelper.formatExpiry(promo, nowMs, isFa)
        metaLine.text = listOfNotNull(cat, exp, formatDate(promo.receivedAtMs, isFa)).joinToString(" • ")

        val tier = PromoUiHelper.valueTier(promo, promo.isActive(nowMs))
        val colors = PromoUiHelper.tierColors(this, tier)
        valuePill.text = PromoUiHelper.formatValuePill(promo, isFa)
        valuePill.setTextColor(colors.text)
        (valuePill.background as? GradientDrawable)?.mutate()?.let {
            (it as GradientDrawable).setColor(colors.bg)
            valuePill.background = it
        }

        val tags = buildList {
            promo.maxCap?.let { add(if (isFa) "سقف %,d تومان".format(it) else "Max %,d".format(it)) }
            promo.minOrder?.let { add(if (isFa) "حداقل خرید %,d تومان".format(it) else "Min %,d".format(it)) }
            promo.scopeTags.forEach { add(it) }
        }
        if (tags.isNotEmpty()) {
            detailsTv.visibility = View.VISIBLE
            detailsTv.text = tags.joinToString("  •  ")
        }

        fun bindUnlockedState(isNowUnlocked: Boolean) {
            codeText.text = if (isNowUnlocked) promo.code else PromoUiHelper.maskCode(promo.code)
            codeHint.text = getString(if (isNowUnlocked) R.string.btn_short_copy else R.string.tap_reveal_ad)
            btnAction.text = getString(if (isNowUnlocked) R.string.btn_use_code else R.string.btn_reveal_and_copy)
        }
        bindUnlockedState(unlocked)

        smsBodyTv.text = "…"
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                SmsInboxBridge.lookupOriginalMessage(this@MainActivity, promo.receivedAtMs, promo.code)
            }
            val raw = found?.second ?: getString(R.string.sms_not_found)
            smsBodyTv.text = if (app.prefs.isPromoUnlocked(promo.dedupHash) || found == null) {
                raw
            } else {
                raw.replace(promo.code, "••••••", ignoreCase = true) +
                    "\n\n" + getString(R.string.code_hidden_hint)
            }
        }

        cbUsed.isChecked = promo.used
        cbUsed.text = getString(if (promo.used) R.string.status_used else R.string.status_unused)
        cbUsed.setOnCheckedChangeListener { _, checked ->
            cbUsed.text = getString(if (checked) R.string.status_used else R.string.status_unused)
            lifecycleScope.launch(Dispatchers.IO) {
                app.repository.markUsed(promo.dedupHash, checked)
                PromoEvents.notifyDataChanged()
            }
        }

        codeBox.setOnClickListener {
            ensureUnlockedThen(promo) {
                reloadPromos()
                dialog.dismiss()
                showDetailBottomSheet(promo)
            }
        }

        btnAction.setOnClickListener {
            ensureUnlockedThen(promo) {
                dialog.dismiss()
                reloadPromos()
                copyAndOpen(promo)
            }
        }

        dialog.show()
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

            if (res is AdResult.RewardEarned || res is AdResult.Shown) {
                app.prefs.markPromoUnlocked(promo.dedupHash)
                onUnlocked()
            } else if (needsHouseDialog && app.adConfig.houseAdEnabled) {
                showHouseAdDialog(promo, onUnlocked)
            } else {
                app.prefs.markPromoUnlocked(promo.dedupHash)
                onUnlocked()
            }
        }
    }

    private fun showHouseAdDialog(promo: ParsedPromo, onComplete: () -> Unit) {
        val view = layoutInflater.inflate(R.layout.dialog_house_ad, null)
        val titleTv = view.findViewById<TextView>(R.id.houseAdTitle)
        val subTv = view.findViewById<TextView>(R.id.houseAdSubtitle)
        val progress = view.findViewById<LinearProgressIndicator>(R.id.houseAdProgress)
        val btnVisit = view.findViewById<MaterialButton>(R.id.btnHouseAdVisit)
        val btnContinue = view.findViewById<MaterialButton>(R.id.btnHouseAdContinue)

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
                delay(1_000L)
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
