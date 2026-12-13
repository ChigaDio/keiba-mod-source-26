# -*- coding: utf-8 -*-
TITLE = "視聴者ページドキュメント"
SUB = "視聴者ページ(レース観戦・馬券・ランキング)の見方と使い方"
INTRO = [
    "視聴者ページは、ゲームに入らなくても、ブラウザでレースを観戦し、馬券を買い、予想ランキングを競えるページです。アドレスは `http://サーバー:8765/app/` です(配信用に別のホストへ置くこともできます)。",
    "上のメニュー(レース・結果・一口馬主・ランキング・殿堂)がこのドキュメントの章です。写真の赤い番号は、写真の下の説明の番号と同じです。写真は動作確認用のデモデータで撮っています。",
]
COMMON = [
    "IDとパスワードは、視聴者が自分で決めて「はじめる」で作ります。登録するとすぐ90万Gが入り、60分ごとに6万Gが増えます。IDとパスワードはこの端末のブラウザに保存されるので、次からは自動でログインします。",
    "このページでの馬券・一口馬主は、ゲーム内のお金(プレイヤーのG)とは別の、視聴者用のお金です。プレイヤーの馬券は、マイページ(`/my/`)で買います。",
    "ページの上には、管理人からの全体通知(お知らせ・イベント・注意・メンテナンス)が出ることがあります。×で閉じられます。",
]
VIEWER = {'name': 'デモ視聴者'}

def login(pg, base, pw):
    pg.goto(base.rstrip('/') + '/app/#/me'); pg.wait_for_timeout(1800)

def register(pg, base):
    ins = pg.locator('input')
    ins.nth(0).fill(VIEWER['name']); ins.nth(1).fill('demopass123'); ins.nth(2).fill('demopass123')
    pg.locator('button:has-text("登録して")').click(); pg.wait_for_timeout(2200)

def home_open(pg, base):
    register(pg, base)
    pg.evaluate("location.hash='#/'"); pg.wait_for_timeout(2200)

def go(route, wait=1800):
    def f(pg, base):
        pg.evaluate("r=>{location.hash='#/'+r}", route); pg.wait_for_timeout(wait)
    return f

def race_page(pg, base):
    # 観戦ページへ(レース一覧のリンクから)
    pg.evaluate("location.hash='#/'"); pg.wait_for_timeout(1500)
    lk = pg.evaluate("[...document.querySelectorAll('a')].map(a=>a.getAttribute('href')).filter(h=>h&&h.startsWith('#/watch'))")
    if not lk: return False
    pg.evaluate("h=>{location.hash=h}", lk[0]); pg.wait_for_timeout(2500)

def tab(pg, label): pass

S = []
def add(fid, nav, title, lead, callouts, tips=None, open=None, h=800, full=False):
    S.append(dict(id='viewer_' + fid, tab=None, nav=nav, title=title, lead=lead, callouts=callouts, tips=tips or [], prep=None, open=open, full=full, h=h))

add('start', 'はじめる', 'はじめる(登録・ログイン)', '右上の「ログイン / はじめる」から開きます。', [
    ('text=ログイン / はじめる', '右上のボタン。ログインすると、ここに自分の名前と所持金が出ます。'),
    ('button:has-text("はじめて")', '「はじめて」は新規登録、「ログイン」は登録済みのIDで入ります。'),
    ('input >> nth=0', 'ID(3〜16文字。英数字・日本語・_ . - が使えます)。'),
    ('input >> nth=1', 'パスワード。もう一度の欄にも同じものを入れます。'),
    ('button:has-text("登録してはじめる")', '押すと登録されて、90万Gが入ります。'),
], ['パスワードを忘れても、自分では再発行できません(管理人に頼めば再発行されます)。他のサービスと同じものは使わないでください。'], open=lambda pg, base: None)
add('home', 'レース', 'レース(トップ)', 'いま開かれているレースと、これからのレースです。', [
    ('nav[aria-label="メイン"]', '上のメニュー。レース・結果・一口馬主・ランキング・殿堂。'),
    ('.me-pill', '自分の名前と所持金。押すと自分の画面に移ります。'),
    ('.race-row >> nth=0', 'レースの行。クラス・名前・競馬場・距離・頭数。右に段階(レース中・登録受付など)と、残り時間が出ます。'),
    ('.tstrip >> nth=0', '馬券受付・馬券締切・発走・ゴールの時刻の目安。'),
    ('.race-row >> nth=0 >> a.btn', 'レース中は「観戦する」で、順位がリアルタイムで見られます。'),
    ('.news', 'ニュース(右側)。レースの結果や話題が流れます。'),
], open=home_open, h=900)
add('watch', 'レース観戦', 'レースを観戦する', 'レースの出走表を見て、馬券を買い、レースを観戦します。', [
    ('main', '観戦ページ。レース前は出走表、レース中は順位と実況、終わると結果が出ます。'),
], ['出走表には過去の成績・タイム・コメントだけが載り、能力値は載りません(自分の馬と、自分が見られる一口馬は除く)。', 'レース中は、前から順番の読み上げ(実況)がリアルタイムで流れます。'], open=race_page, h=1000)
add('me', 'ログイン後', '自分の画面(ログイン後)', '右上の自分の名前を押すと開きます。所持金・馬券・成績を確認します。', [
    ('.me-pill', '自分のIDと所持金(G)。'),
    ('main', '自分の画面。所持金・買った馬券・成績・ログアウトなど。'),
], open=go('me'), h=900)
add('results', '結果', '結果', '終わったレースの結果の一覧です。', [
    ('main', '終わったレース。選ぶと着順・タイム・配当(払戻)が見られます。'),
], open=go('results'), h=800)
add('clubs', '一口馬主', '一口馬主', 'まだ走っていない馬に、1口ずつ出資します。', [
    ('button:has-text("募集中")', '募集中の馬(出資できる馬)。'),
    ('button:has-text("走っている馬")', '募集が埋まって競走馬になった馬。賞金は口数に応じて配分されます。'),
], ['募集が埋まると、馬はすぐ競走馬になります。'], open=go('clubs'), h=700)
add('ranking', 'ランキング', '予想ランキング', '馬券の収支・回収率・的中数で競います。', [
    ('button:has-text("事務所対抗")', '「予想」(個人)と「事務所対抗」を切り替えます。'),
    ('button:has-text("今月")', '「今月」「通算」。'),
    ('button:has-text("収支")', '並べる基準(収支・回収率・的中数)。'),
    ('button:has-text("視聴者だけ")', '「みんな」「視聴者だけ」。'),
], open=go('ranking'), h=700)
def open_stocks(pg, base):
    # デモの視聴者でログインしておく(売買の欄を見せるため)
    pg.goto(base.rstrip('/') + '/app/'); pg.wait_for_timeout(800)
    pg.evaluate("""async () => {
      const post = (p, b) => fetch('/v/api/' + p, {method: 'POST', headers: {'Content-Type': 'application/json', 'X-Requested-With': 'keiba'}, body: JSON.stringify(b)}).then(r => r.json());
      let r = await post('register', {name: 'デモ視聴者', password: 'demopass123'});
      if (!r.token) r = await post('login', {name: 'デモ視聴者', password: 'demopass123'});
      if (r.token) { localStorage.setItem('keiba.v.token', r.token); localStorage.setItem('keiba.v.cred', JSON.stringify({name: 'デモ視聴者', password: 'demopass123'})); }
    }""")
    pg.goto(base.rstrip('/') + '/stocks/'); pg.wait_for_timeout(2500)

