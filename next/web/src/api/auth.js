/** 认证 API + token 存储（沿 2.x 模式：localStorage + Authorization Bearer） */

const TOKEN_KEY = 'fk-token';
const USER_KEY = 'fk-user';

export function getToken() {
    return localStorage.getItem(TOKEN_KEY) || '';
}

export function getUser() {
    try { return JSON.parse(localStorage.getItem(USER_KEY) || 'null'); }
    catch { return null; }
}

export function storeAuth(token, user) {
    localStorage.setItem(TOKEN_KEY, token);
    localStorage.setItem(USER_KEY, JSON.stringify(user));
}

export function clearAuth() {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
}

export async function login(username, password) {
    const resp = await fetch('/api/auth/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password }),
    });
    const body = await resp.json().catch(() => ({}));
    if (!resp.ok) throw new Error(body.error || `HTTP ${resp.status}`);
    storeAuth(body.token, body.user);
    return body.user;
}

export async function me() {
    const resp = await fetch('/api/auth/me', authHeaders());
    if (resp.status === 401) { clearAuth(); return null; }
    return resp.json();
}

export function logout() {
    clearAuth();
}

/** 给业务请求加 Authorization 头（有 token 才加） */
export function authHeaders(extra = {}) {
    const token = getToken();
    return token
        ? { ...extra, Authorization: `Bearer ${token}` }
        : { ...extra };
}
