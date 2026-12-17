import { authHeaders } from './auth.js';
/**
 * 全量数据导出（M1-C 开放导出）：blob 下载 ZIP。
 * 结构见 docs/next/数据导出说明.md（pages md + manifest + 解析产物 + 审核/缺口/问答 CSV + stats）。
 */
export async function exportAllZip(spaceId = 'default') {
    const resp = await fetch(`/api/export/all.zip?spaceId=${encodeURIComponent(spaceId)}`, {
        headers: authHeaders(),
    });
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    const blob = await resp.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `kive-export-${new Date().toISOString().slice(0, 10)}.zip`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 5000);
}
