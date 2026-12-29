package com.spotshield.browser.shields

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BraveShieldsManagerTest {

    @Test
    fun `blocks ad requests and protects spotify auth drm and audio`() {
        val listManager = FilterListManager(context = null)
        val shields = BraveShieldsManager(listManager)
        shields.initialize()

        val adDecision = shields.evaluateRequest(
            url = "https://doubleclick.net/ads/banner.js",
            pageUrl = "https://open.spotify.com/",
            resourceType = ResourceType.SCRIPT
        )
        assertTrue(adDecision.blocked)

        val authDecision = shields.evaluateRequest(
            url = "https://accounts.spotify.com/authorize?client_id=123",
            pageUrl = "https://open.spotify.com/",
            resourceType = ResourceType.DOCUMENT
        )
        assertFalse(authDecision.blocked)

        val drmDecision = shields.evaluateRequest(
            url = "https://gew1-spclient.spotify.com/widevine-license/v1/audio/license",
            pageUrl = "https://open.spotify.com/",
            resourceType = ResourceType.XHR
        )
        assertFalse(drmDecision.blocked)

        val audioDecision = shields.evaluateRequest(
            url = "https://audio-fa.scdn.co/audio/track123.mp4",
            pageUrl = "https://open.spotify.com/",
            resourceType = ResourceType.MEDIA
        )
        assertFalse(audioDecision.blocked)
    }

    @Test
    fun `disabling shields allows previously blocked request`() {
        val listManager = FilterListManager(context = null)
        val shields = BraveShieldsManager(listManager)
        shields.initialize()

        shields.setEnabled(false)
        val decision = shields.evaluateRequest(
            url = "https://doubleclick.net/ads/banner.js",
            pageUrl = "https://open.spotify.com/",
            resourceType = ResourceType.SCRIPT
        )
        assertFalse(decision.blocked)
        assertEquals(0L, shields.stats.value.blockedCount)
        assertEquals(1L, shields.stats.value.allowedCount)
    }

    @Test
    fun `generates cosmetic css for spotify ad slots`() {
        val listManager = FilterListManager(context = null)
        val shields = BraveShieldsManager(listManager)
        shields.initialize()

        val css = shields.getCosmeticCss("https://open.spotify.com/playlist/123")
        assertTrue(css.contains("[data-testid=\"ad-slot\"]"))
        assertTrue(css.contains("display: none !important"))
    }
}
