# -*- coding: utf-8 -*-
import json, re

TITLE = "マイページドキュメント"
SUB = "マイページ(プレイヤーのWeb画面)の見方と使い方"
INTRO = [
    "マイページは、ゲームに入っていなくても、ブラウザから自分の厩舎・馬・馬券・牧場を操作できるプレイヤー用の画面です。アドレスは `http://サーバー:8765/my/` です。",
    "画面の左に並ぶメニューが、そのままこのドキュメントの章です。写真の赤い番号は、写真の下の説明の番号と同じです。写真は動作確認用のデモデータで撮っているので、馬の名前や数字は実際と違います。",
]
COMMON = [
    "ID は Minecraft のユーザー名、パスワードは、はじめてゲームに入ったときにチャットに表示されます(一度だけ)。忘れたときは、ゲーム内で `/keiba web password` を実行すると新しく発行されます。パスワードは「設定」で自分で変えられます。",
    "画面は15秒ごと(レース直前などは短く)に自動で更新されます。入力中は更新されません。",
    "右上の丸いバッジが所持金(G)です。馬券・エサ・セールなどで使うお金で、画面のどこにいても見えます。",
]
NAME = 'Steve'
BASE = {}

def login(pg, base, pw):
    BASE['base'] = base; BASE['pw'] = pw
    pg.goto(base.rstrip('/') + '/my/'); pg.wait_for_timeout(1200)

def sign_in(pg, base):
    if pg.locator('#lname').count() == 0:
        seed(pg); pg.evaluate("location.hash='#/'"); pg.wait_for_timeout(1500); return
    pg.locator('#lname').fill(NAME); pg.locator('#lpass').fill(BASE['pw']); pg.keyboard.press('Enter'); pg.wait_for_timeout(1800)
    seed(pg)

def ensure_login(pg, base):
    pg.locator('#lname').fill(NAME); pg.locator('#lpass').fill(BASE['pw']); pg.keyboard.press('Enter'); pg.wait_for_timeout(1800)
    seed(pg)

def api(pg, path, body=None):
    if body is None:
        return pg.evaluate("p=>fetch('/my/api/'+p).then(r=>r.json())", path)
    return pg.evaluate("([p,b])=>fetch('/my/api/'+p,{method:'POST',headers:{'Content-Type':'application/json','X-Requested-With':'keiba'},body:JSON.stringify(b)}).then(r=>r.json())", [path, body])

def seed(pg):
    """見せるための準備: 馬券を何枚か買い、出走登録をする。"""
    try:
        b = api(pg, 'betting')
        for i, r in enumerate(b.get('items', [])[:2]):
            for typ, picks, amt in (('WIN', [1], 300), ('QUINELLA', [1, 2], 200), ('TRIFECTA', [1, 2, 3], 100)):
                api(pg, 'bet', {'instance': r['instance'], 'type': typ, 'picks': picks, 'amount': amt})
        sc = api(pg, 'schedule')
        hs = api(pg, 'horses').get('items', [])
        for r in (sc.get('registration', []) or [])[:2]:
            for h in hs[:2]:
                api(pg, 'race/enter', {'instance': r.get('instance') or r.get('id'), 'horse': h['id'], 'style': 'SENKO'})
    except Exception as e:
        print('seed failed', e)

def go(route):
    def f(pg, base):
        pg.evaluate("r=>{location.hash='#/'+r}", route); pg.wait_for_timeout(1700)
    return f

def horse_page(pg, base):
    hs = api(pg, 'horses').get('items', [])
    pg.evaluate("id=>{location.hash='#/horse/'+id}", hs[0]['id']); pg.wait_for_timeout(1800)

def bet_page(pg, base):
    b = api(pg, 'betting')
    if not b.get('items'): return False
    pg.evaluate("id=>{location.hash='#/bet/'+id}", b['items'][0]['instance']); pg.wait_for_timeout(1800)
    pg.locator('[data-act=pick]').nth(0).click(); pg.wait_for_timeout(300)

def watch_page(pg, base):
    sc = api(pg, 'schedule')
    cand = [r for r in (sc.get('registration', []) or []) + (sc.get('live', []) or []) if r.get('stateKey') in ('RACING', 'GATE')]
    bt = api(pg, 'betting').get('items', [])
    cand += [r for r in bt if r.get('stateKey') in ('RACING', 'GATE')]
    if not cand: return False
    inst = cand[0].get('instance') or cand[0].get('id')
    pg.evaluate("id=>{location.hash='#/watch/'+id}", inst); pg.wait_for_timeout(2500)

