package com.keiba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 管理ページの「ドキュメント」タブの中身。このMODで追加したコマンド・画面・設定の使い方を、
 * 構造化したデータ(節 → ブロック)として返す。画面側(trade-admin.js の renderDocs)が描画・検索する。
 *
 * ブロックの種類:
 *   p=段落 / h=小見出し / list=箇条書き / cmd=コマンド表(op=true は権限レベル2が必要) / table=表 / note=注意
 * コマンドと管理タブは、実在するものと一致することをテスト(AdminDocsTests)で確かめる。
 */
public final class AdminDocs {
    private AdminDocs() {}

    /** 管理画面のタブ(app.js の TABS と同じキー)と、その使い方。テストで app.js と突き合わせる。 */
    public static final String[][] TAB_GUIDE = {
        {"dashboard", "ダッシュボード", "いま動いているレース、プレイヤー数、直近の出来事。最初に見る画面です。"},
        {"races", "レース", "レース定義の追加・編集・削除。距離・馬場・年齢/勝利数の条件・賞金・登録料・称号・一生に一度・古馬フラグ。「プレビュー」でシミュレーション結果を試せます。"},
        {"coverage", "出走の穴", "年齢×勝利数ごとに「いま出られるレースがあるか」を一覧。穴があるクラスはレースの追加が必要です(足りない頭数はダミー馬が埋めますが、出られるレース自体が無いと困ります)。"},
        {"venues", "競馬場", "競馬場の一覧、テンプレートからの作成、ローテーション(次に開くレースの順番)の編集。"},
        {"stallions", "種牡馬", "種付けに使える種牡馬の定義(血統・能力・種付け料)。"},
        {"cpu", "CPU馬", "「このレースにはこの馬を出す」と指定する、名前つきのCPU馬の定義。レースの穴埋めではダミー馬より先に使われます。"},
        {"dummies", "ダミー馬", "レースの頭数が足りないときの穴埋め馬。クラス(新馬・未勝利・マイナー・ローカル・G3・G2・G1)ごとに約100体を用意。追加・編集・削除・標準の再生成ができます。クラスが上がるほど強く、そのクラスの標準よりやや弱めです。"},
        {"titles", "異名・称号", "称号の定義(勝利数・賞金・連勝・特定レース優勝・手動付与など)と、もらえるGやスキルポイント。"},
        {"crowns", "三冠・栄光", "指定したレースを全部勝つと与える栄光(三冠・牝馬三冠・地方三冠など)の定義。殿堂入りの有無、報酬も設定できます。"},
        {"skills", "スキル", "スキルの定義(標準で130種類以上: 基本36+追加の距離別・馬場/天候・脚質専用・位置取り・回復・コーナー・精神・固有など)。発動条件の式は保存前に検証されます。"},
        {"auto", "自動レース", "プレイヤーが競馬場に居なくても進む「自動処理レース」(受付→締め切り→結果だけ)の設定と状況。"},
        {"horses", "馬", "全馬の検索・詳細・能力の確認と修正。"},
        {"players", "プレイヤー", "プレイヤーの所持金・馬・牧場の確認、マイページのパスワード再発行。"},
        {"owners", "CPU馬主", "CPU馬主(馬を持ち、セールで買い、レースに出す)の一覧・編集・追加。標準で用意されたCPU馬主もあります。"},
        {"farms", "生産牧場", "生産牧場(馬を生産してセールに出す)の一覧・編集。友好度・冠名・生産頭数など。"},
        {"salevenues", "セール会場", "セール会場の場所・開催設定。"},
        {"trademon", "セール・売買", "開催中のセールと売買サイトの状況、取引の履歴、問題のある取引の取り消し。セールの進行を飛ばすボタン(出品受付を締め切る・競りをいま始める・この馬の競りを終える・次の馬へ・競りを全部終える)もここにあります。ゲーム内では、セール会場の近くに行くと画面左上に会場のゲージ(レースのゲージがあればその下)と、競り中の1頭ごとの残り時間ゲージが出ます。席に座ると画面上部にいまの馬と値段が出て、キー(B=最低額で入札 / N=10%上乗せ / G=入札ボタン画面。キー設定で変更可)で入札できます。司会のチャットは全体には流れず、会場の近く・席の人・競っている人と出品者だけに届きます(設定「セール」の司会のチャットが届く距離)。"},
        {"exchange", "換金所", "換金所(エメラルド・金・ダイヤ → G)の設置場所とレート。"},
        {"stocks", "株", "株の銘柄づくり(名前・値段・値動き・最低値/最高値・更新間隔)と、/stocks/ のチャートの元になる設定。"},
        {"tipsters", "勝負師", "競馬場のモーテルにいる予想屋(勝負師)の定義。名前・得意な型(人気馬/血統/大穴/逃げ先行/差し追込/堅実/調子/万能)・腕前・こだわり・料金・営業中。今のレースの試し見もできます。 「地下」にチェックを入れた勝負師は、表の窓口・Webには出ず、裏パスポートのランク(最低ランク)を持つ人だけが地下の部屋で聞けます(標準で3人)。"},
        {"black", "闇市", "裏パスポートの特殊アイテム(毛色・性別・年齢・種付け・能力アップ・調子・妨害・護符)と、非売品の強いエサの管理。一覧の「編集」で、名前・ランク・基準の値段・効果の数値(割合・時間・レース数など)・販売停止を変えられ、効果の説明文は数値から自動で書き換わります(編集中に「効果の説明」で確認できます)。「新しいアイテム」で種類を選んで追加でき、エサも「新しいエサ」でマイクラのアイテム名を指定して追加できます。エサは効果・価格・売り方(自動/非売品/ふつうに売る)を変えられます。上の「全体の倍率」で、アイテムの値段・効き目・持続・強いエサの闇市価格・ふつうのエサの値段を、一律に上げ下げできます(×0.5〜×2のボタンは、いまの倍率に掛けます)。追加したアイテムは、ゲーム内では種類ごとの共通の絵で表示されます。標準のアイテムは削除できず、「標準に戻す」か「販売停止」にします。「裏パスポート」の欄で、パスポートの値段・再発行料・ランクアップの費用・話しかける回数を変えられ(「取引の設定」の「闇市」でも同じ)、プレイヤーを選んで裏パスポートを付与(補填)できます。付与はお金も話しかけも要らず、持っている人にはもう一度渡し(ランクは下がらず、高く指定すれば上がる)、アイテムはその人がゲームにいるあいだに持ち物へ入ります。管理者タブレットの「補填・補助」からも、自分や選んだ人への付与と、値段・再発行料の変更ができます。マイページ・タブレットの「使う」ボタンは、いまは止めてあります(設定「マイページ・タブレットからのアイテム使用」を1にすると使えます)。アイテムを使うには、馬を右クリックして出る「馬カード」の「エサ・アイテムを与える」を使います。"},
        {"tradeset", "取引の設定", "ゲーム全体の数値(レート・手数料・ダミー馬・バックアップなど)を、グループごとに変更。保存するとすぐ反映されます。"},
        {"broadcast", "全体通知", "全ユーザーへのお知らせを書いて送る。マイページと視聴者ページの上のバナー、ゲーム中のチャット+画面中央のタイトルに出る。送った通知の一覧と削除。"},
        {"guard", "荒らし対策", "Webの大量アクセス・ログイン総当たり・チャットの荒らし・連続破壊/放火/TNTを止める設定(数字はすべて変更可)、BAN・許可リスト・ミュート・禁止ワード・キック/BAN。"},
        {"backup", "バックアップ", "データの自動バックアップの一覧、いますぐ保存、復元の予約(次の起動で復元、または「復元して再起動」)、削除。"},
        {"kpi", "KPI", "ログイン・行動・馬の動き・経済の集計。行動ログの保存日数は設定で変えられます。"},
        {"rankings", "ランキング・殿堂", "賞金・勝利数などのランキングと、栄光(三冠など)を達成した馬の殿堂。"},
        {"paper", "スポーツ紙・ライバル", "スポーツ紙「ターフスポーツ」の記事(出走前の予想・結果・ライバル成立/再戦・セリ・売買・定期ニュース・ピックアップ)と、成立したライバル(関係異名・対戦成績)の一覧。読む画面は /paper/(誰でも開けます。馬主・生産牧場・競走馬・サイアー・幼駒のランキングもここ)。成立の条件・記事の件数・ライバルのボーナス(種付けとレースの能力アップ)・ランキングの日数は、「取引の設定」の「ライバル・スポーツ紙」「ライバルのボーナス」「ランキング・特集記事」で変えます。"},
        {"settings", "設定", "管理Web自体の設定とトークン、データの扱い。"},
        {"docs", "管理ドキュメント", "いま読んでいるこの画面です。「画像つきガイド」(スクリーンショットに番号つきの説明。/docs/admin.html)と、コマンド・設定の文章版を切り替えられます。マイページ用は /docs/my.html、視聴者ページ用は /docs/viewer.html。"},
    };

