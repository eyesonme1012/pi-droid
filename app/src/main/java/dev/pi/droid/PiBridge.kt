package dev.pi.droid

import android.webkit.JavascriptInterface

class PiBridge(private val activity: MainActivity) {

    // The JS interface is visible to every frame. A random per-page token,
    // injected only into the main frame, keeps cross-origin iframes out.
    private fun allowed(token: String?): Boolean =
        !token.isNullOrBlank() &&
            token == activity.bridgeToken() &&
            activity.isTrustedPage()

    @JavascriptInterface
    fun share(token: String?, text: String?) {
        if (!allowed(token) || text.isNullOrBlank()) return
        activity.runOnUiThread { activity.launchShare(text) }
    }

    @JavascriptInterface
    fun copy(token: String?, text: String?) {
        if (!allowed(token) || text.isNullOrBlank()) return
        activity.runOnUiThread { activity.copyText(text) }
    }

    @JavascriptInterface
    fun saveBase64(token: String?, name: String?, mime: String?, data: String?) {
        if (!allowed(token) || name.isNullOrBlank() || data.isNullOrBlank()) return
        activity.saveBase64(name, mime ?: "", data)
    }

    @JavascriptInterface
    fun keepAwake(token: String?, enabled: Boolean) {
        if (!allowed(token)) return
        activity.runOnUiThread { activity.setStreamingAwake(enabled) }
    }

    @JavascriptInterface
    fun setPageTheme(token: String?, colorHex: String?, dark: Boolean) {
        if (!allowed(token) || colorHex.isNullOrBlank()) return
        activity.runOnUiThread { activity.setPageTheme(colorHex, dark) }
    }
}
