#!/usr/bin/env bash
# Kive 3.0 · 备份(H2 文件库 + 配置)——Runbook 见 docs/next/部署与备份.md
# 用法:./backup.sh [输出目录,默认 ./backups]
# 纪律:运行中 H2 文件被锁/有脏页,文件级备份必须停机执行(生产 Runbook 强制项)
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
OUT="${1:-$DIR/backups}"
STAMP="$(date +%Y%m%d-%H%M%S)"

if [ -f "$DIR/fk-next.pid" ] && kill -0 "$(cat "$DIR/fk-next.pid")" 2>/dev/null; then
  echo "❌ 服务运行中,拒绝文件级备份(H2 单文件库需停机静默点)。"
  echo "   流程:./stop.sh && ./backup.sh && ./start.sh"
  exit 2
fi
mkdir -p "$OUT"
TARGET="$OUT/kive-backup-$STAMP.tar.gz"
tar -czf "$TARGET" -C "$DIR" data .env 2>/dev/null || tar -czf "$TARGET" -C "$DIR" data
echo "✅ 备份完成:$TARGET"
echo "   恢复:./restore.sh $TARGET"
