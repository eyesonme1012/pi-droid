package dev.pi.droid

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
        settings = SettingsStore(this)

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
        binding.notificationsSwitch.isChecked = settings.notificationsEnabled
        binding.keepAwakeSwitch.isChecked = settings.keepScreenOn
        binding.externalLinksSwitch.isChecked = settings.openLinksExternally
        binding.version.text = getString(R.string.version_fmt, BuildConfig.VERSION_NAME)

        binding.notificationsSwitch.setOnCheckedChangeListener { _, _ -> updateNotificationStatus() }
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
        val probe = SettingsStore(this).apply {
            baseUrl = binding.serverUrl.text?.toString().orEmpty()
            password = binding.password.text?.toString().orEmpty()
        }
        binding.testResult.text = getString(R.string.testing)
        lifecycleScope.launch {
            val result = runCatching { PiApi(probe).ping() }
            binding.testResult.text = result.getOrElse {
                getString(R.string.load_error) + ": " + (it.message ?: it.javaClass.simpleName)
            }
        }
    }

    private fun clearCookies() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        settings.lastUrl = null
        Toast.makeText(this, R.string.clear_cookies_done, Toast.LENGTH_SHORT).show()
    }
}
