package com.spotshield.browser.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.spotshield.browser.MainActivity
import com.spotshield.browser.R
import com.spotshield.browser.SpotShieldApplication
import com.spotshield.browser.watchdog.AudioFocusState
import com.spotshield.browser.watchdog.PlaybackEvent
import com.spotshield.browser.watchdog.PlaybackSnapshot
import com.spotshield.browser.watchdog.WatchdogPlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground Media Service preserving active playback session, MediaSessionCompat
 * lock-screen/notification/Bluetooth controls, AudioFocus, network, and screen-state events.
 */
class SpotShieldMediaService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): SpotShieldMediaService = this@SpotShieldMediaService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private lateinit var connectivityManager: ConnectivityManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var cachedArtUrl: String = ""
    private var cachedArtBitmap: Bitmap? = null
    private var lastNotificationKey: String = ""

    var onMediaCommand: ((MediaCommand) -> Unit)? = null

    enum class MediaCommand {
        PLAY, PAUSE, NEXT, PREVIOUS
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val state = when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> AudioFocusState.GAINED
            AudioManager.AUDIOFOCUS_LOSS -> AudioFocusState.PERMANENT_LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> AudioFocusState.TRANSIENT_LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> AudioFocusState.DUCKED
            else -> AudioFocusState.NONE
        }
        val app = application as SpotShieldApplication
        serviceScope.launch {
            app.watchdog.onEvent(PlaybackEvent.AudioFocusChanged(state), serviceScope)
        }
    }

    private val noisyAndScreenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val app = application as SpotShieldApplication
            when (intent?.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    onMediaCommand?.invoke(MediaCommand.PAUSE)
                    serviceScope.launch {
                        app.watchdog.onEvent(PlaybackEvent.UserPause(), serviceScope)
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    serviceScope.launch {
                        app.watchdog.onEvent(PlaybackEvent.ScreenStateChanged(false), serviceScope)
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    serviceScope.launch {
                        app.watchdog.onEvent(PlaybackEvent.ScreenStateChanged(true), serviceScope)
                    }
                }
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val app = application as SpotShieldApplication
            serviceScope.launch {
                app.watchdog.onEvent(PlaybackEvent.NetworkChanged(true), serviceScope)
            }
        }

        override fun onLost(network: Network) {
            val app = application as SpotShieldApplication
            serviceScope.launch {
                app.watchdog.onEvent(PlaybackEvent.NetworkChanged(false), serviceScope)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SpotShield::PlaybackWakeLock").apply {
            setReferenceCounted(false)
        }

        mediaSession = MediaSessionCompat(this, "SpotShieldMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    requestAudioFocus()
                    val app = application as SpotShieldApplication
                    app.webViewController.sendPlayCommand()
                    onMediaCommand?.invoke(MediaCommand.PLAY)
                    serviceScope.launch {
                        app.watchdog.onEvent(PlaybackEvent.UserPlay(), serviceScope)
                    }
                }

                override fun onPause() {
                    val app = application as SpotShieldApplication
                    app.webViewController.sendPauseCommand()
                    onMediaCommand?.invoke(MediaCommand.PAUSE)
                    serviceScope.launch {
                        app.watchdog.onEvent(PlaybackEvent.UserPause(), serviceScope)
                    }
                }

                override fun onSkipToNext() {
                    val app = application as SpotShieldApplication
                    app.webViewController.sendNextCommand()
                    onMediaCommand?.invoke(MediaCommand.NEXT)
                }

                override fun onSkipToPrevious() {
                    val app = application as SpotShieldApplication
                    app.webViewController.sendPreviousCommand()
                    onMediaCommand?.invoke(MediaCommand.PREVIOUS)
                }

                override fun onSeekTo(pos: Long) {
                    val app = application as SpotShieldApplication
                    app.webViewController.seekTo(pos)
                }
            })
            isActive = true
        }

        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(noisyAndScreenReceiver, filter)
        connectivityManager.registerDefaultNetworkCallback(networkCallback)

        val app = application as SpotShieldApplication
        serviceScope.launch {
            app.watchdog.onEvent(PlaybackEvent.MediaSessionStateChanged(true), serviceScope)
            app.watchdog.snapshot.collectLatest { snap ->
                updateMediaSessionAndNotification(snap, app.watchdog.stats.value.state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        val app = application as SpotShieldApplication
        startForeground(NOTIFICATION_ID, buildNotification(app.watchdog.snapshot.value, app.watchdog.stats.value.state))
        app.watchdog.startMonitoring(serviceScope)
        requestAudioFocus()
        if (wakeLock?.isHeld == false) {
            wakeLock?.acquire(60 * 60 * 1000L) // 1 hour safety cap, renewed while active
        }
        return START_STICKY
    }

    fun requestAudioFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        audioFocusRequest = req
        audioManager.requestAudioFocus(req)
    }

    private fun updateMediaSessionAndNotification(
        snapshot: PlaybackSnapshot,
        watchdogState: WatchdogPlaybackState
    ) {
        val stateCode = when (watchdogState) {
            WatchdogPlaybackState.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            WatchdogPlaybackState.BUFFERING, WatchdogPlaybackState.TRACK_TRANSITION -> PlaybackStateCompat.STATE_BUFFERING
            WatchdogPlaybackState.PAUSED_BY_USER, WatchdogPlaybackState.UNEXPECTED_STOP -> PlaybackStateCompat.STATE_PAUSED
            WatchdogPlaybackState.ERROR -> PlaybackStateCompat.STATE_ERROR
            else -> PlaybackStateCompat.STATE_NONE
        }

        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SEEK_TO

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(stateCode, snapshot.positionMs, 1.0f)
                .build()
        )

        val metaBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, snapshot.trackTitle.ifBlank { "SpotShield Player" })
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, snapshot.artistName.ifBlank { "Spotify Web Player" })
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, snapshot.durationMs)

        if (snapshot.albumArtUrl.isNotBlank() && snapshot.albumArtUrl != cachedArtUrl) {
            val targetUrl = snapshot.albumArtUrl
            val uri = android.net.Uri.parse(targetUrl)
            val host = uri.host?.lowercase().orEmpty()
            val allowedArtHost = uri.scheme == "https" &&
                (host.endsWith("scdn.co") || host.endsWith("spotifycdn.com") || host.endsWith("spotify.com"))
            if (allowedArtHost) {
                cachedArtUrl = targetUrl
                serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val bmp = runCatching {
                        val conn = (java.net.URL(targetUrl).openConnection() as java.net.HttpURLConnection).apply {
                            connectTimeout = 5_000
                            readTimeout = 5_000
                            instanceFollowRedirects = false
                        }
                        try {
                            if (conn.responseCode == java.net.HttpURLConnection.HTTP_OK) {
                                conn.inputStream.use { BitmapFactory.decodeStream(it) }
                            } else null
                        } finally {
                            conn.disconnect()
                        }
                    }.getOrNull()
                    if (bmp != null && cachedArtUrl == targetUrl) {
                        cachedArtBitmap = bmp
                        launch(kotlinx.coroutines.Dispatchers.Main) {
                            val app = application as SpotShieldApplication
                            updateMediaSessionAndNotification(app.watchdog.snapshot.value, app.watchdog.stats.value.state)
                        }
                    }
                }
            }
        }
        cachedArtBitmap?.let {
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
        }

        mediaSession.setMetadata(metaBuilder.build())

        val key = "${snapshot.trackTitle}|${snapshot.artistName}|${snapshot.isPlayerPlaying}|${watchdogState.name}|${cachedArtBitmap != null}"
        if (key != lastNotificationKey) {
            lastNotificationKey = key
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(snapshot, watchdogState))
        }
    }

    private fun buildNotification(
        snapshot: PlaybackSnapshot,
        watchdogState: WatchdogPlaybackState
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val playPauseAction = if (snapshot.isPlayerPlaying) {
            NotificationCompat.Action(
                android.R.drawable.ic_media_pause,
                "Pause",
                MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_PAUSE)
            )
        } else {
            NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Play",
                MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_PLAY)
            )
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(snapshot.trackTitle.ifBlank { "SpotShield Active" })
            .setContentText("${snapshot.artistName.ifBlank { "Spotify Web" }} • ${watchdogState.name}")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openIntent)
            .setOngoing(snapshot.isPlayerPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
                )
            )
            .addAction(playPauseAction)
            .addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_media_next,
                    "Next",
                    MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_SKIP_TO_NEXT)
                )
            )
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.media_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.media_channel_description)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(noisyAndScreenReceiver) }
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        if (wakeLock?.isHeld == true) wakeLock?.release()
        mediaSession.isActive = false
        mediaSession.release()
        serviceScope.cancel()
    }

    companion object {
        const val CHANNEL_ID = "spotshield_media_playback"
        const val NOTIFICATION_ID = 1001
    }
}
