package ru.forktube.phone

import android.content.Context
import android.view.View
import android.webkit.WebView

/**
 * Custom WebView that keeps reporting VISIBLE to Chromium when background playback is active,
 * preventing Android from suspending the HTML5 audio stream when the screen turns off.
 */
class BackgroundAwareWebView(context: Context) : WebView(context) {
    @Volatile
    var keepPlayingInBackground: Boolean = true

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (keepPlayingInBackground && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }
}
