package dev.pi.droid

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import dev.pi.droid.databinding.ActivityMainBinding
import org.json.JSONObject
import java.io.File
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settings: SettingsStore

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var cameraUri: Uri? = null
    private var lastBackPress = 0L
    private var pageLoaded = false
    private var streamingAwake = false
    private var findVisible = false
    private var openedBaseUrl = ""
    private var configuredWhenOpened = false

    @Volatile
    private var currentUrl: String? = null

    @Volatile
    private var bridgeToken: String? = null

    private var usesWebMessageBridge = false

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileCallback ?: return@registerForActivityResult
            fileCallback = null

            val uris = mutableListOf<Uri>()
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                data?.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i).uri?.let(uris::add)
                    }
                }
                data?.data?.let(uris::add)
                if (uris.isEmpty()) cameraUri?.let(uris::add)
            }

            callback.onReceiveValue(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
            cameraUri = null
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore.get(this)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        makeSystemBarsTransparent()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Native top bar owns the status-bar inset; pi-web's own
            // safe-area padding is neutralised in pi_bridge.js.
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        applySystemBars(settings.lastPageDark ?: isSystemDark(), savedPageColor())

        setupWebView()

        binding.retryButton.setOnClickListener { loadStartUrl() }
        binding.errorSettingsButton.setOnClickListener { openSettings() }
        binding.refreshButton.setOnClickListener { refreshPage() }
        binding.nativeSettingsButton.setOnClickListener { openSettings() }
        binding.moreButton.setOnClickListener { showMoreMenu() }
        binding.findButton.setOnClickListener { showFindBar() }
        binding.findCloseButton.setOnClickListener { hideFindBar() }
        binding.findPrevButton.setOnClickListener { findStep(forward = false) }
        binding.findNextButton.setOnClickListener { findStep(forward = true) }
        binding.findInput.doAfterTextChanged { runFind() }
        binding.findInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                findStep(forward = true)
                true
            } else {
                false
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 搜索栏开着时，返回先关搜索（与浏览器行为一致）。
                if (findVisible) {
                    hideFindBar()
                    return
                }
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackPress < 2000) {
                    finish()
                } else {
                    lastBackPress = now
                    Toast.makeText(this@MainActivity, R.string.exit_hint, Toast.LENGTH_SHORT).show()
                }
            }
        })

        handleIntent(intent, firstLaunch = true)
        openedBaseUrl = settings.baseUrl
        configuredWhenOpened = settings.isConfigured
        maybeRequestNotificationPermission()
        maybeRequestLegacyStoragePermission()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val webView = binding.webView

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, false)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            loadWithOverviewMode = true
            useWideViewPort = true
            userAgentString = userAgentString + " PiDroid/" + BuildConfig.VERSION_NAME
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, true)
        }

        webView.setBackgroundColor(ContextCompat.getColor(this, R.color.web_background))

        webView.webViewClient = PiWebViewClient(
            settings = settings,
            onPageStarted = { url ->
                currentUrl = url
                pageLoaded = false
                hideError()
                binding.progress.isVisible = true
                // 新页面没有上一个页面的查找结果，清掉计数即可，搜索框留着。
                binding.findStatus.text = ""
                applySystemBars(settings.lastPageDark ?: isSystemDark(), savedPageColor())
            },
            onPageFinished = {
                pageLoaded = true
                binding.progress.isVisible = false
                injectBridge(webView)
                if (findVisible) runFind()
            },
            onVisited = { url ->
                currentUrl = url
                if (settings.isTrusted(url)) settings.lastUrl = url
            },
            onMainFrameError = { description ->
                pageLoaded = false
                binding.progress.isVisible = false
                showError(description)
            },
            onExternalUrl = { url -> handleExternalUrl(url) },
            onSslError = {
                pageLoaded = false
                showError(getString(R.string.ssl_error))
            },
        )

        webView.webChromeClient = PiChromeClient(
            onProgress = { progress ->
                binding.progress.progress = progress
                binding.progress.isVisible = progress in 1..99
            },
            onFileChooser = { callback, params -> showFileChooser(callback, params) },
            onTitle = { title -> binding.pageTitle.text = title },
            onOpenWindow = { url ->
                if (settings.isTrusted(url)) loadUrl(url) else handleExternalUrl(url)
            },
        )

        usesWebMessageBridge = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            usesWebMessageBridge = runCatching {
                WebViewCompat.addWebMessageListener(
                    webView,
                    "PiDroid",
                    setOf("*"),
                    PiBridgeListener(this),
                )
                true
            }.getOrDefault(false)
        }
        if (!usesWebMessageBridge) {
            webView.addJavascriptInterface(PiBridge(this), "PiDroid")
        }

        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            handleDownload(url, contentDisposition, mimeType)
        }

        currentUrl = null

        webView.setFindListener { total, current, _ ->
            binding.findStatus.text = when {
                total <= 0 -> getString(R.string.find_no_results)
                else -> getString(R.string.find_results, current + 1, total)
            }
        }
    }

    private fun injectBridge(webView: WebView) {
        runCatching {
            val script = assets.open("pi_bridge.js").bufferedReader().use { it.readText() }
            val token = if (usesWebMessageBridge) null else UUID.randomUUID().toString()
            bridgeToken = token
            val prelude = if (token != null) {
                "window.__piDroidToken=" + JSONObject.quote(token) + ";"
            } else {
                ""
            }
            webView.evaluateJavascript(prelude + script, null)
        }
    }

    fun bridgeToken(): String? = bridgeToken

    fun isTrustedOrigin(origin: Uri?): Boolean =
        origin != null && settings.isTrusted(origin.toString())

    private fun handleIntent(intent: Intent?, firstLaunch: Boolean) {
        if (intent == null) {
            loadStartUrl()
            return
        }

        val isShareText = intent.action == Intent.ACTION_SEND &&
            intent.type?.startsWith("text/") == true
        val isProcessText = intent.action == Intent.ACTION_PROCESS_TEXT
        if (isShareText || isProcessText) {
            val text = if (isProcessText) {
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            } else {
                intent.getStringExtra(Intent.EXTRA_TEXT)
            }
            if (!text.isNullOrBlank()) {
                copyText(text)
                Toast.makeText(this, R.string.shared_text_received, Toast.LENGTH_SHORT).show()
            }
            if (!pageLoaded) loadStartUrl()
            return
        }

        if (intent.action == Intent.ACTION_VIEW) {
            val data = intent.data
            if (data?.scheme == "pidroid") {
                when (data.host) {
                    "settings" -> {
                        openSettings()
                        if (firstLaunch) loadStartUrl()
                        return
                    }
                    "session" -> {
                        val id = data.pathSegments?.lastOrNull()
                        if (!id.isNullOrBlank()) {
                            loadSession(id)
                            return
                        }
                    }
                    "new" -> {
                        loadStartUrl()
                        return
                    }
                }
            }
        }

        val sessionId = intent.getStringExtra(PiNotifier.EXTRA_SESSION_ID)
        if (!sessionId.isNullOrBlank()) {
            loadSession(sessionId)
            return
        }

        loadStartUrl()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent, firstLaunch = false)
    }

    private fun loadStartUrl() {
        val last = settings.lastUrl
        val target = if (!last.isNullOrBlank() && settings.isTrusted(last)) {
            last
        } else {
            settings.baseUrl + "/"
        }
        loadUrl(target)
    }

    private fun loadSession(sessionId: String) {
        loadUrl(settings.baseUrl + "/?session=" + Uri.encode(sessionId))
    }

    private fun loadUrl(url: String) {
        hideError()
        hideFindBar()
        currentUrl = url
        binding.webView.loadUrl(url)
    }

    /** 「更多 → 页内搜索」和顶部放大镜共用：打开搜索框并接管键盘。 */
    private fun showFindBar() {
        if (!pageLoaded) return
        findVisible = true
        binding.findBar.isVisible = true
        binding.findInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.findInput, InputMethodManager.SHOW_IMPLICIT)
        if (!binding.findInput.text.isNullOrEmpty()) binding.webView.findAllAsync(binding.findInput.text.toString())
    }

    private fun hideFindBar() {
        if (!findVisible) {
            binding.findBar.isVisible = false
            return
        }
        findVisible = false
        binding.findBar.isVisible = false
        binding.findInput.setText("")
        binding.findStatus.text = ""
        binding.webView.clearMatches()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.findInput.windowToken, 0)
        binding.webView.requestFocus()
    }

    /** 输入即搜：边打字边高亮，和 Chrome 的页内搜索一致。 */
    private fun runFind() {
        if (!findVisible) return
        val query = binding.findInput.text?.toString().orEmpty()
        if (query.isEmpty()) {
            binding.webView.clearMatches()
            binding.findStatus.text = ""
            return
        }
        binding.webView.findAllAsync(query)
    }

    private fun findStep(forward: Boolean) {
        if (!findVisible) return
        val query = binding.findInput.text?.toString().orEmpty()
        if (query.isEmpty()) return
        binding.webView.findNext(forward)
    }

    private fun maybePromptBatteryOptimization() {
        if (!settings.notificationsEnabled || settings.batteryPromptShown) return
        if (BatteryOptimization.isIgnoring(this)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        settings.batteryPromptShown = true
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.battery_dialog_title)
            .setMessage(R.string.battery_dialog_message)
            .setPositiveButton(R.string.battery_go_settings) { _, _ ->
                BatteryOptimization.open(this)
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun maybeRequestLegacyStoragePermission() {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (!settings.notificationsEnabled) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun openExternal(url: String, force: Boolean = false) {
        if (!force && !settings.openLinksExternally) return
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        if (uri.scheme !in setOf("http", "https", "mailto", "tel")) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.load_error, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 非受信 origin 的链接点进来时走这里。关闭「外部链接用系统浏览器打开」
     * 只意味着把网页链接留在 App 内，而不是什么都不做。
     */
    private fun handleExternalUrl(url: String) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        val isWeb = uri.scheme == "http" || uri.scheme == "https"
        if (isWeb && !settings.openLinksExternally) {
            loadUrl(url)
            return
        }
        // mailto:/tel: 无法在 WebView 里打开，始终交给系统处理。
        openExternal(url, force = !isWeb)
    }

    private fun showMoreMenu() {
        val popup = PopupMenu(this, binding.moreButton)
        popup.menuInflater.inflate(R.menu.main_menu, popup.menu)
        val pageUrl = currentUrl
        popup.menu.findItem(R.id.action_share).isEnabled = !pageUrl.isNullOrBlank()
        popup.menu.findItem(R.id.action_open_in_browser).isEnabled =
            pageUrl?.startsWith("http") == true
        popup.menu.findItem(R.id.action_find).isEnabled = pageLoaded
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_share -> {
                    currentUrl?.let(::launchShare)
                    true
                }
                R.id.action_open_in_browser -> {
                    currentUrl?.let { openExternal(it, force = true) }
                    true
                }
                R.id.action_find -> {
                    showFindBar()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showError(detail: String) {
        if (!settings.isConfigured) {
            binding.errorTitle.setText(R.string.onboarding_title)
            binding.errorDetail.text = getString(R.string.onboarding_detail)
        } else {
            binding.errorTitle.setText(R.string.load_error)
            binding.errorDetail.text = detail.ifBlank { getString(R.string.load_error) }
        }
        binding.errorView.isVisible = true
    }

    private fun hideError() {
        binding.errorView.isVisible = false
    }

    private fun showFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams,
    ) {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        cameraUri = null

        val types = params.acceptTypes.filter { it.isNotBlank() }
        val content = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (types.size == 1) types.first() else "*/*"
            if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            putExtra(
                Intent.EXTRA_ALLOW_MULTIPLE,
                params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE,
            )
        }

        val chooser = Intent.createChooser(content, getString(R.string.choose_file))
        val wantsImage = types.isEmpty() || types.any { it.startsWith("image/") }

        if (params.isCaptureEnabled && wantsImage) {
            val uri = createCameraUri()
            if (uri != null) {
                cameraUri = uri
                val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
            }
        }

        fileChooserLauncher.launch(chooser)
    }

    private fun createCameraUri(): Uri? = runCatching {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val file = File.createTempFile("capture_", ".jpg", dir)
        FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }.getOrNull()

    private fun handleDownload(url: String?, contentDisposition: String?, mimeType: String?) {
        if (url.isNullOrBlank()) return
        when {
            url.startsWith("blob:") -> {
                val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val script = """
                    (async () => {
                      try {
                        const response = await fetch(${JSONObject.quote(url)});
                        const blob = await response.blob();
                        const reader = new FileReader();
                        reader.onload = () => window.__piDroidSaveBase64(
                          ${JSONObject.quote(name)},
                          ${JSONObject.quote(mimeType ?: "application/octet-stream")},
                          String(reader.result)
                        );
                        reader.readAsDataURL(blob);
                      } catch (e) { /* ignore */ }
                    })();
                """.trimIndent()
                binding.webView.evaluateJavascript(script, null)
            }
            url.startsWith("http://") || url.startsWith("https://") -> {
                DownloadHelper.enqueue(this, url, contentDisposition, mimeType, settings)
            }
        }
    }

    fun isTrustedPage(): Boolean = settings.isTrusted(currentUrl)

    fun launchShare(text: String) {
        if (text.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { startActivity(Intent.createChooser(send, null)) }
    }

    fun copyText(text: String) {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("Pi", text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    fun setPageTheme(colorHex: String, dark: Boolean) {
        val color = parseColor(colorHex)
        settings.lastPageDark = dark
        settings.lastPageColor = colorHex.takeIf { color != null }
        applySystemBars(dark, color)
    }

    private fun parseColor(colorHex: String): Int? =
        runCatching { Color.parseColor(colorHex) }.getOrNull()

    private fun savedPageColor(): Int? =
        settings.lastPageColor?.let(::parseColor)

    private fun refreshPage() {
        if (binding.errorView.isVisible) {
            loadStartUrl()
        } else {
            binding.webView.reload()
        }
    }

    private fun isSystemDark(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    @Suppress("DEPRECATION")
    private fun makeSystemBarsTransparent() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Stop the system from painting a scrim behind a transparent nav bar.
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun applySystemBars(dark: Boolean, background: Int? = null) {
        makeSystemBarsTransparent()
        val resolved = background ?: ContextCompat.getColor(
            this,
            if (dark) R.color.web_background_dark else R.color.web_background_light,
        )
        binding.root.setBackgroundColor(resolved)
        binding.webView.setBackgroundColor(resolved)
        binding.topBar.setBackgroundColor(resolved)

        val luminance = ColorUtils.calculateLuminance(resolved)
        val icon = if (luminance < 0.5) Color.WHITE else Color.BLACK
        val tint = ColorStateList.valueOf(ColorUtils.setAlphaComponent(icon, 200))
        binding.refreshButton.imageTintList = tint
        binding.nativeSettingsButton.imageTintList = tint
        binding.moreButton.imageTintList = tint
        binding.pageTitle.setTextColor(ColorUtils.setAlphaComponent(icon, 230))
        binding.findBar.setBackgroundColor(resolved)
        binding.findPrevButton.imageTintList = tint
        binding.findNextButton.imageTintList = tint
        binding.findCloseButton.imageTintList = tint
        binding.findButton.imageTintList = tint
        binding.findInput.setTextColor(ColorUtils.setAlphaComponent(icon, 235))
        binding.findInput.setHintTextColor(ColorUtils.setAlphaComponent(icon, 110))
        binding.findStatus.setTextColor(ColorUtils.setAlphaComponent(icon, 190))

        WindowCompat.getInsetsController(window, binding.root).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    fun setStreamingAwake(enabled: Boolean) {
        streamingAwake = enabled
        updateKeepScreenOn()
    }

    private fun updateKeepScreenOn() {
        if (settings.keepScreenOn || streamingAwake) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun saveBase64(name: String, mime: String, dataUrl: String) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            toastDownloadFailed()
            return
        }
        if (!dataUrl.startsWith("data:")) {
            toastDownloadFailed()
            return
        }
        val comma = dataUrl.indexOf(',')
        if (comma < 0) {
            toastDownloadFailed()
            return
        }
        val payload = dataUrl.substring(comma + 1)
        if (payload.isBlank()) {
            toastDownloadFailed()
            return
        }
        if (payload.length * 3L / 4L > MAX_DOWNLOAD_BYTES) {
            toastDownloadFailed()
            return
        }

        val safeName = DownloadHelper.sanitizeFileName(name)
        val contentType = mime.ifBlank { "application/octet-stream" }
        Thread {
            try {
                val bytes = Base64.decode(payload, Base64.DEFAULT)
                val savedUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                        put(MediaStore.MediaColumns.MIME_TYPE, contentType)
                        put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS + "/PiDroid",
                        )
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("insert failed")
                    contentResolver.openOutputStream(uri).use { it?.write(bytes) }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    contentResolver.update(uri, values, null, null)
                    uri
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "PiDroid",
                    ).apply { mkdirs() }
                    val file = File(dir, safeName)
                    file.writeBytes(bytes)
                    MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf(mime), null)
                    FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                }
                runOnUiThread { showDownloadSaved(safeName, contentType, savedUri) }
            } catch (_: Throwable) {
                toastDownloadFailed()
            }
        }.start()
    }

    private fun showDownloadSaved(name: String, mime: String, uri: Uri) {
        if (isFinishing || isDestroyed) return
        Snackbar.make(
            binding.root,
            getString(R.string.download_saved, name),
            Snackbar.LENGTH_LONG,
        ).setAction(R.string.open) { openSavedFile(uri, mime) }.show()
    }

    private fun openSavedFile(uri: Uri, mime: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, R.string.no_app_for_file, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toastDownloadFailed() {
        runOnUiThread {
            Toast.makeText(this, R.string.download_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        stopService(Intent(this, MonitorService::class.java))
        updateKeepScreenOn()
        maybePromptBatteryOptimization()

        if (settings.reloadRequested) {
            settings.reloadRequested = false
            settings.lastUrl = null
            loadStartUrl()
        }

        if (openedBaseUrl.isNotBlank() && openedBaseUrl != settings.baseUrl) {
            openedBaseUrl = settings.baseUrl
            settings.lastUrl = null
            loadStartUrl()
        }

        // First-run onboarding: loading the default 127.0.0.1 URL fails, so the
        // error page points at Settings. Reload as soon as the address is saved.
        if (!configuredWhenOpened && settings.isConfigured) {
            configuredWhenOpened = true
            openedBaseUrl = settings.baseUrl
            settings.lastUrl = null
            loadStartUrl()
        } else {
            configuredWhenOpened = settings.isConfigured
        }
    }

    override fun onPause() {
        super.onPause()
        binding.webView.url?.let { if (settings.isTrusted(it)) settings.lastUrl = it }
        streamingAwake = false
        updateKeepScreenOn()
    }

    override fun onStop() {
        super.onStop()
        startMonitorIfEnabled()
    }

    private fun startMonitorIfEnabled() {
        if (!settings.notificationsEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        try {
            ContextCompat.startForegroundService(this, Intent(this, MonitorService::class.java))
        } catch (_: Throwable) {
            // Background start may be refused on some OEM builds; in-app use still works.
        }
    }

    override fun onDestroy() {
        binding.webView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val MAX_DOWNLOAD_BYTES = 32L * 1024 * 1024
    }
}
