#!/usr/bin/env bash
# Kive 3.0 · 离线交付包(气隙/内网):单 Jar + 启停/备份脚本 + systemd 单元 + Runbook
# 用法:./offline-pack.sh [jar路径]   产物:dist/kive-offline-<stamp>.tar.gz
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="${1:-$(ls "$DIR"/../server/target/fk-next-server-*.jar 2>/dev/null | head -1)}"
[ -f "$JAR" ] || { echo "未找到 Jar,先执行 ./package.sh 或显式传入"; exit 1; }
STAMP="$(date +%Y%m%d)"
WORK="$DIR/../dist/kive-offline-$STAMP"
rm -rf "$WORK"; mkdir -p "$WORK/bin" "$WORK/conf"

cp "$JAR" "$WORK/bin/kive-server.jar"
for s in start.sh stop.sh package.sh backup.sh restore.sh deploy.md; do
  [ -f "$DIR/$s" ] && cp "$DIR/$s" "$WORK/bin/"
done
cp "$DIR/kive.service" "$WORK/conf/" 2>/dev/null || true
cat > "$WORK/conf/.env.template" <<'ENV'
# LLM(OpenAI 兼容;纯内网请指向自建 Ollama/vLLM)
export AGENTSCOPE_OPENAI_BASE_URL=
export AGENTSCOPE_OPENAI_API_KEY=
export AGENTSCOPE_OPENAI_MODEL=qwen-plus
# Embedding(留空=纯关键词检索,可纯内网无 embedding 运行)
export FK_EMBEDDING_BASE_URL=
export FK_EMBEDDING_API_KEY=
export FK_EMBEDDING_MODEL=text-embedding-v3
# JWT(生产必改)
export FK_JWT_SECRET=
export FK_PORT=18080
ENV
cp "$DIR/../docs/next/部署与备份.md" "$WORK/RUNBOOK.md" 2>/dev/null || true
cat > "$WORK/INSTALL.txt" <<'TXT'
Kive 离线安装(气隙环境):
1. 解压本包到 /opt/kive
2. cp conf/.env.template bin/.env 并填写(纯内网可留空 embedding)
3. cd bin && ./start.sh        # 或按 conf/kive.service 配 systemd
4. 访问 http://<host>:18080  默认 admin/admin123(首登即改)
备份:bin/backup.sh  恢复:bin/restore.sh <tar.gz>
TXT
cd "$DIR/../dist" && tar -czf "kive-offline-$STAMP.tar.gz" "kive-offline-$STAMP"
echo "✅ 离线包:dist/kive-offline-$STAMP.tar.gz"
