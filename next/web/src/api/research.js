import { authHeaders } from './auth.js';
/**
 * 深度研究 SSE 客户端（M1-I）：step 事件(过程可视化) + draft_saved(报告草稿落库)。
 * 协议与 drafts.js 同构。
 */
export function researchStream({ topic, spaceId, onStep, onSaved, onError, onDone }) {
    const ctrl = new AbortController();
    (async () => {
        try {
            const resp = await fetch('/api/research', {
                method: 'POST',
                headers: authHeaders({ "Content-Type": "application/json" }),
                body: JSON.stringify({ topic, spaceId }),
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
                            if (ev.type === 'step') onStep?.(ev.data && ev.data.text);
                            if (ev.type === 'draft_saved') onSaved?.(ev.data || {});
                        }
                        continue;
                    }
                    if (payload.startsWith('ERROR: ')) { onError?.(payload.slice(7)); continue; }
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
