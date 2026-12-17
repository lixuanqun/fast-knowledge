#!/usr/bin/env bash
# Fast Knowledge 3.0 · 停止
DIR="$(cd "$(dirname "$0")" && pwd)"
if [ -f "$DIR/fk-next.pid" ]; then
  PID=$(cat "$DIR/fk-next.pid")
  if kill "$PID" 2>/dev/null; then echo "已停止 PID=$PID";
  else echo "进程 $PID 不存在（可能已退出）"; fi
  rm -f "$DIR/fk-next.pid"
else
  echo "无 pid 文件；可手动结束 java -jar fk-next-server 进程"
fi
