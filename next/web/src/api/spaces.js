import { authHeaders } from './auth.js';
/** 空间与成员 API（M1-E） */
export async function listSpaces() {
    const resp = await fetch('/api/spaces', { headers: authHeaders() });
    return resp.json();
}

export async function createSpace(name, description) {
    const resp = await fetch('/api/spaces', {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ name, description }),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}

export async function listMembers(spaceId) {
    const resp = await fetch(`/api/spaces/${encodeURIComponent(spaceId)}/members`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : [];
}

export async function addMember(spaceId, username, role) {
    const resp = await fetch(`/api/spaces/${encodeURIComponent(spaceId)}/members`, {
        method: 'POST',
        headers: authHeaders({ "Content-Type": "application/json" }),
        body: JSON.stringify({ username, role }),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}

export async function removeMember(spaceId, userId) {
    const resp = await fetch(`/api/spaces/${encodeURIComponent(spaceId)}/members/${userId}`, {
        method: 'DELETE', headers: authHeaders(),
    });
    return { ok: resp.ok, status: resp.status, body: resp.ok ? await resp.json() : null };
}

/** 当前空间（localStorage 承载，切换后整页刷新重取数据——M0 模式） */
export function currentSpace() {
    return localStorage.getItem('fk-space') || 'default';
}
export function setCurrentSpace(spaceId) {
    localStorage.setItem('fk-space', spaceId || 'default');
}
