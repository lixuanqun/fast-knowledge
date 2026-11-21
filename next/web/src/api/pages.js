import { authHeaders } from './auth.js';
/** 页面 CRUD API（M0：markdown 全文读写） */
export async function listPages(spaceId = 'default') {
    const resp = await fetch(`/api/pages?spaceId=${encodeURIComponent(spaceId)}`);
    return resp.json();
}

export async function getPage(pageId) {
    const resp = await fetch(`/api/pages/${encodeURIComponent(pageId)}`);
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