    private static Map<String, Object> p(String text) { return Json.map("t", "p", "text", text); }
    private static Map<String, Object> hd(String text) { return Json.map("t", "h", "text", text); }
    private static Map<String, Object> note(String text) { return Json.map("t", "note", "text", text); }
    private static Map<String, Object> list(String... items) { return Json.map("t", "list", "items", new ArrayList<Object>(List.of(items))); }

    /** コマンド表。要素は {コマンド, 説明}。op=true は権限レベル2(OP)が必要。 */
    private static Map<String, Object> cmds(boolean op, String... pairs) {
        List<Object> items = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) items.add(Json.map("cmd", pairs[i], "desc", pairs[i + 1]));
        return Json.map("t", "cmd", "op", op, "items", items);
    }

    private static Map<String, Object> table(String[] head, List<String[]> rows) {
        List<Object> hs = new ArrayList<>(List.of(head));
        List<Object> rs = new ArrayList<>();
        for (String[] r : rows) rs.add(new ArrayList<Object>(List.of(r)));
        return Json.map("t", "table", "head", hs, "rows", rs);
    }

    private static Map<String, Object> section(String id, String title, String summary, Object... blocks) {
        return Json.map("id", id, "title", title, "summary", summary, "blocks", new ArrayList<Object>(List.of(blocks)));
    }

    /** 全コマンドの「文字列」(テスト用)。ブロックから cmd を集める。 */
    @SuppressWarnings("unchecked")
    public static List<String> allCommands(List<Object> sections) {
        List<String> out = new ArrayList<>();
        for (Object s : sections) for (Object b : (List<Object>) ((Map<String, Object>) s).get("blocks")) {
            Map<String, Object> bm = (Map<String, Object>) b;
            if ("cmd".equals(bm.get("t"))) for (Object it : (List<Object>) bm.get("items")) out.add(String.valueOf(((Map<String, Object>) it).get("cmd")));
        }
        return out;
    }

    /** ドキュメント全体。data があれば、実際のレース・称号・三冠の数や一覧も載せる(null でも動く)。 */
    public static Map<String, Object> build(GameData data) {
        List<Object> sec = new ArrayList<>();

        sec.add(section("overview", "はじめに", "このMODでできること、全体の流れ。",
            p("マイクラの中で馬を迎え、育て、レースに出し、馬券を買い、繁殖してセールで売る、競馬の育成・運営MODです。ゲーム内通貨は G。エメラルド・金・ダイヤは換金所でGに替えられます。"),
            hd("画面は3種類あります"),
            table(new String[]{"画面", "アドレス", "使う人"}, List.of(
                new String[]{"管理Web(この画面)", "http://<サーバー>:8765/?token=<トークン>", "管理者。レース・馬・設定・バックアップなど"},
                new String[]{"マイページ", "http://<サーバー>:8765/my/", "プレイヤー。厩舎・出走・馬券・牧場・ショップ・結果・換金所"},
                new String[]{"視聴者/OBS", "/v/ と /app/#/obs/...", "配信の視聴者・配信ソフト(docs/STREAMER.md)"})),
            hd("ゲームの流れ(競馬場のレース)"),
            p("受付 → 準備(新聞・馬券発売開始) → 輸送(NPCが牧場へ迎えに行く) → 厩舎 → パドック → ゲート → レース → 結果(払戻) → 帰厩 → 終了。受付は競馬場ごとに常に1枠で、次のレースは競馬場のローテーションで回ります。"),
            p("ゲーム内で馬券を買うと、馬券のアイテムが持ち物に入ります(競馬場・R・レース名・券種・買い目と馬名・金額・発売日時・通し番号つき。右クリックで大きな券面が開きます)。マイページにも同じ券面が出ます。払戻はアイテムを出さなくても、結果が出たあとに自動で口座に入ります。"),
            p("券売機のそばの「新聞スタンド」を右クリックすると、競馬新聞(アイテム)が無料でもらえます(いま発売中のレースの紙面。受け取った時点のオッズ入り)。内馬場の大型ビジョンには、レース前は出走馬ごとの単勝オッズと人気、レース後は最終着順とタイム・確定配当が映ります。既存の競馬場は、作り直すとスタンドと新しいビジョンの壁が付きます。"),
            note("自動処理レースは、この流れを使わず「受付 → 締め切り → 結果」だけです(馬は牧場にいたまま、結果だけが出ます)。")));

        sec.add(section("start", "最初の設定", "管理Webに入る・保存場所・公開するときの注意。",
            list("管理Webのアドレスとトークンは、ゲーム内で `/keiba web token`(OP)で確認できます。単体起動なら起動時の表示、Dockerなら `docker compose logs` に出ます。",
                "プレイヤーは初回ログイン時にチャットへ出るアドレス・ID・パスワードでマイページに入ります(パスワードが表示されるのは一度だけ)。忘れたら `/keiba web password` か、管理Webの「プレイヤー」から再発行します。",
                "`web.publicUrl` にプレイヤーへ案内するアドレスを書いておくと、初回ログインのチャットに出ます。"),
            note("通信はHTTPSではありません。インターネットに出すときは、必ずリバースプロキシ(Caddy/nginx)でHTTPS化してください。リバースプロキシやトンネルの後ろに置くときは `web.trustProxy = true`(本当のクライアントIPを使うため)。React/Tauriなど別の画面を作っても、サーバーのIPは隠れません。")));

        sec.add(section("player-cmds", "コマンド:プレイヤー向け", "誰でも使えるコマンド(権限不要)。",
            cmds(false,
                "/keiba starter [filly|colt]", "最初の幼駒を迎える(牝馬 filly / 牡馬 colt)",
                "/keiba tablet", "タブレットを持っていなければ渡し、持っていればホーム画面を開く(初回ログインでも1つ渡される)。右クリックで開き、アイコンから各画面へ進める",
                "/keiba ui <画面名> [引数]", "ゲーム内の画面を開く。tablet / terminal / stable / horse <id> / training <id> / breeding / studmarket / race_entry / betting / newspaper / wallet / results / farm / ranch / ranking / sales / market / livery など",
                "/keiba watch [モード] [馬番]", "レース観戦(観戦中はスペクテイターになり、終わると元のゲームモードに戻る)。モード 7=実況カメラ(場面で自動カット) 1=先頭 2=推し馬 3=俯瞰 4=ゴール前 5=騎手視点、-1=解除。馬番は0〜30",
                "/keiba black buy <競馬場ID>", "裏パスポートを買う(チャットの[買う]ボタンが実行する。見た目の少し違う観客のそばで、規定の回数話したあとだけ有効)。ふつうは自分で打たない",
                "/keiba binoculars", "観戦双眼鏡を持っていなければ渡す(初回ログインでも1つ渡される)。右クリックで実況カメラの観戦が始まり、もう一度でやめる",
                "/keiba help [on|off]", "観客席に入ったときに右上に出る観戦ヘルプの表示を、オン・オフする(何も付けないと切り替え。自分の画面だけの設定)",
                "/keiba wallet", "所持金を見る",
                "/keiba ranch", "自分の牧場の状態を見る",
                "/keiba ranch build [here]", "牧場を建てる(ひとり1つ)。here=向いている先、無印=自動で空き地へ",
                "/keiba ranch upgrade", "次のレベルへ改築(有料)",
                "/keiba ranch move [here]", "引っ越し(有料・間隔あり。中身も新しい家へ)",
                "/keiba ranch home", "牧場の玄関へ戻る",
                "/keiba sale", "セールの画面を開く",
                "/keiba market", "売買サイトの画面を開く",
                "/keiba farm", "生産牧場の一覧画面(友好度・馬のコメント・頼み込み)",
                "/keiba exchange [rates]", "いまの換金レート(1個いくらか・手数料・1日の上限)を見る。換金そのものは、換金所の両替商NPCに話しかける",
                "/keiba web", "マイページのアドレスとIDを表示",
                "/keiba web password", "マイページのパスワードを再発行(自分のぶん)。パスワードは伏せ字で、チャットの[コピー]で本物が入る"),
            hd("クライアント側(各プレイヤーのマイクラ)"),
            cmds(false, "/keiba_ui fallback", "標準画面に切り替える(既定)",
                "/keiba_ui apricity", "ApricityUI版の画面に切り替える(導入している場合)")));

        sec.add(section("admin-cmds", "コマンド:管理者向け", "権限レベル2(OP)が必要なコマンド。",
            hd("お金・設定"),
            cmds(true,
                "/keiba wallet give <player> <amount>", "プレイヤーにGを渡す",
                "/keiba web token", "管理WebのURLを表示(トークンは伏せ字)。チャットの[コピー]で本物のトークンつきURLが入り、[開く]でブラウザが開く",
                "/keiba admintablet", "管理者タブレットを持っていなければ渡し、持っていれば開く(OP)。ゲーム内から競馬場の建て直し・ダミー馬・勝負師の入れ替えなどができる。「コマンド」タブは、入力が要るボタンを押すと入力待ちになり、バニラのコマンドと同じように Tab・↑↓・クリックで候補(競馬場ID・レースID・会場ID・牧場ID・プレイヤー名など)を選べる。「状態・掃除」タブでは、進行中のレースを段階ごとに飛ばせます(次の段階へ/受付を締め切る/輸送/厩舎入り/パドック/ゲート入り/発走/結果発表/帰還/終了)。競馬場ごとに「次のレース」の出走登録を今すぐ開くことも、開催枠(競馬の日など)の受付を今すぐ開くこともできます。セール会場ごとの開催(いますぐ・10分後)と、出品締切・競り開始・この馬を進める・残りを飛ばして終了・中止もここで操作できます",
                "/keiba reload", "レース定義・競馬場などを再読込(管理Webで変更した内容は即反映されるので、通常は不要)"),
            hd("競馬場・レース"),
            cmds(true,
                "/keiba venue list", "競馬場の一覧",
                "/keiba venue templates", "競馬場のテンプレート一覧",
                "/keiba venue create <テンプレ> <id> [名前]", "いる場所にテンプレートの競馬場を作る(範囲が保護されます)",
                "/keiba venue generate <id> [回転]", "競馬場のブロックを生成する。回転は0〜3(90度ずつ)",
                "/keiba venue remove <id>", "競馬場を削除",
                "/keiba race list", "いま進行中のレースの一覧",
                "/keiba race info <instance>", "レースの詳細(出走馬・段階)",
                "/keiba race skip <instance>", "いまの段階を飛ばして次へ進める"),
            hd("牧場"),
            cmds(true,
                "/keiba ranch list", "全員の牧場の一覧",
                "/keiba ranch demolish <player>", "その人の牧場を取り壊す(チェストの中身は足元に落ちます)"),
            hd("セール・売買"),
            cmds(true,
                "/keiba sale list", "セール会場の一覧",
                "/keiba sale place <venue>", "向いている先をセール会場の場所に決める",
                "/keiba sale build <venue>", "場所を決めて会場を建てる",
                "/keiba sale unplace <venue>", "会場の場所を解除",
                "/keiba sale open <venue> [minutes]", "セールを今すぐ開く(分を省くと標準の長さ)",
                "/keiba sale cancel <event>", "開催中のセールを取り消す",
                "/keiba sale tp <venue>", "会場へ移動"),
            hd("CPU馬主・生産牧場・換金所"),
            cmds(true,
                "/keiba cpu list", "CPU馬主の一覧",
                "/keiba cpu run", "CPU馬主の成長・引退の判断を今すぐ実行",
                "/keiba farm list", "生産牧場の一覧",
                "/keiba farm add <名前> [冠名]", "生産牧場を作る",
                "/keiba farm place <farm>", "向いている先を牧場の場所に決める",
                "/keiba farm build <farm>", "場所を決めて建てる",
                "/keiba farm unplace <farm>", "場所を解除",
                "/keiba farm delete <farm>", "生産牧場を削除",
                "/keiba farm tp <farm>", "牧場へ移動",
                "/keiba farm run <farm>", "不足分の生成と種付けを今すぐ実行",
                "/keiba farm friend <farm> <player> <points>", "友好度ポイントを与える",
                "/keiba exchange list", "換金所の一覧",
                "/keiba exchange place", "向いている先に両替商(換金所)を置く",
                "/keiba exchange remove <id>", "換金所を撤去")));

        sec.add(section("tabs", "管理画面の使い方", "各タブでできること。",
            p("画面上のタブで切り替えます。保存した内容は、ほとんどの場合すぐゲームに反映されます(再起動不要)。"),
            tabTable()));

        sec.add(section("races", "レース・称号・三冠", "レースの階級、用意されている三冠・称号と、自分で足す方法。",
            p("標準で、中央・地方・ローカル・マイナーローカルのレースが用意されています。年齢×勝利数の組み合わせごとに出られるレースがあるか、「出走の穴」タブで確認できます。"),
            hd("階級"),
            table(new String[]{"階級", "場所", "条件のめやす"}, List.of(
                new String[]{"新馬・未勝利", "地方(と自動レース)", "勝ち上がり前。新馬は一生に一度。自動レースは、この2つとマイナーローカルだけ。ここでダミー馬を多く使います"},
                new String[]{"条件戦", "地方", "1〜3勝クラス(勝利数で区切る)"},
                new String[]{"マイナーローカル", "地方(小さな競馬場)と自動レース", "1〜3勝。賞金は小さめ。自動レースにも5種類あります(里山特別・朝霧特別・川原特別・鎮守の杜賞・夕凪特別。結果だけ自動処理)"},
                new String[]{"ローカル", "地方", "2勝以上。地方三冠・覇道杯(G2)につながる。地方の競馬場はG3・G2・ローカル・オープンまで"},
                new String[]{"G3/G2/G1", "中央(G1は中央だけ)", "上位クラス。中央競馬場(東京など)はG1〜G3の重賞中心。G1は三冠・牝馬三冠・暁星/蒼穹系など"})),
            crownTable(data),
            hd("称号"),
            p("称号は、勝利数・賞金・連勝・特定レースの優勝・手動付与のいずれかで与えます。報酬のGとスキルポイントを付けられます。" + (data != null ? " いま登録されている称号は " + data.titles.size() + " 件です。" : "")),
            hd("自分で足す"),
            list("レース: 「レース」タブで追加。競馬場のローテーションに入れないと開催されません(「競馬場」タブ)。",
                "三冠: 「三冠・栄光」タブで、対象レースを順に選んで追加します。",
                "既存のワールドには、標準のレース・称号・三冠が初回の起動時に一度だけ追加されます。消したり編集したりしても、勝手には戻りません。")));

        sec.add(section("dummies", "ダミー馬", "レースの頭数が足りないときの穴埋め馬。",
            p("レースの受付を締め切って頭数が足りないとき、次の順番で埋めます。"),
            list("1. プレイヤーとCPU馬主の馬", "2. 「CPU馬」タブで指定した馬", "3. ダミー馬(そのレースのクラスのものを、距離・馬場の適性に合うものから選ぶ。同じ馬は重ならない)", "4. それでも足りなければ、その場でCOM馬を作る"),
            table(new String[]{"クラス", "使われるレース", "標準の強さ(COM馬)"}, List.of(
                new String[]{"新馬", "新馬戦", "320"}, new String[]{"未勝利", "未勝利戦", "330"}, new String[]{"マイナー", "マイナーローカル・条件戦", "450"},
                new String[]{"ローカル", "ローカル・オープン", "580"}, new String[]{"G3", "G3", "720"}, new String[]{"G2", "G2", "800"}, new String[]{"G1", "G1", "900"})),
            p("ダミー馬は、そのクラスの標準より平均で約1割弱くしてあります(クラスが上がるほど強い)。「ダミー馬」タブで、クラスごとの体数・平均・最弱〜最強を見ながら、追加・編集・削除・標準の再生成ができます。"),
            hd("関連する設定(取引の設定 → ダミー馬)"),
            table(new String[]{"キー", "標準", "意味"}, List.of(
                new String[]{"dummy.enabled", "1", "0にするとダミー馬を使わず、その場でCOM馬を作る"},
                new String[]{"dummy.seedPerClass", "100", "標準の再生成で、クラスごとに作る体数"},
                new String[]{"dummy.levelRatio", "0.88", "クラスの標準の強さに対する、ダミー馬の平均の強さの割合"},
                new String[]{"dummy.levelSpread", "0.05", "強さのばらつき"})),
            note("ダミー馬は年を取りません(生年・年齢を持たず、レースに出ても成長・引退しません)。消したダミー馬は自動では補充されません。足りなくなったら「標準を足す」か、体数を指定して追加してください。")));

        sec.add(section("words", "実況・新聞・ニュース・馬名", "レースの文章と名前の仕組みです。",
            list("実況: レースの結果から自動で作ります。同じレースなら毎回同じ言い回しです(400種類以上の言い回し。音声はありません)。",
                "順位の読み上げ: レース中に5回ほど(最後は上位6頭だけ)、「先頭は○○、1馬身差で2番手に○○…最後方は○○」と前から順に読み上げます。差は馬身で言います。",
                "実況の見られる場所: ゲーム内(字幕・順位HUD。読み上げは水色)、視聴者ページ、マイページ(出走タブの「開催中」から「実況を見る」。順位バーと実況がリアルタイムで流れます)。",
                "新聞: レースごとに印・展開予想・馬ごとのコメントを自動で作ります。能力値そのものは載せません。",
                "ニュース: レース結果・波乱・G1/重賞勝ち・連勝・デビュー勝ち・初勝利・圧勝・接戦・1番人気の敗退・称号・名牝の出産・高額取引・牧場の強化など。管理Webのニュースタブから、お知らせを手で書き足せます。",
                "馬名: COM馬・ダミー馬・CPU馬主の馬の名前は、考えた716種類と組み合わせ名を混ぜて重複なく作ります。"),
            table(new String[]{"キー", "標準", "意味"}, List.of(
                new String[]{"news.upsetOdds", "15", "この単勝オッズ以上で勝つと「波乱」のニュース"},
                new String[]{"news.bigPayout", "30000", "この払戻額以上の的中をニュースに載せる"},
                new String[]{"news.streakMin", "3", "この連勝数以上でニュースに載せる(0=載せない)"},
                new String[]{"news.birthMinWins", "3", "この勝利数以上の牝馬(G1馬は常に)の出産を載せる"},
                new String[]{"news.bigSale", "20000", "この金額以上のセール落札・売買を載せる(0=載せない)"},
                new String[]{"news.ranchLevel", "5", "牧場の施設がこのレベル以上になったら載せる(0=載せない)"}))));

        sec.add(section("abuse", "全体通知・荒らし対策", "お知らせの送り方と、DoS・荒らしへの備え。",
            hd("全体通知"),
            list("管理画面の「全体通知」で、種類(お知らせ/イベント/注意/メンテナンス)・タイトル・本文(300文字まで)・表示期間(時間)を決めて送ります。",
                "マイページと視聴者ページ: 画面の上にバナーで出ます(×で閉じると、その端末では出なくなります)。",
                "ゲーム中: 「ゲーム中にも出す」にチェックがあれば、いま入っている人にチャットと画面中央のタイトルで届きます。あとから入った人にも、期限内なら入ったときに届きます(同じ通知は二重に届きません)。",
                "管理画面の履歴から消すと、マイページ・視聴者ページの表示も消えます(ゲーム中に届いたチャットは消せません)。"),
            hd("荒らし対策(アプリ)"),
            list("Web: 1つのIPからのアクセス回数の上限、上限を繰り返し超えたら自動BAN、ログイン・管理トークンの総当たりでBAN、同時に処理する数の上限(Slowloris対策)。",
                "チャット: 連投・コピペ・長文・同じ文字の連続・大文字だらけ・リンク・禁止ワード・参加直後の発言を止め、違反が続くとミュート(だんだん長く)→キック。",
                "破壊・設置: 短時間の大量破壊/設置、TNT・溶岩・放火の使いすぎ、初参加直後のTNT・溶岩・放火を止め、取り消し/一時ロック/キック。",
                "OP(権限レベル2以上)のチャット・破壊は対象外です。競馬場・牧場を壊せなくする保護は別に働いています。",
                "数字はすべて「荒らし対策」タブの設定で変えられ、保存するとすぐ反映されます。自宅や配信所のIPは「許可リスト」に入れてください。"),
            hd("サーバー側の防御(AlmaLinux)"),
            list("DoS/DDoSへの備えは、アプリだけでは足りません。`deploy/almalinux/` に、nftables(アプリの手前で捨てる)・fail2ban(アプリがBANしたIPをファイアウォールでも止める)・nginx(HTTPS・回数制限)・sysctl・systemdのセットアップ一式があります。手順は `docs/ALMALINUX.md`。",
                "アプリは、BANしたIPを `logs/keiba-guard.log` に1行書き、fail2banがそれを読みます。"),
            note("回線そのものを埋め尽くす大規模DDoSは、サーバーでは防げません。DDoS対策つきのホスティングやCDN(Cloudflare・TCPShieldなど)が必要です(docs/ALMALINUX.md)。巻き戻しはできないので、必要ならCoreProtect系のMODを併用してください。")));
        sec.add(section("livery", "勝負服・メンコ・ゼッケン", "見た目の設定。プレイヤー本人が自分で変えられます。",
            list("勝負服(馬主の服): 色・模様(縞・格子・水玉・袖の模様・帽子の模様など)を編集。馬主ごとに1つで、その人の馬すべてに使われます。",
                "メンコ(馬の覆面): 馬ごとに色と模様を設定。",
                "ゼッケン(鞍の色): レースごとの枠番で決まり、JRAの枠色(1白 2黒 3赤 4青 5黄 6緑 7橙 8桃)になります。",
                "編集の場所: マイページの「勝負服」タブ、またはゲーム内で `/keiba ui livery`(タブレットの「勝負服」ボタン)。",
                "未設定の馬主・COM馬・ダミー馬は、名前から自動で決まる色になります。"),
            note("同じ枠番は同じ色です(馬番ごとに別の色ではありません)。")));

        sec.add(section("feeds", "エサ", "ショップで買えるエサ(標準で52種類)。",
            list("標準で52種類: ふつう(回復・満腹)・ごきげん(花)・スピード系・スタミナ系・パワー系・賢さ系・柔軟系・全般(ご馳走)。",
                "バフ付きのエサは、与えた馬の訓練効果が一定時間アップします(倍率1.1〜1.5・10〜30分)。高いエサほど強く、長く効きます。",
                "与え方: ゲーム内で馬に持ったエサを右クリック、マイページのショップで買って馬の画面から、またはタブレット。",
                "値段は、管理画面「取引の設定」の「えさの値段(倍率)」で、全体をまとめて変えられます。")));
        sec.add(section("settings", "設定の考え方", "どこで何を変えるか。",
            table(new String[]{"変えたいもの", "場所"}, List.of(
                new String[]{"サーバー・保存先・Web・保護・牧場などの基本設定", "`config/keiba-common.toml`(再起動で反映)"},
                new String[]{"レート・手数料・上限・ダミー馬・バックアップなどゲームの数値", "管理Web「取引の設定」(すぐ反映)"},
                new String[]{"レース・称号・三冠・スキル・馬・CPU馬主", "管理Webの各タブ(すぐ反映)"},
                new String[]{"クールタイム(訓練・エサ・放牧)", "`game.trainCooldownMinutes` ほか。単体起動は `-Dkeiba.trainCooldownMin` など"})),
            note("`game.yearHours`(馬の1歳 = 実時間何時間)を変えると、すでにいる馬の年齢も変わります。"),
            p("取引の設定は、変更した項目だけが上書きされ、触っていない項目は標準値のままです。標準値は各項目の説明に出ます。")));

        sec.add(section("backup", "バックアップ・Docker", "データの保存と復元、Dockerでの運用。",
            list("自動バックアップは既定で60分ごと、7日分・500件まで保持(取引の設定 → バックアップ)。ワールドのセーブも含められます。",
                "復元は「バックアップ」タブで予約します。「次の起動で復元」か「復元して再起動」。起動の前にデータを入れ替えるので、動いている最中のデータは壊れません。",
                "Dockerの手順は docs/DOCKER.md。`docker-compose.yml` に minecraft(MOD入りサーバー)と standalone(Minecraftなしの軽い版)があります。",
                "単体起動は `java -cp ... com.keiba.web.StandaloneMain <データ置き場> <ポート> <トークン> <速度>`。同梱の `run-standalone.sh/.bat` は、「復元して再起動」で止まったあとに自動で立ち上げ直します。"),
            note("Dockerは、このMODを作った環境にDockerが無かったため、実機では未検証です。最初は `docker compose up` の出力を確認してください。")));

        sec.add(section("trouble", "困ったとき", "よくある症状と見る場所。",
            table(new String[]{"症状", "見るところ"}, List.of(
                new String[]{"レースに出られない/出られるレースが無い", "「出走の穴」で、その年齢・勝利数に出られるレースがあるか。無ければレースを足すか、競馬場のローテーションに入れる"},
                new String[]{"出走馬が少ない・COM馬ばかり", "「ダミー馬」で体数と有効/無効を確認。取引の設定 → ダミー馬"},
                new String[]{"管理Webに入れない", "トークン(`/keiba web token`)と、`web.bindAddress`(公開時のみ 0.0.0.0)。プロキシの後ろなら `web.trustProxy`"},
                new String[]{"POSTが403になる", "変更系のリクエストには `X-Requested-With: keiba` ヘッダが必要です(自作の画面から呼ぶとき)"},
                new String[]{"プレイヤーがパスワードを忘れた", "「プレイヤー」から再発行、または本人が `/keiba web password`"},
                new String[]{"設定を変えたのに反映されない", "`config/keiba-common.toml` の項目は再起動が必要。管理Webの項目はすぐ反映"},
                new String[]{"データを戻したい", "「バックアップ」タブから復元を予約"}))));

        return Json.map("sections", sec);
    }

    private static Map<String, Object> tabTable() {
        List<String[]> rows = new ArrayList<>();
        for (String[] t : TAB_GUIDE) rows.add(new String[]{t[1], t[2]});
        return table(new String[]{"タブ", "できること"}, rows);
    }

    private static Map<String, Object> crownTable(GameData data) {
        List<String[]> rows = new ArrayList<>();
        if (data != null) {
            List<Titles.CrownDef> cs = new ArrayList<>(data.crowns.values());
            cs.sort((a, b) -> a.id.compareTo(b.id));
            for (Titles.CrownDef c : cs) {
                List<String> names = new ArrayList<>();
                for (String rid : c.raceIds) { RaceDef r = data.races.get(rid); names.add(r != null ? r.name : rid); }
                rows.add(new String[]{c.name, String.join(" → ", names), c.rewardG > 0 ? c.rewardG + "G" : "-"});
            }
        } else {
            rows.add(new String[]{"(管理Webで開くと、登録済みの三冠がここに出ます)", "", ""});
        }
        Map<String, Object> m = table(new String[]{"栄光(三冠など)", "対象レース", "報酬"}, rows);
        return m;
    }

    /** 検索用に全文をひとつの文字列にまとめる。 */
    @SuppressWarnings("unchecked")
    public static String plainText(Map<String, Object> doc) {
        StringBuilder sb = new StringBuilder();
        for (Object s : (List<Object>) doc.get("sections")) {
            Map<String, Object> sm = (Map<String, Object>) s;
            sb.append(sm.get("title")).append('\n').append(sm.get("summary")).append('\n');
            for (Object b : (List<Object>) sm.get("blocks")) sb.append(String.valueOf(b)).append('\n');
        }
        return sb.toString();
    }
}
