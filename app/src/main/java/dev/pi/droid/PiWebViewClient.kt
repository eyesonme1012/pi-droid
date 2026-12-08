package dev.pi.droid

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

class PiWebViewClient(
    private val settings: SettingsStore,
    private val onPageStarted: (String) -> Unit,
    private val onPageFinished: (String) -> Unit,
    private val onVisited: (String) -> Unit,
    private val onMainFrameError: (String) -> Unit,
    private val onExternalUrl: (String) -> Unit,
    private val onSslError: () -> Unit,
) : WebViewClient() {

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        val url = uri.toString()
        val scheme = uri.scheme ?: return false

        if (scheme == "about" || scheme == "blob" || scheme == "data" || scheme == "javascript") {
            return false
        }
        if (settings.isTrusted(url)) return false

        if ((scheme == "http" || scheme == "https") && !settings.openLinksExternally) {
            // User chose to keep browsing inside the app: let the WebView load it.
            return false
        }

        if (scheme == "http" || scheme == "https" || scheme == "mailto" || scheme == "tel") {
            onExternalUrl(url)
            return true
        }
        return true
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
        onPageStarted(url ?: "")
    }

    override fun onPageFinished(view: WebView, url: String?) {
        onPageFinished(url ?: "")
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
        url?.let(onVisited)
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: android.webkit.WebResourceError,
    ) {
        if (request.isForMainFrame) {
            onMainFrameError(error.description?.toString().orEmpty())
        }
    }

    override fun onReceivedSslError(
        view: WebView,
        handler: android.webkit.SslErrorHandler,
        error: android.net.http.SslError,
    ) {
        // Never bypass TLS errors. Users on a LAN can configure plain HTTP instead.
        handler.cancel()
        onSslError()
    }
}
