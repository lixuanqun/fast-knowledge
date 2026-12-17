import { authHeaders } from './auth.js';
/**
 * AI 起草 SSE 客户端（M0.5）：消费 /api/drafts 流。
 * 协议与 api/qa.js askStream 同构（SseProtocol），成功流末尾多一个
 * {"type":"draft_saved","data":{pageId,taskId,title}} 结构事件。
 */
export function draftStream({ topic, material, onDelta, onEvent, onSaved, onError, onDone }) {
    const ctrl = new AbortController();
    (async () => {
        try {
            const resp = await fetch('/api/drafts', {
                method: 'POST',
                headers: authHeaders({ "Content-Type": "application/json" }),
                body: JSON.stringify({ topic, material }),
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
                    const dataLines = frame.split('\n')
                        .filter(l => l.startsWith('data:'))
                        .map(l => l.slice(5).replace(/^ /, ''));
                    if (!dataLines.length) continue;
                    const payload = dataLines.join('\n');
                    if (payload.startsWith('{"type":')) {
                        let ev = null;
                        try { ev = JSON.parse(payload); } catch { /* 半包容忍 */ }
                        if (ev) {
                            if (ev.type === 'draft_saved') onSaved?.(ev.data || {});
                            onEvent?.(ev);
                        }
                        continue;
                    }
                    if (payload.startsWith('\n[RESULT] ')) continue; // 全文已落库，前端按 delta 展示即可
                    if (payload.startsWith('ERROR: ')) { onError?.(payload.slice(7)); continue; }
                    if (payload === '') continue;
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
