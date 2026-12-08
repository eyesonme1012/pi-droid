# 批次 1 实施说明（W1–W4）

## 改动概览

### W1 通知聚合缺失
- `PiNotifier` 新增 `SUMMARY_NOTIFICATION_ID = 1002`，并抽 `GROUP_SESSIONS = "pi_sessions"`。
- 新增 `notifySummary()`：`NotificationCompat.InboxStyle`，展示最近 5 条会话标题，`autoCancel = true`，`setGroup(...)` + `setGroupSummary(true)`。
- `notifyEvent()` 每次成功发单条通知后：
  - 记录当前会话标题（`recentTitles` 保留最近 5 条）；
  - 把该通知 id 加入 `activeSessionIds`；
  - 调用 `notifySummary()` 更新汇总。
- 新增 `cancelSessionNotification(context, sessionId)`：取消单条通知；若组内已无通知，则同时取消 summary。
- `NotificationActionReceiver` 成功回复/停止后改调 `PiNotifier.cancelSessionNotification(...)`。
- 新增字符串 `session_summary_title`（Pi 任务通知）、`session_summary_text`（最近会话）。

### W2 轮询无退避 + 断网静默停服
- 新增纯类 `PollBackoff`：退避序列 `10s → 20s → 40s → 60s`，上限 60s；`onFailure()` 递增，`onSuccess()` 立即回到 10s。
- `MonitorService`：
  - `result == null`（网络/服务端失败）只进入退避，并将 `idlePolls` 归零（打破“连续成功空闲”计数），永不因此停服。
  - 只有“成功轮询且无 running/awaiting 会话”才累加 `idlePolls`。
  - 空闲停服条件改为 `idlePolls >= 360`（连续成功且无运行/等待会话）。
  - 保持 `START_STICKY` 语义不变。
- 删除固定 `POLL_INTERVAL_MS`。

### W3 事件重复通知
- 新增纯类 `EventDebouncer`：按 `(eventType, sessionId)` 对 AWAITING/COMPLETED 做 30s 去抖，时钟可注入；STARTED 仅作簿记、直接放行。
- `AgentMonitor` 构造改为接收 `suspend () -> RunningState?` + `EventDebouncer`，在返回事件前过滤重复事件，状态仍按原始差集更新。
- `MonitorService` 通过 `pollState = { api.runningState() }` 注入真实轮询。

### W4 缺单元测试
- 新增 `app/src/test/java/dev/pi/droid/`：
  - `AgentMonitorTest`：running→awaiting、running→completed、抖动不重复触发。
  - `PollBackoffTest`：失败序列与恢复。
  - `EventDebouncerTest`：30s 内第二次同类型事件被吞掉、不同类型/会话独立。
- `app/build.gradle.kts` 仅新增 `testImplementation("junit:junit:4.13.2")`。
- `scripts/check.sh` 的 gradle 命令加 `--offline`。

## 验证

```bash
./gradlew --offline test
./scripts/check.sh
```

结果：`BUILD SUCCESSFUL`，7 个 JVM 单测全部通过，`lint` + `test` + `assembleDebug` 通过。

## Review 补丁（批次 1 后续）

### 1. 用户划掉通知时同步记账
- `PiNotifier` 新增 `ACTION_DISMISS`，单条事件通知设置 `setDeleteIntent(...)`，指向 `NotificationActionReceiver`。
- Receiver 收到 dismiss 后不再走网络，直接调用 `handleNotificationDismissed()`：从 `activeSessionIds` 移除对应 id；若组内已无通知，清空 `recentTitles` 并取消 summary。
- 回复/停止成功的 `cancelSessionNotification()` 复用同一套 `removeActiveSession()`。

### 2. 去抖状态过期清理
- `EventDebouncer.shouldEmit()` 在查表前调用 `pruneExpired(now)`，删除 `now - last >= windowMs` 的条目，避免长期运行缓慢增长。
- 新增 `trackedEventCount()` 供测试断言。
- `EventDebouncerTest` 新增 `expiredTimestampsArePruned`：两条旧记录在 30s 后只保留新 key。

