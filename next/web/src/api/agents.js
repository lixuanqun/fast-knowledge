import { authHeaders } from './auth.js';
/** Agent 工作台 API（M2-E） */
export async function listAgents() {
    const resp = await fetch('/api/agents', { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}
export async function createAgent(payload) {
    const resp = await fetch('/api/agents', {
        method: 'POST', headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(payload),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}
export async function updateAgent(id, payload) {
    const resp = await fetch(`/api/agents/${id}`, {
        method: 'PUT', headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify(payload),
    });
    return { ok: resp.ok, status: resp.status };
}
export async function deleteAgent(id) {
    const resp = await fetch(`/api/agents/${id}`, { method: 'DELETE', headers: authHeaders() });
    return { ok: resp.ok, status: resp.status };
}
/** 运行自定义 agent：SSE 流（协议同 qa） */
export function runAgentStream(agentId, input, { onDelta, onResult, onError, onDone }) {
    const ctrl = new AbortController();
    (async () => {
        try {
            const resp = await fetch(`/api/agents/${agentId}/run`, {
                method: 'POST',
                headers: authHeaders({ "Content-Type": "application/json" }),
                body: JSON.stringify({ input }),
                signal: ctrl.signal,
            });
            if (!resp.ok || !resp.body) throw new Error(`HTTP ${resp.status}`);
            const reader = resp.body.getReader();
            const decoder = new TextDecoder();
            let buf = '';
            for (;;) {
                const { done, value } = await reader.read();
                if (done) break;
                buf += decoder.decode(value, { stream: true });
                let idx;
                while ((idx = buf.indexOf('\n\n')) >= 0) {
                    const frame = buf.slice(0, idx);
                    buf = buf.slice(idx + 2);
                    const payload = frame.split('\n').filter(l => l.startsWith('data:'))
                        .map(l => l.slice(5).replace(/^ /, '')).join('\n');
                    if (!payload) continue;
                    if (payload.startsWith('\n[RESULT] ')) { onResult?.(payload.slice(10)); continue; }
                    if (payload.startsWith('ERROR: ')) { onError?.(payload.slice(7)); continue; }
                    if (payload.startsWith('{"type":')) continue;
                    onDelta?.(payload);
                }
            }
        } catch (e) {
            if (e.name !== 'AbortError') onError?.(String(e.message || e));
        } finally {
            onDone?.();
        }
    })();
    return { cancel: () => ctrl.abort() };
}
export function skillZipUrl(agentId) {
    return `/api/agents/${agentId}/skill.zip`;
}
export async function importSkill(jsonText) {
    const resp = await fetch('/api/agents/import', {
        method: 'POST', headers: authHeaders({ "Content-Type": "application/json" }),
        body: jsonText,
    });
    return { ok: resp.ok, status: resp.status };
}
