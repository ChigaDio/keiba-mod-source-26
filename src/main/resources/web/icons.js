/* アイコンの自動つけ(マイページ・視聴者ページ・ターフスポーツ・株・勝負師・ヒストリー共通)。
 * 見出し・タブ・メニューの文字を見て、合うアイコンを data-ic に付けます(アイコンの絵は icons.css)。
 * 画面を作り直す側(React など)の邪魔をしないよう、要素を足さず「属性」だけを付けます。
 * 使い方: 手でつけるなら data-ic="名前"。付けたくない所は class="no-ic"。 */
(function () {
  'use strict';
  // 上から順に最初に合ったものを使う(特別なものほど上)
  var RULES = [
    [/勝負師|予想屋/, 'crystal'], [/ライバル/, 'rival'], [/殿堂/, 'crown'], [/ランキング|リーディング|順位/, 'podium'],
    [/ターフスポーツ|新聞|記事|予想/, 'newspaper'], [/ヒストリー|歴史|物語/, 'clock'], [/株式|株価|銘柄|^株$|上場|チャート/, 'chart'],
    [/シンジケート/, 'people'], [/一口|クラブ/, 'star'], [/クエスト|任務/, 'scroll'], [/バッジ|称号|異名|メダル/, 'medal'],
    [/ファンレター|手紙|メッセージ/, 'mail'], [/請求|支払い|領収/, 'receipt'], [/ドキュメント|使い方|ヘルプ|はじめて/, 'book'],
    [/スキル/, 'sparkle'], [/訓練|調教/, 't_power'], [/エサ|餌|給餌|えさ/, 'f_carrot'], [/装備|蹄鉄/, 'g_shoe'], [/野生|探す|馬探/, 'j_scout'],
    [/ジョブ|仕事|職業/, 'briefcase'], [/契約/, 'j_trainer'], [/騎手|騎乗|勝負服/, 'j_jockey'], [/獣医|診察/, 'j_vet'],
    [/種付|配合|血統|交配|繁殖/, 'dna'], [/セリ|セール|競り|オークション/, 'gavel'], [/売買|マーケット|市場|取引/, 'market'],
    [/牧場|施設|厩舎/, 'farm'], [/馬券|オッズ|払戻|購入/, 'ticket'], [/結果|成績|着順|勝利/, 'trophy'],
    [/観戦|ライブ|実況|中継/, 'tv'], [/出走|レース|開催|発走|カスタム/, 'flag'], [/カレンダー|予定|スケジュール|日程/, 'calendar'],
    [/ニュース|お知らせ|通知|告知/, 'megaphone'], [/所持金|お金|賞金|残高|収支|換金|配当|報酬|G$/, 'coin'],
    [/ショップ|買う|店/, 'bag'], [/闇市/, 'mask'], [/設定|アカウント|パスワード/, 'gear'], [/ログイン|オーナー|プロフィール|ユーザー/, 'user'],
    [/ピックアップ|おすすめ/, 'star'], [/すべて/, 'list'], [/管理|OBS/, 'gear'], [/ホーム|トップ/, 'home'], [/ステータス|能力|競走馬|幼駒/, 'horse']
  ];
  var SEL = 'h1,h2,h3,.sec,.sec-h,.top nav a,.links a,.foot a,.colophon a,[role="tab"],.kinds button,.chart-bar button,summary,.card>h4,.panel>h4';
  var cache = Object.create(null);
  function pick(t) {
    t = (t || '').replace(/\s+/g, ' ').trim();
    if (!t || t.length > 28) return '';
    if (t in cache) return cache[t];
    var r = '';
    for (var i = 0; i < RULES.length; i++) { if (RULES[i][0].test(t)) { r = RULES[i][1]; break; } }
    return (cache[t] = r);
  }
  function skip(el) {
    if (el.hasAttribute('data-ic') || el.closest('.no-ic,.board')) return true;
    var f = el.firstElementChild;
    if (f && (f.tagName === 'SVG' || f.tagName === 'IMG' || f.classList.contains('ic') || f.hasAttribute('data-ic'))) return true;
    if (/^(…|読み込|まだ|いま)/.test(el.textContent.trim())) return true;
    return false;
  }
  function run(root) {
    var list = (root || document).querySelectorAll ? (root || document).querySelectorAll(SEL) : [];
    for (var i = 0; i < list.length; i++) {
      var el = list[i];
      if (skip(el)) continue;
      var n = pick(el.firstChild && el.firstChild.nodeType === 3 ? el.firstChild.nodeValue : el.textContent);
      if (n) el.setAttribute('data-ic', n);
    }
  }
  var raf = 0;
  function later() { if (raf) return; raf = requestAnimationFrame(function () { raf = 0; run(document); }); }
  function start() {
    run(document);
    if (window.MutationObserver) new MutationObserver(later).observe(document.body, { childList: true, subtree: true });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
  // 文字列でHTMLを組む画面向け: KI('flag') → <i class="ic" data-n="flag"></i>
  window.KI = function (name, cls) { return '<i class="ic' + (cls ? ' ' + cls : '') + '" data-n="' + name + '" aria-hidden="true"></i>'; };
})();
