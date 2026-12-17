#!/usr/bin/env bash
# Fast Knowledge 3.0 · 启停脚本（M0：单机裸跑；systemd 集成沿 2.x install.sh 模式 M1 补）
# 用法：./start.sh [jar路径]   ./stop.sh
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="${1:-$(ls "$DIR"/../server/target/fk-next-server-*.jar 2>/dev/null | head -1)}"
if [ -z "${JAR:-}" ] || [ ! -f "$JAR" ]; then
  echo "未找到 Jar，请先执行 ./package.sh 或显式传入路径"; exit 1
fi

# 环境变量（优先读同目录 .env）
if [ -f "$DIR/.env" ]; then set -a; source "$DIR/.env"; set +a; fi

mkdir -p "$DIR/../server/data"
nohup java -jar "$JAR" \
  --server.port="${FK_PORT:-18080}" \
  > "$DIR/fk-next.log" 2>&1 &
echo $! > "$DIR/fk-next.pid"
echo "已启动 PID=$(cat "$DIR/fk-next.pid")，日志：$DIR/fk-next.log，端口：${FK_PORT:-18080}"
echo "健康检查：curl http://127.0.0.1:${FK_PORT:-18080}/actuator/health"