验证：`./scripts/check.sh` 通过，8 个 JVM 单测全部通过（`AgentMonitorTest` 3 + `EventDebouncerTest` 3 + `PollBackoffTest` 2）。

未提交任何改动（按要求留在工作区）。

# 批次 2：交互打磨（人性化）

目标：把"能跑"补成"用起来不别扭"，不引入新依赖、不改 WebView 安全边界。

## 修掉的体验问题（真实 bug）

1. **关掉「外部链接用系统浏览器打开」后点外链没反应**
   - `MainActivity.handleExternalUrl()` 在开关关闭时直接 return，但 `shouldOverrideUrlLoading`
     已经拦掉了导航，结果链接被静默丢弃。
   - 现在：`PiWebViewClient` 对 http(s) 且开关关闭时返回 false（留在 WebView 内），
     `MainActivity.handleExternalUrl()` 只负责 `mailto:`/`tel:` 和强制外跳。
2. **设置页保存失败看不到提示**
   - 错误显示在页面顶部，保存按钮在底部，用户以为按钮坏了。
   - 现在：`showInvalidUrl()` 滚回顶部 + 聚焦输入框 + Toast 提示，`testConnection` 复用同一套校验。
3. **设置页返回丢改动**
   - 现在：`formSnapshot()` 对比最后一次保存，返回/左上角箭头会弹「保存并退出 / 放弃改动 / 继续编辑」。
   - `SettingsActivity` 加 `configChanges` + `windowSoftInputMode="adjustResize"`，旋转和键盘不再丢输入。
4. **通知汇总划掉后子通知变孤儿**
   - 汇总通知补 `setDeleteIntent(ACTION_DISMISS_ALL)`；`NotificationActionReceiver` 新增分支，
     `PiNotifier.cancelAllSessionNotifications()` 按真实通知列表清理。
   - `recentTitles` 从 `ArrayDeque<String>` 改成 `Map<notificationId, title>`：
     - 单条通知被划掉/回复成功后，汇总列表同步去掉那一行，不再显示已消失的会话；
     - `removeActiveSession()` 以 `NotificationManager.activeNotifications` 为准，
       进程被杀重启后也不会留下过期汇总。
   - 相关方法加 `@Synchronized`，避免服务线程与广播接收器并发改状态。
5. **下载保存后只有一句 Toast**
   - 现在保存成功弹 `Snackbar`，带「打开」动作（MediaStore / FileProvider URI），
     `file_paths.xml` 补 `external-path` 供 Android 9 及以下使用。

## 补上的易用功能

6. **「更多」菜单**：提供分享当前链接、在系统浏览器打开；不可用项自动置灰。
   （初版还有后退/前进/会话列表，实测用处不大、与系统返回手势和页面内导航重复，已移除。）
7. **首次启动引导**：`SettingsStore.isConfigured` 区分"没配过"与"配过但连不上"，
   错误页标题/正文改为具体怎么填（含 `adb reverse` 提示）；从设置页保存后自动重载。
8. **设置页**：工具栏新增「保存」；键盘 `actionNext`/`actionDone`，完成键直接保存；
   「测试连接」进行中禁用按钮，避免重复点。
9. **选中文本 → Pi Droid**：新增 `ACTION_PROCESS_TEXT` intent-filter，
   和 `ACTION_SEND` 一样复制到剪贴板。

## 验证

```bash
./scripts/check.sh        # lint + test + assembleDebug，0 errors
```

- 单测 8/8 通过（AgentMonitor 3 + EventDebouncer 3 + PollBackoff 2）。
- lint 0 errors；warning 数量与改动前一致（34），无新增。

## 仍可继续做（未实现，留给后续）

- 加载被取消时（快速重载/重定向）`onReceivedError` 仍可能闪一下错误页，可加 URL 匹配过滤。
- 字缩放：`WebSettings.textZoom` + 设置项，适合小屏阅读长回答。
- 错误页加「复制错误详情」，方便反馈。
- 通知权限改为首次切后台时再请求，减少冷启动打扰。
