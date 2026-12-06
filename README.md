# Pi Droid

把 [Pi Web](https://github.com/agegr/pi-web) 包成一个 Android App 的最小原生壳。
Web 前端完全复用，原生层只做 WebView 做不了或做得不好的事。

包名 `dev.pi.droid`，minSdk 26，targetSdk 35，Kotlin + ViewBinding。

## 现在能做什么

- **服务器地址可配**：局域网 HTTP / HTTPS / `adb reverse` 的 `127.0.0.1` 都行，地址和密码用 Keystore 加密保存在本地。
- **顶部原生栏**：页面标题 + 刷新 + 设置按钮；没有底栏。
- **WebView 加固**：只允许配置的 origin 在 App 内导航；外链走系统浏览器；TLS 错误一律取消，不提供“忽略证书”开关。
- **状态栏沉浸**：edge-to-edge + 透明状态栏/导航栏，关闭导航栏对比 scrim；JS 读取页面顶部真实背景色回传原生，状态栏底色和图标明暗跟随 pi-web 主题，冷启动也会复用上次颜色避免白闪。
  顶部状态栏由原生顶栏负责，pi-web 顶栏的 `env(safe-area-inset-top)` 通过注入 CSS 归零，避免双倍留白。
- **后台通知**：退到后台后前台服务每 10s 轮询 `/api/agent/running`，任务完成或等待输入时发通知。
- **通知栏回复 / 停止**：直接 `POST /api/agent/{id}`，回复会作为新 prompt，停止发送 `abort`。
- **深链**：`pidroid://session/<id>` 直接打开会话，`pidroid://settings` 打开设置。
- **文件**：`<input type=file>` 走系统文件选择器，支持拍照；下载走 `DownloadManager`，`blob:` 下载通过 JS bridge 保存到 `Download/PiDroid`。
- **分享进入**：从别的 App 分享文本给 Pi Droid，会复制到剪贴板并提示粘贴。
- **Keep awake**：设置里可常亮，页面流式输出时也会自动保持常亮。
- **设置入口**：主界面右上角的齿轮按钮；也可以长按桌面图标选“设置”，或访问 `pidroid://settings`。
- **通知权限**：首次启动会弹系统授权；设置页会实时显示系统通知/通知通道状态，按钮可直接跳到对应的系统设置页。

## 构建

```bash
cd pi-droid
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

常规 x86_64/arm64 开发机只需要装 JDK 17+ 和 Android SDK Platform 35 / Build-Tools 35。
本仓库的 `local.properties` 指向 `/opt/android-sdk`，按自己机器改。

> 当前这台构建机是 aarch64，而 Google 的 Build-Tools 里 `aapt2` 只有 x86_64。
> 这里用 `qemu-user-static` 跑 aapt2，并在 `~/.gradle/gradle.properties` 里设置：
>
> ```properties
> android.aapt2FromMavenOverride=/opt/android-sdk/bin/aapt2
> ```
>
> 其中 `/opt/android-sdk/bin/aapt2` 是一个 `exec qemu-x86_64-static .../aapt2 "$@"` 的包装脚本。
> 普通 x86_64 机器不需要这个配置。

## 首次连接

服务端：

```bash
PI_WEB_PASSWORD='long-random-password' pi-web -H 0.0.0.0
```

USB 调试（服务只监听 127.0.0.1 时）：

```bash
adb reverse tcp:30141 tcp:30141
```

App 里地址填 `http://127.0.0.1:30141`；走局域网则填 `http://<电脑IP>:30141`，并确保手机能访问该端口。

## 结构

```
app/src/main/java/dev/pi/droid/
├─ MainActivity.kt            WebView 生命周期、返回键、深链、文件选择、下载、剪贴板
├─ PiWebViewClient.kt         origin 白名单、SSL、错误页
├─ PiChromeClient.kt          进度、文件选择
├─ PiBridge.kt                JS ↔ Kotlin（share/copy/saveBase64/keepAwake）
├─ SettingsStore.kt           EncryptedSharedPreferences + 普通偏好
├─ SettingsActivity.kt        地址、密码、通知、常亮、外链、清 Cookie
├─ PiApi.kt                   OkHttp + WebView Cookie + Basic Auth
├─ AgentMonitor.kt            轮询状态并 diff 出 started/completed/awaiting
├─ MonitorService.kt          前台服务，10s 轮询，1h 空闲自停
├─ PiNotifier.kt              通道、常驻通知、完成/等待输入通知 + RemoteInput
├─ NotificationActionReceiver.kt  通知栏回复 / 停止
└─ DownloadHelper.kt          DownloadManager 下载（带 Cookie）
```

前端注入脚本：`app/src/main/assets/pi_bridge.js`，负责 `navigator.share` polyfill、blob 下载辅助和流式状态监听。

## 已知限制 / 下一步

- 通知靠轮询（10s），不是 Web Push；WebView 不支持 Push API。要做实时可以给服务端加一个 FCM/自建推送通道。
- 分享图片目前没有自动插入 composer（React 受控输入无法可靠注入），只处理文本。
- 终端没有原生快捷键条（Esc/Tab/Ctrl/方向键），下一步可做键盘上方 accessory row。
- 没有自签证书指纹固定；需要的话在 `SettingsStore` 加 pin，再在 `onReceivedSslError` 校验。
- 前台服务在部分国产 ROM 上可能被后台限制，需要用户手动允许自启动/无限制。
