package com.tory.pms.parser

class MerchantCatalog(val rules: List<MerchantRule>) {

    fun findByPackage(packageName: String): MerchantRule? {
        val target = packageName.lowercase()
        return rules.firstOrNull { rule -> rule.packageNames.any { it.lowercase() == target } }
    }

    fun findById(id: String): MerchantRule? = rules.firstOrNull { it.id == id }

    fun matchMessage(sender: String, normalizedBody: String): MerchantRule? {
        val senderNorm = sender.lowercase().trim()
        val bodyLower = normalizedBody.lowercase()

        // 1. Prefer sender ID match first (highest precision)
        rules.firstOrNull { rule ->
            rule.senderPatterns.any { pat -> senderNorm.contains(pat.lowercase()) }
        }?.let { return it }

        // 2. Fallback to keyword match inside normalized body
        return rules.firstOrNull { rule ->
            rule.keywords.any { kw -> bodyLower.contains(DigitNormalizer.normalize(kw).lowercase()) }
        }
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
                MerchantRule(
                    id = id,
                    displayName = displayName,
                    displayNameFa = displayNameFa,
                    packageNames = pkgs,
                    senderPatterns = senders,
                    keywords = keywords,
                    deepLink = deepLink,
                    affiliateTemplate = affiliateTemplate,
                    defaultCurrency = defaultCurrency
                )
            }
            return MerchantCatalog(rules)
        }
    }
}
