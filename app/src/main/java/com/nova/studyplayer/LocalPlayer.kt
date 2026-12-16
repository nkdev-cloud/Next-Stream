package com.nova.studyplayer

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView

/**
 * Plays a local video/audio file (content:// uri) with MediaPlayer.
 * The MediaPlayer is only detached from the surface (never released) when the app goes to the
 * background, so audio keeps playing with the screen off / app minimised.
 */
class LocalPlayer(
    private val ctx: Context,
    private val box: View,
    private val surface: SurfaceView,
    private val audioIcon: View,
    private val controls: View,
    private val btnPlay: ImageButton,
    private val btnBack: View,
    private val btnFwd: View,
    private val skipL: TextView,
    private val skipR: TextView,
    private val seek: SeekBar,
    private val tvTime: TextView,
    private val onState: (Int) -> Unit,              // 0 ended, 1 playing, 2 paused
    private val onTime: (Double, Double) -> Unit,    // seconds
    private val onError: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    private var prepared = false
    private var holder: SurfaceHolder? = null
    private var speed = 1f
    private var dragging = false
    private var vw = 0
    private var vh = 0

    val isActive: Boolean get() = mp != null
    val isPlaying: Boolean get() = prepared && (mp?.isPlaying == true)

    private val hideControls = Runnable { if (isPlaying && !dragging && vw > 0) controls.visibility = View.GONE }
    private val hideSkipL = Runnable { skipL.visibility = View.GONE }
    private val hideSkipR = Runnable { skipR.visibility = View.GONE }

    private fun showControls() {
        controls.visibility = View.VISIBLE
        main.removeCallbacks(hideControls)
        main.postDelayed(hideControls, 3000)
    }

    fun seekToMs(ms: Long) {
        val p = mp ?: return
        if (!prepared) return
        try {
            p.seekTo(ms.coerceIn(0L, maxOf(p.duration - 500L, 0L)), MediaPlayer.SEEK_CLOSEST)
        } catch (e: Exception) {
            // ignore
        }
    }

    fun seekBy(deltaMs: Int) {
        val p = mp ?: return
        if (!prepared) return
        try {
            val target = (p.currentPosition + deltaMs).coerceIn(0, maxOf(p.duration - 500, 0))
            p.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
            seek.progress = target
            tvTime.text = "${fmtTime(target / 1000)} / ${fmtTime(p.duration / 1000)}"
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun flashSkip(forward: Boolean) {
        val v = if (forward) skipR else skipL
        val r = if (forward) hideSkipR else hideSkipL
        v.visibility = View.VISIBLE
        main.removeCallbacks(r)
        main.postDelayed(r, 600)
    }

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (controls.visibility == View.VISIBLE) {
                main.removeCallbacks(hideControls)
                controls.visibility = View.GONE
            } else {
                showControls()
            }
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val third = box.width / 3f
            when {
                e.x < third -> { seekBy(-10_000); flashSkip(false) }
                e.x > third * 2 -> { seekBy(10_000); flashSkip(true) }
                else -> { if (isPlaying) pause() else resume() }
            }
            return true
        }
    })

    private val ticker = object : Runnable {
        override fun run() {
            val p = mp ?: return
            if (prepared) {
                try {
                    val pos = p.currentPosition
                    val dur = p.duration
                    if (!dragging) {
                        seek.max = maxOf(dur, 1)
                        seek.progress = pos
                        tvTime.text = "${fmtTime(pos / 1000)} / ${fmtTime(dur / 1000)}"
                    }
                    if (p.isPlaying) onTime(pos / 1000.0, dur / 1000.0)
                    updatePlayIcon()
                } catch (e: Exception) {
                    // player in a bad state, ignore this tick
                }
            }
            main.postDelayed(this, 500)
        }
    }

    init {
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                holder = h
                try { mp?.setDisplay(h) } catch (e: Exception) { }
            }

            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}

            override fun surfaceDestroyed(h: SurfaceHolder) {
                holder = null
                try { mp?.setDisplay(null) } catch (e: Exception) { }
            }
        })
        box.setOnTouchListener { _, e -> gestures.onTouchEvent(e) }
        btnBack.setOnClickListener { seekBy(-10_000); showControls() }
        btnFwd.setOnClickListener { seekBy(10_000); showControls() }
        box.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        btnPlay.setOnClickListener { if (isPlaying) pause() else resume(); showControls() }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) tvTime.text = "${fmtTime(value / 1000)} / ${fmtTime(s.max / 1000)}"
            }

            override fun onStartTrackingTouch(s: SeekBar) {
                dragging = true
                main.removeCallbacks(hideControls)
            }

            override fun onStopTrackingTouch(s: SeekBar) {
                dragging = false
                showControls()
                if (prepared) try { mp?.seekTo(s.progress.toLong(), MediaPlayer.SEEK_CLOSEST) } catch (e: Exception) { }
            }
        })
    }

    fun load(uri: String, startSec: Int) {
        releasePlayer()
        box.visibility = View.VISIBLE
        showControls()
        audioIcon.visibility = View.GONE
        surface.visibility = View.INVISIBLE
        seek.progress = 0
        tvTime.text = "0:00 / 0:00"
        updatePlayIcon()
        val p = MediaPlayer()
        mp = p
        prepared = false
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            p.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(ctx, Uri.parse(uri))
            holder?.let { p.setDisplay(it) }
            p.setOnPreparedListener {
                if (p !== mp) return@setOnPreparedListener
                prepared = true
                vw = p.videoWidth
                vh = p.videoHeight
                updateVisualMode()
                if (startSec > 0) p.seekTo(startSec * 1000L, MediaPlayer.SEEK_CLOSEST)
                p.start()
                applySpeed()
                onState(1)
                updatePlayIcon()
            }
            p.setOnVideoSizeChangedListener { _, w, h ->
                if (p !== mp) return@setOnVideoSizeChangedListener
                vw = w
                vh = h
                updateVisualMode()
            }
            p.setOnCompletionListener {
                if (p !== mp) return@setOnCompletionListener
                updatePlayIcon()
                onState(0)
            }
            p.setOnErrorListener { _, _, _ ->
                if (p === mp) {
                    releasePlayer()
                    box.visibility = View.GONE
                    onError()
                }
                true
            }
            p.prepareAsync()
            main.removeCallbacks(ticker)
            main.post(ticker)
        } catch (e: Exception) {
            releasePlayer()
            box.visibility = View.GONE
            onError()
        }
    }

    fun pause() {
        val p = mp ?: return
        if (prepared && p.isPlaying) {
            p.pause()
            updatePlayIcon()
            onState(2)
        }
    }

    fun resume() {
        val p = mp ?: return
        if (prepared && !p.isPlaying) {
            p.start()
            applySpeed()
            updatePlayIcon()
            onState(1)
        }
    }

    fun setSpeed(s: Float) {
        speed = s
        if (isPlaying) applySpeed()
    }

    /** Stop and hide (used when switching back to a YouTube video). */
    fun stop() {
        releasePlayer()
        box.visibility = View.GONE
    }

    fun destroy() {
        releasePlayer()
    }

    private fun applySpeed() {
        try {
            val p = mp ?: return
            p.playbackParams = p.playbackParams.setSpeed(speed)
        } catch (e: Exception) {
            // speed not supported for this file
        }
    }

    private fun releasePlayer() {
        main.removeCallbacks(ticker)
        main.removeCallbacks(hideControls)
        val p = mp
        mp = null
        prepared = false
        vw = 0
        vh = 0
        try { p?.release() } catch (e: Exception) { }
    }

    private fun updatePlayIcon() {
        btnPlay.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun updateVisualMode() {
        val hasVideo = vw > 0 && vh > 0
        surface.visibility = if (hasVideo) View.VISIBLE else View.INVISIBLE
        audioIcon.visibility = if (hasVideo) View.GONE else View.VISIBLE
        fit()
    }

    /** Fit the video inside the box keeping its aspect ratio. */
    private fun fit() {
        if (vw <= 0 || vh <= 0) return
        val bw = box.width
        val bh = box.height
        if (bw <= 0 || bh <= 0) return
        val scale = minOf(bw.toFloat() / vw, bh.toFloat() / vh)
        val w = (vw * scale).toInt()
        val h = (vh * scale).toInt()
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            lp.gravity = android.view.Gravity.CENTER
            surface.layoutParams = lp
        }
    }
}
