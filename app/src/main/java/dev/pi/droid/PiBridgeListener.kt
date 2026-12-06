package dev.pi.droid

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import org.json.JSONObject

class PiBridgeListener(private val activity: MainActivity) : WebViewCompat.WebMessageListener {

    override fun onPostMessage(
        view: WebView,
        message: WebMessageCompat,
        sourceOrigin: Uri,
        isMainFrame: Boolean,
        replyProxy: JavaScriptReplyProxy,
    ) {
        if (!isMainFrame) return
        if (!activity.isTrustedOrigin(sourceOrigin)) return
        val data = message.data ?: return
        val json = runCatching { JSONObject(data) }.getOrNull() ?: return

        when (json.optString("op")) {
            "share" -> activity.runOnUiThread {
                activity.launchShare(json.optString("text"))
            }
            "copy" -> activity.runOnUiThread {
                activity.copyText(json.optString("text"))
            }
            "saveBase64" -> activity.saveBase64(
                json.optString("name"),
                json.optString("mime"),
                json.optString("data"),
            )
            "keepAwake" -> activity.runOnUiThread {
                activity.setStreamingAwake(json.optBoolean("enabled"))
            }
            "setPageTheme" -> activity.runOnUiThread {
                activity.setPageTheme(json.optString("color"), json.optBoolean("dark"))
            }
        }
    }
}
