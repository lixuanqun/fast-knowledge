import { authHeaders } from './auth.js';
/** 页面 CRUD + 审核转正 API（M0.5：状态机 DRAFT/PUBLISHED/REJECTED） */

export async function listPages(spaceId = 'default', status = null) {
    const qs = new URLSearchParams({ spaceId });
    if (status) qs.set('status', status);
    const resp = await fetch(`/api/pages?${qs}`, { headers: authHeaders() });
    return resp.json();
}

export async function getPage(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}`, { headers: authHeaders() });
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    return resp.json();
}

export async function createPage(title, contentMd, spaceId = 'default') {
    const resp = await fetch('/api/pages', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ title, contentMd, spaceId }),
    });
    return resp.json();
}

export async function savePage(pageId, title, contentMd, baseUpdatedAt = null) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}`, {
        method: 'PUT',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ title, contentMd, baseUpdatedAt }),
    });
    if (resp.status === 409) {
        return { ok: false, conflict: true, body: await resp.json() };
    }
    return { ok: resp.ok, conflict: false };
}

/** M2-F:AI 原始快照 vs 当前内容(审核台 diff 视图) */
export async function getAiDraft(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/ai-draft`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}

/** M2-D 段落锁 */
export async function acquireLock(pageId, lockKey) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/lock`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ lockKey }),
    });
    return { ok: resp.ok, status: resp.status, msg: resp.ok ? '' : await resp.text() };
}
export async function heartbeatLock(pageId, lockKey) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/lock/heartbeat`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ lockKey }),
    });
    return resp.ok;
}
export async function releaseLocks(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/lock`, {
        method: 'DELETE', headers: authHeaders(),
    });
    return resp.ok;
}
export async function listLocks(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/locks`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}

/** 转正：DRAFT → PUBLISHED（服务端比对 ai_draft_md 记 AS_IS/EDITED） */
export async function publishPage(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/publish`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}

/** 驳回：DRAFT → REJECTED（保留记录，进采纳率分母） */
export async function rejectPage(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/reject`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
    });
    return { ok: resp.ok, status: resp.status };
}

/** 采纳率观测（战略指令 §4.2-2）：{aiDrafts, publishedAsIs, publishedEdited, rejected, pending, openGaps, adoptionRate} */
export async function getReviewStats(spaceId = 'default') {
    const resp = await fetch(`/api/review/stats?spaceId=${encodeURIComponent(spaceId)}`, { headers: authHeaders() });
    return resp.json();
}

/** OPEN 知识缺口列表（M1-A 感知层：检索零命中累积） */
export async function listGaps(limit = 20) {
    const resp = await fetch(`/api/review/gaps?limit=${limit}`, { headers: authHeaders() });
    return resp.json();
}

/** 立即巡检：缺口 → AI 自动起草候选（§4.2-1 执行层；耗时取决于缺口数×LLM） */
export async function runInspect() {
    const resp = await fetch('/api/review/inspect', { method: 'POST', headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}

/** 忽略缺口（不再自动起草） */
export async function ignoreGap(gapId) {
    const resp = await fetch(`/api/review/gaps/${gapId}/ignore`, { method: 'POST', headers: authHeaders() });
    return resp.ok;
}

/** 验证队列：已发布但未背书/背书过期 + 每页最新 AI 质检建议（M2-A） */
export async function listVerifyQueue(spaceId = 'default') {
    const resp = await fetch(`/api/review/verify-queue?spaceId=${encodeURIComponent(spaceId)}`, { headers: authHeaders() });
    return resp.json();
}

/** 人工背书（默认 180 天有效期） */
export async function verifyPage(pageId, days = 180) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/verify?days=${days}`, {
        method: 'POST', headers: authHeaders(),
    });
    return { ok: resp.ok, status: resp.status };
}

export async function unverifyPage(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}/unverify`, {
        method: 'POST', headers: authHeaders(),
    });
    return { ok: resp.ok, status: resp.status };
}

/** 手动 AI 质检巡检（日常为每日定时） */
export async function runVerifyInspect() {
    const resp = await fetch('/api/review/verify-inspect', { method: 'POST', headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}

/** OPEN 冲突候选（M2-B：新页转正时与既有已发布页相似度超阈） */
export async function listConflicts(limit = 20) {
    const resp = await fetch(`/api/review/conflicts?limit=${limit}`, { headers: authHeaders() });
    return resp.json();
}

/** 冲突裁决：REPLACE=新取代旧(旧页 SUPERSEDED) / COEXIST=并存 / DISMISS=误报 */
export async function resolveConflict(conflictId, action) {
    const resp = await fetch(`/api/conflicts/${conflictId}/resolve?action=${action}`, {
        method: 'POST', headers: authHeaders(),
    });
    return { ok: resp.ok, status: resp.status };
}

/** M1-K 图谱:grounding 待裁决队列 */
export async function listGroundings(spaceId = 'default') {
    const resp = await fetch(`/api/kg/groundings?spaceId=${encodeURIComponent(spaceId)}`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}

/** grounding 裁决:NEW=新建实体 / MERGED=并入既有 / IGNORED=忽略 */
export async function decideGrounding(groundingId, action, spaceId = 'default', mergedTo = '') {
    const resp = await fetch(`/api/kg/groundings/${groundingId}/decide`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ action, spaceId, mergedTo }),
    });
    return { ok: resp.ok, status: resp.status };
}

export async function getKgStats(spaceId = 'default') {
    const resp = await fetch(`/api/kg/stats?spaceId=${encodeURIComponent(spaceId)}`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}
