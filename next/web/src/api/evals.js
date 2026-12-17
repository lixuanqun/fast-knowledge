import { authHeaders } from './auth.js';
/** 评测闭环 API（M1-G） */
export async function listDatasets() {
    const resp = await fetch('/api/evals/datasets', { headers: authHeaders() });
    return resp.json();
}
export async function createDataset(name, spaceId, topK = 5) {
    const resp = await fetch('/api/evals/datasets', {
        method: 'POST', headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ name, spaceId, topK }),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}
export async function listCases(datasetId) {
    const resp = await fetch(`/api/evals/datasets/${encodeURIComponent(datasetId)}/cases`, { headers: authHeaders() });
    return resp.json();
}
export async function createCase(datasetId, payload) {
    const resp = await fetch(`/api/evals/datasets/${encodeURIComponent(datasetId)}/cases`, {
        method: 'POST', headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(payload),
    });
    return { ok: resp.ok, status: resp.status };
}
export async function startRun(datasetId, withJudge = false) {
    const resp = await fetch(`/api/evals/datasets/${encodeURIComponent(datasetId)}/runs`, {
        method: 'POST', headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ withJudge }),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}
export async function getRun(runId) {
    const resp = await fetch(`/api/evals/runs/${encodeURIComponent(runId)}`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : null;
}
export async function listRuns(datasetId) {
    const resp = await fetch(`/api/evals/datasets/${encodeURIComponent(datasetId)}/runs`, { headers: authHeaders() });
    return resp.json();
}
