# 构建说明

## 常规环境（x86_64）

- JDK 17+
- Android SDK Platform 35
- Build-Tools 35

```bash
./gradlew assembleDebug
```

`local.properties` 里的 `sdk.dir` 指向本机 SDK；该文件被 `.gitignore` 忽略，不要提交。

## aarch64 构建机

Google 的 Build-Tools 里 `aapt2` 只有 x86_64 版本，aarch64 机器需要 qemu 包装：

1. 安装 `qemu-user-static`
2. 建一个包装脚本，例如 `/opt/android-sdk/bin/aapt2`：

```bash
#!/bin/sh
exec /usr/bin/qemu-x86_64-static /opt/android-sdk/build-tools/35.0.0/aapt2 "$@"
```

3. 在 `~/.gradle/gradle.properties` 指定：

```properties
android.aapt2FromMavenOverride=/opt/android-sdk/bin/aapt2
```

普通 x86_64 机器不需要以上配置。

## Release 构建（尚未启用）

当前只有 debug 构建。要发布 release 还需要：

- 生成 keystore 并在 `app/build.gradle.kts` 配置 `signingConfigs`
- 打开 `isMinifyEnabled` 与 `isShrinkResources`
- 确认 `proguard-rules.pro` 覆盖反射/JS bridge 相关类

## 产物

```bash
app/build/outputs/apk/debug/app-debug.apk
```

仓库里 `dist/` 被忽略，发布包请走 GitHub Releases。
