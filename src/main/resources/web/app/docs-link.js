// 「視聴者ページドキュメント」への入口を、上のメニューと下のリンクに足す(React画面とは独立。再ビルド不要)。
(function () {
  var base = ((window.KEIBA_CONFIG || {}).api || "").replace(/\/+$/, "");
  function mk(cls, href, text, title) {
    var a = document.createElement("a");
    a.className = cls; a.href = href; a.textContent = text;
    a.title = title; a.target = "_blank"; a.rel = "noopener";
    return a;
  }
  function docs(cls, text) { return mk(cls, base + "/docs/viewer.html", text, "視聴者ページドキュメント(画面の写真つきの使い方)"); }
  function paper(cls) { return mk(cls, base + "/paper/", "ターフスポーツ", "出走前の予想・結果・ライバルの記事"); }
  function hist(cls) { return mk(cls, base + "/history/", "競馬ヒストリー", "歴代の競走馬の歩みと紹介文"); }
  function stocks(cls) { return mk(cls, base + "/stocks/", "株", "仮想の株を売り買いして増やす"); }
  function tipsters(cls) { return mk(cls, base + "/tipsters/", "勝負師", "予想屋にお金を払って、おすすめ馬券を聞く"); }
  function ensure() {
    var nav = document.querySelector('nav[aria-label="メイン"]');
    if (nav && !nav.querySelector(".kdoc-link")) { nav.appendChild(paper("kdoc-link kpaper-link")); nav.appendChild(stocks("kdoc-link kpaper-link")); nav.appendChild(tipsters("kdoc-link kpaper-link")); nav.appendChild(hist("kdoc-link kpaper-link")); nav.appendChild(docs("kdoc-link", "ドキュメント")); }
    var foot = document.querySelector("footer.foot");
    if (foot && !foot.querySelector(".kdoc-link")) { foot.appendChild(paper("kdoc-link kpaper-link")); foot.appendChild(stocks("kdoc-link kpaper-link")); foot.appendChild(tipsters("kdoc-link kpaper-link")); foot.appendChild(hist("kdoc-link kpaper-link")); foot.appendChild(docs("kdoc-link", "視聴者ページドキュメント")); }
  }
  // 馬のページ(#/horse/ID)を開いているあいだだけ、競馬ヒストリーへのリンクを出す
  function histLink() {
    var m = /^#\/horse\/([^/?]+)/.exec(location.hash || ""), old = document.getElementById("khist-link");
    if (!m) { if (old) old.remove(); return; }
    var href = base + "/history/#/h/" + m[1];
    if (old) { if (old.href.indexOf(href) < 0) old.href = href; return; }
    var a = document.createElement("a");
    a.id = "khist-link"; a.href = href; a.target = "_blank"; a.rel = "noopener"; a.textContent = "競馬ヒストリーを見る";
    a.title = "この馬のこれまでの歩みを、年表と紹介文で読む";
    a.style.cssText = "position:fixed;right:16px;bottom:16px;z-index:40;padding:10px 16px;border-radius:999px;background:#12261c;color:#f1e7c8;border:1px solid #d8b45a;font:600 14px/1 system-ui,sans-serif;text-decoration:none;box-shadow:0 4px 18px rgba(0,0,0,.35)";
    document.body.appendChild(a);
  }
  window.addEventListener("hashchange", histLink);
  function start() {
    ensure(); histLink();
    new MutationObserver(function () { ensure(); histLink(); }).observe(document.body, { childList: true, subtree: true });
  }
  if (document.body) start(); else document.addEventListener("DOMContentLoaded", start);
})();
