#!/usr/bin/env sh
# 项目检查命令：lint + 单元测试 + debug 构建。任何一步失败即非零退出。
set -eu
cd "$(dirname "$0")/.."

./gradlew --offline --console=plain check assembleDebug
