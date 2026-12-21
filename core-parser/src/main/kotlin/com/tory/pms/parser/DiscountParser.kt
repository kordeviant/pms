package com.tory.pms.parser

import java.security.MessageDigest

class DiscountParser(
    private val catalog: MerchantCatalog,
    private val scorer: PromoScorer = PromoScorer()
) {
    private val promoSignals = listOf(
        "تخفیف", "کد تخفیف", "کدتخفیف", "هدیه", "رایگان", "کوپن", "آفر",
        "discount", "promo", "coupon", "voucher", "code", "off", "free delivery"
    )

    private val nonPromoSignals = listOf(
        "رمز دوم", "رمز یکبار", "رمز پویا", "کد تایید", "کد ورود", "کد فعالسازی", "کد فعال سازی",
        "برداشت", "واریز", "مانده", "موجودی",
        "otp", "verification code", "one-time", "login code", "passcode", "security code", "debited", "credited"
    )

    // Matches explicit code declarations in Persian/English
    private val labeledCodePatterns = listOf(
        Regex("""(?:کد\s*تخفیف|کدتخفیف|کد\s*هدیه|کوپن|کد|promo\s*code|discount\s*code|coupon\s*code|voucher|code)\s*[:：\-]?\s*([A-Za-z0-9][A-Za-z0-9\-_]{2,23})""", RegexOption.IGNORE_CASE),
        Regex("""([A-Za-z0-9][A-Za-z0-9\-_]{3,19})\s*(?:کد\s*تخفیف)""", RegexOption.IGNORE_CASE)
    )

    // Generic fallback token when promo signal exists (must mix letters+digits or be uppercase >=5 chars)
    private val genericCodeToken = Regex("""\b([A-Z][A-Z0-9\-_]{3,19})\b""")

    private val percentRegex = Regex("""(\d{1,2})\s*(?:%|درصد|percent)""", RegexOption.IGNORE_CASE)
    private val thousandTomanRegex = Regex("""(\d{1,4})\s*(?:هزار|هزار\s*تومان|هزارتومان)""")
    private val explicitAmountRegex = Regex("""([\d,]{3,12})\s*(تومان|تومن|ریال|aed|omr|usd|\$)""", RegexOption.IGNORE_CASE)
    private val maxCapRegex = Regex("""(?:تا\s*سقف|سقف(?:\s*تخفیف)?|up\s*to)\s*([\d,]{1,12})\s*(هزار\s*تومان|هزار|تومان|تومن|ریال|aed|omr|usd)?""", RegexOption.IGNORE_CASE)
    private val minOrderRegex = Regex("""(?:حداقل\s*(?:خرید|سفارش)|سفارش\s*بالای|min(?:imum)?\s*order)\s*([\d,]{1,12})\s*(هزار\s*تومان|هزار|تومان|تومن|ریال|aed|omr|usd)?""", RegexOption.IGNORE_CASE)
    private val expiryRegex = Regex("""(تا\s*(?:پایان\s*\S+|ساعت\s*\d{1,2}(?::\d{2})?|تاریخ\s*[\d/]+|[\d/]{6,10}|امروز|فردا|امشب)|فقط\s*امروز|until\s+[A-Za-z0-9/\- ]{3,20})""", RegexOption.IGNORE_CASE)

    private val codeStopWords = setOf(
        "HTTP", "HTTPS", "FREE", "SMS", "OTP", "OFF", "APP", "URL", "LINK",
        "WWW", "COM", "NET", "ORG", "INFO", "CLUB", "NOW", "NEW", "GET", "USE",
        "SNAPP", "DIGIKALA", "OKALA", "TAPSI", "TOROB", "BASALAM", "TOMAN", "RIAL", "CODE", "PROMO"
    )

    fun parse(sender: String, rawBody: String, receivedAtMs: Long, nowMs: Long = receivedAtMs): ParsedPromo? {
        if (rawBody.isBlank()) return null
        val normalized = DigitNormalizer.normalize(rawBody)
        val lower = normalized.lowercase()

        // 1. Must look like a promo, and must not look like OTP / banking alert
        val hasPromoSignal = promoSignals.any { lower.contains(it) }
        val hasNonPromoSignal = nonPromoSignals.any { lower.contains(it) }
        if (!hasPromoSignal) return null
        if (hasNonPromoSignal && !lower.contains("تخفیف") && !lower.contains("promo") && !lower.contains("coupon")) {
            return null
        }

        // 2. Extract promo code (prefer labeled code, fall back to strong uppercase token)
        val code = extractCode(normalized) ?: return null

        // 3. Match merchant (sender ID first, then keywords)
        val merchant = catalog.matchMessage(sender, normalized)
        val merchantId = merchant?.id ?: "other"
        val merchantName = merchant?.displayName ?: sender.ifBlank { "Other" }
        val merchantNameFa = merchant?.displayNameFa ?: sender.ifBlank { "سایر" }
        val defaultCurrency = merchant?.defaultCurrency ?: "TOMAN"

        // 4. Extract discount type, value, currency
        val (type, value, currency) = extractDiscount(normalized, lower, defaultCurrency)
        val maxCap = extractScaledAmount(maxCapRegex, normalized)
        val minOrder = extractScaledAmount(minOrderRegex, normalized)
        val rawExpiry = expiryRegex.find(normalized)?.groupValues?.getOrNull(1)?.trim()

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
            receivedAtMs = receivedAtMs
        )
        return draft.copy(score = scorer.score(draft, nowMs))
    }

    private fun extractCode(normalized: String): String? {
        for (pattern in labeledCodePatterns) {
            pattern.findAll(normalized).forEach { match ->
                val candidate = match.groupValues[1].trim().uppercase()
                if (isValidCode(candidate)) return candidate
            }
        }
        genericCodeToken.findAll(normalized).forEach { match ->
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
        if (code.all { it.isDigit() } && code.length <= 6) return false // likely OTP or percentage/price
        return true
    }

    private fun extractDiscount(
        normalized: String,
        lower: String,
        defaultCurrency: String
    ): Triple<DiscountType, Long, String> {
        percentRegex.find(normalized)?.let { match ->
            val pct = match.groupValues[1].toLongOrNull() ?: 0L
            if (pct in 1..99) {
                return Triple(DiscountType.PERCENT, pct, "%")
            }
        }

        thousandTomanRegex.find(normalized)?.let { match ->
            val k = match.groupValues[1].toLongOrNull() ?: 0L
            if (k in 1..5000) {
                return Triple(DiscountType.FIXED_AMOUNT, k * 1000L, "TOMAN")
            }
        }

        explicitAmountRegex.find(normalized)?.let { match ->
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

        if (lower.contains("ارسال رایگان") || lower.contains("پیک رایگان") || lower.contains("free delivery")) {
            return Triple(DiscountType.FREE_DELIVERY, 0L, defaultCurrency)
        }

        return Triple(DiscountType.UNKNOWN, 0L, defaultCurrency)
    }

    private fun extractScaledAmount(regex: Regex, normalized: String): Long? {
        val m = regex.find(normalized) ?: return null
        val num = DigitNormalizer.stripNumberSeparators(m.groupValues[1]) ?: return null
        val unit = m.groupValues.getOrNull(2).orEmpty()
        return if (unit.contains("هزار")) num * 1000L else num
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
