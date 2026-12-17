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

export async function createPage(title, contentMd) {
    const resp = await fetch('/api/pages', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ title, contentMd }),
    });
    return resp.json();
}

export async function savePage(pageId, title, contentMd) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}`, {
        method: 'PUT',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ title, contentMd }),
    });
    return resp.ok;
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
