package dev.pi.droid

import android.webkit.JavascriptInterface

class PiBridge(private val activity: MainActivity) {

    @JavascriptInterface
    fun share(text: String) {
        if (!activity.isTrustedPage()) return
        activity.runOnUiThread { activity.launchShare(text) }
    }

    @JavascriptInterface
    fun copy(text: String) {
        if (!activity.isTrustedPage()) return
        activity.runOnUiThread { activity.copyText(text) }
    }

    @JavascriptInterface
    fun saveBase64(name: String, mime: String, data: String) {
        if (!activity.isTrustedPage()) return
        activity.saveBase64(name, mime, data)
    }

    @JavascriptInterface
    fun keepAwake(enabled: Boolean) {
        if (!activity.isTrustedPage()) return
        activity.runOnUiThread { activity.setStreamingAwake(enabled) }
    }

    @JavascriptInterface
    fun setPageTheme(colorHex: String, dark: Boolean) {
        if (!activity.isTrustedPage()) return
        activity.runOnUiThread { activity.setPageTheme(colorHex, dark) }
    }

    @JavascriptInterface
    fun appVersion(): String = BuildConfig.VERSION_NAME
}
