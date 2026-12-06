# pi-droid 项目规则

- 完成 = `./scripts/check.sh` 通过（lint 错误会中断构建，不要留 baseline）。
- 只提交源码与资源；`local.properties`、`app/build/`、`dist/` 不入库。
- 改 WebView/JS bridge 需同时验证 `PiWebViewClient`、`PiBridge` 的 origin 校验。
- aarch64 构建机的 aapt2 包装见 `docs/BUILD.md`，不改全局 Gradle 配置。
