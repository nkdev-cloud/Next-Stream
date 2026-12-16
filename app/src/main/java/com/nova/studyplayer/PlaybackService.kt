package com.nova.studyplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock

/** Links the service and the activity without bindings. */
object PlaybackBus {
    var service: PlaybackService? = null
    var listener: ((String) -> Unit)? = null   // "PREV", "NEXT", "TOGGLE"
}

/** Foreground service + media notification (prev / play-pause / next) for background playback. */
class PlaybackService : Service() {

    private var session: MediaSession? = null
    private var title = "Playing"
    private var playing = true
    private var videoId: String? = null
    private var art: Bitmap? = null
    private var positionMs = PlaybackState.PLAYBACK_POSITION_UNKNOWN
    private var durationMs = 0L
    private var speed = 1f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        PlaybackBus.service = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "NextStream").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { PlaybackBus.listener?.invoke("TOGGLE") }
                override fun onPause() { PlaybackBus.listener?.invoke("TOGGLE") }
                override fun onSkipToNext() { PlaybackBus.listener?.invoke("NEXT") }
                override fun onSkipToPrevious() { PlaybackBus.listener?.invoke("PREV") }
                override fun onSeekTo(pos: Long) {
                    positionMs = pos
                    pushState()
                    PlaybackBus.listener?.invoke("SEEK:$pos")
                }
                override fun onCustomAction(action: String, extras: Bundle?) {
                    PlaybackBus.listener?.invoke(action)
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (val a = intent?.action) {
            "PREV", "NEXT", "TOGGLE", "REW10", "FWD10" -> PlaybackBus.listener?.invoke(a)
            else -> {
                intent?.getStringExtra("title")?.let { title = it }
                intent?.getStringExtra("vid")?.let { loadArt(it) }
            }
        }
        show()
        return START_NOT_STICKY
    }

    fun update(newTitle: String, isPlaying: Boolean, id: String?, posSec: Double, durSec: Double, spd: Float) {
        title = newTitle
        playing = isPlaying
        speed = spd
        positionMs = if (posSec >= 0) (posSec * 1000).toLong() else PlaybackState.PLAYBACK_POSITION_UNKNOWN
        durationMs = if (durSec > 0) (durSec * 1000).toLong() else 0L
        if (id != null) loadArt(id)
        show()
    }

    /** Cheap progress refresh for the notification's seek bar. */
    fun progress(posSec: Double, durSec: Double, spd: Float) {
        speed = spd
        positionMs = (posSec * 1000).toLong()
        val d = if (durSec > 0) (durSec * 1000).toLong() else 0L
        if (kotlin.math.abs(d - durationMs) > 1000) {
            durationMs = d
            show()
        } else {
            pushState()
        }
    }

    private fun pushState() {
        val s = session ?: return
        val acts = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(acts)
                .addCustomAction(
                    PlaybackState.CustomAction.Builder("REW10", "Back 10 sec", R.drawable.ic_rew10).build()
                )
                .addCustomAction(
                    PlaybackState.CustomAction.Builder("FWD10", "Forward 10 sec", R.drawable.ic_fwd10).build()
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    positionMs, if (playing) speed else 0f, SystemClock.elapsedRealtime()
                )
                .build()
        )
    }

    /** Fetch the thumbnail for the notification; falls back to the app logo if there is none. */
    private fun loadArt(id: String) {
        if (id == videoId) return
        videoId = id
        art = null
        ThumbLoader.loadBitmap(this, id) { b ->
            if (videoId != id || session == null) return@loadBitmap
            art = b ?: BitmapFactory.decodeResource(resources, R.drawable.nova_logo)
            show()
        }
    }

    private fun action(icon: Int, label: String, act: String, code: Int): Notification.Action {
        val pi = PendingIntent.getService(
            this, code, Intent(this, PlaybackService::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build()
    }

    private fun show() {
        val s = session ?: return
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Next Stream")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (durationMs > 0) durationMs else -1L)
                .apply {
                    art?.let {
                        putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
                        putBitmap(MediaMetadata.METADATA_KEY_ART, it)
                    }
                }
                .build()
        )
        pushState()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText("Next Stream")
            .setLargeIcon(art)
            .setContentIntent(open)
            .setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(R.drawable.ic_rew10, "Back 10 sec", "REW10", 4))
            .addAction(action(R.drawable.ic_prev, "Previous", "PREV", 1))
            .addAction(
                if (playing) action(R.drawable.ic_pause, "Pause", "TOGGLE", 2)
                else action(R.drawable.ic_play, "Play", "TOGGLE", 2)
            )
            .addAction(action(R.drawable.ic_next, "Next", "NEXT", 3))
            .addAction(action(R.drawable.ic_fwd10, "Forward 10 sec", "FWD10", 5))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(s.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(1, n)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        PlaybackBus.service = null
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "nova_playback"
    }
}
