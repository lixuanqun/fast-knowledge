import { authHeaders } from './auth.js';
/** 站内通知 API（M2-C） */
export async function getNotifications(limit = 30) {
    const resp = await fetch(`/api/notifications?limit=${limit}`, { headers: authHeaders() });
    return resp.ok ? await resp.json() : { count: 0, items: [] };
}
export async function markNotificationsRead() {
    const resp = await fetch('/api/notifications/read', { method: 'POST', headers: authHeaders() });
    return resp.ok;
}
