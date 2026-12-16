package com.nova.studyplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray

/**
 * Reads the video ids of a public/unlisted YouTube playlist without an API key,
 * by loading it in a tiny hidden IFrame player and calling getPlaylist().
 */
class PlaylistImporter(private val activity: Activity, private val container: ViewGroup) {

    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    fun fetch(listId: String, onResult: (List<String>?) -> Unit) {
        if (!Regex("^[A-Za-z0-9_-]+$").matches(listId)) {
            onResult(null)
            return
        }

        val wv = WebView(activity)
        var done = false

        fun finish(ids: List<String>?) {
            main.post {
                if (done) return@post
                done = true
                container.removeView(wv)
                wv.destroy()
                onResult(ids)
            }
        }

        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.mediaPlaybackRequiresUserGesture = false
        wv.addJavascriptInterface(ImportBridge { finish(it) }, "Android")
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript("start('$listId')", null)
            }
        }

        container.addView(wv, ViewGroup.LayoutParams(2, 2))
        val html = activity.assets.open("importer.html").bufferedReader().use { it.readText() }
        wv.loadDataWithBaseURL("https://com.nova.studyplayer", html, "text/html", "utf-8", null)

        // Safety net so the UI never waits forever.
        main.postDelayed({ finish(null) }, 30000)
    }

    class ImportBridge(private val finish: (List<String>?) -> Unit) {
        @JavascriptInterface
        fun onList(json: String) {
            try {
                val arr = JSONArray(json)
                finish(List(arr.length()) { arr.getString(it) })
            } catch (e: Exception) {
                finish(null)
            }
        }

        @JavascriptInterface
        fun onFail(code: Int) {
            finish(null)
        }
    }
}
