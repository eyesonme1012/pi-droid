#!/usr/bin/env sh
# 项目检查命令：lint + 单元测试 + debug 构建。任何一步失败即非零退出。
set -eu
cd "$(dirname "$0")/.."

./gradlew --offline --console=plain check assembleDebug
# 构建完停掉 gradle/kotlin 守护进程，避免 ~1.8G 常驻在 pi-web 服务 cgroup
./gradlew --stop >/dev/null 2>&1 || true
