package com.tory.pms.parser

data class MerchantMatch(
    val rule: MerchantRule,
    val source: String,
    val confidence: Int
)

class MerchantCatalog(val rules: List<MerchantRule>) {

    fun findByPackage(packageName: String): MerchantRule? {
        val target = packageName.lowercase()
        return rules.firstOrNull { rule -> rule.packageNames.any { it.lowercase() == target } }
    }

    fun findById(id: String): MerchantRule? = rules.firstOrNull { it.id == id }

    /**
     * Body-FIRST intelligent matching!
     * Shared Iranian aggregator shortcodes (e.g. 5000xxx, 1000xxx, 2000xxx) promote many companies.
     * Always prefer what the *individual message text* actually advertises over the sender number.
     */
    fun matchMessage(sender: String, normalizedBody: String): MerchantRule? =
        matchMessageDetailed(sender, normalizedBody)?.rule

    fun matchMessageDetailed(sender: String, normalizedBody: String): MerchantMatch? {
        val senderNorm = sender.lowercase().trim()
        val bodyLower = normalizedBody.lowercase()
        val bodyCompact = bodyLower.replace(" ", "")

        var bestRule: MerchantRule? = null
        var bestScore = 0
        var bestSource = "unknown"

        for (rule in rules) {
            var score = 0
            var bodyHitLen = 0
            for (kw in rule.keywords) {
                val kwNorm = DigitNormalizer.normalize(kw).lowercase()
                val kwCompact = kwNorm.replace(" ", "")
                val hit = bodyLower.contains(kwNorm) || (kwCompact.length >= 4 && bodyCompact.contains(kwCompact))
                if (hit && kwNorm.length > bodyHitLen) {
                    bodyHitLen = kwNorm.length
                }
            }
            if (bodyHitLen > 0) {
                // Strong body signal — longer/more-specific brand names beat generic prefixes
                // (e.g. "اسنپ فود" beats "اسنپ", "دیجی پی" beats "دیجی")
                score += 100 + bodyHitLen
            }

            val senderHit = rule.senderPatterns.any { pat ->
                val p = pat.lowercase()
                senderNorm.contains(p)
            }
            val senderIsNumericShortcode = senderNorm.replace("+", "").all { it.isDigit() }
            if (senderHit) {
                // Branded alphanumeric sender (e.g. SNAPPFOOD) is stronger than a shared numeric shortcode
                score += if (senderIsNumericShortcode) 15 else 60
            }

            if (score > bestScore) {
                bestScore = score
                bestRule = rule
                bestSource = when {
                    bodyHitLen > 0 && senderHit -> "body+sender"
                    bodyHitLen > 0 -> "body"
                    else -> "sender"
                }
            }
        }

        return bestRule?.let { MerchantMatch(it, bestSource, bestScore) }
    }

    fun allTrackedPackages(): Set<String> =
        rules.flatMapTo(LinkedHashSet()) { it.packageNames }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJson(json: String): MerchantCatalog {
            val root = MiniJson.parseObject(json)
            val items = root["merchants"] as? List<Map<String, Any?>> ?: emptyList()
            val rules = items.mapNotNull { obj ->
                val id = obj["id"] as? String ?: return@mapNotNull null
                val displayName = obj["displayName"] as? String ?: id
                val displayNameFa = obj["displayNameFa"] as? String ?: displayName
                val pkgs = (obj["packageNames"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val senders = (obj["senderPatterns"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val keywords = (obj["keywords"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val deepLink = obj["deepLink"] as? String ?: ""
                val affiliateTemplate = obj["affiliateTemplate"] as? String ?: ""
                val defaultCurrency = obj["defaultCurrency"] as? String ?: "TOMAN"
                val defaultCategory = (obj["defaultCategory"] as? String)
                    ?.let { runCatching { PromoCategory.valueOf(it.uppercase()) }.getOrNull() }
                    ?: PromoCategory.GENERAL
                MerchantRule(
                    id = id,
                    displayName = displayName,
                    displayNameFa = displayNameFa,
                    packageNames = pkgs,
                    senderPatterns = senders,
                    keywords = keywords,
                    deepLink = deepLink,
                    affiliateTemplate = affiliateTemplate,
                    defaultCurrency = defaultCurrency,
                    defaultCategory = defaultCategory
                )
            }
            return MerchantCatalog(rules)
        }
    }
}
