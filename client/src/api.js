// サーバーとの通信。クッキーは使わず、トークンをヘッダで送る(別ホスト配信でも同じ動き)。
const cfg = window.KEIBA_CONFIG || {};
export const BASE = String(cfg.api || '').replace(/\/+$/, '');

export const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch { /* 保存できない環境 */ } },
  json(k) { try { return JSON.parse(localStorage.getItem(k) || 'null'); } catch { return null; } },
};

export class ApiError extends Error {
  constructor(msg, status, body) { super(msg); this.status = status; this.body = body || {}; }
}

async function send(path, { method = 'GET', body, headers = {} } = {}) {
  let r;
  try {
    r = await fetch(BASE + path, { method, headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers }, body: body ? JSON.stringify(body) : undefined, credentials: 'omit' });
  } catch {
    throw new ApiError('サーバーにつながりません', 0);
  }
  let j;
  try { j = await r.json(); } catch { j = { ok: false, error: '応答を解釈できません' }; }
  return { status: r.status, ok: r.ok, j };
}

function fail(r) { throw new ApiError(r.j.error || ('HTTP ' + r.status), r.status, r.j); }

// ---- 視聴者
const K_TOKEN = 'keiba.v.token', K_CRED = 'keiba.v.cred';
export const viewerCred = {
  get: () => store.json(K_CRED),
  set: (name, password) => store.set(K_CRED, JSON.stringify({ name, password })),
  clear: () => { store.set(K_CRED, null); store.set(K_TOKEN, null); },
};
let relogin = null;
async function reloginOnce() {
  const c = viewerCred.get();
  if (!c) return false;
  relogin = relogin || send('/v/api/login', { method: 'POST', body: c, headers: { 'X-Requested-With': 'keiba' } }).then(r => {
    relogin = null;
    if (r.ok && r.j.token) { store.set(K_TOKEN, r.j.token); return true; }
    return false;
  });
  return relogin;
}
async function vcall(path, method, body, retry = true) {
  const headers = { 'X-Requested-With': 'keiba' };
  const t = store.get(K_TOKEN);
  if (t) headers['X-Session'] = t;
  const r = await send('/v/api/' + path, { method, body, headers });
  if (r.status === 401 && retry && viewerCred.get() && !/^(login|register)/.test(path)) {
    if (await reloginOnce()) return vcall(path, method, body, false);
  }
  return r;
}
export const v = {
  async get(p) { const r = await vcall(p, 'GET'); if (!r.ok) fail(r); return r.j; },
  async post(p, b) { const r = await vcall(p, 'POST', b || {}); if (!r.ok || r.j.ok === false) fail(r); return r.j; },
  async register(name, password) {
    const r = await vcall('register', 'POST', { name, password }, false);
    if (!r.ok || r.j.ok === false) fail(r);
    viewerCred.set(name, password); store.set(K_TOKEN, r.j.token);
    return r.j;
  },
  async login(name, password) {
    const r = await vcall('login', 'POST', { name, password }, false);
    if (!r.ok || r.j.ok === false) fail(r);
    viewerCred.set(name, password); store.set(K_TOKEN, r.j.token);
    return r.j;
  },
  async logout() { try { await vcall('logout', 'POST', {}, false); } catch { /* 無視 */ } viewerCred.clear(); },
  hasToken: () => !!store.get(K_TOKEN),
};

// ---- プレイヤー(マイページAPI)
const K_PTOKEN = 'keiba.p.token';
async function pcall(path, method, body) {
  const headers = { 'X-Requested-With': 'keiba' };
  const t = store.get(K_PTOKEN);
  if (t) headers['X-Session'] = t;
  return send('/my/api/' + path, { method, body, headers });
}
export const p = {
  async get(path) { const r = await pcall(path, 'GET'); if (r.status === 401) { store.set(K_PTOKEN, null); } if (!r.ok) fail(r); return r.j; },
  async post(path, b) { const r = await pcall(path, 'POST', b || {}); if (r.status === 401) store.set(K_PTOKEN, null); if (!r.ok || r.j.ok === false) fail(r); return r.j; },
  async login(name, password) {
    const r = await pcall('login', 'POST', { name, password });
    if (!r.ok || r.j.ok === false) fail(r);
    store.set(K_PTOKEN, r.j.token); return r.j;
  },
  async logout() { try { await pcall('logout', 'POST', {}); } catch { /* 無視 */ } store.set(K_PTOKEN, null); },
  hasToken: () => !!store.get(K_PTOKEN),
};

// ---- 管理者(トークンは入力してもらい、localStorageに保存)
const K_ATOKEN = 'keiba.a.token';
async function acall(path, method, body) {
  const t = store.get(K_ATOKEN) || '';
  return send('/api/' + path, { method, body, headers: { 'X-Token': t, 'X-Requested-With': 'keiba' } });
}
export const a = {
  async get(path) { const r = await acall(path, 'GET'); if (r.status === 401) store.set(K_ATOKEN, null); if (!r.ok) fail(r); return r.j; },
  async post(path, b) { const r = await acall(path, 'POST', b || {}); if (r.status === 401) store.set(K_ATOKEN, null); if (!r.ok || r.j.ok === false) fail(r); return r.j; },
  async del(path) { const r = await acall(path, 'DELETE'); if (!r.ok || r.j.ok === false) fail(r); return r.j; },
  async login(token) { store.set(K_ATOKEN, token); try { return await this.get('meta'); } catch (e) { store.set(K_ATOKEN, null); throw e; } },
  logout() { store.set(K_ATOKEN, null); },
  hasToken: () => !!store.get(K_ATOKEN),
};
