package dev.pi.droid

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.pi.droid.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var settings: SettingsStore

    /** Form snapshot taken after the last successful save, for unsaved-change checks. */
    private var savedForm: String? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, R.string.notification_permission_needed, Toast.LENGTH_LONG).show()
            }
            updateNotificationStatus()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore.get(this)

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { confirmLeave() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_save) {
                save()
                true
            } else {
                false
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmLeave()
        })

        binding.serverUrl.setText(settings.baseUrl)
        binding.password.setText(settings.password)
        binding.serverUrl.doAfterTextChanged { updateSecurityWarning() }
        binding.password.doAfterTextChanged { updateSecurityWarning() }
        updateSecurityWarning()
        binding.notificationsSwitch.isChecked = settings.notificationsEnabled
        binding.keepAwakeSwitch.isChecked = settings.keepScreenOn
        binding.externalLinksSwitch.isChecked = settings.openLinksExternally
        binding.notificationSoundSwitch.isChecked = settings.notificationSoundEnabled
        binding.autoForegroundSwitch.isChecked = settings.autoForegroundEnabled
        binding.version.text = getString(R.string.version_fmt, BuildConfig.VERSION_NAME)

        binding.notificationsSwitch.setOnCheckedChangeListener { _, _ ->
            updateNotificationStatus()
            updateMonitorStatus()
        }
        binding.autoForegroundSwitch.setOnCheckedChangeListener { _, _ -> updateOverlayStatus() }
        binding.overlayButton.setOnClickListener { openOverlaySettings() }
        binding.batterySettingsButton.setOnClickListener { BatteryOptimization.open(this) }
        binding.notificationSettingsButton.setOnClickListener {
            val blocked = getSystemService(NotificationManager::class.java)
                ?.getNotificationChannel(PiNotifier.CHANNEL_EVENTS)
                ?.importance == NotificationManager.IMPORTANCE_NONE
            openNotificationSettings(blocked)
        }
        updateNotificationStatus()

        binding.saveButton.setOnClickListener { save() }
        binding.testButton.setOnClickListener { testConnection() }
        binding.clearCookiesButton.setOnClickListener { clearCookies() }
        // 键盘上的「完成」直接保存，不用再滑到底部找按钮。
        binding.password.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                save()
                true
            } else {
                false
            }
        }

        savedForm = formSnapshot()
    }

    private fun formSnapshot(): String = listOf(
        binding.serverUrl.text?.toString().orEmpty().trim(),
        binding.password.text?.toString().orEmpty(),
        binding.notificationsSwitch.isChecked,
        binding.keepAwakeSwitch.isChecked,
        binding.externalLinksSwitch.isChecked,
        binding.notificationSoundSwitch.isChecked,
        binding.autoForegroundSwitch.isChecked,
    ).joinToString("\u0000")

    /** 防误触：表里有未保存的改动时，返回/点左上角先确认。 */
    private fun confirmLeave() {
        if (formSnapshot() == savedForm) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.unsaved_title)
            .setMessage(R.string.unsaved_message)
            .setPositiveButton(R.string.save_and_exit) { _, _ -> save() }
            .setNegativeButton(R.string.discard_changes) { _, _ -> finish() }
            .setNeutralButton(R.string.keep_editing, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        updateNotificationStatus()
        updateBatteryStatus()
        updateSecurityWarning()
        updateMonitorStatus()
        updateOverlayStatus()
        // MainActivity starts/stops the monitor around this activity's
        // lifecycle; refresh once that transition has settled.
        binding.monitorStatus.postDelayed({ updateMonitorStatus() }, 800)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateMonitorStatus()
    }

    private fun updateMonitorStatus() {
        binding.monitorStatus.text = getString(
            when {
                !settings.notificationsEnabled -> R.string.monitor_status_disabled
                MonitorService.isRunning -> R.string.monitor_status_running
                else -> R.string.monitor_status_stopped
            },
        )
    }

    private fun updateSecurityWarning() {
        val normalized = SettingsStore.normalize(binding.serverUrl.text?.toString().orEmpty())
        val url = normalized.toHttpUrlOrNull()
        val insecureHttp = url?.scheme == "http" &&
            url.host !in setOf("127.0.0.1", "localhost", "::1")
        val message = when {
            !settings.secureStorageAvailable -> getString(R.string.secure_storage_warning)
            insecureHttp -> getString(R.string.http_warning)
            else -> null
        }
        binding.securityWarning.isVisible = message != null
        binding.securityWarning.text = message
    }

    /** 自动切回前台靠「显示在其他应用上层」权限；没权限时退回通知的 fullScreenIntent。 */
    private fun updateOverlayStatus() {
        val enabled = binding.autoForegroundSwitch.isChecked
        val granted = AppForeground.canStartFromBackground(this)
        binding.overlayRow.isVisible = enabled
        binding.overlayStatus.text = getString(
            if (granted) R.string.auto_foreground_allowed else R.string.auto_foreground_denied,
        )
        binding.overlayButton.isVisible = enabled && !granted
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, R.string.auto_foreground_denied, Toast.LENGTH_LONG).show()
        }
    }

    private fun updateBatteryStatus() {
        binding.batteryStatus.text = getString(
            if (BatteryOptimization.isIgnoring(this)) {
                R.string.battery_status_allowed
            } else {
                R.string.battery_status_denied
            },
        )
    }

    private fun updateNotificationStatus() {
        if (!binding.notificationsSwitch.isChecked) {
            binding.notificationStatus.text = getString(R.string.notification_status_disabled_in_app)
            return
        }
        val appEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val channel = getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(PiNotifier.CHANNEL_EVENTS)
        val channelBlocked = channel?.importance == NotificationManager.IMPORTANCE_NONE
        binding.notificationStatus.text = when {
            !appEnabled -> getString(R.string.notification_status_denied)
            channelBlocked -> getString(R.string.notification_status_channel_blocked)
            else -> getString(R.string.notification_status_allowed)
        }
    }

    private fun openNotificationSettings(channelBlocked: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        val intent = if (channelBlocked) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, PiNotifier.CHANNEL_EVENTS)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        startActivity(intent)
    }

    private fun validatedUrl(): String? {
        val normalized = SettingsStore.normalize(binding.serverUrl.text?.toString().orEmpty())
        val url = normalized.toHttpUrlOrNull()
        if (url == null || (url.scheme != "http" && url.scheme != "https")) return null
        return normalized
    }

    /** 错误提示在页面顶部，保存按钮在底部：不滚上去用户会以为按钮没反应。 */
    private fun showInvalidUrl() {
        binding.serverUrlLayout.error = getString(R.string.invalid_url)
        binding.settingsScroll.smoothScrollTo(0, 0)
        binding.serverUrl.requestFocus()
        Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
    }

    private fun save() {
        val normalized = validatedUrl()
        if (normalized == null) {
            showInvalidUrl()
            return
        }
        binding.serverUrlLayout.error = null

        val oldBaseUrl = settings.baseUrl
        val oldPassword = settings.password
        val newPassword = binding.password.text?.toString().orEmpty()
        val baseUrlChanged = oldBaseUrl != normalized
        val passwordChanged = oldPassword != newPassword

        settings.baseUrl = normalized
        settings.isConfigured = true
        settings.password = newPassword
        settings.notificationsEnabled = binding.notificationsSwitch.isChecked
        settings.keepScreenOn = binding.keepAwakeSwitch.isChecked
        settings.openLinksExternally = binding.externalLinksSwitch.isChecked
        settings.notificationSoundEnabled = binding.notificationSoundSwitch.isChecked
        settings.autoForegroundEnabled = binding.autoForegroundSwitch.isChecked
        if (baseUrlChanged) settings.lastUrl = null
        // 换密码后旧 Cookie 可能已失效，让主页重新走一次登录。
        if (passwordChanged) settings.reloadRequested = true

        if (binding.notificationsSwitch.isChecked &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        savedForm = formSnapshot()
        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun testConnection() {
        val normalized = validatedUrl()
        if (normalized == null) {
            showInvalidUrl()
            return
        }
        binding.serverUrlLayout.error = null
        val password = binding.password.text?.toString().orEmpty()
        binding.testResult.text = getString(R.string.testing)
        binding.testButton.isEnabled = false
        lifecycleScope.launch {
            val result = runCatching { PiApi(settings, normalized, password).ping() }
            binding.testResult.text = result.getOrElse {
                getString(R.string.load_error) + ": " + (it.message ?: it.javaClass.simpleName)
            }
            binding.testButton.isEnabled = true
        }
    }

    private fun clearCookies() {
        CookieManager.getInstance().removeAllCookies { _ ->
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
            runOnUiThread {
                // clearCache() is per-WebView API; use a throwaway instance for the
                // shared WebView cache, then destroy it immediately.
                WebView(this).apply {
                    clearCache(true)
                    destroy()
                }
                settings.lastUrl = null
                settings.reloadRequested = true
                Toast.makeText(this, R.string.clear_data_done, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
