package com.tory.pms.parser

/**
 * Extracts promotion category, usage count, free delivery, and audience/scope hints
 * directly from each normalized message body (zero network, zero ML bloat).
 */
object PromoIntelligence {

    private data class CategoryRule(val category: PromoCategory, val keywords: List<String>)

    private val categoryRules = listOf(
        CategoryRule(
            PromoCategory.TRAVEL,
            listOf("بلیت", "بلیط", "پرواز", "هواپیما", "قطار", "هتل", "اقامت", "ویلا", "اتوبوس", "تور", "flight", "hotel", "ticket")
        ),
        CategoryRule(
            PromoCategory.FOOD,
            listOf("رستوران", "غذا", "فست فود", "فست‌فود", "پیتزا", "ساندویچ", "کافه", "سالم و رژیمی", "اسنپ فود", "food", "restaurant")
        ),
        CategoryRule(
            PromoCategory.SUPERMARKET,
            listOf("سوپرمارکت", "سوپر مارکت", "اکسپرس", "نان ", "میوه", "سبزی", "خواربار", "هایپر", "افق کوروش", "اکالا", "دیجی جت", "grocery", "supermarket")
        ),
        CategoryRule(
            PromoCategory.RIDE,
            listOf("سفر", "تاکسی", "وانت", "موتور", "پیک", "اسنپ باکس", "اسنپ اکو", "جابه‌جایی", "جابه جایی", "ride", "taxi")
        ),
        CategoryRule(
            PromoCategory.TELECOM,
            listOf("اینترنت", "بسته", "مودم", "5g", "4g", "مکالمه", "دیتا", "همراه اول", "ایرانسل", "رایتل", "سیم کارت")
        ),
        CategoryRule(
            PromoCategory.ENTERTAINMENT,
            listOf("فیلم", "سریال", "اشتراک", "سینما", "کتاب", "موسیقی", "پادکست", "فیلیمو", "نماوا", "فیدیبو", "طاقچه", "stream")
        ),
        CategoryRule(
            PromoCategory.FINTECH,
            listOf("اقساط", "اقساطی", "وام", "اعتبار خرید", "طلای دیجیتال", "بیمه", "دیجی پی", "کیف پول", "کش‌بک", "کش بک", "cashback")
        ),
        CategoryRule(
            PromoCategory.SHOPPING,
            listOf("فروشگاه", "خرید", "سبد", "پوشاک", "لباس", "کفش", "موبایل", "گوشی", "لپ تاپ", "ویتامین", "مکمل", "آرایشی", "پرفروش", "تپسی شاپ", "باسلام", "بانی مد", "تکنولایف", "دیجی کالا", "shop", "store")
        )
    )

    private val freeDeliveryKeywords = listOf(
        "ارسال رایگان", "پیک رایگان", "حمل رایگان", "free delivery", "free shipping"
    )

    private val multiUsePatterns = listOf(
        Regex("""(\d{1,2})\s*(?:بار\s*مصرف|مرتبه|دفعه)"""),
        Regex("""(\d{1,2})\s*(?:سفارش|کد|جابه‌جایی|جابه جایی|تخفیف)(?!\s*(?:هزار|میلیون|تومان|تومن|%|درصد))"""),
        Regex("""دوبار\s*مصرف""")
    )

    private val scopeKeywords = listOf(
        "خرید اول" to "خرید اول",
        "سفارش اول" to "سفارش اول",
        "سفارش مجدد" to "سفارش مجدد",
        "رستوران های منتخب" to "منتخب",
        "فروشگاه های اطراف" to "اطراف",
        "پرفروش" to "پرفروش‌ها",
        "بلک فرایدی" to "بلک‌فرایدی",
        "اقساطی" to "اقساطی",
        "شگفت انگیز" to "شگفت‌انگیز",
        "first order" to "First order"
    )

    private val genericDomains = setOf(
        "bit", "tinyurl", "is", "goo", "yun", "b2n", "l", "i", "go", "lnkd", "11l", "qr", "t", "wa", "s",
        "adtrace", "adjust", "appmetrica", "onelink", "zaya", "tr", "weurl", "u", "r", "link", "kutt"
    )

