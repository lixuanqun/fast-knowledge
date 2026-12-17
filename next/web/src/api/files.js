import { authHeaders } from './auth.js';
/**
 * 文档导入 API（M1-B）：上传 → 服务端解析 → AI 自动起草 DRAFT 候选。
 * 同步接口（解析+起草约数十秒），调用方需展示进行态。
 */
export async function importFile(file) {
    const fd = new FormData();
    fd.append('file', file);
    const resp = await fetch('/api/files/import', {
        method: 'POST',
        headers: authHeaders(), // 注意：FormData 不能手动设 Content-Type（边界由浏览器生成）
        body: fd,
    });
    const body = await resp.json().catch(() => null);
    return { ok: resp.ok, status: resp.status, body };
}
