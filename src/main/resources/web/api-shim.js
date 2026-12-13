// 別ホスト配信用の薄い橋渡し。config.js の api が設定されているときだけ働く(空なら何もしない=従来どおり)。
// ・/my/api と /api への fetch の宛先を api に向ける
// ・クッキーの代わりに、ログインで受け取ったトークンを localStorage に保存して、ヘッダ(X-Session / X-Token)で送る
(function () {
  var base = ((window.KEIBA_CONFIG && window.KEIBA_CONFIG.api) || '').replace(/\/+$/, '');
  if (!base) return;
  var KS = 'keiba.session', KA = 'keiba.admin';
  function ls(k, v) { try { if (v === undefined) return localStorage.getItem(k); if (v === null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch (e) { } return null; }
  var of = window.fetch.bind(window);
  window.fetch = function (url, opt) {
    if (typeof url !== 'string' || url.charAt(0) !== '/') return of(url, opt);
    opt = Object.assign({}, opt || {});
    var h = new Headers(opt.headers || {});
    var isMy = url.indexOf('/my/api/') === 0, isAdmin = !isMy && url.indexOf('/api/') === 0;
    if (!isMy && !isAdmin) return of(base + url, opt);
    var bearer = (h.get('Authorization') || '').replace(/^Bearer\s+/, '');
    if (isMy && ls(KS)) h.set('X-Session', ls(KS));
    if (isAdmin) { var t = bearer || ls(KA); if (t) h.set('X-Token', t); }
    opt.headers = h; opt.credentials = 'omit';
    return of(base + url, opt).then(function (r) {
      if (isMy && url.indexOf('/my/api/login') === 0 && r.ok) r.clone().json().then(function (j) { if (j && j.token) ls(KS, j.token); }).catch(function () { });
      if (isMy && url.indexOf('/my/api/logout') === 0) ls(KS, null);
      if (isMy && r.status === 401) ls(KS, null);
      if (isAdmin && r.ok && bearer) ls(KA, bearer);
      if (isAdmin && r.status === 401) ls(KA, null);
      return r;
    });
  };
  // 管理画面: クッキーでの自動ログイン(旧方式)の代わり。保存済みトークンがあれば、画面側が読むクッキー名も合わせておく。
  var t = ls(KA); if (t) { try { document.cookie = 'keiba_token=' + encodeURIComponent(t) + '; path=/; SameSite=Strict'; } catch (e) { } }
})();
