#!/usr/bin/env bash
# Kive 3.0 · 恢复(先停服务 → 解包 data/.env → 起服务)
# 用法:./restore.sh <backup.tar.gz>
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
SRC="${1:?用法: ./restore.sh <backup.tar.gz>}"
[ -f "$SRC" ] || { echo "备份文件不存在: $SRC"; exit 1; }

echo "==> 停止服务"
"$DIR/stop.sh" || true
echo "==> 现 data 目录改名留存(.pre-restore)"
[ -d "$DIR/data" ] && mv "$DIR/data" "$DIR/data.pre-restore-$(date +%s)" || true
echo "==> 解包恢复"
tar -xzf "$SRC" -C "$DIR"
echo "==> 启动服务"
"$DIR/start.sh"
echo "✅ 恢复完成;确认无误后可删除 data.pre-restore-* 目录"
