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