def open_history(pg, base):
    pg.goto(base.rstrip('/') + '/history/'); pg.wait_for_timeout(1800)
    if pg.locator('.ledger a').count() == 0: return False
    pg.locator('.ledger a').first.click(); pg.wait_for_timeout(1500)

add('stocks', '株', '株(仮想の株)', 'ゲーム内の仮想の株を売り買いするページです。ログインなしでも見られ、売買はログインして行います。', [
    ('#list', '銘柄の一覧。現在の値段・前回との差・値動きの小さなグラフ。選ぶと右にチャートが出ます。'),
    ('.head .big', '選んだ銘柄の現在値。赤は上昇、緑は下落。'),
    ('.gauge', '最低値と最大値のあいだの、いまの位置。値段はこの範囲を超えません。'),
    ('#bar', 'ローソク足の長さ・表示する本数・移動平均などの切り替え。'),
    ('#cv', 'ローソク足のチャート。マウスを重ねると、その足の始値・高値・安値・終値・出来高が出ます。'),
    ('#trade', '株数を入れて「買う」「売る」。手数料込みの金額が下に出ます。'),
], ['値段は決まった間隔(1時間ごとなど)で動きます。「次の値動きまで」の時計で待ち時間がわかります。', 'プレイヤー(マイページ)も、同じ画面で売り買いできます。'], open=open_stocks, h=1100)
add('history', '競馬ヒストリー', '競馬ヒストリー', '馬ごとのこれまでの歩みを、紹介文・年表・1走ごとの記録・ライバル・血統で読むページです。馬のページの「競馬ヒストリーを見る」からも開けます。', [
    ('.hero', '馬の名前・ひとこと・戦績の札。'),
    ('.intro', '戦績・勝ち方・称号・ライバル・血統などから自動でつくる紹介文。戦績が増えると文章も変わります。'),
    ('.tl', '誕生・デビュー・初勝利・G1制覇・ライバル成立・殿堂入りなどの年表。'),
], ['能力の数字は出しません。気性や成長型などの秘密は、引退した馬の紹介文にだけ出ます。', '騎手は設定されていないため、騎手の名前は出しません。'], open=open_history, h=1300)
add('hof', '殿堂', '引退式・殿堂', 'G1を勝つなど、実績を残して引退した馬の記録です。', [
    ('main', '引退式を迎えた馬の一覧。戦績・主な勝ち鞍・オーナーが載ります。'),
], open=go('hof'), h=600)
add('obs', 'OBS用', 'OBS用の画面(配信者向け)', '配信ソフト(OBS)に映すための透明背景の画面のアドレスの案内です。', [
    ('.card, main >> nth=0', 'OBSの「ブラウザ」ソースに、アドレスを貼ります(幅1920・高さ1080・背景は透明)。'),
], ['レース中継(?venue=競馬場で絞れます)・予想ランキング・ニュースの3種類があります。'], open=go('obs'), h=600)
add('owner', 'オーナー', 'オーナー・管理(入口)', 'ページ下の「オーナー」「管理」は、マイページと管理ページへの入口です。', [
    ('footer.foot', '下のリンク。「オーナー」はプレイヤー用のログイン、「管理」は管理人用のトークンの入力です。'),
], open=go('my'), h=500)