    private val domainSkipTlds = setOf("ir", "com", "co", "me", "net", "org", "app", "shop", "io", "eu", "ly")

    private val urlDomainRegex = Regex(
        """(?:https?://)?(?:[A-Za-z0-9\-]+\.)*([A-Za-z0-9\-]{3,24})\.(?:ir|com|co|me|net|org|app|shop|io)(?:/|\b)""",
        RegexOption.IGNORE_CASE
    )

    private val persianBrandPhraseRegex = Regex(
        """(?:در\s*(?:فروشگاه|سایت|اپلیکیشن|اپ|سوپرمارکت)|از\s*(?:فروشگاه|سایت|اپلیکیشن|اپ)|ویژه\s*(?:کاربران|مشتریان)?)\s+([\p{L}][\p{L}‌ ]{2,20})"""
    )

    private val brandStopWords = setOf(
        "شما", "اطراف", "اطرافت", "همه", "سراسر", "ایران", "تهران", "اینجا", "سایت", "فروشگاه",
        "اپلیکیشن", "کشور", "منطقه", "بخش", "خرید", "سفارش", "امروز", "فردا", "امشب", "ویژه",
        "اول", "جدید", "منتخب", "مشتریان", "کاربران", "تمامی", "بزرگ", "دیجیتال"
    )

    fun classifyCategory(
        normalizedLower: String,
        merchantDefault: PromoCategory = PromoCategory.GENERAL
    ): PromoCategory {
        var bestCat: PromoCategory? = null
        var bestHits = 0
        for (rule in categoryRules) {
            val hits = rule.keywords.count { kw -> normalizedLower.contains(kw) }
            if (hits > bestHits) {
                bestHits = hits
                bestCat = rule.category
            }
        }
        return bestCat ?: merchantDefault
    }

    fun hasFreeDelivery(normalizedLower: String): Boolean =
        freeDeliveryKeywords.any { normalizedLower.contains(it) }

    fun extractMaxUses(normalizedText: String): Int? {
        if (normalizedText.contains("دوبار مصرف") || normalizedText.contains("دو بار مصرف")) return 2
        for (pattern in multiUsePatterns) {
            val m = pattern.find(normalizedText) ?: continue
            if (pattern.pattern == "دوبار\\s*مصرف") return 2
            val n = m.groupValues[1].toIntOrNull() ?: continue
            if (n in 2..20) return n
        }
        return null
    }

    fun extractScopeTags(normalizedLower: String, freeDelivery: Boolean, maxUses: Int?): List<String> {
        val tags = LinkedHashSet<String>()
        if (freeDelivery) tags.add("ارسال رایگان")
        if (maxUses != null && maxUses > 1) tags.add("$maxUses بار مصرف")
        val clean = normalizedLower.replace("\u200c", " ")
        for ((needle, label) in scopeKeywords) {
            if (clean.contains(needle)) tags.add(label)
        }
        return tags.take(4)
    }

    /**
     * Infers a human-readable company name from a message URL domain or Persian phrase
     * when the message came from a shared aggregator shortcode not matched by known catalog rules.
     */
    fun inferUnknownBrand(rawBody: String, normalizedBody: String): Pair<String, String>? {
        // 1. Try domain label from URL inside message (e.g. khanoumi.com -> Khanoumi, fidibo.ir -> Fidibo)
        urlDomainRegex.findAll(rawBody).forEach { m ->
            val label = m.groupValues[1].lowercase()
            if (label !in genericDomains && label !in domainSkipTlds && !label.all { it.isDigit() }) {
                val pretty = label.replaceFirstChar { it.uppercaseChar() }
                return pretty to "url_domain"
            }
        }

        // 2. Try explicit Persian phrase ("در فروشگاه X", "از اپلیکیشن X")
        persianBrandPhraseRegex.findAll(normalizedBody).forEach { m ->
            val candidate = m.groupValues[1].trim()
                .split(' ')
                .take(2)
                .joinToString(" ")
                .trim()
            val firstWord = candidate.substringBefore(' ')
            if (candidate.length in 3..22 && firstWord !in brandStopWords && candidate !in brandStopWords) {
                return candidate to "body_phrase"
            }
        }

        return null
    }
}
