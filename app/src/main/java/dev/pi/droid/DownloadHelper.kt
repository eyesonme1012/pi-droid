package dev.pi.droid

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import okhttp3.Credentials

object DownloadHelper {

    fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        return base
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.')
            .take(120)
            .ifBlank { "download.bin" }
    }

    fun enqueue(
        context: Context,
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        settings: SettingsStore,
    ) {
        val fileName = sanitizeFileName(
            URLUtil.guessFileName(url, contentDisposition, mimeType),
        )

        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription(context.getString(R.string.app_name))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "PiDroid/$fileName")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        if (settings.isTrusted(url)) {
            CookieManager.getInstance().getCookie(settings.baseUrl)?.let {
                request.addRequestHeader("Cookie", it)
            }
            if (settings.password.isNotEmpty()) {
                request.addRequestHeader("Authorization", Credentials.basic("pi", settings.password))
            }
        }

        try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            Toast.makeText(context, R.string.download_started, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            Toast.makeText(context, R.string.download_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
