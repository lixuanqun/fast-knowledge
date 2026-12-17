import { authHeaders } from './auth.js';
/** 模型配置与用户管理 API（M1-F，系统 ADMIN 专属） */
export async function getConfig() {
    const resp = await fetch('/api/config', { headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}

export async function saveConfig(payload) {
    const resp = await fetch('/api/config', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(payload),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : await resp.text() };
}

export async function testLlm(params) {
    const resp = await fetch('/api/config/llm/test', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(params),
    });
    return await resp.json();
}

export async function testEmbed(params) {
    const resp = await fetch('/api/config/embed/test', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(params),
    });
    return await resp.json();
}

/** M1-L LLM 用量(按场景聚合,近 N 天) */
export async function getLlmUsage(days = 30) {
    const resp = await fetch(`/api/ops/llm-usage?days=${days}`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}

/** M2-C 贡献榜(编写/审核/驳回/背书加权) */
export async function getContrib() {
    const resp = await fetch('/api/ops/contrib', { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}

/** M3 连接器:手动触发目录同步 + 状态 */
export async function syncConnector() {
    const resp = await fetch('/api/connectors/sync', { method: 'POST', headers: authHeaders() });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}
export async function connectorStatus() {
    const resp = await fetch('/api/connectors/status', { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}

/** MCP client 连通性测试:列远端工具(M1-J) */
export async function testMcp() {
    const resp = await fetch('/api/mcp/client/tools', { headers: authHeaders() });
    return await resp.json();
}

export async function listUsers() {
    const resp = await fetch('/api/users', { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}

export async function createUser(payload) {
    const resp = await fetch('/api/users', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(payload),
    });
    return { ok: resp.ok, status: resp.status };
}

export async function setUserRole(userId, role) {
    const resp = await fetch(`/api/users/${userId}/role`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ role }),
    });
    return { ok: resp.ok, status: resp.status };
}

export async function setUserStatus(userId, status) {
    const resp = await fetch(`/api/users/${userId}/status`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ status }),
    });
    return { ok: resp.ok, status: resp.status };
}

export async function resetPassword(userId, password) {
    const resp = await fetch(`/api/users/${userId}/password`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ password }),
    });
    return { ok: resp.ok, status: resp.status };
}
