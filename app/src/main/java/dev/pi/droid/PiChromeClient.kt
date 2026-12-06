package dev.pi.droid

import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

class PiChromeClient(
    private val onProgress: (Int) -> Unit,
    private val onFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Unit,
    private val onTitle: (String) -> Unit,
    private val onOpenWindow: (String) -> Unit,
) : WebChromeClient() {

    override fun onReceivedTitle(view: WebView, title: String?) {
        title?.takeIf { it.isNotBlank() }?.let(onTitle)
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        onProgress(newProgress)
    }

    override fun onShowFileChooser(
        webView: WebView,
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: FileChooserParams,
    ): Boolean {
        onFileChooser(filePathCallback, fileChooserParams)
        return true
    }

    override fun onPermissionRequest(request: PermissionRequest) {
        // pi-web does not use getUserMedia; deny anything a page might ask for.
        request.deny()
    }

    override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: android.os.Message,
    ): Boolean {
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        // target="_blank" / window.open(): the URL is only visible to the popup WebView,
        // so create a hidden one, hand the URL to the app, then discard the popup.
        val popup = WebView(view.context)
        popup.settings.javaScriptEnabled = view.settings.javaScriptEnabled
        popup.webViewClient = object : WebViewClient() {
            private var handedOff = false

            override fun shouldOverrideUrlLoading(
                popupView: WebView,
                request: WebResourceRequest,
            ): Boolean {
                handOff(request.url.toString())
                return true
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(popupView: WebView, url: String): Boolean {
                handOff(url)
                return true
            }

            private fun handOff(url: String) {
                if (handedOff) return
                handedOff = true
                onOpenWindow(url)
                popup.post { popup.destroy() }
            }
        }
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }
}
