package com.spotshield.browser.shields

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class FilterListSpec(
    val id: String,
    val name: String,
    val url: String,
    var enabled: Boolean = true,
    var ruleCount: Int = 0,
    var lastUpdatedEpochMs: Long = 0L
)

/**
 * Manages EasyList, EasyPrivacy, and user custom rules with local caching and automatic updates.
 */
class FilterListManager(private val context: Context?) {

    val lists = mutableListOf(
        FilterListSpec(
            id = "easylist",
            name = "EasyList",
            url = "https://easylist.to/easylist/easylist.txt",
            enabled = true
        ),
        FilterListSpec(
            id = "easyprivacy",
            name = "EasyPrivacy",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            enabled = true
        ),
        FilterListSpec(
            id = "spotshield_builtin",
            name = "SpotShield Audio Ad & Tracker Rules",
            url = "",
            enabled = true
        )
    )

    private val customRules = mutableListOf<String>()

    fun getBuiltinDefaultRules(): List<String> = listOf(
        "! SpotShield built-in EasyList/EasyPrivacy subset & Spotify-safe rules",
        "||doubleclick.net^\$third-party",
        "||googlesyndication.com^\$third-party",
        "||googleadservices.com^\$third-party",
        "||adservice.google.com^\$third-party",
        "||pagead2.googlesyndication.com^\$script,third-party,redirect=noopjs",
        "||ads.pubmatic.com^\$third-party",
        "||adnxs.com^\$third-party",
        "||rubiconproject.com^\$third-party",
        "||scorecardresearch.com^\$third-party",
        "||branch.io^\$third-party",
        "||app.link^\$third-party",
        "||sentry.io^\$xhr,third-party",
        "||adeventtracker.spotify.com^",
        "||analytics.spotify.com^",
        "open.spotify.com##[data-testid=\"ad-slot\"]",
        "open.spotify.com##.sponsor-banner",
        "@@||accounts.spotify.com^",
        "@@||audio-fa.scdn.co^",
        "@@||audio4-fa.scdn.co^"
    )

    fun setCustomRules(rulesText: String) {
        customRules.clear()
        customRules.addAll(rulesText.lines().map { it.trim() }.filter { it.isNotEmpty() })
    }

    fun getCustomRulesText(): String = customRules.joinToString("\n")

    fun collectActiveRules(): List<String> {
        val result = mutableListOf<String>()
        val cacheDir = context?.filesDir?.let { File(it, "filter_lists") }

        for (spec in lists) {
            if (!spec.enabled) continue
            if (spec.id == "spotshield_builtin") {
                val builtin = getBuiltinDefaultRules()
                spec.ruleCount = builtin.size
                result.addAll(builtin)
                continue
            }
            val cachedFile = cacheDir?.let { File(it, "${spec.id}.txt") }
            if (cachedFile != null && cachedFile.exists()) {
                val lines = cachedFile.readLines().take(15_000)
                spec.ruleCount = lines.size
                result.addAll(lines)
            }
        }
        result.addAll(customRules)
        return result
    }

    suspend fun updateRemoteLists(): Result<Int> = withContext(Dispatchers.IO) {
        val ctx = context ?: return@withContext Result.success(0)
        val cacheDir = File(ctx.filesDir, "filter_lists").apply { mkdirs() }
        var updatedCount = 0

        for (spec in lists) {
            if (!spec.enabled || !spec.url.startsWith("https://")) continue
            runCatching {
                val conn = (URL(spec.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    requestMethod = "GET"
                }
                try {
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        val maxBytes = 10 * 1024 * 1024 // 10 MB cap
                        val bytes = conn.inputStream.readNBytes(maxBytes)
                        val content = bytes.toString(Charsets.UTF_8)
                        File(cacheDir, "${spec.id}.txt").writeText(content)
                        spec.lastUpdatedEpochMs = System.currentTimeMillis()
                        spec.ruleCount = content.lineSequence().count()
                        updatedCount++
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
        Result.success(updatedCount)
    }
}
