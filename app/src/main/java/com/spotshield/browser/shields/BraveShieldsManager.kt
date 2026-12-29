package com.spotshield.browser.shields

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ShieldsEngineBackend {
    RUST_ADBLOCK_JNI,
    KOTLIN_ABP_ENGINE
}

data class ShieldsStats(
    val enabled: Boolean = true,
    val blockedCount: Long = 0,
    val allowedCount: Long = 0,
    val activeRuleCount: Int = 0,
    val backend: ShieldsEngineBackend = ShieldsEngineBackend.KOTLIN_ABP_ENGINE,
    val lastBlockedHost: String? = null
)

/**
 * Coordinates Brave Shields network filtering, cosmetic CSS injection, and stats.
 */
class BraveShieldsManager(
    val filterListManager: FilterListManager,
    private val kotlinEngine: FilterRuleEngine = FilterRuleEngine()
) {
    private val _stats = MutableStateFlow(ShieldsStats())
    val stats: StateFlow<ShieldsStats> = _stats.asStateFlow()

    private var rustEnginePtr: Long = 0L

    fun initialize() {
        val rules = filterListManager.collectActiveRules()
        kotlinEngine.loadRules(rules)

        var backend = ShieldsEngineBackend.KOTLIN_ABP_ENGINE
        if (NativeAdblockBridge.isRustNativeAvailable) {
            if (rustEnginePtr != 0L) {
                NativeAdblockBridge.nativeDestroyEngine(rustEnginePtr)
            }
            rustEnginePtr = NativeAdblockBridge.nativeCreateEngine(rules.joinToString("\n"))
            if (rustEnginePtr != 0L) {
                backend = ShieldsEngineBackend.RUST_ADBLOCK_JNI
            }
        }

        _stats.update {
            it.copy(
                activeRuleCount = rules.size,
                backend = backend
            )
        }
    }

    fun setEnabled(enabled: Boolean) {
        _stats.update { it.copy(enabled = enabled) }
    }

    fun evaluateRequest(
        url: String,
        pageUrl: String,
        resourceType: ResourceType
    ): FilterDecision {
        if (!_stats.value.enabled) {
            _stats.update { it.copy(allowedCount = it.allowedCount + 1) }
            return FilterDecision(blocked = false, reason = "Shields disabled")
        }

        val kotlinDecision = kotlinEngine.evaluate(url, pageUrl, resourceType)
        val shouldBlock = if (rustEnginePtr != 0L && NativeAdblockBridge.isRustNativeAvailable) {
            // Protected Spotify resources still take precedence over generic rules
            if (kotlinDecision.reason == "Protected Spotify/DRM/Auth resource") {
                false
            } else {
                kotlinDecision.blocked || NativeAdblockBridge.nativeShouldBlock(
                    rustEnginePtr,
                    url,
                    pageUrl,
                    resourceType.adblockType
                )
            }
        } else {
            kotlinDecision.blocked
        }

        if (shouldBlock) {
            val host = runCatching { java.net.URI(url).host }.getOrNull()
            _stats.update {
                it.copy(
                    blockedCount = it.blockedCount + 1,
                    lastBlockedHost = host
                )
            }
            return kotlinDecision.copy(blocked = true)
        }

        _stats.update { it.copy(allowedCount = it.allowedCount + 1) }
        return kotlinDecision.copy(blocked = false)
    }

    fun getCosmeticCss(pageUrl: String): String {
        if (!_stats.value.enabled) return ""
        val host = runCatching { java.net.URI(pageUrl).host.orEmpty() }.getOrDefault("")
        val kotlinCss = kotlinEngine.cosmeticCssForHost(host)
        val rustCss = if (rustEnginePtr != 0L && NativeAdblockBridge.isRustNativeAvailable) {
            NativeAdblockBridge.nativeCosmeticCss(rustEnginePtr, pageUrl)
        } else {
            ""
        }
        return listOf(kotlinCss, rustCss).filter { it.isNotBlank() }.joinToString("\n")
    }

    fun destroy() {
        if (rustEnginePtr != 0L && NativeAdblockBridge.isRustNativeAvailable) {
            NativeAdblockBridge.nativeDestroyEngine(rustEnginePtr)
            rustEnginePtr = 0L
        }
    }
}