def tab(pg, label): pass

S = []
def add(fid, nav, title, lead, callouts, tips=None, open=None, h=800, full=False, w=1280):
    S.append(dict(id='my_' + fid, tab=None, nav=nav, title=title, lead=lead, callouts=callouts, tips=tips or [], prep=None, open=open, full=full, h=h, w=w))

add('login', 'ログイン', 'ログイン', 'マイページを開くと最初に出る画面です。', [
    ('#lname', 'ID。Minecraft のユーザー名を入れます。'),
    ('#lpass', 'パスワード。はじめてゲームに入ったときにチャットに出たものです。'),
    ('text=ログイン >> nth=1', '押すとログインします。何度も間違えると、しばらく待たされます。'),
    ('text=パスワードは、はじめて', '忘れたときは、ゲーム内で `/keiba web password` を実行すると新しく発行されます。'),
], open=lambda pg, base: None)
add('home', 'ホーム', 'ホーム', 'ログインして最初に開く画面です。いまの厩舎の状況がひと目でわかります。', [
    ('.rail', '左のメニュー。ここから各画面に移ります。いま開いている画面は白く光ります。'),
    ('.purse', '所持金(G)。'),
    ('.grid.g3', '所属している馬の数、通算の勝利数と獲得賞金、いま馬券を買えるレースの数。'),
    ('.panel:has(h3:has-text("発売中のレース"))', '馬券が買えるレース。レース名を押すと、馬券を買う画面に移ります。右に、いまの段階(パドックなど)と残り時間が出ます。'),
    ('.panel:has(h3:has-text("出走登録中"))', '出走登録をしている自分の馬。'),
    ('.panel:has(h3:has-text("気にかけたい馬"))', '疲れている馬・怪我の馬・引退や寿命が近い馬を教えてくれます。'),
    ('.panel:has(h3:has-text("お知らせ"))', 'レースの結果や、管理人からのお知らせ。'),
], open=sign_in)
add('stable', '厩舎', '厩舎', '自分の馬の一覧です。', [
    ('.tabs', '表示する馬を切り替えます(現役・引退した繁殖牝馬/種牡馬・故馬・すべて)。'),
    ('.horse >> nth=0', '馬のカード。馬名・性別と年齢・毛色・気性・成長型・脚質、5つの能力(スピード・スタミナ・パワー・賢さ・柔軟)、戦績。押すと詳細に移ります。'),
], open=go('stable'))
add('horse', '馬の詳細', '馬の詳細', '厩舎の馬を押すと開く画面です。育成・訓練・エサ・スキルはここで行います。', [
    ('.panel:has-text("戦績") >> nth=0', '馬の名前・年齢・毛色・気性・成長型・脚質と、戦績。下の帯は、デビュー〜競走〜繁殖〜寿命までの一生の目安です。'),
    ('.panel:has(h3:has-text("能力"))', '能力のグラフ。実線が現在、斜線が「いま伸ばせる上限」です。上限は馬の素質・成長段階・牧場の設備で決まります。'),
    ('.panel:has(h3:has-text("コンディション"))', '疲労・健康・満腹・やる気。疲れていると力が出ません。'),
    ('.panel:has(h3:has-text("適性"))', '芝・ダート、距離、脚質の適性(S〜G)。レースを選ぶ目安です。'),
    ('.panel:has(h3:has-text("訓練・放牧"))', '訓練(スピード・スタミナ・パワー・賢さ・柔軟)と放牧(休養)。クールタイムは初期値で訓練40分・放牧60分(1頭ごと。管理人が変えられます)。疲れていると効きません。'),
    ('.panel:has(h3:has-text("エサ"))', 'ショップで買ったエサを与えます。クールタイムは初期値で60分(1頭ごと)です。'),
    ('.panel:has(h3:has-text("スキル"))', '覚えているスキルと、スキルポイント(SP)で覚えられるスキル。'),
    ('.panel:has(h3:has-text("血統・因子"))', '両親・近親度・因子。ここから改名(無料)と引退もできます。'),
], open=horse_page, h=1760, full=False)
add('races', '出走', '出走', '出走登録をする画面です。自動開催のレースは、自分が競馬場にいなくても進みます。', [
    ('text=自動開催レース', '自動開催のレース(競馬場を使わず、締め切りに計算して結果だけが出ます)。登録しておけば、時間が来たら自動で出走します。'),
    ('.race:has([data-act=enter]) >> nth=0', 'レースのカード。名前・クラス・距離・賞金・登録料・定員と、締め切りまでの時間。'),
    ('[data-role=horse] >> nth=0', '出走させる馬を選びます。条件に合わない馬は、「出走できない馬」で理由が見られます。'),
    ('[data-role=style] >> nth=0', '脚質(逃げ・先行・差し・追込)を選びます。'),
    ('[data-act=enter] >> nth=0', '「出走登録」。受付締切までは取り消せます。'),
], open=go('races'), h=1250)
add('bet', '馬券', '馬券(発売中のレース)', '馬券が買えるレースの一覧です。', [
    ('.grid.g2 .race >> nth=0', 'レースのカード。名前・競馬場・馬場・頭数・段階(パドックなど)と残り時間。押すと馬券の購入画面に移ります。'),
], open=go('bet'))
add('bet_buy', '馬券', '馬券を買う', 'レースを選ぶと開く、馬券の購入画面です。', [
    ('.board', '出馬表とパドック。枠・馬番・印(◎本命 ▲対抗)・馬名・脚質・調子・オッズ・人気。能力は載りません。印は新聞の予想です。'),
    ('select[data-role=bettype]', '券種(単勝・複勝・馬連・馬単・ワイド・三連複・三連単)。'),
    ('input[data-role=amount]', '1枚の金額(100G単位)。'),
    ('.picks', '買う馬の番号を押して選びます。馬単・三連単は選んだ順に並びます。'),
    ('[data-act=bet]', '「馬券を買う」。払戻は結果が出ると自動で口座に入ります。'),
    ('.tkgrid', '買った馬券。実際の競馬場の馬券と同じ並び(開催・競馬場・R・2次元コード・レース名・買い目・金額・通し番号)の券面で表示されます。'),
], open=bet_page, h=1950)
add('watch', '観戦', 'レースを観戦する(実況)', '出走表や馬券の画面の「観戦」から開きます。レース中の順位と実況を、リアルタイムで見られます。', [
    ('main', '観戦画面。レース中は、前から順番の読み上げ(実況)と、コース上の順位が動きます。終わると結果が出ます。'),
], ['実況は、ゲーム内でもチャットの字幕で流れます。'], open=watch_page, h=900)
add('breeding', '種付け', '種付け', '引退した牝馬に、種牡馬を選んで種付けをします。', [
    ('.panel:has-text("繁殖牝馬") >> nth=0', '種付けする牝馬を選びます。引退した牝馬だけが対象です。'),
    ('.sire >> nth=0', '種牡馬のカード。種付け料・持ち主・系統・気性・成長型・産駒の勝利数。「ニックス良」は血の相性が良い印です。'),
], open=go('breeding'), h=1000)
add('sales', 'セール', 'セール', 'セール(競り)の開催予定と、開催中のセールです。', [
    ('.panel:has-text("セール会場と開催予定")', '会場ごとの、出せる馬・開催の時刻・次の開催。開催中は、ここから競りに参加できます。'),
], ['競りは、ゲーム内のセール会場の席に座っても、ここ(Web)からでも参加できます。他人の馬の能力は見えず、牧場の施設レベルに応じたコメントだけが見えます。'], open=go('sales'))
add('market', '売買', '売買サイト', '馬を直接売り買いするサイトです。', [
    ('.tabs >> nth=0', '「買う」「売る」「相場・履歴」の切り替え。'),
    ('.tabs >> nth=1', '馬の区分(すべて・幼駒・競走馬・牡馬・繁殖牝馬)。'),
    ('.panel >> nth=2', '出品されている馬。価格と、相場より高い/安いの目安。「血統・きょうだい・様子を見る」で血統を確認でき、「購入する」で買います。'),
], ['売るときは、「売る」で馬・価格・掲載時間を入れて出品します。特定の人にだけ売ることもできます。'], open=go('market'))
add('farms', '生産', '生産牧場', 'CPUの生産牧場の一覧です。友好度を上げると、頼み込んで馬を買えます。', [
    ('.panel >> nth=1', '生産牧場。牧場主・好みの系統・頭数・友好度。名前を押すと詳細と交渉の画面に移ります。'),
], ['出品されていない馬も、友好度しだいで頼み込んで買えます(マイクラの1日に3回まで)。友好度が高いと、種付け料を負けてくれることもあります。'], open=go('farms'), h=900)
add('ranch', '牧場', '牧場', '自分の牧場(家・厩舎・放牧場)を建てて育てる画面です。', [
    ('text=牧場を建てる(無料)', '牧場は1人ひとつです。建てる場所はゲーム内で決まります。引っ越しもできます。'),
    ('.panel:has-text("施設")', '施設(坂路・ウッドチップ・ダートコース・芝コース・プール・放牧地)。レベルが上がるほど訓練の上限が伸びます。「強化」でGを払って上げます。'),
], open=go('farm'), h=1000)
add('exchange', '換金所', '換金所', 'マイクラのエメラルド・金インゴット・ダイヤモンドをGに替える換金所の案内です。', [
    ('table', '品目ごとの、今日の基準・あなたのレート・相場の動き。'),
    ('text=手数料', '手数料・1日の上限・会員ランク。換金するほどランクが上がり、レートが良くなります。'),
], ['換金はゲーム内の換金所のNPCに、持ち物を渡して行います。コマンドは `/keiba exchange` です。'], open=go('exchange'), h=600)
add('stocks', '株', '株', 'ゲーム内の仮想の株を売り買いします。残高(G)で買い、値段が上がったら売って増やします。現実のお金とは関係ありません。', [
    ('iframe', 'ローソク足のチャートと売買の画面です。左の一覧から銘柄を選びます。赤は上昇、緑は下落(日本の株と同じ色)。'),
], ['値段は決まった間隔(1時間ごとなど)で少しずつ動き、銘柄ごとの最低値・最大値を超えません。', '売り買いのたびに手数料がかかります(管理ページの設定で変わります)。'], open=go('stocks'), h=900)
add('shop', 'ショップ', 'ショップ', 'エサを買います。買ったエサは倉庫に入り、馬の画面から与えます。', [
    ('.panel >> nth=0', 'エサは52種類あります(ふつう・ごきげん・体力・訓練・特別など)。効果(疲労・健康・満腹など)と値段が出ます。'),
    ('input[type=number] >> nth=0', '買う数。'),
    ('text=買う >> nth=0', '「買う」。'),
], open=go('shop'), h=1000)
add('livery', '勝負服', '勝負服・メンコ', '勝負服(騎手の服)と、馬のメンコ(覆面)の色や模様を決めます。', [
    ('canvas, .silk-preview, .panel:has-text("勝負服") >> nth=0', '勝負服のプレビュー。'),
    ('.panel:has-text("勝負服") >> nth=0', '胴・袖・帽子の柄と色(地の色と柄の色)。「ランダム」「初期の柄に戻す」もあります。'),
    ('button:has-text("勝負服を保存")', '保存すると、次のレースの出走表・パドック・レース中の騎手に反映されます。ゼッケンの色は枠番で決まります。'),
], open=go('livery'), h=1100)
add('results', '結果', '結果', 'レースの結果とお知らせです。', [
    ('.tabs', '「あなたの馬が出走した回」と「すべて」を切り替えます。'),
    ('.panel.res >> nth=0', 'レースの結果。着順・馬番・馬名・タイム。自分の馬は色が付きます。'),
    ('.panel:has(h3:has-text("お知らせ"))', 'レースの結果や、管理人からのお知らせ。'),
], open=go('results'))
add('settings', '設定', '設定', 'パスワードの変更と、アカウントの確認です。', [
    ('.panel:has-text("パスワードを変更")', '今のパスワードと新しいパスワード(8文字以上・英字と数字)を入れて変更します。変更すると他の端末ではログアウトされます。'),
    ('.panel:has-text("アカウント")', 'ID・最終ログイン・ログアウト。'),
    ('.panel:has-text("馬券の成績")', '馬券の購入数・的中数・払戻の合計。'),
    ('.tkgrid', '最近の馬券(新しい順に最大100枚)。結果待ち・的中・はずれが券面の下に出ます。'),
], open=go('settings'), h=1000)
