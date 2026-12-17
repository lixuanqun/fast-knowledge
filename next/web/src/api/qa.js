import { authHeaders } from './auth.js';
/**
 * SSE 客户端：消费 next/server 的 /api/qa/ask 流式问答。
 *
 * 后端事件协议（QaController，与 AgentPort.AgentStreamEvent 对齐）：
 *  - 文本增量：data: <delta 纯文本行>（TEXT_DELTA）
 *  - 结构事件：data: {"type":"run_started|run_finished|confirm_required","runId":...,"data":...}
 *  - 结果标记：data: \n[RESULT] <全文>
 *  - 错误：data: ERROR: <msg>
 *
 * M1 起切换 /agui/run 标准 AG-UI 协议（后端已就绪）；M0 先跑通产品闭环。
 */
export function askStream({ sessionId, question, spaceId, onDelta, onEvent, onResult, onError, onDone }) {
    const ctrl = new AbortController();
    (async () => {
        try {
            const resp = await fetch('/api/qa/ask', {
                method: 'POST',
                headers: authHeaders({ "Content-Type": "application/json" }),
                body: JSON.stringify({ sessionId, q: question, spaceId: spaceId || 'default' }),
                signal: ctrl.signal,
            });
            if (!resp.ok || !resp.body) throw new Error(`HTTP ${resp.status}`);
            const reader = resp.body.getReader();
            const decoder = new TextDecoder();
            let buf = '';
            let result = '';
            for (;;) {
                const { done, value } = await reader.read();
                if (done) break;
                buf += decoder.decode(value, { stream: true });
                // SSE 帧解析：以空行分隔 data: 行
                let idx;
                while ((idx = buf.indexOf('\n\n')) >= 0) {
                    const frame = buf.slice(0, idx);
                    buf = buf.slice(idx + 2);
                    const dataLines = frame.split('\n')
                        .filter(l => l.startsWith('data:'))
                        .map(l => l.slice(5).replace(/^ /, ''));
                    if (!dataLines.length) continue;
                    const payload = dataLines.join('\n');
                    if (payload.startsWith('{"type":')) {
                        let ev = null;
                        try { ev = JSON.parse(payload); } catch { /* 半包容忍 */ }
                        if (ev) { onEvent?.(ev); continue; }
                    }
                    if (payload.startsWith('\n[RESULT] ')) {
                        result = payload.slice(10);
                        continue;
                    }
                    if (payload.startsWith('ERROR: ')) {
                        onError?.(payload.slice(7));
                        continue;
                    }
                    if (payload === '') continue;
                    onDelta?.(payload);
                }
            }
            onResult?.(result);
        } catch (e) {
            if (e.name !== 'AbortError') onError?.(String(e.message || e));
        } finally {
            onDone?.();
        }
    })();
    return { cancel: () => ctrl.abort() };
}

/** HITL 裁决：批准/拒绝挂起的确认请求 */
export async function confirmRequest(sessionId, confirmId, approved) {
    const resp = await fetch(`/api/qa/confirm/${encodeURIComponent(confirmId)}`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ sessionId, approved: String(approved) }),
    });
    return resp.ok;
}

/** 会话运行态探测（断点恢复） */
export async function hasSessionState(sessionId) {
    try {
        const resp = await fetch(`/api/qa/session/${encodeURIComponent(sessionId)}`);
        const j = await resp.json();
        return !!j.hasState;
    } catch { return false; }
}
