package dev.pi.droid

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RunningState(
    val running: Set<String>,
    val awaiting: Set<String>,
    val version: Long,
)

class PiApi(
    private val settings: SettingsStore,
    private val baseUrlOverride: String? = null,
    private val passwordOverride: String? = null,
) {
    private val baseUrl: String get() = baseUrlOverride ?: settings.baseUrl
    private val password: String get() = passwordOverride ?: settings.password

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // Notification actions run inside a BroadcastReceiver's goAsync() window.
    private val commandClient = client.newBuilder()
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun requestBuilder(path: String): Request.Builder {
        val builder = Request.Builder().url(baseUrl + path)
        val cookie = CookieManager.getInstance().getCookie(baseUrl)
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        if (password.isNotEmpty()) {
            builder.header("Authorization", Credentials.basic("pi", password))
        }
        return builder
    }

    suspend fun runningState(): RunningState? = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(requestBuilder("/api/agent/running").get().build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val json = JSONObject(body)
                RunningState(
                    running = json.stringSet("runningSessionIds"),
                    awaiting = json.stringSet("awaitingInputSessionIds"),
                    version = json.optLong("sessionListVersion"),
                )
            }
        }.getOrNull()
    }

    suspend fun sessionTitles(): Map<String, String> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(requestBuilder("/api/sessions").get().build()).execute().use { response ->
                if (!response.isSuccessful) return@use emptyMap()
                val body = response.body?.string() ?: return@use emptyMap()
                val array = JSONObject(body).optJSONArray("sessions") ?: return@use emptyMap()
                val titles = HashMap<String, String>()
                for (i in 0 until array.length()) {
                    val session = array.optJSONObject(i) ?: continue
                    val id = session.optString("id")
                    if (id.isBlank()) continue
                    val title = session.optString("firstMessage")
                        .ifBlank { session.optString("name") }
                        .trim()
                        .replace(Regex("\\s+"), " ")
                    if (title.isNotBlank()) {
                        titles[id] = if (title.length > 70) title.take(70) + "…" else title
                    }
                }
                titles
            }
        }.getOrDefault(emptyMap())
    }

    suspend fun ping(): String = withContext(Dispatchers.IO) {
        client.newCall(requestBuilder("/api/web-auth").get().build()).execute().use { response ->
            when {
                response.code == 401 -> "HTTP 401：需要密码"
                response.isSuccessful -> "连接成功（HTTP ${response.code}）"
                else -> "HTTP ${response.code}"
            }
        }
    }

    suspend fun prompt(sessionId: String, message: String): Boolean =
        postCommand(sessionId, JSONObject().put("type", "prompt").put("message", message))

    suspend fun abort(sessionId: String): Boolean =
        postCommand(sessionId, JSONObject().put("type", "abort"))

    private suspend fun postCommand(sessionId: String, body: JSONObject): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = requestBuilder("/api/agent/$sessionId")
                    .post(body.toString().toRequestBody(jsonMediaType))
                    .build()
                commandClient.newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

    private fun JSONObject.stringSet(name: String): Set<String> {
        val array = optJSONArray(name) ?: return emptySet()
        return buildSet {
            for (i in 0 until array.length()) {
                val value = array.optString(i)
                if (value.isNotBlank()) add(value)
            }
        }
    }
}
