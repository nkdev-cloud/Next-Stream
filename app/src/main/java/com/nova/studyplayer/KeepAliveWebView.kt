package com.nova.studyplayer

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.webkit.WebView

/**
 * A WebView that never reports "hidden" to the page when the app goes to the background,
 * so the YouTube player keeps playing (the page, including the player iframe, stays "visible").
 */
class KeepAliveWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : WebView(context, attrs) {

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (visibility != View.GONE) super.onWindowVisibilityChanged(visibility)
    }
}
