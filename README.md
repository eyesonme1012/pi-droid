# Pi Droid

把 [Pi Web](https://github.com/agegr/pi-web) 装进 Android 的最小原生壳。
Web 前端完全复用，原生层只做 WebView 做不了或做得不好的事。

- 包名：`dev.pi.droid`
- Android 8.0+（minSdk 26），targetSdk 35
- Kotlin + ViewBinding，无第三方 UI 框架

![设置页](docs/screenshots/settings.png)

## 功能

**连接**

- 服务器地址可配，支持局域网 HTTP/HTTPS 和 `adb reverse` 的 `127.0.0.1`
- 地址与访问密码用 Android Keystore 加密保存
- 测试连接（只读，不会改写已保存配置）
- 清除登录数据（Cookie、localStorage、IndexedDB、HTTP Auth、WebView 缓存）并自动重载页面

**原生体验**

- 顶部原生栏：标题 + 刷新 + 设置 + 页内搜索 + 更多（分享链接 / 在系统浏览器打开），没有底栏
- 页内搜索：输入即高亮，带「第 n/共 m」计数与上一个/下一个；返回键先关搜索再退页面
- 状态栏 / 导航栏沉浸：跟随页面真实背景色，冷启动复用上次颜色避免白闪
- 返回键优先在 WebView 内后退；连续按两次退出
- 首次启动未配置地址时，错误页直接说明怎么填，而不是只给一句加载失败
- 可设置浏览时保持屏幕常亮；流式输出时自动保持

**通知**

- 退到后台后前台服务轮询任务状态（10s 起步，网络失败时退避到 60s），完成或等待输入时通知
- 汇总通知：多条会话通知折叠成一条，划掉汇总会一并清掉子通知
- 通知栏直接回复或停止（`POST /api/agent/{id}`）
- 任务通知提示音可单独关闭：改用静音通道，通知照常出现但不响铃不振动
- 任务完成（一轮工作结束）后可自动把 App 拉回前台并打开该会话；Android 10+ 需授予「显示在其他应用上层」，未授权时退回通知的 fullScreenIntent（锁屏可直接弹起）
- 设置页实时显示系统通知、通知通道、后台监控、电池优化状态
- 通知栏回复/停止失败时保留原通知，并提示“操作未送达”
- 一键跳转系统通知设置 / 电池优化白名单

**文件与分享**

- `<input type=file>` 走系统文件选择器，支持拍照
- 下载走 `DownloadManager`；`blob:` 下载通过 JS bridge 存到 `Download/PiDroid`，保存后可直接点「打开」
- 从其他 App 分享文本、或选中文本后「更多 → Pi Droid」，自动复制到剪贴板
- 深链：`pidroid://session/<id>`、`pidroid://settings`、`pidroid://new`

**设置页**

- 顶部工具栏与底部都有「保存」，键盘「完成」也能保存
- 有未保存改动时返回会先确认；旋转屏幕不会丢掉正在编辑的内容
- 地址非法时自动滚回顶部并高亮输入框（保存按钮在页面底部）
- 关闭「外部链接用系统浏览器打开」时，网页链接改为在 App 内打开，不再静默无响应

**安全**

- WebView 只允许配置的 origin（scheme + host + port）在 App 内导航
- 外链默认交给系统浏览器（可关闭，关闭后在 App 内打开）；TLS 错误一律取消，不提供"忽略证书"开关
- 支持 `WebMessageListener` 的 WebView 使用 origin + 主 frame 校验；老 WebView 回退到“每页随机 token”的 JS bridge，跨域 iframe 无法调用原生方法
- 非回环地址使用 HTTP 时，设置页显示明文传输警告
- `allowBackup=false`，FileProvider 不导出；EncryptedSharedPreferences 不可用时会明确提示
- 通知回复/停止只在服务端确认成功后移除通知

## 快速开始

服务端（同一局域网）：

```bash
PI_WEB_PASSWORD='long-random-password' pi-web -H 0.0.0.0
```

USB 调试（服务只监听 127.0.0.1 时）：

```bash
adb reverse tcp:30141 tcp:30141
```

然后在 App 设置里填：

- 局域网：`http://<电脑IP>:30141`
- USB：`http://127.0.0.1:30141`

## 构建

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 JDK 17+、Android SDK Platform 35、Build-Tools 35。
aarch64 构建机的 `aapt2` 处理方式见 [docs/BUILD.md](docs/BUILD.md)。

## 权限

| 权限 | 用途 |
|---|---|
| `INTERNET` | 访问 Pi Web |
| `POST_NOTIFICATIONS` | 任务完成/等待输入通知 |
| `FOREGROUND_SERVICE` / `..._DATA_SYNC` | 后台轮询任务状态 |
| `WAKE_LOCK` | 流式输出时保持屏幕常亮 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 引导用户把 App 加入电池白名单 |
| `WRITE_EXTERNAL_STORAGE`（≤ Android 9） | 保存下载文件 |

## 安全说明

- **HTTP 仅限可信网络。** 应用允许明文流量（局域网 / `adb reverse` 需要），密码以 Basic Auth 传输，可被同网段嗅探。跨网络访问请用 HTTPS 反向代理或 VPN。
- TLS 证书错误不会绕过；暂未实现证书指纹固定。
- 访问密码只用于原生后台请求（通知轮询、通知栏回复、下载等）；页面登录仍由 Pi Web 自己的 Cookie 负责。
- 仓库不包含任何凭证。

## 项目结构

```
app/src/main/java/dev/pi/droid/
├─ MainActivity.kt                 WebView 生命周期、返回键、深链、文件选择、下载
├─ PiWebViewClient.kt              origin 白名单、SSL、错误页
├─ PiChromeClient.kt               进度、文件选择、权限拒绝
├─ PiBridge.kt                     JS ↔ Kotlin 兼容层（每页 token，老 WebView）
├─ PiBridgeListener.kt             WebMessageListener（origin + main-frame 校验）
├─ SettingsStore.kt                EncryptedSharedPreferences + 普通偏好
├─ SettingsActivity.kt             地址、密码、通知、电池、常亮、外链
├─ PiApi.kt                        OkHttp + WebView Cookie + Basic Auth
├─ AgentMonitor.kt                 轮询状态并 diff 出 started/completed/awaiting
├─ MonitorService.kt               前台服务，10s 轮询，无运行任务 1h 后自停
├─ PiNotifier.kt                   通道、常驻通知、完成/等待输入通知 + RemoteInput
├─ NotificationActionReceiver.kt   通知栏回复 / 停止
├─ BatteryOptimization.kt          电池优化状态查询与跳转
└─ DownloadHelper.kt               DownloadManager 下载
```

WebView 注入脚本：`app/src/main/assets/pi_bridge.js`（分享 polyfill、blob 下载、流式状态、状态栏配色）。

## 已知限制

- 通知靠轮询，不是推送；WebView 不支持 Push API。实时通知需要服务端接 FCM 或自建通道。
- 分享图片不会自动插入输入框（受控输入无法可靠注入），只处理文本。
- 终端没有原生快捷键条（Esc / Tab / Ctrl / 方向键）。
- 暂未做证书指纹固定。
- 后台服务在部分国产 ROM 上仍需手动允许自启动/无限制。
- 只有 debug 构建，尚未配置 release 签名与混淆；JVM 单测覆盖差集/退避/去抖，暂无 UI 自动化测试。

## 版本

当前 `1.02`（versionCode 102）。构建产物不进仓库，发布包通过 [Releases](https://github.com/eyesonme1012/pi-droid/releases) 提供。
