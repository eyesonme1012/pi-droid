package dev.pi.droid

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import dev.pi.droid.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var settings: SettingsStore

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

        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.serverUrl.setText(settings.baseUrl)
        binding.password.setText(settings.password)
        binding.serverUrl.doAfterTextChanged { updateSecurityWarning() }
        binding.password.doAfterTextChanged { updateSecurityWarning() }
        updateSecurityWarning()
        binding.notificationsSwitch.isChecked = settings.notificationsEnabled
        binding.keepAwakeSwitch.isChecked = settings.keepScreenOn
        binding.externalLinksSwitch.isChecked = settings.openLinksExternally
        binding.version.text = getString(R.string.version_fmt, BuildConfig.VERSION_NAME)

        binding.notificationsSwitch.setOnCheckedChangeListener { _, _ ->
            updateNotificationStatus()
            updateMonitorStatus()
        }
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
    }

    override fun onResume() {
        super.onResume()
        updateNotificationStatus()
        updateBatteryStatus()
        updateSecurityWarning()
        updateMonitorStatus()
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

    private fun save() {
        val normalized = SettingsStore.normalize(binding.serverUrl.text?.toString().orEmpty())
        val url = normalized.toHttpUrlOrNull()
        if (url == null || (url.scheme != "http" && url.scheme != "https")) {
            binding.serverUrlLayout.error = getString(R.string.invalid_url)
            return
        }
        binding.serverUrlLayout.error = null

        val changed = settings.baseUrl != normalized
        settings.baseUrl = normalized
        settings.password = binding.password.text?.toString().orEmpty()
        settings.notificationsEnabled = binding.notificationsSwitch.isChecked
        settings.keepScreenOn = binding.keepAwakeSwitch.isChecked
        settings.openLinksExternally = binding.externalLinksSwitch.isChecked
        if (changed) settings.lastUrl = null

        if (binding.notificationsSwitch.isChecked &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun testConnection() {
        val normalized = SettingsStore.normalize(binding.serverUrl.text?.toString().orEmpty())
        val url = normalized.toHttpUrlOrNull()
        if (url == null || (url.scheme != "http" && url.scheme != "https")) {
            binding.serverUrlLayout.error = getString(R.string.invalid_url)
            return
        }
        binding.serverUrlLayout.error = null
        val password = binding.password.text?.toString().orEmpty()
        binding.testResult.text = getString(R.string.testing)
        lifecycleScope.launch {
            val result = runCatching { PiApi(settings, normalized, password).ping() }
            binding.testResult.text = result.getOrElse {
                getString(R.string.load_error) + ": " + (it.message ?: it.javaClass.simpleName)
            }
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
