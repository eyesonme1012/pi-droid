# STATE

目标：通知系统修复落地（聚合 / 退避 / 去抖 / 单测），修掉"多会话刷屏"和"断网静默停服"。
在做：两条 review 意见已补，改动留在工作区待提交。
下一步：① 合并（或先打 APK 试用）② 提交 review 补丁 ③ 更新 CHANGELOG.md。
卡住：无。

## 已补的两条 review 意见

1. `PiNotifier.activeSessionIds` 已给单条通知加 `setDeleteIntent`，用户划掉时经
   `NotificationActionReceiver` 同步移除记账，并在组内为空时取消 summary。
2. `EventDebouncer.lastEmittedAt` 已在每次查表前清理窗口外条目，并加了单测。

## 验收

```bash
./scripts/check.sh            # gradle check + assembleDebug（离线：加 --offline）
./gradlew --offline test      # 7 个单测
```

当前结果：BUILD SUCCESSFUL，8/8 通过。

## 背景

监控链路：`MonitorService` 轮询 `/api/agent/running` → `AgentMonitor` 差集出事件 →
`PiNotifier` 发通知（每会话一个 id）。本轮改动文件：
`AgentMonitor.kt` `MonitorService.kt` `PiNotifier.kt` `NotificationActionReceiver.kt`
`PollBackoff.kt`（新）`EventDebouncer.kt`（新）`app/src/test/…`（新）
