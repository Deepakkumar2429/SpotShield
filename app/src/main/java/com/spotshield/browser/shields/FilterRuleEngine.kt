package com.spotshield.browser.shields

import java.net.URI

enum class ResourceType(val adblockType: String) {
    DOCUMENT("document"),
    SCRIPT("script"),
    XHR("xmlhttprequest"),
    MEDIA("media"),
    IMAGE("image"),
    STYLESHEET("stylesheet"),
    FONT("font"),
    SUBDOCUMENT("subdocument"),
    OTHER("other")
}

data class FilterDecision(
    val blocked: Boolean,
    val matchedRule: String? = null,
    val replacementMime: String? = null,
    val replacementBody: String? = null,
    val reason: String = ""
)

/**
 * Deterministic ABP / EasyList / EasyPrivacy filter engine used both as the JVM-testable
 * engine and as the fallback when `libspotshield_adblock.so` is not loaded.
 *
 * Strictly protects Spotify authentication, Widevine DRM license endpoints, and audio streams.
 */
class FilterRuleEngine {

    private data class NetworkRule(
        val raw: String,
        val isException: Boolean,
        val domainAnchor: String?,
        val substring: String,
        val resourceTypes: Set<ResourceType>,
        val thirdPartyOnly: Boolean?,
        val redirectMime: String? = null
    )

    private val networkRules = mutableListOf<NetworkRule>()
    private val cosmeticSelectors = mutableListOf<Pair<String?, String>>() // domain? to cssSelector

    /**
     * Critical Spotify auth, DRM, and audio endpoints that must NEVER be blocked.
     */
    private val protectedHostSuffixes = listOf(
        "accounts.spotify.com",
        "login.spotify.com",
        "open.spotify.com",
        "gew1-spclient.spotify.com",
        "spclient.wg.spotify.com",
        "apresolve.spotify.com",
        "scdn.co",
        "spotifycdn.com",
        "audio-fa.scdn.co",
        "audio4-fa.scdn.co"
    )

    private val protectedPathKeywords = listOf(
        "/widevine",
        "/license",
        "/eme",
        "/oauth",
        "/authorize",
        "/api/token",
        "seektable",
        ".mp4",
        ".m4a",
        ".webm",
        ".ogg"
    )

