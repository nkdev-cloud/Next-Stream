package com.nova.studyplayer

import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.net.Uri
import android.provider.OpenableColumns
import android.view.SurfaceView
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.SeekBar
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors
import kotlin.random.Random

class MainActivity : AppCompatActivity(), YtPlayer.Callback {

    private lateinit var store: Store
    private lateinit var yt: YtPlayer
    private lateinit var adapter: VideoAdapter
    private lateinit var touchHelper: ItemTouchHelper
    private lateinit var importer: PlaylistImporter

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var playerBox: FrameLayout
    private lateinit var placeholder: View
    private lateinit var placeholderText: TextView
    private lateinit var fullscreenBox: FrameLayout
    private lateinit var tvNow: TextView
    private lateinit var tvSub: TextView
    private lateinit var btnShuffle: ImageButton
    private lateinit var btnPrev: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnRepeat: ImageButton
    private lateinit var btnSpeed: TextView
    private lateinit var btnPlaylist: TextView
    private lateinit var btnMore: ImageButton
    private lateinit var progress: ProgressBar
    private lateinit var tvProgress: TextView
    private lateinit var rv: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var local: LocalPlayer
    private var localActive = false

    private val pickMedia = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) addLocalFiles(uris)
    }

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private val speeds = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    private var playingPl: Playlist? = null
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var errorStreak = 0
    private var lastSave = 0L
    private val history = ArrayDeque<String>()

    private val saveRunnable = Runnable { store.save() }

    private val current: Playlist
        get() {
            val found = store.playlists.firstOrNull { it.id == store.currentPlaylistId }
            if (found != null) return found
            val first = store.playlists.first()
            store.currentPlaylistId = first.id
            return first
        }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)

        root = findViewById(R.id.root)
        webView = findViewById(R.id.webView)
        playerBox = findViewById(R.id.playerBox)
        placeholder = findViewById(R.id.placeholder)
        placeholderText = findViewById(R.id.placeholderText)
        fullscreenBox = findViewById(R.id.fullscreenBox)
        tvNow = findViewById(R.id.tvNow)
        tvSub = findViewById(R.id.tvSub)
        btnShuffle = findViewById(R.id.btnShuffle)
        btnPrev = findViewById(R.id.btnPrev)
        btnNext = findViewById(R.id.btnNext)
        btnRepeat = findViewById(R.id.btnRepeat)
        btnSpeed = findViewById(R.id.btnSpeed)
        btnPlaylist = findViewById(R.id.btnPlaylist)
        btnMore = findViewById(R.id.btnMore)
        progress = findViewById(R.id.progress)
        tvProgress = findViewById(R.id.tvProgress)
        rv = findViewById(R.id.rv)
        tvEmpty = findViewById(R.id.tvEmpty)
        playerBox.post {
            minPlayerH = playerBox.width * 9 / 16
            setPlayerHeight(minPlayerH)
        }
        setupDragBar()

        adapter = VideoAdapter(
            onClick = { i -> current.videos.getOrNull(i)?.let { playVideo(it, current) } },
            onMenu = { i, anchor -> showItemMenu(i, anchor) },
            onDragStart = { holder -> touchHelper.startDrag(holder) },
            onMoved = { store.save() }
        )
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        touchHelper = ItemTouchHelper(object :
            ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled() = false

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                adapter.move(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                adapter.onMoved()
            }
        })
        touchHelper.attachToRecyclerView(rv)

        yt = YtPlayer(webView, this)
        yt.setup(chrome)
        importer = PlaylistImporter(this, root)
        local = LocalPlayer(
            this,
            findViewById(R.id.localBox),
            findViewById<SurfaceView>(R.id.localSurface),
            findViewById(R.id.localAudioIcon),
            findViewById(R.id.localControls),
            findViewById(R.id.localPlay),
            findViewById(R.id.localBack),
            findViewById(R.id.localFwd),
            findViewById(R.id.localSkipL),
            findViewById(R.id.localSkipR),
            findViewById<SeekBar>(R.id.localSeek),
            findViewById(R.id.localTime),
            onState = { st -> if (localActive) handleState(st) },
            onTime = { c, d -> if (localActive) handleTime(c, d) },
            onError = { if (localActive) handleLocalError() }
        )
        playingPl = current

        btnPrev.setOnClickListener { prev() }
        btnNext.setOnClickListener { next(false) }
        btnShuffle.setOnClickListener {
            store.shuffle = !store.shuffle
            history.clear()
            store.save()
            updateControls()
            toast(if (store.shuffle) "Shuffle on" else "Shuffle off")
        }
        btnRepeat.setOnClickListener {
            store.repeat = (store.repeat + 1) % 3
            store.save()
            updateControls()
            toast(
                when (store.repeat) {
                    1 -> "Repeat playlist"
                    2 -> "Repeat one video"
                    else -> "Repeat off"
                }
            )
        }
        btnSpeed.setOnClickListener {
            val i = speeds.indexOfFirst { it == store.speed }
            store.speed = speeds[(i + 1) % speeds.size]
            yt.setSpeed(store.speed)
            local.setSpeed(store.speed)
            store.save()
            updateControls()
        }
        btnPlaylist.setOnClickListener { showPlaylistPicker() }
        btnMore.setOnClickListener { showPlaylistMenu(it) }
        placeholder.setOnClickListener { resumeOrStart() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    chrome.onHideCustomView()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        PlaybackBus.listener = { cmd ->
            main.post {
                when (cmd) {
                    "PREV" -> prev()
                    "NEXT" -> next(false)
                    "TOGGLE" -> if (isPlaying) pauseCurrent() else resumeCurrent()
                    "REW10" -> seekByMs(-10_000)
                    "FWD10" -> seekByMs(10_000)
                    else -> if (cmd.startsWith("SEEK:")) seekToMs(cmd.removePrefix("SEEK:").toLongOrNull() ?: 0L)
                }
            }
        }

        updateControls()
        bindPlaylist()
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        store.save()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        pool.shutdownNow()
        store.save()
        PlaybackBus.listener = null
        stopPlaybackService()
        local.destroy()
        webView.destroy()
        super.onDestroy()
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val url = YtUtils.extractUrl(text) ?: return
        if (handleLink(url, null) != null) toast("That is not a YouTube link")
    }

    // ---------------------------------------------------------------- fullscreen

    private val chrome = object : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) {
                callback.onCustomViewHidden()
                return
            }
            customView = view
            customCb = callback
            fullscreenBox.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            fullscreenBox.visibility = View.VISIBLE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val c = WindowCompat.getInsetsController(window, window.decorView)
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        }

        override fun onHideCustomView() {
            customCb?.onCustomViewHidden()
            customCb = null
            fullscreenBox.removeAllViews()
            fullscreenBox.visibility = View.GONE
            customView = null
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // ---------------------------------------------------------------- player callbacks

    override fun onReady() {
        yt.setSpeed(store.speed)
    }

    override fun onState(state: Int) {
        if (!localActive) handleState(state)
    }

    private fun handleState(state: Int) {
        playerBox.keepScreenOn = state == 1 || state == 3
        when (state) {
            1 -> {
                errorStreak = 0
                isPlaying = true
                startPlaybackService()
                updateService()
            }
            2 -> {
                isPlaying = false
                updateService()
            }
            0 -> {
                playingVideo()?.let {
                    it.watched = true
                    it.position = 0
                    refreshItem(it)
                }
                updateProgress()
                store.save()
                next(true)
            }
        }
    }

    override fun onTime(current: Double, duration: Double) {
        if (!localActive) handleTime(current, duration)
    }

    private fun handleTime(current: Double, duration: Double) {
        val v = playingVideo() ?: return
        lastPosSec = current
        lastDurSec = duration
        val tNow = SystemClock.elapsedRealtime()
        if (tNow - lastNotifPush > 2000) {
            lastNotifPush = tNow
            PlaybackBus.service?.progress(current, duration, store.speed)
        }
        v.position = current.toInt()
        if (duration > 0 && current / duration > 0.92 && !v.watched) {
            v.watched = true
            refreshItem(v)
            updateProgress()
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastSave > 5000) {
            lastSave = now
            store.save()
        }
    }

    private fun handleLocalError() {
        errorStreak++
        val list = (playingPl ?: current).videos
        if (errorStreak <= list.size && list.size > 1) {
            toast("Can't play this file (moved or deleted?), skipping…")
            main.postDelayed({ next(true) }, 1200)
        } else {
            toast("Can't play this file (moved or deleted?)")
        }
    }

    override fun onError(code: Int) {
        if (localActive) return
        // 100 = removed/private, 101/150/153 = owner disabled embedding
        errorStreak++
        val list = (playingPl ?: current).videos
        if (errorStreak <= list.size && list.size > 1) {
            toast("This video can't be played here, skipping…")
            main.postDelayed({ next(true) }, 1200)
        } else {
            toast("This video can't be played inside the app")
        }
    }

    // ---------------------------------------------------------------- playback logic

    private fun playingVideo(): Video? =
        playingPl?.videos?.firstOrNull { it.id == store.currentVideoId }

    private fun playVideo(v: Video, pl: Playlist) {
        playingPl = pl
        store.currentVideoId = v.id
        placeholder.visibility = View.GONE
        val start = if (!v.watched && v.position > 5) v.position - 2 else 0
        lastPosSec = start.toDouble()
        lastDurSec = 0.0
        if (v.id.startsWith(LOCAL_PREFIX)) {
            if (!localActive) yt.pause()
            localActive = true
            webView.visibility = View.INVISIBLE
            local.load(v.id.removePrefix(LOCAL_PREFIX), start)
            local.setSpeed(store.speed)
        } else {
            if (localActive) {
                local.stop()
                localActive = false
                webView.visibility = View.VISIBLE
            }
            yt.load(v.id, start)
        }
        store.save()
        if (pl === current) {
            adapter.currentId = v.id
            adapter.notifyDataSetChanged()
            val idx = pl.videos.indexOf(v)
            if (idx >= 0) rv.scrollToPosition(idx)
        }
        updateNowPlaying()
    }

    private fun pauseCurrent() = if (localActive) local.pause() else yt.pause()

    private fun resumeCurrent() = if (localActive) local.resume() else yt.resume()

    private fun resumeOrStart() {
        val v = playingVideo() ?: current.videos.firstOrNull()
        if (v == null) showAddDialog() else playVideo(v, playingPl ?: current)
    }

    private fun next(auto: Boolean) {
        val pl = playingPl ?: current
        val list = pl.videos
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == store.currentVideoId }
        val target: Int = when {
            auto && store.repeat == 2 && idx >= 0 -> idx
            store.shuffle && list.size > 1 -> {
                var r: Int
                do {
                    r = Random.nextInt(list.size)
                } while (r == idx)
                r
            }
            idx + 1 < list.size -> idx + 1
            store.repeat == 1 || !auto -> 0
            else -> {
                toast("Playlist finished 🎉")
                return
            }
        }
        if (store.shuffle && idx >= 0 && target != idx) {
            history.addLast(list[idx].id)
            if (history.size > 100) history.removeFirst()
        }
        playVideo(list[target], pl)
    }

    private fun prev() {
        val pl = playingPl ?: current
        val list = pl.videos
        if (list.isEmpty()) return
        if (store.shuffle && history.isNotEmpty()) {
            val id = history.removeLast()
            list.firstOrNull { it.id == id }?.let { playVideo(it, pl); return }
        }
        val idx = list.indexOfFirst { it.id == store.currentVideoId }
        val target = if (idx > 0) idx - 1 else list.lastIndex
        playVideo(list[target], pl)
    }

    // ---------------------------------------------------------------- UI updates

    private fun bindPlaylist() {
        val pl = current
        btnPlaylist.text = pl.name
        adapter.currentId = if (playingPl === pl) store.currentVideoId else null
        adapter.submit(pl.videos)
        updateProgress()
        updateEmpty()
        updateNowPlaying()
    }

    private fun refreshItem(v: Video) {
        val pl = current
        val i = pl.videos.indexOf(v)
        if (i >= 0) adapter.changed(i)
    }

    private fun updateProgress() {
        val list = current.videos
        val watched = list.count { it.watched }
        progress.max = maxOf(list.size, 1)
        progress.progress = watched
        tvProgress.text = "$watched / ${list.size} watched"
    }

    private fun updateEmpty() {
        tvEmpty.visibility = if (current.videos.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateNowPlaying() {
        updateService()
        val v = playingVideo()
        val pl = playingPl
        if (v != null && pl != null) {
            tvNow.text = v.title
            tvSub.text = "${pl.name}  ·  ${pl.videos.indexOf(v) + 1} of ${pl.videos.size}"
            placeholderText.text = "Tap to resume\n${v.title}"
        } else {
            tvNow.text = "Nothing playing"
            tvSub.text = "NOVA Study Player"
            placeholderText.text =
                if (current.videos.isEmpty()) "Add a YouTube link to begin" else "Tap to start learning"
        }
    }

    private fun updateControls() {
        tint(btnShuffle, store.shuffle)
        btnRepeat.setImageResource(if (store.repeat == 2) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        tint(btnRepeat, store.repeat != 0)
        val s = store.speed
        btnSpeed.text = (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()) + "x"
    }

    private fun tint(b: ImageButton, on: Boolean) {
        ImageViewCompat.setImageTintList(
            b,
            ColorStateList.valueOf(getColor(if (on) R.color.primary else R.color.text2))
        )
    }

    private var serviceOn = false
    private var isPlaying = false

    private var lastPosSec = 0.0
    private var lastDurSec = 0.0
    private var lastNotifPush = 0L

    private fun updateService() {
        PlaybackBus.service?.update(
            playingVideo()?.title ?: "Playing", isPlaying, playingVideo()?.id,
            lastPosSec, lastDurSec, store.speed
        )
    }

    private fun seekToMs(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        if (localActive) local.seekToMs(target) else yt.seekTo(target / 1000.0)
        lastPosSec = target / 1000.0
        PlaybackBus.service?.progress(lastPosSec, lastDurSec, store.speed)
    }

    private fun seekByMs(delta: Int) {
        if (localActive) {
            local.seekBy(delta)
            lastPosSec = (lastPosSec + delta / 1000.0).coerceAtLeast(0.0)
            PlaybackBus.service?.progress(lastPosSec, lastDurSec, store.speed)
        } else {
            var t = lastPosSec * 1000 + delta
            if (lastDurSec > 0) t = t.coerceAtMost(lastDurSec * 1000 - 500)
            seekToMs(t.toLong())
        }
    }

    // ---- resizable player (drag the handle under the player up/down; tap it to toggle)
    private var minPlayerH = 0
    private var dragStartY = 0f
    private var dragStartH = 0

    private fun setPlayerHeight(h: Int) {
        val lp = playerBox.layoutParams
        lp.height = h
        playerBox.layoutParams = lp
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupDragBar() {
        val bar = findViewById<View>(R.id.dragBar)
        bar.setOnTouchListener { _, e ->
            val maxH = (root.height * 0.8f).toInt()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartY = e.rawY
                    dragStartH = playerBox.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val h = (dragStartH + (e.rawY - dragStartY)).toInt().coerceIn(minPlayerH, maxOf(maxH, minPlayerH))
                    setPlayerHeight(h)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (kotlin.math.abs(e.rawY - dragStartY) < 12f) {
                        // simple tap: toggle between normal and large
                        setPlayerHeight(if (playerBox.height > minPlayerH + 40) minPlayerH else maxOf(maxH * 7 / 8, minPlayerH))
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun startPlaybackService() {
        if (serviceOn) return
        try {
            val i = Intent(this, PlaybackService::class.java)
                .putExtra("title", playingVideo()?.title ?: "Playing")
                .putExtra("vid", playingVideo()?.id)
            startForegroundService(i)
            serviceOn = true
        } catch (e: Exception) {
            // not allowed right now (app in background), playback still continues
        }
    }

    private fun stopPlaybackService() {
        if (!serviceOn) return
        stopService(Intent(this, PlaybackService::class.java))
        serviceOn = false
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun saveSoon() {
        main.removeCallbacks(saveRunnable)
        main.postDelayed(saveRunnable, 1000)
    }

    // ---------------------------------------------------------------- adding links / import

    private fun showAddDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_add, null)
        val link = view.findViewById<EditText>(R.id.etLink)
        val title = view.findViewById<EditText>(R.id.etTitle)

        try {
            val cm = getSystemService(ClipboardManager::class.java)
            val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()
            val url = clip?.let { YtUtils.extractUrl(it) }
            if (url != null && (YtUtils.videoId(url) != null || YtUtils.listId(url) != null)) {
                link.setText(url)
            }
        } catch (e: Exception) {
            // clipboard not available, ignore
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Add link")
            .setView(view)
            .setPositiveButton("Add", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val url = link.text.toString().trim()
            val t = title.text.toString().trim().ifEmpty { null }
            val mode = when (view.findViewById<RadioGroup>(R.id.rgType).checkedRadioButtonId) {
                R.id.rbVideo -> LINK_VIDEO
                R.id.rbPlaylist -> LINK_PLAYLIST
                else -> LINK_AUTO
            }
            val err = handleLink(url, t, mode)
            if (err == null) {
                dialog.dismiss()
            } else {
                link.error = err
            }
        }
    }

    private fun addLocalFiles(uris: List<Uri>) {
        val pl = current
        var first: Video? = null
        var added = 0
        for (u in uris) {
            try {
                contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // permission can't be kept, file will still play this session
            }
            val id = LOCAL_PREFIX + u.toString()
            val existing = pl.videos.firstOrNull { it.id == id }
            if (existing != null) {
                if (first == null) first = existing
                continue
            }
            val v = Video(id, displayName(u))
            pl.videos.add(v)
            added++
            if (first == null) first = v
        }
        store.save()
        bindPlaylist()
        if (added == 0) toast("Already in this playlist") else if (added > 1) toast("$added files added")
        first?.let { playVideo(it, pl) }
    }

    private fun displayName(u: Uri): String {
        try {
            contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n.substringBeforeLast('.', n)
                }
            }
        } catch (e: Exception) {
            // fall through
        }
        return u.lastPathSegment ?: "Local file"
    }

    /** Returns null when the link was handled, otherwise an error message to show in the field. */
    private fun handleLink(input: String, title: String?, mode: Int = LINK_AUTO): String? {
        val text = YtUtils.extractUrl(input) ?: input.trim()
        if (text.isEmpty()) return "Paste a YouTube link first"
        var vid = YtUtils.videoId(text)
        // In Auto mode auto-generated mixes (RD...) are ignored; if you choose Playlist we try them too.
        var listId = YtUtils.listId(text, allowMix = mode == LINK_PLAYLIST)
        if (vid == null && listId == null && !text.startsWith("http")) {
            val bare = YtUtils.bareId(text)
            vid = bare.first
            listId = bare.second
        }
        return when (mode) {
            LINK_VIDEO -> {
                if (vid == null) return "No single video found in this link"
                addVideo(vid, title)
                null
            }
            LINK_PLAYLIST -> {
                if (listId == null) return "No playlist found in this link (it has no list= part)"
                importPlaylist(listId)
                null
            }
            else -> when {
                vid != null && listId != null -> {
                    askVideoOrPlaylist(vid, listId, title)
                    null
                }
                listId != null -> {
                    importPlaylist(listId)
                    null
                }
                vid != null -> {
                    addVideo(vid, title)
                    null
                }
                else -> "Not a valid YouTube link. Try choosing Video or Playlist above."
            }
        }
    }

    /** The link points to a video inside a playlist: let the user pick. */
    private fun askVideoOrPlaylist(vid: String, listId: String, title: String?) {
        AlertDialog.Builder(this)
            .setTitle("Video or playlist?")
            .setMessage("This link is a video that is part of a playlist.")
            .setPositiveButton("Whole playlist") { _, _ -> importPlaylist(listId) }
            .setNegativeButton("Only this video") { _, _ -> addVideo(vid, title) }
            .setNeutralButton("Cancel", null)
            .show()
    }

    private fun addVideo(id: String, title: String?) {
        val pl = current
        if (pl.videos.any { it.id == id }) {
            toast("Already in this playlist")
            return
        }
        val v = Video(id, title ?: "Loading title…")
        pl.videos.add(v)
        store.save()
        bindPlaylist()
        if (title == null) fetchTitles(pl, listOf(id))
        playVideo(v, pl)
    }

    private fun fetchTitles(pl: Playlist, ids: List<String>) {
        for (id in ids) {
            pool.execute {
                val t = YtUtils.fetchTitle("https://www.youtube.com/watch?v=$id")
                main.post {
                    if (isFinishing) return@post
                    val v = pl.videos.firstOrNull { it.id == id } ?: return@post
                    if (!v.title.startsWith("Loading title")) return@post
                    v.title = t ?: "Video $id"
                    if (pl === current) adapter.changed(pl.videos.indexOf(v))
                    if (store.currentVideoId == id) updateNowPlaying()
                    saveSoon()
                }
            }
        }
    }

    private fun importPlaylist(listId: String) {
        val existing = store.playlists.firstOrNull { it.ytListId == listId }
        val bar = ProgressBar(this).apply {
            isIndeterminate = true
            setPadding(0, 32, 0, 8)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Importing playlist")
            .setMessage("Reading videos from YouTube. This can take a few seconds…")
            .setView(bar)
            .setCancelable(false)
            .create()
        dialog.show()

        importer.fetch(listId) { ids ->
            if (isFinishing) return@fetch
            if (ids.isNullOrEmpty()) {
                dialog.dismiss()
                AlertDialog.Builder(this)
                    .setTitle("Couldn't read playlist")
                    .setMessage("Make sure the playlist is Public or Unlisted (private playlists can't be read) and that you are online.")
                    .setPositiveButton("OK", null)
                    .show()
                return@fetch
            }
            pool.execute {
                val name = if (existing == null)
                    YtUtils.fetchTitle("https://www.youtube.com/playlist?list=$listId")
                else null
                main.post {
                    if (isFinishing) return@post
                    dialog.dismiss()
                    finishImport(listId, ids, name, existing)
                }
            }
        }
    }

    private fun finishImport(listId: String, ids: List<String>, name: String?, existing: Playlist?) {
        val pl = existing ?: Playlist(name = name ?: "YouTube playlist", ytListId = listId)
            .also { store.playlists.add(it) }
        val newIds = ids.distinct().filter { id -> pl.videos.none { it.id == id } }
        newIds.forEach { pl.videos.add(Video(it, "Loading title…")) }
        store.currentPlaylistId = pl.id
        store.save()
        bindPlaylist()
        fetchTitles(pl, newIds)
        toast("${newIds.size} new videos in \"${pl.name}\"")
        if (existing == null) pl.videos.firstOrNull()?.let { playVideo(it, pl) }
    }

    // ---------------------------------------------------------------- playlists

    private fun showPlaylistPicker() {
        val names = store.playlists.map { "${it.name}  (${it.videos.size})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Your playlists")
            .setItems(names) { _, i ->
                store.currentPlaylistId = store.playlists[i].id
                store.save()
                bindPlaylist()
            }
            .setNeutralButton("New playlist") { _, _ -> newPlaylist() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun newPlaylist() {
        askText("New playlist", "") { name ->
            val pl = Playlist(name = name)
            store.playlists.add(pl)
            store.currentPlaylistId = pl.id
            store.save()
            bindPlaylist()
        }
    }

    private fun showPlaylistMenu(anchor: View) {
        val pl = current
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 10, 0, "Add link")
        menu.menu.add(0, 11, 1, "Play local video/audio")
        menu.menu.add(0, 1, 2, "New playlist")
        menu.menu.add(0, 2, 3, "Rename playlist")
        if (pl.ytListId != null) menu.menu.add(0, 3, 4, "Sync from YouTube")
        menu.menu.add(0, 4, 5, "Reset watched progress")
        menu.menu.add(0, 5, 6, "Delete playlist")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                10 -> showAddDialog()
                11 -> pickMedia.launch(arrayOf("video/*", "audio/*"))
                1 -> newPlaylist()
                2 -> askText("Rename playlist", pl.name) { name ->
                    pl.name = name
                    store.save()
                    bindPlaylist()
                }
                3 -> pl.ytListId?.let { importPlaylist(it) }
                4 -> {
                    pl.videos.forEach { it.watched = false; it.position = 0 }
                    store.save()
                    bindPlaylist()
                }
                5 -> confirmDeletePlaylist(pl)
            }
            true
        }
        menu.show()
    }

    private fun confirmDeletePlaylist(pl: Playlist) {
        AlertDialog.Builder(this)
            .setTitle("Delete \"${pl.name}\"?")
            .setMessage("This removes the playlist from the app (not from YouTube).")
            .setPositiveButton("Delete") { _, _ ->
                store.playlists.remove(pl)
                if (store.playlists.isEmpty()) store.playlists.add(Playlist(name = "My Classes"))
                if (playingPl === pl) playingPl = null
                store.currentPlaylistId = store.playlists.first().id
                store.save()
                bindPlaylist()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------------------------------------------------------- item menu

    private fun showItemMenu(index: Int, anchor: View) {
        val pl = current
        val v = pl.videos.getOrNull(index) ?: return
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Rename")
        menu.menu.add(0, 2, 1, if (v.watched) "Mark as not watched" else "Mark as watched")
        menu.menu.add(0, 3, 2, "Copy to another playlist")
        menu.menu.add(0, 4, 3, "Remove")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> askText("Rename video", v.title) { t ->
                    v.title = t
                    store.save()
                    adapter.changed(pl.videos.indexOf(v))
                    updateNowPlaying()
                }
                2 -> {
                    v.watched = !v.watched
                    if (!v.watched) v.position = 0
                    store.save()
                    adapter.changed(pl.videos.indexOf(v))
                    updateProgress()
                }
                3 -> copyToPlaylist(v, pl)
                4 -> removeVideo(pl, v)
            }
            true
        }
        menu.show()
    }

    private fun copyToPlaylist(v: Video, from: Playlist) {
        val others = store.playlists.filter { it !== from }
        if (others.isEmpty()) {
            toast("Create another playlist first")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Copy to…")
            .setItems(others.map { it.name }.toTypedArray()) { _, i ->
                val target = others[i]
                if (target.videos.any { it.id == v.id }) {
                    toast("Already in \"${target.name}\"")
                } else {
                    target.videos.add(Video(v.id, v.title))
                    store.save()
                    toast("Copied to \"${target.name}\"")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun removeVideo(pl: Playlist, v: Video) {
        AlertDialog.Builder(this)
            .setTitle("Remove video?")
            .setMessage(v.title)
            .setPositiveButton("Remove") { _, _ ->
                pl.videos.remove(v)
                store.save()
                bindPlaylist()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------------------------------------------------------- helpers

    private fun askText(title: String, initial: String, onOk: (String) -> Unit) {
        val view = layoutInflater.inflate(R.layout.dialog_text, null)
        val et = view.findViewById<EditText>(R.id.etText)
        et.setText(initial)
        et.setSelection(et.text?.length ?: 0)
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(view)
            .setPositiveButton("OK", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = et.text.toString().trim()
            if (t.isEmpty()) {
                et.error = "Can't be empty"
            } else {
                dialog.dismiss()
                onOk(t)
            }
        }
    }

    companion object {
        const val LOCAL_PREFIX = "local:"
        const val LINK_AUTO = 0
        const val LINK_VIDEO = 1
        const val LINK_PLAYLIST = 2
    }
}
