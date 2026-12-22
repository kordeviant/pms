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
    private enum class StatusFilter { ACTIVE, ALL, USED }

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: PmsApplication
    private lateinit var tileAdapter: PromoTileAdapter
    private lateinit var rowAdapter: PromoRowAdapter
    private var selectedMerchantId: String? = null
    private var sortMode: SortMode = SortMode.VALUE
    private var statusFilter: StatusFilter = StatusFilter.ACTIVE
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
        binding.promoCarousel.layoutManager = LinearLayoutManager(this)
        binding.promoCarousel.adapter = tileAdapter

        rowAdapter = PromoRowAdapter(
            isUnlocked = { hash -> app.prefs.isPromoUnlocked(hash) },
            onRowClick = { promo -> showDetailBottomSheet(promo) }
        )
        binding.promoRecycler.layoutManager = LinearLayoutManager(this)
        binding.promoRecycler.adapter = rowAdapter

        setupStatusTabs()
        setupSortBar()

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

    private fun setupStatusTabs() {
        updateStatusTabsUi()
        binding.tabStatusActive.setOnClickListener {
            if (statusFilter != StatusFilter.ACTIVE) {
                statusFilter = StatusFilter.ACTIVE
                selectedMerchantId = null
                updateStatusTabsUi()
                reloadPromos()
            }
        }
        binding.tabStatusAll.setOnClickListener {
            if (statusFilter != StatusFilter.ALL) {
                statusFilter = StatusFilter.ALL
                selectedMerchantId = null
                updateStatusTabsUi()
                reloadPromos()
            }
        }
        binding.tabStatusUsed.setOnClickListener {
            if (statusFilter != StatusFilter.USED) {
                statusFilter = StatusFilter.USED
                selectedMerchantId = null
                updateStatusTabsUi()
                reloadPromos()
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

    private fun applySegmentStyle(tv: TextView, active: Boolean, radiusDp: Float = 10f) {
        if (active) {
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusDp * resources.displayMetrics.density
                setColor(ContextCompat.getColor(this@MainActivity, R.color.pms_primary))
            }
            tv.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.pms_on_primary))
        } else {
            tv.background = null
            tv.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.pms_muted))
        }
    }

    private fun updateStatusTabsUi() {
        applySegmentStyle(binding.tabStatusActive, statusFilter == StatusFilter.ACTIVE, 10f)
        applySegmentStyle(binding.tabStatusAll, statusFilter == StatusFilter.ALL, 10f)
        applySegmentStyle(binding.tabStatusUsed, statusFilter == StatusFilter.USED, 10f)
    }

    private fun updateSortBarUi() {
        applySegmentStyle(binding.btnSortValue, sortMode == SortMode.VALUE, 8f)
        applySegmentStyle(binding.btnSortExpiry, sortMode == SortMode.EXPIRY, 8f)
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

    private data class CompanyStat(
        val merchantId: String,
        val label: String,
        val count: Int,
        val totalToman: Long
    )

    private data class FeedState(
        val activeCount: Int,
        val allCount: Int,
        val usedCount: Int,
        val dashboardTotalToman: Long,
        val dashboardCompanies: List<CompanyStat>,
        val chipCompanies: List<CompanyStat>,
        val scopeTotalCount: Int,
        val ordered: List<ParsedPromo>
    )

    private fun reloadPromos() {
        val query = binding.searchInput.text?.toString().orEmpty()
        val merchantId = selectedMerchantId
        val status = statusFilter
        val mode = sortMode
        val isFa = LanguageManager.isPersian(this)
        reloadJob?.cancel()
        reloadJob = lifecycleScope.launch {
            val state = withContext(Dispatchers.IO) {
                val all = app.repository.getAllSorted()
                val nowMs = System.currentTimeMillis()
                val activeUnused = all.filter { !it.used && it.isActive(nowMs) }
                val usedList = all.filter { it.used }

                val statusScoped = when (status) {
                    StatusFilter.ACTIVE -> activeUnused
                    StatusFilter.ALL -> all
                    StatusFilter.USED -> usedList
                }

                val chipCompanies = groupCompanies(statusScoped, isFa)
                val dashCompanies = groupCompanies(activeUnused, isFa)
                val dashTotal = activeUnused.sumOf { PromoUiHelper.effectiveTomanValue(it) }

                val normQuery = DigitNormalizer.normalize(query).lowercase()
                val filtered = statusScoped.filter { promo ->
                    val merchantMatch = merchantId.isNullOrBlank() || promo.merchantId == merchantId
                    if (!merchantMatch) return@filter false
                    if (normQuery.isBlank()) return@filter true
                    promo.merchantName.lowercase().contains(normQuery) ||
                        DigitNormalizer.normalize(promo.merchantNameFa).lowercase().contains(normQuery) ||
                        promo.code.lowercase().contains(normQuery) ||
                        (promo.rawExpiryText?.lowercase()?.contains(normQuery) == true)
                }

                FeedState(
                    activeCount = activeUnused.size,
                    allCount = all.size,
                    usedCount = usedList.size,
                    dashboardTotalToman = dashTotal,
                    dashboardCompanies = dashCompanies,
                    chipCompanies = chipCompanies,
                    scopeTotalCount = statusScoped.size,
                    ordered = sortPromos(filtered, mode, nowMs)
                )
            }

            binding.tabStatusActive.text = getString(R.string.status_tab_active, PromoUiHelper.localizeDigits(state.activeCount.toString(), isFa))
            binding.tabStatusAll.text = getString(R.string.status_tab_all, PromoUiHelper.localizeDigits(state.allCount.toString(), isFa))
            binding.tabStatusUsed.text = getString(R.string.status_tab_used, PromoUiHelper.localizeDigits(state.usedCount.toString(), isFa))

            updateDashboard(state.activeCount, state.dashboardTotalToman, state.dashboardCompanies, isFa)
            renderDynamicCompanyChips(state.chipCompanies, state.scopeTotalCount, isFa)

            val showHeroRail = state.ordered.size >= 4 && query.isBlank() && merchantId.isNullOrBlank()
            if (showHeroRail) {
                binding.topSectionHeader.visibility = View.VISIBLE
                binding.valueLegendRow.visibility = View.VISIBLE
                binding.topDealsCard.visibility = View.VISIBLE
                tileAdapter.submitList(state.ordered.take(3))
                val rest = state.ordered.drop(3)
                rowAdapter.submitList(rest)
                binding.moreDealsCard.visibility = if (rest.isNotEmpty()) View.VISIBLE else View.GONE
                binding.allDealsHeader.text = getString(R.string.all_deals_title)
                binding.allDealsHeader.visibility = if (rest.isNotEmpty()) View.VISIBLE else View.GONE
            } else {
                val hasItems = state.ordered.isNotEmpty()
                binding.topSectionHeader.visibility = if (hasItems) View.VISIBLE else View.GONE
                binding.valueLegendRow.visibility = if (hasItems) View.VISIBLE else View.GONE
                binding.topDealsCard.visibility = View.GONE
                tileAdapter.submitList(emptyList())
                rowAdapter.submitList(state.ordered)
                binding.moreDealsCard.visibility = if (hasItems) View.VISIBLE else View.GONE
                binding.allDealsHeader.text = getString(
                    R.string.all_deals_count_title,
                    PromoUiHelper.localizeDigits(state.ordered.size.toString(), isFa)
                )
                binding.allDealsHeader.visibility = if (hasItems) View.VISIBLE else View.GONE
            }
            binding.emptyView.visibility = if (state.ordered.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun groupCompanies(list: List<ParsedPromo>, isFa: Boolean): List<CompanyStat> =
        list.groupBy { it.merchantId }.map { (id, items) ->
            val sample = items.first()
            CompanyStat(
                merchantId = id,
                label = if (isFa) sample.merchantNameFa else sample.merchantName,
                count = items.size,
                totalToman = items.sumOf { PromoUiHelper.effectiveTomanValue(it) }
            )
        }.sortedWith(compareByDescending<CompanyStat> { it.totalToman }.thenByDescending { it.count })

    private fun renderDynamicCompanyChips(companies: List<CompanyStat>, totalCount: Int, isFa: Boolean) {
        val container = binding.dynamicCompanyChips
        container.removeAllViews()
        val d = resources.displayMetrics.density
        val padH = (12 * d).toInt()
        val padV = (7 * d).toInt()
        val gap = (8 * d).toInt()

        fun buildChip(label: String, count: Int, id: String?) {
            val selected = selectedMerchantId == id
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (selected) R.color.pms_chip_bg_checked else R.color.pms_chip_bg
                    )
                )
                setStroke(
                    (1 * d).toInt().coerceAtLeast(1),
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (selected) R.color.pms_chip_bg_checked else R.color.pms_card_stroke
                    )
                )
            }
            val tv = TextView(this).apply {
                text = "$label (${PromoUiHelper.localizeDigits(count.toString(), isFa)})"
                background = bg
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (selected) R.color.pms_on_primary else R.color.pms_chip_text
                    )
                )
                textSize = 12f
                paint.isFakeBoldText = selected
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = gap }
                setOnClickListener {
                    selectedMerchantId = if (selected && id != null) null else id
                    reloadPromos()
                }
            }
            container.addView(tv)
        }

        buildChip(getString(R.string.filter_all), totalCount, null)
        for (cs in companies.take(12)) {
            buildChip(cs.label, cs.count, cs.merchantId)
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

    private fun updateDashboard(activeCount: Int, totalToman: Long, companies: List<CompanyStat>, isFa: Boolean) {
        val totalFmt = PromoUiHelper.formatNumber(totalToman, isFa)
        binding.dashboardTotalValue.text = if (isFa) "$totalFmt تومان" else "$totalFmt Toman"
        val cntFmt = PromoUiHelper.localizeDigits(activeCount.toString(), isFa)
        binding.dashboardTotalCount.text = if (isFa) "$cntFmt کد فعال" else "$cntFmt active"

        val strip = binding.dashboardCompanyStrip
        strip.removeAllViews()
        val d = resources.displayMetrics.density
        val dp8 = (8 * d).toInt()
        val dp10 = (10 * d).toInt()
        val dp6 = (6 * d).toInt()

        for (cs in companies.take(6)) {
            val shortVal = if (cs.totalToman > 0L) PromoUiHelper.formatCompactToman(cs.totalToman, isFa)
            else (if (isFa) "درصدی" else "% off")
            val isSelected = selectedMerchantId == cs.merchantId
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 11f * d
                setColor(if (isSelected) Color.parseColor("#55FFFFFF") else Color.parseColor("#29FFFFFF"))
                if (isSelected) setStroke((1.2f * d).toInt().coerceAtLeast(1), Color.WHITE)
            }
            val tv = TextView(this).apply {
                text = "${cs.label}  •  $shortVal"
                background = bg
                setTextColor(Color.WHITE)
                textSize = 11.5f
                paint.isFakeBoldText = isSelected
                setPadding(dp10, dp6, dp10, dp6)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp8 }
                setOnClickListener {
                    selectedMerchantId = if (isSelected) null else cs.merchantId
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
        val metricsRow = view.findViewById<LinearLayout>(R.id.sheetMetricsRow)
        val maxCard = view.findViewById<LinearLayout>(R.id.sheetMaxCard)
        val maxVal = view.findViewById<TextView>(R.id.sheetMaxValue)
        val minCard = view.findViewById<LinearLayout>(R.id.sheetMinCard)
        val minVal = view.findViewById<TextView>(R.id.sheetMinValue)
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

        val cat = PromoUiHelper.categoryLabel(promo.category, isFa)
        val exp = PromoUiHelper.formatExpiry(promo, nowMs, isFa)
        metaLine.text = listOfNotNull(cat, exp, PromoUiHelper.localizeDigits(formatDate(promo.receivedAtMs, isFa), isFa)).joinToString(" • ")

        val tier = PromoUiHelper.valueTier(promo, promo.isActive(nowMs))
        val colors = PromoUiHelper.tierColors(this, tier)
        valuePill.text = PromoUiHelper.formatValuePill(promo, isFa)
        valuePill.setTextColor(colors.text)
        (valuePill.background as? GradientDrawable)?.mutate()?.let {
            (it as GradientDrawable).setColor(colors.bg)
            valuePill.background = it
        }

        val unitStr = if (isFa) "تومان" else "Toman"
        if (promo.maxCap != null || promo.minOrder != null) {
            metricsRow.visibility = View.VISIBLE
            promo.maxCap?.let {
                maxCard.visibility = View.VISIBLE
                maxVal.text = "${PromoUiHelper.formatNumber(it, isFa)} $unitStr"
            }
            promo.minOrder?.let {
                minCard.visibility = View.VISIBLE
                minVal.text = "${PromoUiHelper.formatNumber(it, isFa)} $unitStr"
            }
        }
        if (promo.scopeTags.isNotEmpty()) {
            detailsTv.visibility = View.VISIBLE
            detailsTv.text = promo.scopeTags.joinToString("  •  ")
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
