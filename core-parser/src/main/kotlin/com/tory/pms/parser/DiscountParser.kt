package com.tory.pms.parser

import java.security.MessageDigest

class DiscountParser(
    private val catalog: MerchantCatalog,
    private val scorer: PromoScorer = PromoScorer(),
    private val aiModel: OnDeviceAiModel? = null
) {
    private val promoSignals = listOf(
        "تخفیف", "کد تخفیف", "کدتخفیف", "هدیه", "رایگان", "کوپن", "آفر",
        "discount", "promo", "coupon", "voucher", "code", "off", "free delivery"
    )

    private val bankSenderSignals = listOf(
        "bank", "melli", "mellat", "saman", "pasargad", "parsian",
        "tejarat", "sepah", "keshavarzi", "refah", "resalat", "shaparak", "wepod"
    )

    private val nonPromoSignals = listOf(
        "رمز دوم", "رمز یکبار", "رمز پویا", "کد تایید", "کد ورود", "کد فعالسازی", "کد فعال سازی",
        "برداشت", "واریز", "مانده", "موجودی", "انتقال", "کارت به کارت", "شماره کارت", "قسط",
        "otp", "verification code", "one-time", "login code", "passcode", "security code", "debited", "credited"
    )

    private val urlRegex = Regex("""(?:https?://)?[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)+/\S*""", RegexOption.IGNORE_CASE)

    // Explicit Persian/English code labels including real Iranian multi-use & Digipay formats
    private val labeledCodePatterns = listOf(
        Regex("""(?:کد\s*(?:تخفیف|هدیه|درگاه\s*دیجی\s*پی|[\d\s]+بار\s*مصرف(?:\s*[\d,]+\s*(?:هزار\s*)?(?:تومانی|تومان|تومن))?|دوبار\s*مصرف(?:\s*[\d,]+\s*(?:هزار\s*)?(?:تومانی|تومان|تومن))?|به\s*ترتیب[^:：]{0,40})|کدتخفیف|کوپن|\d+\s*کد\s*[\d,]+\s*(?:هزار\s*)?(?:تومانی|تومان|تومن)|با\s*کد|کد|promo\s*code|discount\s*code|coupon\s*code|voucher|code)\s*[:：\-]?\s*([A-Za-z0-9][A-Za-z0-9\-_]{2,23})""", RegexOption.IGNORE_CASE),
        Regex("""([A-Za-z0-9][A-Za-z0-9\-_]{3,19})\s*(?:کد\s*تخفیف)""", RegexOption.IGNORE_CASE)
    )

    // Fallback uppercase token after URLs are stripped
    private val genericCodeToken = Regex("""\b([A-Z][A-Z0-9\-_]{3,19})\b""")

    // Both LTR (40%) and RTL-reversed (%70) percentage forms
    private val percentRegex = Regex("""(?:(\d{1,2})\s*(?:%|درصد|percent)|%\s*(\d{1,2}))""", RegexOption.IGNORE_CASE)

    private val millionRegex = Regex("""(\d{1,3}(?:\.\d)?)\s*(?:میلیون(?:\s*تومان|\s*تومن)?|م\s*ت|م‌ت)""")
    private val thousandTomanRegex = Regex("""(\d{1,4})\s*(?:هزار\s*تومان|هزار\s*تومن|هزارتومان|هزارتومن|هزار|تومانی)""")
    private val explicitAmountRegex = Regex("""([\d,]{3,12})\s*(تومان|تومن|ریال|aed|omr|usd|\$)""", RegexOption.IGNORE_CASE)
    private val shortThousandRegex = Regex("""(\d{2,4})\s*ت(?:\s|$|[^\p{L}])""")

    private val maxCapRegex = Regex("""(?:تا\s*سقف|سقف(?:\s*تخفیف)?|(?:تا\s*)?حداکثر(?:\s*تخفیف)?|تخفیف\s*تا|up\s*to)\s*([\d,./]{1,12})\s*(میلیون|هزار\s*تومان|هزار\s*تومن|هزار|تومان|تومن|ریال|م\s*ت|aed|omr|usd)?""", RegexOption.IGNORE_CASE)
    private val percentFallbackCapRegex = Regex("""تا\s*(\d{1,3}(?:[./]\d{1,2})?)\s*(میلیون|م\s*ت|هزار\s*تومان|هزار\s*تومن|هزار)(?:\s*تخفیف|\s|$|[^\p{L}])""", RegexOption.IGNORE_CASE)
    private val minOrderRegex = Regex("""(?:حداقل\s*(?:خرید|سفارش)|کف(?:\s*(?:سبد(?:\s*خرید)?|خرید|سفارش))?|خرید\s*بالای|سفارش\s*بالای|سبد\s*بالا[ی]?|سبد|min(?:imum)?\s*order)\s*[:：]?\s*([\d,./]{1,12})\s*(میلیون|م\s*ت|م|هزار\s*تومان|هزار\s*تومن|هزار|تومان|تومن|ریال|aed|omr|usd)?""", RegexOption.IGNORE_CASE)

    private val shamsiMonths = "فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند"
    private val expiryRegex = Regex(
        """((?:اعتبار\s*[:：]?\s*(?:تا\s*)?(?:\d{1,2}\s*(?:$shamsiMonths)|\d{1,2}\s*روز|به\s*مدت\s*محدود))|(?:تا\s*(?:پایان\s*\S+|ساعت\s*\d{1,2}(?::\d{2})?|تاریخ\s*[\d/]+|[\d/]{6,10}|\d{1,2}\s*(?:$shamsiMonths)|\d{1,2}\s*روز|(?:شنبه|یکشنبه|دوشنبه|سه\s*شنبه|چهارشنبه|پنجشنبه|جمعه)(?:\s*شب)?|امروز|فردا(?:\s*شب)?|امشب))|(?:\d{1,2}\s*روز\s*مهلت\s*استفاده)|(?:فقط\s*امروز)|(?:فقط\s*تا\s*(?:امشب|فردا(?:\s*شب)?|چهارشنبه|شنبه))|(?:until\s+[A-Za-z0-9/\- ]{3,20}))""",
        RegexOption.IGNORE_CASE
    )

    private val codeStopWords = setOf(
        "HTTP", "HTTPS", "FREE", "SMS", "OTP", "OFF", "APP", "URL", "LINK",
        "WWW", "COM", "NET", "ORG", "INFO", "CLUB", "NOW", "NEW", "GET", "USE",
        "SNAPP", "SNAPPFOOD", "DIGIKALA", "DIGIPAY", "OKALA", "TAPSI", "TOROB",
        "BASALAM", "TOMAN", "RIAL", "CODE", "PROMO", "ME", "IR", "CO", "LY", "EU",
        "CANCEL", "OFF11", "BLACK", "FRIDAY", "SALE", "SHOP", "VIP"
    )

    fun parse(sender: String, rawBody: String, receivedAtMs: Long, nowMs: Long = receivedAtMs): ParsedPromo? {
        if (rawBody.isBlank()) return null
        val senderLower = sender.lowercase().trim()
        if (bankSenderSignals.any { senderLower.contains(it) }) return null

        val normalized = DigitNormalizer.normalize(rawBody)
        val withoutUrls = urlRegex.replace(normalized, " ")
        val lower = withoutUrls.lowercase()

        // 1. Must look like a promo, and must not look like OTP / banking alert
        val hasPromoSignal = promoSignals.any { lower.contains(it) }
        val hasNonPromoSignal = nonPromoSignals.any { lower.contains(it) }
        if (!hasPromoSignal) return null
        if (hasNonPromoSignal && !lower.contains("تخفیف") && !lower.contains("promo") && !lower.contains("coupon")) {
            return null
        }

        // Optional real on-device ML analysis (:core-ai quantized INT8 model)
        val ai = aiModel?.analyze(withoutUrls)
        if (ai != null && ai.isPromoProb < 0.25f) {
            return null
        }

        // 2. Extract promo code from URL-stripped text so short links aren't mistaken for codes
        val code = extractCode(withoutUrls) ?: return null

        // 3. Body-FIRST intelligent merchant extraction (shared shortcodes advertise multiple companies!)
        val match = catalog.matchMessageDetailed(sender, normalized)
        val merchant = match?.rule
        val inferredBrand = if (merchant == null) PromoIntelligence.inferUnknownBrand(rawBody, withoutUrls) else null

        val merchantId: String
        val merchantName: String
        val merchantNameFa: String
        val brandSource: String
        when {
            merchant != null -> {
                merchantId = merchant.id
                merchantName = merchant.displayName
                merchantNameFa = merchant.displayNameFa
                brandSource = match.source
            }
            inferredBrand != null -> {
                val (label, src) = inferredBrand
                merchantId = "inferred:${label.lowercase().replace(" ", "_")}"
                merchantName = label
                merchantNameFa = label
                brandSource = src
            }
            else -> {
                merchantId = "other"
                merchantName = sender.ifBlank { "Other" }
                merchantNameFa = sender.ifBlank { "سایر" }
                brandSource = "sender_fallback"
            }
        }
        val defaultCurrency = merchant?.defaultCurrency ?: "TOMAN"

        // 4. Extract discount type, value, currency, promo category, details, and active window
        val (type, value, currency) = extractDiscount(withoutUrls, lower, defaultCurrency)
        val maxCap = extractScaledAmount(maxCapRegex, withoutUrls)
            ?: if (type == DiscountType.PERCENT) extractScaledAmount(percentFallbackCapRegex, withoutUrls) else null
        val minOrder = extractScaledAmount(minOrderRegex, withoutUrls)
        val ruleWindow = ActiveWindowResolver.resolve(withoutUrls, receivedAtMs)
        val activeWindow = when {
            ruleWindow.confidence == ExpiryConfidence.EXACT_DATE -> ruleWindow
            ai != null && ai.expiryIntent.label == "NO_EXPIRY" && ai.expiryIntent.confidence >= 0.78f && ruleWindow.confidence == ExpiryConfidence.SAME_DAY ->
                ActiveWindow(null, ExpiryConfidence.UNKNOWN, null)
            ruleWindow.confidence != ExpiryConfidence.UNKNOWN -> ruleWindow
            ai != null && ai.expiryIntent.label != "NO_EXPIRY" && ai.expiryIntent.confidence >= 0.55f ->
                ActiveWindowResolver.resolveFromIntent(ai.expiryIntent.label, receivedAtMs)
            else -> ruleWindow
        }
        val rawExpiry = activeWindow.rawText ?: expiryRegex.find(withoutUrls)?.groupValues?.getOrNull(1)?.trim()

        val freeDelivery = PromoIntelligence.hasFreeDelivery(lower) || type == DiscountType.FREE_DELIVERY
        val maxUses = PromoIntelligence.extractMaxUses(withoutUrls)
        val scopeTags = PromoIntelligence.extractScopeTags(lower, freeDelivery, maxUses)
        val aiCategory = ai?.category?.takeIf { it.confidence >= 0.55f && it.label != "GENERAL" }
            ?.let { runCatching { PromoCategory.valueOf(it.label) }.getOrNull() }
        val category = aiCategory ?: PromoIntelligence.classifyCategory(lower, merchant?.defaultCategory ?: PromoCategory.GENERAL)

        // 5. Privacy-first dedup hash (raw SMS body is discarded after parsing)
        val dedupHash = sha256("$merchantId|$code|$value|$type")

        val draft = ParsedPromo(
            dedupHash = dedupHash,
            merchantId = merchantId,
            merchantName = merchantName,
            merchantNameFa = merchantNameFa,
            targetPackage = merchant?.packageNames?.firstOrNull(),
            deepLink = merchant?.deepLink.orEmpty(),
            code = code,
            discountType = type,
            discountValue = value,
            currency = currency,
            maxCap = maxCap,
            minOrder = minOrder,
            rawExpiryText = rawExpiry,
            expiresAtMs = activeWindow.expiresAtMs,
            expiryConfidence = activeWindow.confidence,
            category = category,
            freeDelivery = freeDelivery,
            maxUses = maxUses,
            scopeTags = scopeTags,
            brandSource = brandSource,
            receivedAtMs = receivedAtMs
        )
        return draft.copy(score = scorer.score(draft, nowMs))
    }

    private fun extractCode(text: String): String? {
        for (pattern in labeledCodePatterns) {
            pattern.findAll(text).forEach { match ->
                val candidate = match.groupValues[1].trim().uppercase()
                if (isValidCode(candidate)) return candidate
            }
        }
        genericCodeToken.findAll(text).forEach { match ->
            val candidate = match.groupValues[1].trim().uppercase()
            val hasDigit = candidate.any { it.isDigit() }
            if (isValidCode(candidate) && (hasDigit || candidate.length >= 6)) {
                return candidate
            }
        }
        return null
    }

    private fun isValidCode(code: String): Boolean {
        if (code.length !in 3..24) return false
        if (code in codeStopWords) return false
        if (code.startsWith("HTTP") || code.startsWith("WWW")) return false
        if (code.all { it.isDigit() } && code.length <= 6) return false
        // Skip "11" opt-out suffix (لغو 11)
        if (code == "11L" || code == "11") return false
        return true
    }

    private fun extractDiscount(
        text: String,
        lower: String,
        defaultCurrency: String
    ): Triple<DiscountType, Long, String> {
        // Check for marketing banner hype like "تا 99% تخفیف شگفت‌انگیز" paired with a real fixed code amount
        val hasAmazingSaleHype = lower.contains("شگفت انگیز") || lower.contains("شگفت‌انگیز") ||
            Regex("""تا\s*9[0-9]\s*%""").containsMatchIn(text) || Regex("""%\s*9[0-9]""").containsMatchIn(text)

        if (!hasAmazingSaleHype) {
            percentRegex.find(text)?.let { match ->
                val pctStr = match.groupValues[1].ifBlank { match.groupValues[2] }
                val pct = pctStr.toLongOrNull() ?: 0L
                if (pct in 1..99) {
                    return Triple(DiscountType.PERCENT, pct, "%")
                }
            }
        }

        millionRegex.find(text)?.let { match ->
            val mVal = match.groupValues[1].toDoubleOrNull() ?: 0.0
            if (mVal > 0.0 && mVal <= 100.0) {
                return Triple(DiscountType.FIXED_AMOUNT, (mVal * 1_000_000.0).toLong(), "TOMAN")
            }
        }

        thousandTomanRegex.find(text)?.let { match ->
            val k = match.groupValues[1].toLongOrNull() ?: 0L
            if (k in 1..5000) {
                return Triple(DiscountType.FIXED_AMOUNT, k * 1000L, "TOMAN")
            }
        }

        explicitAmountRegex.find(text)?.let { match ->
            val amt = DigitNormalizer.stripNumberSeparators(match.groupValues[1]) ?: 0L
            val unitRaw = match.groupValues[2].uppercase()
            val currency = when {
                unitRaw.contains("ریال") -> "RIAL"
                unitRaw.contains("توم") -> "TOMAN"
                unitRaw == "$" || unitRaw == "USD" -> "USD"
                else -> unitRaw
            }
            if (amt > 0) return Triple(DiscountType.FIXED_AMOUNT, amt, currency)
        }

        shortThousandRegex.find(text)?.let { match ->
            val k = match.groupValues[1].toLongOrNull() ?: 0L
            if (k in 10..5000) {
                return Triple(DiscountType.FIXED_AMOUNT, k * 1000L, "TOMAN")
            }
        }

        // If no fixed amount existed, fall back to the percentage token
        percentRegex.find(text)?.let { match ->
            val pctStr = match.groupValues[1].ifBlank { match.groupValues[2] }
            val pct = pctStr.toLongOrNull() ?: 0L
            if (pct in 1..99) {
                return Triple(DiscountType.PERCENT, pct, "%")
            }
        }

        if (lower.contains("ارسال رایگان") || lower.contains("پیک رایگان") || lower.contains("free delivery")) {
            return Triple(DiscountType.FREE_DELIVERY, 0L, defaultCurrency)
        }

        return Triple(DiscountType.UNKNOWN, 0L, defaultCurrency)
    }

    private fun extractScaledAmount(regex: Regex, text: String): Long? {
        val m = regex.find(text) ?: return null
        val rawNum = m.groupValues[1]
        val unit = m.groupValues.getOrNull(2).orEmpty().trim()
        // Support Persian slash decimals like "1/5 میلیون" -> 1.5
        val normalizedNum = rawNum.replace(",", "").replace("/", ".")
        val numDouble = normalizedNum.toDoubleOrNull() ?: return null
        return when {
            unit.contains("میلیون") || unit == "م" || unit.startsWith("م ") || unit == "م ت" ->
                (numDouble * 1_000_000.0).toLong()
            unit.contains("هزار") -> (numDouble * 1_000.0).toLong()
            else -> numDouble.toLong()
        }
    }

    companion object {
        fun sha256(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                sb.append(((b.toInt() ushr 4) and 0x0F).toString(16))
                sb.append((b.toInt() and 0x0F).toString(16))
            }
            return sb.toString()
        }
    }
}
