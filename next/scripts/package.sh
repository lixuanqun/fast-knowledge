#!/usr/bin/env bash
# Fast Knowledge 3.0 · M0 一键打包
# 产物：单 Jar（前后端同端口 18080，静态资源由 Boot 托管）
# 用法：./package.sh   （在 next/ 目录或本目录执行）
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"

echo "==> [1/3] 构建前端（next/web）"
cd "$DIR/../web"
npm run build

echo "==> [2/3] 并入静态资源（next/server/src/main/resources/static）"
STATIC="$DIR/../server/src/main/resources/static"
rm -rf "$STATIC"
mkdir -p "$STATIC"
cp -r dist/* "$STATIC/"

echo "==> [3/3] 打包后端单 Jar"
cd "$DIR/../server"
mvn -q -B -DskipTests package
JAR=$(ls target/fk-next-server-*.jar | head -1)
echo ""
echo "✅ 打包完成：$JAR"
echo "   运行：java -jar $JAR（访问 http://<host>:18080）"
echo "   必要环境变量：AGENTSCOPE_OPENAI_* / FK_JWT_SECRET（见 deploy.md）"
