# STATE

目标：pi-droid 1.03 —— 三个新功能已发布。

在做：1.03 已提交、打 tag 并发布 Release
（https://github.com/eyesonme1012/pi-droid/releases/tag/v1.03）。
当前无进行中的代码改动。

## 1.03 内容

见 `docs/releases/v1.03.md` 与 `NOTES.md`「批次 3」：

1. 页内搜索（顶栏放大镜 / 更多菜单），输入即高亮 + n/m 计数 + 上一个/下一个
2. 任务通知提示音开关（新增静音通道 `pi_events_silent_v1`）
3. 任务完成后自动切回 App 并打开该会话（需「显示在其他应用上层」权限，未授权退回 fullScreenIntent）

## 下一步（候选，按优先级）

1. 1.03 真机回归：页内搜索高亮/计数、静音通道实际投递、自动切前台端到端
2. 归档面板可见性排查：pi-web 有「归档的会话 / 恢复」面板，手机窄屏下入口是否被折叠
3. 加载取消时误闪错误页：`onReceivedError` 按主 frame URL 过滤（需先复现）
4. 字缩放：`WebSettings.textZoom` + 设置项（小屏读长回答）
5. 错误页加「复制错误详情」
6. 通知权限改到首次切后台时请求，减少冷启动打扰

## 验收

```bash
./scripts/check.sh
```

结果：BUILD SUCCESSFUL，0 lint error，37 warning（均既有类型），8/8 JVM 单测通过（debug/release 各一遍）。
APK：`dist/pi-droid-1.03-debug.apk`（7,723,774 字节，2026-12-11 22:03，sha256 1cb093e2…）。
