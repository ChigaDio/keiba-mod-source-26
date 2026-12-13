// 管理人からの全体通知を、画面の上に出す(React画面とは独立。再ビルド不要)。
// 閉じたお知らせはこの端末に覚える。30秒おきに取りに行く。
(function () {
  var base = ((window.KEIBA_CONFIG || {}).api || "").replace(/\/+$/, "");
  var KIND = { info: "お知らせ", event: "イベント", warn: "注意", maint: "メンテナンス" };
  var COLOR = { info: "#4E7FB5", event: "#B38B2E", warn: "#B5532B", maint: "#6B6B6B" };
  function seen() { try { return JSON.parse(localStorage.getItem("keiba.bc.seen") || "[]"); } catch (e) { return []; } }
  function remember(id) { try { var s = seen(); s.push(id); localStorage.setItem("keiba.bc.seen", JSON.stringify(s.slice(-100))); } catch (e) { } }
  var box = document.createElement("div");
  box.setAttribute("role", "status");
  box.style.cssText = "position:fixed;top:0;left:0;right:0;z-index:9999;display:flex;flex-direction:column;gap:4px;padding:6px 10px;pointer-events:none;font:14px/1.5 'Zen Kaku Gothic New',system-ui,sans-serif";
  function render(items) {
    var s = seen(), shown = items.filter(function (a) { return s.indexOf(a.id) < 0; }).slice(0, 3);
    box.textContent = "";
    shown.forEach(function (a) {
      var row = document.createElement("div");
      row.style.cssText = "pointer-events:auto;display:flex;gap:10px;align-items:flex-start;padding:8px 12px;border-radius:8px;color:#1b1b1b;background:#fffdf6;border:1px solid #ddd;border-left:4px solid " + (COLOR[a.kind] || COLOR.info) + ";box-shadow:0 2px 8px rgba(0,0,0,.15)";
      var k = document.createElement("b"); k.textContent = KIND[a.kind] || "お知らせ"; k.style.cssText = "white-space:nowrap;font-size:12px;padding:2px 8px;border-radius:10px;background:rgba(0,0,0,.08);margin-top:1px";
      var t = document.createElement("div"); t.style.cssText = "flex:1;white-space:pre-wrap;word-break:break-word";
      if (a.title) { var b = document.createElement("b"); b.textContent = a.title + " "; t.appendChild(b); }
      t.appendChild(document.createTextNode(a.text));
      var x = document.createElement("button"); x.textContent = "×"; x.setAttribute("aria-label", "閉じる");
      x.style.cssText = "border:0;background:transparent;font-size:20px;line-height:1;cursor:pointer;padding:0 4px";
      x.onclick = function () { remember(a.id); row.remove(); };
      row.appendChild(k); row.appendChild(t); row.appendChild(x); box.appendChild(row);
    });
  }
  function poll() {
    if (document.hidden) return;
    fetch(base + "/v/api/announce", { cache: "no-store" }).then(function (r) { return r.ok ? r.json() : null; }).then(function (j) { if (j && j.items) render(j.items); }).catch(function () { });
  }
  function start() { document.body.appendChild(box); poll(); setInterval(poll, 30000); }
  if (document.body) start(); else document.addEventListener("DOMContentLoaded", start);
})();