    @Synchronized
    fun loadRules(rawRuleLines: List<String>) {
        networkRules.clear()
        cosmeticSelectors.clear()
        for (line in rawRuleLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("!") || trimmed.startsWith("[")) continue

            val cosmeticIdx = trimmed.indexOf("##")
            if (cosmeticIdx >= 0) {
                val domains = trimmed.substring(0, cosmeticIdx).trim()
                val selector = trimmed.substring(cosmeticIdx + 2).trim()
                if (selector.isNotEmpty() && !trimmed.contains("#@#")) {
                    if (domains.isEmpty()) {
                        cosmeticSelectors.add(null to selector)
                    } else {
                        domains.split(",").forEach { d ->
                            val clean = d.trim().removePrefix("~")
                            if (clean.isNotEmpty()) cosmeticSelectors.add(clean to selector)
                        }
                    }
                }
                continue
            }

            parseNetworkRule(trimmed)?.let { networkRules.add(it) }
        }
    }

    private fun parseNetworkRule(rule: String): NetworkRule? {
        val isException = rule.startsWith("@@")
        var body = if (isException) rule.substring(2) else rule

        var optionsPart: String? = null
        val dollarIdx = body.lastIndexOf('$')
        if (dollarIdx > 0) {
            optionsPart = body.substring(dollarIdx + 1)
            body = body.substring(0, dollarIdx)
        }

        val types = mutableSetOf<ResourceType>()
        var thirdParty: Boolean? = null
        var redirectMime: String? = null

        optionsPart?.split(",")?.forEach { opt ->
            val o = opt.trim().lowercase()
            when {
                o == "script" -> types.add(ResourceType.SCRIPT)
                o == "xmlhttprequest" || o == "xhr" -> types.add(ResourceType.XHR)
                o == "image" -> types.add(ResourceType.IMAGE)
                o == "media" -> types.add(ResourceType.MEDIA)
                o == "subdocument" -> types.add(ResourceType.SUBDOCUMENT)
                o == "stylesheet" -> types.add(ResourceType.STYLESHEET)
                o == "third-party" -> thirdParty = true
                o == "~third-party" || o == "first-party" -> thirdParty = false
                o.startsWith("redirect=") -> {
                    val target = o.removePrefix("redirect=")
                    redirectMime = if (target.contains("js")) "application/javascript" else "text/plain"
                }
            }
        }

        var domainAnchor: String? = null
        if (body.startsWith("||")) {
            val rest = body.substring(2)
            val endHost = rest.indexOfFirst { it == '^' || it == '/' || it == '*' }
            domainAnchor = if (endHost > 0) rest.substring(0, endHost).lowercase() else rest.lowercase()
            body = rest.replace("^", "")
        }

        val cleanSub = body.trim('*').replace("^", "").lowercase()
        if (cleanSub.isEmpty() && domainAnchor.isNullOrEmpty()) return null

        return NetworkRule(
            raw = rule,
            isException = isException,
            domainAnchor = domainAnchor,
            substring = cleanSub,
            resourceTypes = types,
            thirdPartyOnly = thirdParty,
            redirectMime = redirectMime
        )
    }

    @Synchronized
    fun evaluate(url: String, pageUrl: String, resourceType: ResourceType): FilterDecision {
        val lowerUrl = url.lowercase()
        val host = extractHost(lowerUrl)
        val pageHost = extractHost(pageUrl.lowercase())

        // Never block essential Spotify auth, DRM, or audio streaming endpoints.
        if (isProtectedSpotifyResource(host, lowerUrl, resourceType)) {
            return FilterDecision(blocked = false, reason = "Protected Spotify/DRM/Auth resource")
        }

        // Exception rules (@@) take precedence
        for (rule in networkRules) {
            if (rule.isException && matchesRule(rule, lowerUrl, host, pageHost, resourceType)) {
                return FilterDecision(blocked = false, matchedRule = rule.raw, reason = "Allowlisted by exception rule")
            }
        }

        for (rule in networkRules) {
            if (!rule.isException && matchesRule(rule, lowerUrl, host, pageHost, resourceType)) {
                val body = if (rule.redirectMime == "application/javascript") "/* SpotShield neutral stub */" else ""
                return FilterDecision(
                    blocked = true,
                    matchedRule = rule.raw,
                    replacementMime = rule.redirectMime,
                    replacementBody = if (rule.redirectMime != null) body else null,
                    reason = "Matched filter rule"
                )
            }
        }

        return FilterDecision(blocked = false, reason = "No blocking rule matched")
    }

    @Synchronized
    fun cosmeticCssForHost(host: String): String {
        val lower = host.lowercase()
        val matched = cosmeticSelectors.filter { (domain, _) ->
            domain == null || lower == domain || lower.endsWith(".$domain")
        }.map { it.second }.distinct()

        return if (matched.isEmpty()) "" else "${matched.joinToString(", ")} { display: none !important; }"
    }

    private fun isProtectedSpotifyResource(host: String, lowerUrl: String, type: ResourceType): Boolean {
        if (type == ResourceType.DOCUMENT && (host == "open.spotify.com" || host.endsWith(".spotify.com"))) {
            return true
        }
        val isProtectedHost = protectedHostSuffixes.any { suffix ->
            host == suffix || host.endsWith(".$suffix")
        }
        if (isProtectedHost) {
            // Even on Spotify hosts, allow known ad/analytics paths to be evaluated normally
            val isExplicitAdPath = lowerUrl.contains("/ad/") ||
                lowerUrl.contains("adevent") ||
                lowerUrl.contains("ad-logic") ||
                lowerUrl.contains("doubleclick")
            if (!isExplicitAdPath) return true
        }
        return protectedPathKeywords.any { lowerUrl.contains(it) }
    }

    private fun matchesRule(
        rule: NetworkRule,
        lowerUrl: String,
        host: String,
        pageHost: String,
        resourceType: ResourceType
    ): Boolean {
        if (rule.resourceTypes.isNotEmpty() && resourceType !in rule.resourceTypes) {
            return false
        }
        if (rule.thirdPartyOnly != null && pageHost.isNotEmpty()) {
            val isThirdParty = host != pageHost && !host.endsWith(".$pageHost") && !pageHost.endsWith(".$host")
            if (rule.thirdPartyOnly != isThirdParty) return false
        }
        if (rule.domainAnchor != null) {
            val hostMatches = host == rule.domainAnchor || host.endsWith(".${rule.domainAnchor}")
            if (!hostMatches) return false
        }
        return rule.substring.isEmpty() || lowerUrl.contains(rule.substring)
    }

    private fun extractHost(url: String): String {
        return try {
            URI(url).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
