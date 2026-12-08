# STATE

目标：通知系统修复落地（聚合 / 退避 / 去抖 / 单测），修掉"多会话刷屏"和"断网静默停服"。
在做：分支 `fix/notifications` 已提交 `c5b44d8`，等待合并到 `main`。
下一步：① 合并（或先打 APK 试用）② 补两条 review 意见 ③ 更新 CHANGELOG.md。
卡住：无。

## 待补的两条 review 意见

1. `PiNotifier.activeSessionIds` 未处理"用户手动划掉通知"→ 给单条通知加 `setDeleteIntent`
   同步移除记账，否则组摘要可能残留。
2. `EventDebouncer.lastEmittedAt` 无过期清理 → 长期运行会缓慢增长（数量级很小，可加窗口外清理）。

## 验收

```bash
./scripts/check.sh            # gradle check + assembleDebug（离线：加 --offline）
./gradlew --offline test      # 7 个单测
```

当前结果：BUILD SUCCESSFUL，7/7 通过。

## 背景

监控链路：`MonitorService` 轮询 `/api/agent/running` → `AgentMonitor` 差集出事件 →
`PiNotifier` 发通知（每会话一个 id）。本轮改动文件：
`AgentMonitor.kt` `MonitorService.kt` `PiNotifier.kt` `NotificationActionReceiver.kt`
`PollBackoff.kt`（新）`EventDebouncer.kt`（新）`app/src/test/…`（新）
