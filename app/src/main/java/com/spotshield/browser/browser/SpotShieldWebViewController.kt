package com.spotshield.browser.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.spotshield.browser.logging.ActivityLogStore
import com.spotshield.browser.logging.LogCategory
import com.spotshield.browser.shields.BraveShieldsManager
import com.spotshield.browser.shields.NativeBrowserBridge
import com.spotshield.browser.shields.ResourceType
import com.spotshield.browser.watchdog.BackgroundPlaybackWatchdog
import com.spotshield.browser.watchdog.BrowserTabLifecycle
import com.spotshield.browser.watchdog.PlaybackEvent
import com.spotshield.browser.watchdog.RecoveryActionExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Configures and controls the Chromium-backed Android WebView for Spotify Web Player
 * with Widevine DRM, Brave Shields interception, cosmetic filtering, and JS playback bridge.
 */
class SpotShieldWebViewController(
    private val shieldsManager: BraveShieldsManager,
    private val watchdog: BackgroundPlaybackWatchdog,
    private val logStore: ActivityLogStore,
    private val scope: CoroutineScope,
    private val onLoadingChanged: (Boolean) -> Unit
) : RecoveryActionExecutor {

    private var webView: WebView? = null
    @Volatile private var currentPageUrl: String = SPOTIFY_URL

    @SuppressLint("SetJavaScriptEnabled")
    fun attach(view: WebView) {
        webView = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // Desktop-compatible Chrome UA helps Spotify Web Player expose full playback controls
            userAgentString = userAgentString.replace("; wv", "")
        }

        view.addJavascriptInterface(PlaybackJsBridge(), "SpotShieldBridge")

        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                request ?: return
                val origin = request.origin
                val isSpotifyHttps = origin?.scheme == "https" &&
                    (origin.host == "open.spotify.com" || origin.host?.endsWith(".spotify.com") == true)
                if (!isSpotifyHttps) {
                    request.deny()
                    return
                }
                // Grant Widevine EME / Protected Media ID only for HTTPS Spotify origins
                val allowed = request.resources.filter {
                    it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }.toTypedArray()
                if (allowed.isNotEmpty()) {
                    request.grant(allowed)
                } else {
                    request.deny()
                }
            }
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return true
                // Block non-HTTPS schemes (http, file, javascript, intent, etc.)
                if (uri.scheme?.lowercase() != "https") return true
                return !isAllowedNavigationHost(uri.host)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                currentPageUrl = url ?: SPOTIFY_URL
                onLoadingChanged(true)
                if (isSpotifyPlayerUrl(currentPageUrl)) {
                    injectMediaSessionHook(view)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                currentPageUrl = url ?: SPOTIFY_URL
                onLoadingChanged(false)
                if (isSpotifyPlayerUrl(currentPageUrl)) {
                    injectMediaSessionHook(view)
                    injectCosmeticCss(view, currentPageUrl)
                    injectPlaybackObserverScript(view)
                }
                if (NativeBrowserBridge.isCppNativeAvailable) {
                    NativeBrowserBridge.nativeLogLifecycleEvent("PageFinished")
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null
                val resType = guessResourceType(reqUrl, request.requestHeaders["Accept"])
                val decision = shieldsManager.evaluateRequest(reqUrl, currentPageUrl, resType)
                if (decision.blocked) {
                    val mime = decision.replacementMime ?: "text/plain"
                    val body = decision.replacementBody ?: ""
                    return WebResourceResponse(
                        mime,
                        "utf-8",
                        ByteArrayInputStream(body.toByteArray())
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                scope.launch {
                    watchdog.onEvent(
                        PlaybackEvent.TabLifecycleChanged(BrowserTabLifecycle.RENDERER_GONE),
                        scope
                    )
                }
                logStore.add(
                    LogCategory.BROWSER_LIFECYCLE,
                    watchdog.stats.value.state.name,
                    "WebView renderer process crashed/killed (didCrash=${detail?.didCrash()})"
                )
                return true
            }
        }

        if (view.url.isNullOrBlank()) {
            view.loadUrl(SPOTIFY_URL)
        }
    }

    fun reload() {
        webView?.reload()
    }

    fun onForeground() {
        webView?.onResume()
        scope.launch {
            watchdog.onEvent(PlaybackEvent.BrowserVisibilityChanged(true), scope)
            watchdog.onEvent(PlaybackEvent.TabLifecycleChanged(BrowserTabLifecycle.FOREGROUND_ACTIVE), scope)
        }
    }

    fun onBackground() {
        // Do NOT call webView.onPause() or pauseTimers() — that would freeze Spotify playback!
        scope.launch {
            watchdog.onEvent(PlaybackEvent.BrowserVisibilityChanged(false), scope)
            watchdog.onEvent(PlaybackEvent.TabLifecycleChanged(BrowserTabLifecycle.BACKGROUND_ACTIVE), scope)
        }
    }

    fun sendPlayCommand() {
        evalJs(
            """
            (function() {
                if (window.__spotShieldHandlers && typeof window.__spotShieldHandlers.play === 'function') {
                    window.__spotShieldHandlers.play();
                    return;
                }
                var btn = document.querySelector('[data-testid="control-button-playpause"], [data-testid="play-button"], button[aria-label="Play"]');
                if (btn) {
                    var lbl = (btn.getAttribute('aria-label') || '').toLowerCase();
                    if (lbl.indexOf('pause') === -1) { btn.click(); return; }
                }
                var els = document.querySelectorAll('audio, video');
                for (var i = 0; i < els.length; i++) {
                    if (els[i].paused) els[i].play().catch(function(){});
                }
            })();
            """.trimIndent()
        )
    }

    fun sendPauseCommand() {
        evalJs(
            """
            (function() {
                if (window.__spotShieldHandlers && typeof window.__spotShieldHandlers.pause === 'function') {
                    window.__spotShieldHandlers.pause();
                    return;
                }
                var btn = document.querySelector('[data-testid="control-button-playpause"], button[aria-label="Pause"]');
                if (btn) {
                    var lbl = (btn.getAttribute('aria-label') || '').toLowerCase();
                    if (lbl.indexOf('pause') !== -1) { btn.click(); return; }
                }
                var els = document.querySelectorAll('audio, video');
                for (var i = 0; i < els.length; i++) {
                    if (!els[i].paused) els[i].pause();
                }
            })();
            """.trimIndent()
        )
    }

    fun sendNextCommand() {
        evalJs(
            """
            (function() {
                if (window.__spotShieldHandlers && typeof window.__spotShieldHandlers.nexttrack === 'function') {
                    window.__spotShieldHandlers.nexttrack();
                    return;
                }
                var btn = document.querySelector('[data-testid="control-button-skip-forward"], button[aria-label*="Next"], button[aria-label*="next"]');
                if (btn) btn.click();
            })();
            """.trimIndent()
        )
    }

    fun sendPreviousCommand() {
        evalJs(
            """
            (function() {
                if (window.__spotShieldHandlers && typeof window.__spotShieldHandlers.previoustrack === 'function') {
                    window.__spotShieldHandlers.previoustrack();
                    return;
                }
                var btn = document.querySelector('[data-testid="control-button-skip-back"], button[aria-label*="Previous"], button[aria-label*="previous"]');
                if (btn) btn.click();
            })();
            """.trimIndent()
        )
    }

    fun seekTo(positionMs: Long) {
        val sec = positionMs / 1000.0
        evalJs(
            """
            (function() {
                var els = document.querySelectorAll('audio, video');
                for (var i = 0; i < els.length; i++) {
                    if (isFinite(els[i].duration) && els[i].duration > 0) {
                        els[i].currentTime = $sec;
                    }
                }
            })();
            """.trimIndent()
        )
    }

    override suspend fun attemptMediaSessionResume(): Boolean = suspendCoroutine { cont ->
        scope.launch(Dispatchers.Main) {
            val view = webView
            if (view == null) {
                cont.resume(false)
                return@launch
            }
            view.evaluateJavascript(
                """
                (function() {
                    var els = document.querySelectorAll('audio, video');
                    for (var i = 0; i < els.length; i++) {
                        if (els[i].paused && els[i].readyState >= 2) {
                            els[i].play().catch(function(){});
                            return true;
                        }
                    }
                    return false;
                })();
                """.trimIndent()
            ) { result ->
                cont.resume(result == "true")
            }
        }
    }

    override suspend fun attemptBrowserLevelResume(): Boolean = suspendCoroutine { cont ->
        scope.launch(Dispatchers.Main) {
            val view = webView
            if (view == null) {
                cont.resume(false)
                return@launch
            }
            view.evaluateJavascript(
                """
                (function() {
                    var btn = document.querySelector('[data-testid="control-button-playpause"]');
                    if (btn) {
                        var label = (btn.getAttribute('aria-label') || '').toLowerCase();
                        if (label.indexOf('play') !== -1) {
                            btn.click();
                            return true;
                        }
                    }
                    return false;
                })();
                """.trimIndent()
            ) { result ->
                cont.resume(result == "true")
            }
        }
    }

    override fun currentPlaybackPositionMs(): Long = watchdog.snapshot.value.positionMs
    override fun isCurrentlyPlaying(): Boolean = watchdog.snapshot.value.isPlayerPlaying

    private fun injectCosmeticCss(view: WebView?, url: String) {
        val css = shieldsManager.getCosmeticCss(url)
        if (css.isBlank() || view == null) return
        val quotedCss = org.json.JSONObject.quote(css)
        view.evaluateJavascript(
            """
            (function() {
                var s = document.getElementById('spotshield-cosmetic');
                if (!s) {
                    s = document.createElement('style');
                    s.id = 'spotshield-cosmetic';
                    document.head.appendChild(s);
                }
                s.textContent = $quotedCss;
            })();
            """.trimIndent(),
            null
        )
    }

    private fun injectMediaSessionHook(view: WebView?) {
        view?.evaluateJavascript(
            """
            (function() {
                if (window.__spotShieldMsHooked || !navigator.mediaSession) return;
                window.__spotShieldMsHooked = true;
                window.__spotShieldHandlers = window.__spotShieldHandlers || {};
                window.__spotShieldLastMeta = window.__spotShieldLastMeta || null;

                var origSetHandler = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
                navigator.mediaSession.setActionHandler = function(action, handler) {
                    if (typeof handler === 'function') {
                        window.__spotShieldHandlers[action] = handler;
                    } else {
                        delete window.__spotShieldHandlers[action];
                    }
                    return origSetHandler(action, handler);
                };

                try {
                    var proto = Object.getPrototypeOf(navigator.mediaSession);
                    var desc = Object.getOwnPropertyDescriptor(proto, 'metadata');
                    if (desc && desc.set && desc.get) {
                        Object.defineProperty(navigator.mediaSession, 'metadata', {
                            configurable: true,
                            get: function() { return desc.get.call(navigator.mediaSession); },
                            set: function(val) {
                                if (val) {
                                    window.__spotShieldLastMeta = {
                                        title: val.title || '',
                                        artist: val.artist || '',
                                        album: val.album || '',
                                        art: (val.artwork && val.artwork.length > 0) ? (val.artwork[0].src || '') : ''
                                    };
                                }
                                desc.set.call(navigator.mediaSession, val);
                            }
                        });
                    }
                } catch (e) {}
            })();
            """.trimIndent(),
            null
        )
    }

    private fun injectPlaybackObserverScript(view: WebView?) {
        view?.evaluateJavascript(
            """
            (function() {
                if (window.__spotShieldHooked) return;
                window.__spotShieldHooked = true;
                function parseTimeMs(str) {
                    if (!str) return 0;
                    var parts = str.trim().split(':').map(Number);
                    if (parts.some(isNaN)) return 0;
                    if (parts.length === 2) return (parts[0] * 60 + parts[1]) * 1000;
                    if (parts.length === 3) return (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000;
                    return 0;
                }
                setInterval(function() {
                    try {
                        var hookedMeta = window.__spotShieldLastMeta;
                        var meta = navigator.mediaSession && navigator.mediaSession.metadata;
                        var title = (hookedMeta && hookedMeta.title) || (meta && meta.title) || '';
                        var artist = (hookedMeta && hookedMeta.artist) || (meta && meta.artist) || '';
                        var artUrl = (hookedMeta && hookedMeta.art) || ((meta && meta.artwork && meta.artwork.length > 0) ? (meta.artwork[0].src || '') : '');

                        if (!title) {
                            var titleEl = document.querySelector('[data-testid="context-item-info-title"] a, [data-testid="context-item-info-title"], [data-testid="now-playing-widget"] a[href*="/track/"], [data-testid="context-item-link"]');
                            if (titleEl) title = (titleEl.textContent || '').trim();
                        }
                        if (!artist) {
                            var artistEls = document.querySelectorAll('[data-testid="context-item-info-subtitles"] a, [data-testid="now-playing-widget"] a[href*="/artist/"]');
                            if (artistEls && artistEls.length > 0) {
                                artist = Array.prototype.map.call(artistEls, function(el) { return (el.textContent || '').trim(); }).filter(Boolean).join(', ');
                            } else {
                                var subEl = document.querySelector('[data-testid="context-item-info-subtitles"]');
                                if (subEl) artist = (subEl.textContent || '').trim();
                            }
                        }
                        if (!title && document.title) {
                            var cleanDocTitle = document.title.replace(/\s*\|\s*Spotify.*$/i, '').trim();
                            if (cleanDocTitle && cleanDocTitle.toLowerCase().indexOf('spotify') !== 0) {
                                var sep = cleanDocTitle.indexOf(' • ') !== -1 ? ' • ' : (cleanDocTitle.indexOf(' - ') !== -1 ? ' - ' : null);
                                if (sep) {
                                    var parts = cleanDocTitle.split(sep);
                                    title = (parts[0] || '').trim();
                                    if (!artist && parts.length > 1) artist = parts.slice(1).join(sep).trim();
                                }
                            }
                        }
                        if (!artUrl) {
                            var artEl = document.querySelector('[data-testid="cover-art-image"], [data-testid="now-playing-widget"] img');
                            if (artEl && artEl.src) artUrl = artEl.src;
                        }

                        var media = document.querySelector('audio, video');
                        var playBtn = document.querySelector('[data-testid="control-button-playpause"]');
                        var btnLabel = playBtn ? ((playBtn.getAttribute('aria-label') || '').toLowerCase()) : '';
                        var playing = (navigator.mediaSession && navigator.mediaSession.playbackState === 'playing')
                            || (media && !media.paused && !media.ended)
                            || (btnLabel.indexOf('pause') !== -1);

                        var pos = (media && media.currentTime) ? Math.floor(media.currentTime * 1000) : 0;
                        var dur = (media && isFinite(media.duration) && media.duration > 0) ? Math.floor(media.duration * 1000) : 0;
                        if (pos === 0) {
                            var posEl = document.querySelector('[data-testid="playback-position"]');
                            if (posEl) pos = parseTimeMs(posEl.textContent);
                        }
                        if (dur === 0) {
                            var durEl = document.querySelector('[data-testid="playback-duration"]');
                            if (durEl) dur = parseTimeMs(durEl.textContent);
                        }

                        var buffering = media ? (media.readyState < 3 && !media.paused) : false;
                        if (window.SpotShieldBridge) {
                            window.SpotShieldBridge.onPlaybackState(title, artist, artUrl, pos, dur, !!playing, !!buffering);
                        }
                    } catch (e) {}
                }, 1500);
            })();
            """.trimIndent(),
            null
        )
    }

    private fun evalJs(script: String) {
        webView?.post { webView?.evaluateJavascript(script, null) }
    }

    private fun guessResourceType(url: String, accept: String?): ResourceType {
        val u = url.lowercase()
        return when {
            u.endsWith(".js") || accept?.contains("javascript") == true -> ResourceType.SCRIPT
            u.endsWith(".css") || accept?.contains("text/css") == true -> ResourceType.STYLESHEET
            u.endsWith(".png") || u.endsWith(".jpg") || u.endsWith(".webp") || u.endsWith(".svg") -> ResourceType.IMAGE
            u.endsWith(".mp4") || u.endsWith(".m4a") || u.endsWith(".webm") || u.endsWith(".ogg") -> ResourceType.MEDIA
            accept?.contains("application/json") == true -> ResourceType.XHR
            else -> ResourceType.OTHER
        }
    }

    private fun isSpotifyPlayerUrl(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.host?.lowercase() == "open.spotify.com"
    }

    private fun isAllowedNavigationHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "spotify.com" || h.endsWith(".spotify.com") ||
            h == "accounts.google.com" || h == "appleid.apple.com" ||
            h == "facebook.com" || h.endsWith(".facebook.com") ||
            h == "scdn.co" || h.endsWith(".scdn.co")
    }

    inner class PlaybackJsBridge {
        @JavascriptInterface
        fun onPlaybackState(
            title: String,
            artist: String,
            albumArtUrl: String,
            positionMs: Long,
            durationMs: Long,
            isPlaying: Boolean,
            isBuffering: Boolean
        ) {
            if (!isSpotifyPlayerUrl(currentPageUrl)) return
            val safeArtUrl = if (albumArtUrl.startsWith("https://")) albumArtUrl else ""
            scope.launch {
                if (title.isNotBlank()) {
                    watchdog.onEvent(
                        PlaybackEvent.TrackChanged(title, artist, durationMs, safeArtUrl),
                        scope
                    )
                }
                watchdog.onEvent(
                    PlaybackEvent.ProgressUpdated(positionMs, durationMs, isPlaying, isBuffering),
                    scope
                )
            }
        }
    }

    companion object {
        const val SPOTIFY_URL = "https://open.spotify.com"
    }
}
