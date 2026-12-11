package dev.pi.droid

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SettingsStore private constructor(context: Context) {
    private val appContext = context.applicationContext

    private val secure: SharedPreferences = try {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            "pi_droid_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        // Some vendors break Keystore; fall back to private prefs rather than crashing.
        appContext.getSharedPreferences("pi_droid_secure_fallback", Context.MODE_PRIVATE)
    }

    private val plain: SharedPreferences =
        appContext.getSharedPreferences("pi_droid", Context.MODE_PRIVATE)

    val secureStorageAvailable: Boolean
        get() = secure is EncryptedSharedPreferences

    var baseUrl: String
        get() = normalize(secure.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL)
        set(value) = secure.edit().putString(KEY_BASE_URL, normalize(value)).apply()

    /**
     * 用户是否至少保存过一次服务器地址。用来区分「首次启动还没配置」和
     * 「配置过但这次连不上」，两者的错误页引导措辞不同。
     */
    var isConfigured: Boolean
        get() = plain.getBoolean(KEY_CONFIGURED, false) || baseUrl != DEFAULT_BASE_URL
        set(value) = plain.edit().putBoolean(KEY_CONFIGURED, value).apply()

    var password: String
        get() = secure.getString(KEY_PASSWORD, "") ?: ""
        set(value) = secure.edit().putString(KEY_PASSWORD, value).apply()

    var notificationsEnabled: Boolean
        get() = plain.getBoolean(KEY_NOTIFICATIONS, true)
        set(value) = plain.edit().putBoolean(KEY_NOTIFICATIONS, value).apply()

    var keepScreenOn: Boolean
        get() = plain.getBoolean(KEY_KEEP_AWAKE, false)
        set(value) = plain.edit().putBoolean(KEY_KEEP_AWAKE, value).apply()

    var openLinksExternally: Boolean
        get() = plain.getBoolean(KEY_EXTERNAL_LINKS, true)
        set(value) = plain.edit().putBoolean(KEY_EXTERNAL_LINKS, value).apply()

    /** 任务完成通知是否响铃/振动。关掉后改用静音通道，通知照常出现。 */
    var notificationSoundEnabled: Boolean
        get() = plain.getBoolean(KEY_NOTIFICATION_SOUND, true)
        set(value) = plain.edit().putBoolean(KEY_NOTIFICATION_SOUND, value).apply()

    /** 任务完成后自动把 App 拉到前台并打开完成会话。 */
    var autoForegroundEnabled: Boolean
        get() = plain.getBoolean(KEY_AUTO_FOREGROUND, true)
        set(value) = plain.edit().putBoolean(KEY_AUTO_FOREGROUND, value).apply()

    var lastUrl: String?
        get() = plain.getString(KEY_LAST_URL, null)
        set(value) = plain.edit().putString(KEY_LAST_URL, value).apply()

    var batteryPromptShown: Boolean
        get() = plain.getBoolean(KEY_BATTERY_PROMPT, false)
        set(value) = plain.edit().putBoolean(KEY_BATTERY_PROMPT, value).apply()

    var reloadRequested: Boolean
        get() = plain.getBoolean(KEY_RELOAD_REQUESTED, false)
        set(value) = plain.edit().putBoolean(KEY_RELOAD_REQUESTED, value).apply()

    /** Last theme reported by pi-web, used to avoid a light flash on cold start. */
    var lastPageDark: Boolean?
        get() = if (plain.contains(KEY_LAST_PAGE_DARK)) {
            plain.getBoolean(KEY_LAST_PAGE_DARK, false)
        } else {
            null
        }
        set(value) {
            if (value == null) {
                plain.edit().remove(KEY_LAST_PAGE_DARK).apply()
            } else {
                plain.edit().putBoolean(KEY_LAST_PAGE_DARK, value).apply()
            }
        }

    /** Last background color reported by pi-web (e.g. "#f5f5f5"). */
    var lastPageColor: String?
        get() = plain.getString(KEY_LAST_PAGE_COLOR, null)
        set(value) = plain.edit().putString(KEY_LAST_PAGE_COLOR, value).apply()

    fun isTrusted(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val base = Uri.parse(baseUrl)
        val target = Uri.parse(url)
        return target.scheme == base.scheme &&
            target.host == base.host &&
            target.port == base.port
    }

    companion object {
        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }

        const val DEFAULT_BASE_URL = "http://127.0.0.1:30141"

        private const val KEY_BASE_URL = "base_url"
        private const val KEY_CONFIGURED = "base_url_configured"
        private const val KEY_PASSWORD = "password"
        private const val KEY_NOTIFICATIONS = "notifications"
        private const val KEY_KEEP_AWAKE = "keep_awake"
        private const val KEY_EXTERNAL_LINKS = "external_links"
        private const val KEY_NOTIFICATION_SOUND = "notification_sound"
        private const val KEY_AUTO_FOREGROUND = "auto_foreground"
        private const val KEY_LAST_URL = "last_url"
        private const val KEY_BATTERY_PROMPT = "battery_prompt"
        private const val KEY_RELOAD_REQUESTED = "reload_requested"
        private const val KEY_LAST_PAGE_DARK = "last_page_dark"
        private const val KEY_LAST_PAGE_COLOR = "last_page_color"

        fun normalize(raw: String): String {
            var value = raw.trim()
            if (value.isEmpty()) return DEFAULT_BASE_URL
            if (!value.contains("://")) value = "http://$value"
            return value.trimEnd('/')
        }
    }
}
