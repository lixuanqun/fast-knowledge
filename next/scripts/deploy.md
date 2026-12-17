# Fast Knowledge 3.0 · M0 部署说明

## 构建与运行（本地/Linux 通用）

```bash
# 1. 一键打包（前端构建 → 静态资源并入 → 后端单 Jar）
cd next/scripts && ./package.sh

# 2. 配置环境变量（.env 或导出）
cat > next/scripts/.env << 'EOF'
export AGENTSCOPE_OPENAI_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
export AGENTSCOPE_OPENAI_API_KEY=<your-key>
export AGENTSCOPE_OPENAI_MODEL=qwen-plus
export FK_JWT_SECRET=<random-long-secret>   # 必配！未配置则重启即登录失效
export FK_PORT=18080
EOF

# 3. 启动 / 停止
cd next/scripts && ./start.sh && ./stop.sh
```

访问 `http://<host>:18080` → 登录（M0 默认 `admin / admin123`）→ 问答 / 页面编辑。

## 前置条件

| 项 | 要求 |
|----|------|
| Java | 21+（LTS） |
| Node.js | 20+（仅构建期需要） |
| Maven | 3.8+（仅构建期需要） |
| LLM | 任意 OpenAI 兼容端点（DashScope/DeepSeek/Ollama 等，LLM 中立） |

数据目录：`next/server/data/`（H2 文件库；MySQL 切换改 `application.yml` datasource + 平台方言，schema.sql 幂等双兼容）。

## 必要环境变量

| 变量 | 说明 |
|------|------|
| `FK_JWT_SECRET` | **必配**（生产）。未配置 = 随机兜底，重启后所有登录失效 |
| `AGENTSCOPE_OPENAI_BASE_URL` | LLM 端点（OpenAI 兼容） |
| `AGENTSCOPE_OPENAI_API_KEY` | LLM 密钥 |
| `AGENTSCOPE_OPENAI_MODEL` | 模型名（默认 qwen-plus） |

## 当前边界（M0）

- 认证：本地账号（admin 引导）；LDAP/OIDC 见 M3
- MCP 端点 `/mcp`：M0 未做 API Key 鉴权——生产使用需网络层限制
- 审计：问答历史已落 `fk_qa_session`，操作审计 M1 补
- 备份：`data/` 目录整目录拷贝即备份（Runbook M1 补）
