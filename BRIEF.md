# 任务：修复通知系统的四个问题（批次 1）

项目：pi-droid（Android WebView 壳，Kotlin，15 个源文件 1886 行）
验收：`./scripts/check.sh` 必须通过（gradle check + assembleDebug，离线可用：加 --offline）

## 背景

监控链路：MonitorService 每 10s 轮询 `/api/agent/running` → AgentMonitor 做集合差集得到
STARTED/AWAITING/COMPLETED → PiNotifier 发通知（每会话一个 id）。
已确认的缺陷（每条都要修，且要有可验证的判据）：

## W1 通知聚合缺失

`PiNotifier.notifyEvent()` 调用了 `.setGroup("pi_sessions")`，但**从未发 group summary**。
Android 8+ 下同组通知不折叠，多会话同时完成时通知栏刷屏。

要求：
- 新增 `notifySummary()`：`NotificationCompat.InboxStyle`，列出最近 5 条会话标题，id 固定（如 1002）
- 每次 notifyEvent 后更新 summary；summary 的 autoCancel 为 true
- 单条通知被 cancel 时，若组内已无通知则同时 cancel summary（NotificationActionReceiver 里成功回复后调用）

## W2 轮询无退避 + 断网静默停服

`MonitorService` 固定 `delay(10_000)`；`idlePolls > 360`（约 1 小时）就 `stopSelf()`。
问题：网络失败时 `poll()` 返回 null，`idlePolls` 也递增 → 断网 1 小时会**误判为空闲**而停服，
用户以为还在监控。且固定 10s 在移动网络下耗电。

要求：
- 区分"成功轮询且无运行会话"与"轮询失败"：只有前者累加 idle，失败时进入退避
- 退避序列 10s → 20s → 40s → 60s（上限 60s），一次成功后立即回到 10s
- 断网/服务端不可达**不得**停服；空闲停服条件改为"连续成功轮询且无运行会话 ≥ 360 次"
- 保持 `START_STICKY` 语义与现有测试通过

## W3 事件重复通知

会话状态抖动（running 集合短暂消失又出现）会重复发"完成"通知；同一会话在 30s 内
不得重复发同类型通知（AWAITING/COMPLETED 各自去抖）。

要求：
- 在 AgentMonitor 或 MonitorService 里加 per-session + per-type 的 30s 去抖
- 去抖状态要能被单测直接测到（抽成纯函数/纯类，不要塞进 Service）

## W4 缺单元测试

项目目前没有 `app/src/test`。为以上逻辑加 JVM 单测（不依赖 Android 框架）：
- AgentMonitor 差集：running→awaiting、running→completed、抖动不重复触发
- 退避策略：失败序列与恢复
- 去抖：30s 内第二次同类型事件被吞掉

要求：
- `./gradlew --offline test` 通过
- 纯 Kotlin/JUnit4，不要 Robolectric（构建环境没有）
- 若需新增依赖，只允许 `testImplementation("junit:junit:4.13.2")`（离线仓库里已有）

## 约束

- 不重构无关代码；不改 WebView/JS bridge/下载逻辑
- 保持现有字符串资源风格（新增文案加到 `res/values/strings.xml`，中文）
- 不提交 `local.properties`、`app/build/`、`dist/`
- 完成后不要自己 commit，把改动留在工作区，写 `NOTES.md` 说明改了什么、怎么验证的
