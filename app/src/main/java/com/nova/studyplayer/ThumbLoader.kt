package com.nova.studyplayer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.net.URL
import java.util.concurrent.Executors

/** Tiny image loader (no external library) for video thumbnails. */
object ThumbLoader {
    private val cache = LruCache<String, Bitmap>(60)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(view: ImageView, url: String) {
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.tag = url
        val cached = cache.get(url)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        view.setImageDrawable(null)
        pool.execute {
            try {
                val c = URL(url).openConnection()
                c.connectTimeout = 8000
                c.readTimeout = 8000
                val bmp = c.getInputStream().use { BitmapFactory.decodeStream(it) } ?: return@execute
                cache.put(url, bmp)
                main.post {
                    if (view.tag == url) view.setImageBitmap(bmp)
                }
            } catch (e: Exception) {
                // thumbnail is optional
            }
        }
    }

    /** Thumbnail for a local file: first video frame, or a music icon for audio. */
    fun loadLocal(view: ImageView, uri: String) {
        val key = "local:$uri"
        view.tag = key
        val cached = cache.get(key)
        if (cached != null) {
            view.scaleType = ImageView.ScaleType.CENTER_CROP
            view.setImageBitmap(cached)
            return
        }
        view.scaleType = ImageView.ScaleType.CENTER
        view.setImageResource(R.drawable.ic_audio)
        val ctx = view.context.applicationContext
        pool.execute {
            try {
                val r = android.media.MediaMetadataRetriever()
                var frame: Bitmap? = null
                try {
                    r.setDataSource(ctx, android.net.Uri.parse(uri))
                    frame = r.getFrameAtTime(1_000_000L) ?: r.getFrameAtTime(0L)
                } finally {
                    r.release()
                }
                val bmp = frame ?: return@execute
                cache.put(key, bmp)
                main.post {
                    if (view.tag == key) {
                        view.scaleType = ImageView.ScaleType.CENTER_CROP
                        view.setImageBitmap(bmp)
                    }
                }
            } catch (e: Exception) {
                // audio file or unreadable: keep the icon
            }
        }
    }

    /** Bitmap for a video id (YouTube thumbnail, or a frame of a local file) for the media notification. */
    fun loadBitmap(ctx: android.content.Context, videoId: String, done: (Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        val isLocal = videoId.startsWith(MainActivity.LOCAL_PREFIX)
        val key = if (isLocal) videoId else "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"
        val cached = cache.get(key)
        if (cached != null) {
            done(cached)
            return
        }
        pool.execute {
            var bmp: Bitmap? = null
            try {
                if (isLocal) {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(app, android.net.Uri.parse(videoId.removePrefix(MainActivity.LOCAL_PREFIX)))
                        bmp = r.getFrameAtTime(1_000_000L) ?: r.getFrameAtTime(0L)
                        if (bmp == null) {
                            r.embeddedPicture?.let { bmp = BitmapFactory.decodeByteArray(it, 0, it.size) }
                        }
                    } finally {
                        r.release()
                    }
                } else {
                    val c = URL(key).openConnection()
                    c.connectTimeout = 8000
                    c.readTimeout = 8000
                    bmp = c.getInputStream().use { BitmapFactory.decodeStream(it) }
                }
            } catch (e: Exception) {
                // no artwork, caller falls back to the app logo
            }
            bmp?.let { cache.put(key, it) }
            main.post { done(bmp) }
        }
    }
}
