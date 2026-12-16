package com.nova.studyplayer

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient

/** Wraps a WebView that hosts the YouTube IFrame player (assets/player.html). */
class YtPlayer(private val webView: WebView, private val cb: Callback) {

    interface Callback {
        fun onReady()
        fun onState(state: Int)               // -1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 cued
        fun onTime(current: Double, duration: Double)
        fun onError(code: Int)
    }

    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    fun setup(chrome: WebChromeClient) {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.setBackgroundColor(Color.BLACK)
        webView.webChromeClient = chrome
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(Bridge(), "Android")
        val html = webView.context.assets.open("player.html").bufferedReader().use { it.readText() }
        webView.loadDataWithBaseURL("https://com.nova.studyplayer", html, "text/html", "utf-8", null)
    }

    fun load(videoId: String, startSeconds: Int) {
        webView.evaluateJavascript("loadVideo('$videoId',$startSeconds)", null)
    }

    fun pause() {
        webView.evaluateJavascript("pauseV()", null)
    }

    fun resume() {
        webView.evaluateJavascript("playV()", null)
    }

    fun seekTo(seconds: Double) {
        webView.evaluateJavascript("seekToS($seconds)", null)
    }

    fun setSpeed(speed: Float) {
        webView.evaluateJavascript("setSpeed($speed)", null)
    }

    inner class Bridge {
        @JavascriptInterface
        fun onReady() { main.post { cb.onReady() } }

        @JavascriptInterface
        fun onState(s: Int) { main.post { cb.onState(s) } }

        @JavascriptInterface
        fun onTime(c: Double, d: Double) { main.post { cb.onTime(c, d) } }

        @JavascriptInterface
        fun onError(code: Int) { main.post { cb.onError(code) } }
    }
}
