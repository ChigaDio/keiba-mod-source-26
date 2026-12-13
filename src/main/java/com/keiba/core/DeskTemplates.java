package com.keiba.core;

import java.util.*;

/**
 * スポーツ紙の特集記事の文章の型(セリ・売買・定期ニュース・ピックアップ)。
 * 10の記事の種類それぞれに、見出し・書き出し・本文A・本文B・結びの型がある。型は Tpl の書き方([a|b] と &lt;言い回し&gt;)で、
 * 見出しは「文型 × 言い回しの選び方」で1種類あたり600通り以上の違う見出しになる(count)。
 * 馬の能力値は書かない(順位・成績・価格・血統だけ)。
 */
public final class DeskTemplates {
    private DeskTemplates() {}

    public static final class Set {
        public final String id; public final String kind, tag;
        public final String[] head, lead, bodyA, bodyB, close;
        public final java.util.Set<String> slots;
        Set(String id, String kind, String tag, String[] head, String[] lead, String[] bodyA, String[] bodyB, String[] close, String slots) {
            this.id = id; this.kind = kind; this.tag = tag; this.head = head; this.lead = lead; this.bodyA = bodyA; this.bodyB = bodyB; this.close = close;
            this.slots = new HashSet<>(Arrays.asList(slots.split(" ")));
        }
        public long headKinds() { return Tpl.count(head); }
        /** 見出し×書き出し×本文×本文×結び の組み合わせ数(通り数の上限の目安)。 */
        public double combos() { return (double) Tpl.count(head) * Tpl.count(lead) * Tpl.count(bodyA) * Tpl.count(bodyB) * Tpl.count(close); }
        public String[][] pools() { return new String[][]{head, lead, bodyA, bodyB, close}; }
    }

    public static final Map<String, Set> ALL = new LinkedHashMap<>();

    static {
        Tpl.vocab("hot", "白熱の", "熱気あふれる", "手に汗握る", "息をのむ", "活気あふれる", "盛り上がる", "火花散る", "目が離せない", "熱を帯びた", "沸き立つ");
        Tpl.vocab("big", "注目の", "話題の", "堂々の", "異例の", "見ごたえのある", "豪華な", "粒ぞろいの", "華やかな", "一流の", "待望の");
        Tpl.vocab("wow", "驚き", "どよめき", "ざわめき", "歓声", "拍手", "感嘆", "熱狂", "興奮", "期待", "予感");
        Tpl.vocab("fix", "決定", "出そろう", "確定", "固まる", "発表", "明らかに", "公開", "判明", "そろった", "決まる");
        Tpl.vocab("got", "落札", "競り落とす", "手に入れる", "獲得", "迎え入れる", "買い取る", "確保", "競り勝つ", "ものにする", "射止める");
        Tpl.vocab("say", "話題騒然", "注目集まる", "ファン騒然", "関係者も注目", "反響広がる", "視線集まる", "期待高まる", "場内ざわつく", "歓声やまず", "拍手わく");
        Tpl.vocab("cheap", "お買い得", "お値打ち", "掘り出し物", "割安", "狙い目", "格安", "好機", "穴場", "拾い物", "買いどき");
        Tpl.vocab("deal", "商談成立", "取引成立", "売買成立", "契約成立", "話がまとまる", "握手", "手打ち", "即決", "成約", "決着");
        Tpl.vocab("rise", "快進撃", "勢い", "上昇気流", "追い風", "絶好調", "ノリノリ", "破竹の勢い", "好循環", "躍進", "ブレーク");
        Tpl.vocab("look", "光る", "目立つ", "冴える", "輝く", "さえる", "際立つ", "存在感を放つ", "気を吐く", "異彩を放つ", "キラリと光る");
        Tpl.vocab("sum", "まとめ", "総まとめ", "振り返り", "ダイジェスト", "ハイライト", "通信簿", "決算", "総括", "ふり返り", "リポート");
        Tpl.vocab("day", "きょう", "本日", "この日", "今日", "きょう一日", "この一日", "今日一日", "本日一日", "当日", "あの日");

        // ===================================================================== セリ: 出品馬が決まった
        ALL.put("sale.lineup", new Set("sale.lineup", "sale", "lineup",
            new String[]{
                "<big>{venue}、出品{n}頭が<fix>",
                "{venue}に{n}頭が集結!<big>[セール|競り|オークション]の顔ぶれが<fix>",
                "目玉は{last}!{venue}の出品馬が<fix>",
                "{venue}<fix>、[最低価格|スタート価格]の最高は{topP}G",
                "{kind}が{n}頭!<hot>{venue}の出品リストが<fix>",
                "[まもなく|いよいよ|もうすぐ]{venue}、{n}頭が[競りに|ステージに|舞台に]",
                "{last}を筆頭に{n}頭、{venue}の<big>ラインナップ",
                "<wow>の予感、{venue}に{n}頭の[精鋭|名馬候補|注目馬]",
                "<big>{kind}が並ぶ!{venue}、{n}頭の<hot>競りへ",
                "{venue}、<hot>一日の幕開け。{n}頭が<fix>",
                "{venue}、トリは{last}!全{n}頭が<fix>",
                "[まもなく|いよいよ]開幕、{venue}!<big>{n}頭が<fix>"},
            new String[]{
                "{venue}の出品馬が[出そろいました|決まりました]。{kind}の{n}頭が、競りにかけられます。",
                "{venue}に出る{n}頭の顔ぶれが[わかりました|決まりました]。売り手は{sellers}人です。",
                "競りにかけられる馬が決まりました。{venue}は{n}頭で、開始は{time}の予定です。",
                "{n}頭が{venue}の舞台に立ちます。最後に登場するのは{last}です。",
                "{venue}の出品が締め切られました。{kind}を中心に、全{n}頭が競りに臨みます。",
                "セールの出品馬が確定。{venue}では{time}から、{first}を皮切りに競りが始まります。"},
            new String[]{
                "最初に登場するのは{first}。その後、最低価格の安い順に進み、最後を飾るのは{last}(最低価格{lastP}G)です。",
                "いちばん低い最低価格は{cheap}の{cheapP}G。入札の入りやすい{cheap}から、場が[温まりそうです|盛り上がりそうです]。",
                "最も高い最低価格が付いたのは{top}で{topP}G。どこまで価格が伸びるか、[注目が集まります|目が離せません]。",
                "最低価格の合計では、高額馬が後半に固まる並びです。大きな競りは終盤にやってきます。"},
            new String[]{
                "売り手は{sellers}人。{n}頭のうち、{top}と{last}が[人気を集めそうです|注目されそうです]。",
                "{venue}には、馬を探すコンピューター馬主も顔をそろえる見込みです。好みの馬が出れば、競り合いになるかもしれません。",
                "セールは{time}に開始。入札は最低価格から始まり、最後の入札から少しすると締め切られます。",
                "出品馬の紹介の時間があり、そのあとで競りが始まります。{venue}の舞台に目を向けておきたいところです。"},
            new String[]{
                "入札する人は、所持金を確かめてから会場へ。最低価格に届かないと、馬は売り手の牧場へ戻ります。",
                "競りの様子は、スポーツ紙とセール会場の画面で[ご覧いただけます|追えます]。",
                "落札のようすは、競りが進むごとに記事でお伝えします。",
                "売り手のみなさんは、馬の様子を整えて当日を[迎えてください|待ちましょう]。"},
            "venue n kind top topP cheap cheapP first last lastP sellers time"));

        // ===================================================================== セリ: 落札(リアルタイム)
        ALL.put("sale.hammer", new Set("sale.hammer", "sale", "hammer",
            new String[]{
                "{buyer}が{horse}を{price}Gで<got>!",
                "{horse}、{price}Gで<got>!{buyer}が<hot>競りを制す",
                "<wow>の{price}G!{horse}は{buyer}の元へ",
                "{venue}、{no}番{horse}が{price}Gで<got>",
                "{horse}に{bids}回の入札、{price}Gで{buyer}が<got>",
                "最低価格{reserve}Gの{horse}、{price}Gで<got>!　<say>",
                "{buyer}が{price}G!{horse}を<got>、<wow>の{venue}",
                "<hot>競り合いの末、{horse}は{buyer}へ。落札価格は{price}G",
                "{seller}の{horse}、{price}Gで買い手が決まる　<say>",
                "{no}番手{horse}、{buyer}が{price}Gで<got>。<wow>が広がる"},
            new String[]{
                "{venue}で、{no}番の{horse}({sexAge})が{buyer}に{price}Gで落札されました。",
                "競りが決着しました。{horse}は{price}Gで{buyer}のものに。売り手は{seller}です。",
                "{no}番{horse}の競りが終わりました。最低価格{reserve}Gに対し、落札は{price}Gでした。",
                "{buyer}が{horse}を{price}Gで競り落としました。入札は{bids}回でした。",
                "{venue}の舞台で、{horse}に買い手がつきました。落札価格は{price}G、落札者は{buyer}です。",
                "{seller}が出品した{horse}が、{price}Gで落札されました。買い手は{buyer}です。"},
            new String[]{
                "最低価格は{reserve}Gで、落札額はその{pct}%。入札は{bids}回あり、会場の空気は[熱を帯びました|最後まで張り詰めていました]。",
                "血統は、父{sireN}、母{damN}。{sexAge}の{horse}が新しい厩舎で、どんな走りを見せるか楽しみです。",
                "{horse}は{sexAge}。父は{sireN}です。{buyer}が思い切って手を挙げました。",
                "入札は{bids}回。{buyer}が最後まで引かず、{price}Gで競り勝ちました。",
                "最低価格に対して{pct}%の落札額。{seller}にとっては[納得の|うれしい|思わぬ]取引でしょう。"},
            new String[]{
                "セールはまだ続きます。残りは{rest}頭、このあとも競りが続きます。",
                "{venue}は{no}頭目が終わったところです。次の馬の紹介が始まります。",
                "売り手の{seller}は、手数料を引いた金額を受け取ります。{horse}は{buyer}の牧場へ向かいます。",
                "{buyer}の牧場に、新しい仲間が増えます。{horse}の調教がどう進むか、見守りたいところです。"},
            new String[]{
                "競りのようすは、これからも順次お伝えします。",
                "{horse}の今後に、[ご注目ください|期待がかかります]。",
                "次の落札も、記事でお知らせします。",
                "{horse}の新たな物語は、ここから始まります。"},
            "venue no n horse price buyer seller reserve bids sireN damN sexAge pct rest kind"));

        // ===================================================================== セリ: 終了
        ALL.put("sale.end", new Set("sale.end", "sale", "end",
            new String[]{
                "{venue}が閉幕!{sold}頭が落札、総額{total}G",
                "<big>{venue}、全{n}頭の競りが終了。売却率{rate}%",
                "{venue}、総額{total}Gで幕　<say>",
                "<hot>{venue}が終了、最高額は{top}の{topP}G",
                "{n}頭中{sold}頭が新しい持ち主へ。{venue}の<sum>",
                "{venue}閉幕、{topBuyer}が最高額の{top}を<got>",
                "<wow>の{venue}、総額{total}Gで終了",
                "{venue}の<sum>:落札{sold}頭、売れ残り{unsold}頭",
                "{venue}、平均{avg}G。{top}が最高額の{topP}Gで<got>"},
            new String[]{
                "{venue}がすべて終わりました。{n}頭が競りにかけられ、{sold}頭が落札されました。",
                "セールが閉幕しました。落札の総額は{total}G、1頭あたりの平均は{avg}Gでした。",
                "{venue}が終了。最も高く売れたのは{top}で、{topP}Gで{topBuyer}が落札しました。",
                "全{n}頭の競りが終わりました。売れ残りは{unsold}頭、売却率は{rate}%でした。",
                "{venue}が無事に終わりました。落札総額は{total}Gにのぼります。"},
            new String[]{
                "最高額は{top}の{topP}G。落札したのは{topBuyer}です。",
                "落札された{sold}頭の平均は{avg}G。売れ残った{unsold}頭は、持ち主の牧場へ戻ります。",
                "総額は{total}G。{kind}を中心とした{n}頭の競りは、最後まで熱がこもりました。",
                "売却率は{rate}%でした。{sold}頭が新しい厩舎へ向かいます。"},
            new String[]{
                "次のセールの出品受付は、まもなく始まります。気になる馬がいる人は準備を。",
                "売り手には、手数料を引いた代金が入ります。買い手の牧場には新しい馬が加わりました。",
                "セール会場は、また次の開催に向けて[静まります|準備を始めます]。",
                "{venue}では、次の開催に向けて出品の受付が再開されます。"},
            new String[]{
                "次の{venue}にも[ご期待ください|ご注目ください]。",
                "落札された馬たちの走りを、これからの紙面でお伝えします。",
                "セールの[締めくくり|おしまい]に、会場から拍手がわきました。",
                "{venue}の熱気は、来週も続きそうです。"},
            "venue n sold unsold total avg top topP topBuyer rate kind"));

        // ===================================================================== 売買: 出品
        ALL.put("market.listed", new Set("market.listed", "market", "listed",
            new String[]{
                "{seller}が{horse}を{price}Gで売りに出す",
                "{horse}({sexAge})が売買サイトに登場　<say>",
                "<cheap>か?{horse}が{price}Gで[出品|売りに]",
                "{price}Gで{horse}が売り出し。{judge}",
                "売買サイトに{horse}!{seller}が{price}Gで<hot>出品",
                "<big>{horse}、{price}Gで売り出し<wow>",
                "{seller}、{horse}を手放す。売値は{price}G",
                "{horse}が売りに出た!父{sireN}、{price}G",
                "<say>、{horse}の出品。{price}Gは{judge}",
                "{cat}の{horse}が登場。{seller}の売値は{price}G"},
            new String[]{
                "{seller}が、{horse}を売買サイトに{price}Gで出品しました。",
                "売買サイトに{cat}の{horse}({sexAge})が並びました。売値は{price}Gです。",
                "{horse}が売りに出されました。売り手は{seller}、売値は{price}Gです。",
                "{seller}が出品したのは{horse}。{sexAge}で、父は{sireN}、母は{damN}です。",
                "売買サイトに新しい出品です。{horse}の売値は{price}G、{hours}時間のあいだ買い手を待ちます。"},
            new String[]{
                "相場の目安は{fair}G。売値の{price}Gは{judge}です。",
                "{horse}の通算成績は{record}。{sexAge}の{cat}です。",
                "{horse}は父{sireN}、母{damN}の血を引く{sexAge}。{record}の成績を残しています。",
                "売値{price}Gは、相場{fair}Gと比べて{judge}。買い手の判断が注目です。"},
            new String[]{
                "出品の期限は{hours}時間。それまでに買い手がつかなければ、馬は牧場へ戻ります。",
                "気になる人は、売買サイトから{price}Gで購入できます。",
                "売り手の{seller}は、手数料を引いた代金を受け取ります。",
                "買い手が現れるまで、{horse}は牧場で待機します。"},
            new String[]{
                "買い手がつくか、{horse}の行方を見守りましょう。",
                "気になる馬は、早めにチェックを。",
                "売買の[ようす|動き]は、これからもお伝えします。",
                "{horse}にどんな[買い手|縁]が来るのか、楽しみです。"},
            "horse seller price fair cat sexAge sireN damN record judge hours"));

        // ===================================================================== 売買: 購入
        ALL.put("market.bought", new Set("market.bought", "market", "bought",
            new String[]{
                "{buyer}が{horse}を{price}Gで購入!<deal>",
                "<deal>!{horse}は{buyer}の牧場へ",
                "{horse}、{price}Gで売れる。買い手は{buyer}",
                "売買サイトで{horse}が成立、{price}G　<say>",
                "{buyer}、{horse}を{price}Gで<got>。<wow>",
                "{seller}の{horse}に買い手。{price}Gで<deal>",
                "{horse}が新天地へ!{buyer}が{price}Gで購入",
                "{judge}の{price}G!{buyer}が{horse}を購入",
                "<wow>の{horse}取引、{price}Gで{buyer}が決断",
                "売買サイトに動き。{horse}が{price}Gで<deal>"},
            new String[]{
                "売買サイトで、{horse}が{price}Gで売れました。買い手は{buyer}です。",
                "{buyer}が、{seller}の出品した{horse}を{price}Gで購入しました。",
                "{horse}({sexAge})の取引が成立しました。売値は{price}Gでした。",
                "売買が成立しました。{horse}は{seller}から{buyer}の牧場へ移ります。",
                "{price}Gで{horse}を買ったのは{buyer}です。売り手は{seller}でした。"},
            new String[]{
                "相場の目安は{fair}G。{price}Gの取引は{judge}といえそうです。",
                "{horse}は父{sireN}、母{damN}の{sexAge}。通算は{record}です。",
                "{cat}の{horse}。{record}の成績を持つ馬が、新しい持ち主を得ました。",
                "売値は{price}Gで、相場{fair}Gに対して{judge}。双方にとって[納得の|うれしい]取引でしょう。"},
            new String[]{
                "売り手の{seller}は、手数料を引いた代金を受け取ります。",
                "{buyer}の牧場に、{horse}が加わりました。",
                "買い手の{buyer}は、これから{horse}の育成プランを考えることになります。",
                "出品から購入まで、売買サイトのやりとりはスムーズに進みました。"},
            new String[]{
                "{horse}の新しい[走り|生活]に[ご注目ください|期待しましょう]。",
                "売買サイトの次の動きも、お伝えします。",
                "{buyer}と{horse}、どんな組み合わせになるか楽しみです。",
                "取引の[ようす|結果]は、これからも紙面でお知らせします。"},
            "horse buyer seller price fair cat sexAge sireN damN record judge"));

        // ===================================================================== 定期ニュース: 毎日
        ALL.put("news.daily", new Set("news.daily", "news", "daily",
            new String[]{
                "<day>の競馬界<sum>:{races}レースが確定",
                "【<day><sum>】{topOwner}が賞金首位、{topHorse}が<look>",
                "<big>一日を<sum>。馬主首位は{topOwner}",
                "競馬界の<day>:{races}レース、売買{trades}件",
                "<day>の主役は{topHorse}!{topOwner}が<rise>",
                "<hot>一日の<sum>。{topHorse}が稼ぎ頭",
                "{topSire}の産駒が<look><day>。サイアー首位に",
                "<day>の<sum>:賞金首位は{topOwner}、{topHorseE}Gを稼いだ{topHorse}",
                "<wow>の一日、{races}レースで{topOwner}が<rise>",
                "競馬界<day>の<sum>、幼駒の首位は{foal}"},
            new String[]{
                "きょうの競馬界を振り返ります。{races}レースが確定し、馬主ランキングの首位は{topOwner}でした。",
                "{date}の競馬界のまとめです。賞金を最も稼いだのは{topHorse}で、{topHorseE}Gでした。",
                "きょう一日の動きをまとめました。レースは{races}、セールと売買は合わせて{trades}件でした。",
                "{date}、競馬界は{races}レースが終わりました。生産牧場の首位は{topFarm}です。",
                "きょうのダイジェストです。{topOwner}が{topOwnerE}Gで馬主の首位に立ちました。"},
            new String[]{
                "【馬主】首位は{topOwner}(きょうの賞金{topOwnerE}G)。【競走馬】首位は{topHorse}({topHorseE}G)でした。",
                "【生産牧場】{topFarm}が首位。【サイアー】{topSire}の産駒が賞金を伸ばしました。",
                "G1は{g1}レースでした。{g1w}",
                "新しいライバルは{rivals}組。名勝負の予感が[広がります|生まれています]。",
                "セールの落札は{sold}頭(総額{soldG}G)、売買サイトの取引は{trades}件でした。"},
            new String[]{
                "幼駒ランキングの首位は{foal}(推奨価格{foalP}G)。将来を期待する声が[あがります|聞こえます]。",
                "売買は合わせて{trades}件、総額{tradeG}G。馬の動きも[活発でした|落ち着いていました]。",
                "{topOwner}の{topHorse}が{topHorseE}Gを稼ぎ、きょうの主役になりました。",
                "ランキングは日付が替わると確定します。順位の入れ替わりにも[ご注目ください|目を向けてみてください]。"},
            new String[]{
                "あすも、レースとランキングの動きをお伝えします。",
                "競馬界の一日は、また[あす|あらためて]。",
                "週間のまとめは、週末の紙面でお届けします。",
                "最新の順位は、ターフスポーツのランキング欄で[ご覧ください|確かめられます]。"},
            "date races g1 g1w topOwner topOwnerE topHorse topHorseE topFarm topSire sold soldG trades tradeG rivals foal foalP"));

        // ===================================================================== 定期ニュース: 毎週
        ALL.put("news.weekly", new Set("news.weekly", "news", "weekly",
            new String[]{
                "今週の競馬界<sum>:{races}レース、馬主首位は{topOwner}",
                "【週間<sum>】{topHorse}が賞金首位、{topOwner}が<rise>",
                "<big>一週間を<sum>。{topOwner}が馬主の首位",
                "今週の主役は{topHorse}!{topHorseE}Gを稼ぐ<look>",
                "週間ランキング<sum>、{topFarm}が生産牧場の首位",
                "<hot>一週間、{races}レースを<sum>。{topSire}が<rise>",
                "{topSire}産駒が今週も<look>。サイアー首位",
                "今週の<sum>:売買{trades}件、総額{tradeG}G",
                "<wow>の一週間、{topOwner}が{topOwnerE}Gで<rise>",
                "競馬界の週間<sum>。ライバル{rivals}組が誕生"},
            new String[]{
                "今週の競馬界を振り返ります。{races}レースが行われ、馬主の賞金首位は{topOwner}でした。",
                "{date}までの一週間をまとめました。最も稼いだのは{topHorse}で、{topHorseE}Gでした。",
                "週間の動きをお届けします。レースは{races}、セールと売買は合わせて{trades}件でした。",
                "今週の競馬界は、{topOwner}が{topOwnerE}Gで首位に立ちました。",
                "一週間のダイジェストです。生産牧場は{topFarm}、サイアーは{topSire}が首位でした。"},
            new String[]{
                "【馬主】首位は{topOwner}({topOwnerE}G)。【競走馬】首位は{topHorse}({topHorseE}G)でした。",
                "【生産牧場】{topFarm}が首位。【サイアー】{topSire}の産駒が賞金を伸ばしました。",
                "G1は今週{g1}レースでした。{g1w}",
                "今週は新しいライバルが{rivals}組。名勝負の予感が[広がります|生まれています]。",
                "セールの落札は{sold}頭(総額{soldG}G)、売買サイトの取引は{trades}件でした。"},
            new String[]{
                "幼駒ランキングの首位は{foal}(推奨価格{foalP}G)。将来を期待する声が[あがります|聞こえます]。",
                "今週の売買は{trades}件、総額{tradeG}G。馬の動きも[活発でした|落ち着いていました]。",
                "{topOwner}の{topHorse}が稼ぎ頭となり、{topHorseE}Gを積み上げました。",
                "ウィークリーランキングは、月曜0時で確定します。順位の入れ替わりに[ご注目ください|目を向けてみてください]。"},
            new String[]{
                "来週も、レースとランキングの動きをお伝えします。",
                "競馬界の一週間は、また[来週|あらためて]。",
                "日々のまとめは、毎日の紙面でお届けしています。",
                "最新の順位は、ターフスポーツのランキング欄で[ご覧ください|確かめられます]。"},
            "date races g1 g1w topOwner topOwnerE topHorse topHorseE topFarm topSire sold soldG trades tradeG rivals foal foalP"));

        // ===================================================================== ピックアップ: 競走馬
        ALL.put("pickup.horse", new Set("pickup.horse", "pickup", "horse",
            new String[]{
                "【注目馬】{horse}、{wins}勝を挙げて<rise>",
                "この馬に注目!{owner}の{horse}が<look>",
                "{horse}({sexAge})の<big>戦いぶり、通算{record}",
                "{owner}の期待馬{horse}　<say>",
                "<big>{horse}に迫る。{wins}勝の[実力|歩み|足跡]",
                "{horse}、{record}の足跡。<wow>を呼ぶ走り",
                "ターフの顔・{horse}。{owner}が<hot>期待",
                "{horse}は{style}の[名手|職人|個性派]　<say>",
                "{sireN}産駒の{horse}が<look>。{owner}の看板馬",
                "【この馬を追え】{horse}、賞金{earn}Gの[歩み|実績]"},
            new String[]{
                "今回は、{owner}の{horse}({sexAge})を取り上げます。通算{record}、獲得賞金は{earn}Gです。",
                "きょうの注目馬は{horse}。{sexAge}で{coat}、{style}の走りが持ち味です。",
                "{horse}は{owner}の所有馬で、父{sireN}、母{damN}。これまでの成績を紹介します。",
                "ターフで存在感を放つ{horse}({sexAge}・{coat})。通算{record}の歩みを[ふり返ります|追います]。",
                "{owner}が大切にする{horse}。{wins}勝を挙げ、賞金は{earn}Gに達しました。"},
            new String[]{
                "通算{runs}戦{wins}勝(2着{seconds}回、3着{thirds}回)。獲得賞金は{earn}Gです。",
                "G1は{g1}勝。ほかにも、タイトルを重ねています。{title}",
                "{streak}連勝中。直近の勝ち鞍は{last}で、勢いに乗っています。",
                "異名は「{nick}」。ファンに親しまれています。",
                "ライバルは{rival}。「{rivalTitle}」と呼ばれる関係です。",
                "{style}の脚質で、レースを[引っ張ります|組み立てます|待ちます]。"},
            new String[]{
                "血統は、父{sireN}、母{damN}。この血筋の走りにも[注目です|期待が集まります]。",
                "生産は{farm}。育った牧場の力も、馬の走りに[表れています|生きています]。",
                "{owner}の厩舎では、{horse}を中心に、次の目標が[描かれています|検討されています]。",
                "{horse}の通算{record}は、同世代のなかでも[目を引きます|光る数字です]。"},
            new String[]{
                "次走にも注目です。",
                "{horse}の走りから、目が離せません。",
                "ターフの物語は、まだまだ続きます。",
                "{horse}のこれからを、紙面で追いかけます。"},
            "horse owner sexAge coat sireN damN runs wins seconds thirds earn g1 streak nick style title last rival rivalTitle farm record"));

        // ===================================================================== ピックアップ: 馬主
        ALL.put("pickup.owner", new Set("pickup.owner", "pickup", "owner",
            new String[]{
                "【馬主に注目】{owner}、所有{n}頭の<big>[手腕|布陣|陣容]",
                "{owner}の厩舎に　<say>　看板は{top}",
                "<big>{owner}、{wins}勝で<rise>",
                "オーナー{owner}の[哲学|こだわり|戦略]。看板馬は{top}",
                "{owner}の勝負服が<look>。賞金{earn}G",
                "{owner}が率いる{n}頭、{top}が<look>",
                "【オーナー訪問】{owner}、G1{g1}勝の[名門|実力者]",
                "ターフの顔・{owner}。{top}を筆頭に<hot>戦い",
                "<say>、{owner}の厩舎。{n}頭で{wins}勝",
                "{owner}の{top}が稼ぎ頭。馬主の<rise>が止まらない"},
            new String[]{
                "今回は、馬主の{owner}を取り上げます。所有馬は{n}頭、通算{wins}勝、獲得賞金は{earn}Gです。",
                "{owner}は{n}頭の競走馬を持つオーナーです。最近の稼ぎ頭は{top}です。",
                "ターフで勝負服を見かける{owner}。{n}頭がこれまでに{wins}勝を挙げました。",
                "馬主{owner}の[近況|歩み|戦績]をお伝えします。G1は{g1}勝、賞金は{earn}Gです。",
                "{owner}のもとには、{n}頭の馬がいます。看板は{top}({topE}G)です。"},
            new String[]{
                "所有馬の通算は{runs}戦{wins}勝。G1は{g1}勝を数えます。",
                "稼ぎ頭は{top}で、これまでに{topE}Gを獲得しています。",
                "獲得賞金の合計は{earn}G。{n}頭が力を合わせて積み上げた数字です。",
                "{n}頭の布陣で、レースを選びながら戦っています。"},
            new String[]{
                "馬づくりの考え方が、成績にも[表れています|にじんでいます]。",
                "{top}を中心に、世代の違う馬たちが[出番を待っています|力を伸ばしています]。",
                "勝負服がターフに映える{owner}。次のレースが[待たれます|楽しみです]。",
                "馬主の手腕が問われる[季節|局面]です。"},
            new String[]{
                "{owner}の次の一手に、[ご注目ください|期待しましょう]。",
                "{owner}の勝負服を、ターフで[探してみてください|見かけたら応援を]。",
                "馬主の物語は、馬の数だけあります。",
                "{owner}の今後を、紙面で追いかけます。"},
            "owner n wins g1 earn top topE runs"));

        // ===================================================================== ピックアップ: 生産牧場
        ALL.put("pickup.farm", new Set("pickup.farm", "pickup", "farm",
            new String[]{
                "【生産牧場に注目】{farm}、{n}頭を送り出し{wins}勝",
                "{farm}の生産馬が<look>。{top}が[看板|稼ぎ頭]",
                "<big>{farm}、生産馬で<rise>",
                "牧場{farm}の[こだわり|血統づくり|馬づくり]。看板は{top}",
                "{farm}が送り出した{top}が<look>、賞金{earn}G",
                "【牧場訪問】{farm}、G1{g1}勝の[名門|実力派]",
                "ターフの故郷・{farm}。{n}頭が<hot>戦い",
                "<say>、{farm}の生産馬。{top}を筆頭に{wins}勝",
                "{farm}の{top}が稼ぎ頭。生産の<rise>が止まらない",
                "生産牧場{farm}、{n}頭の<big>[顔ぶれ|布陣|陣容]"},
            new String[]{
                "今回は、生産牧場の{farm}を取り上げます。送り出した馬は{n}頭、通算{wins}勝、賞金は{earn}Gです。",
                "{farm}は、{n}頭の競走馬を送り出してきた牧場です。看板は{top}です。",
                "競走馬のふるさと{farm}。生産馬たちはこれまでに{wins}勝を挙げました。",
                "生産牧場{farm}の[近況|歩み|実績]をお伝えします。G1は{g1}勝、生産馬の賞金は{earn}Gです。",
                "{farm}が育てた馬が、ターフで活躍しています。看板は{top}({topE}G)です。"},
            new String[]{
                "生産馬の通算は{wins}勝。G1は{g1}勝を数えます。",
                "稼ぎ頭は{top}で、これまでに{topE}Gを獲得しています。",
                "生産馬の獲得賞金の合計は{earn}G。育てた馬たちの力が[積み重なっています|光ります]。",
                "{n}頭を送り出した{farm}。ターフでの活躍が、そのまま牧場の[評価|名声]になります。"},
            new String[]{
                "血統づくりと育成の考え方が、成績にも[表れています|にじんでいます]。",
                "{top}を中心に、生産馬たちが各地のレースで[活躍しています|奮闘しています]。",
                "牧場の[名前|名声]が、馬の走りで[高まっています|知られていきます]。",
                "生産牧場の腕が問われる[季節|局面]です。"},
            new String[]{
                "{farm}の次の世代にも、[ご注目ください|期待しましょう]。",
                "{farm}の生産馬を、ターフで[探してみてください|見かけたら応援を]。",
                "牧場の物語は、育った馬の数だけあります。",
                "{farm}の今後を、紙面で追いかけます。"},
            "farm n wins g1 earn top topE"));

        // 見出しの肩(新聞の「【速報】」のような頭書き)。空の選択肢も含むので、肩なしの見出しも出る。
        kick("sale.lineup", "【出品決定】", "【セリ情報】", "【今回の目玉】", "【開催へ】", "【ラインナップ】", "【会場だより】", "【セール前線】", "【競り前】", "【出品リスト】", "【注目セリ】", "");
        kick("sale.hammer", "【落札速報】", "【セリ速報】", "【競り決着】", "【会場から】", "【ハンマー】", "【落札】", "【リアルタイム】", "【場内騒然】", "【今、落札】", "【競り場から】", "");
        kick("sale.end", "【セール閉幕】", "【セリ終了】", "【総括】", "【閉幕】", "【きょうのセリ】", "【競り場から】", "【最終結果】", "【セールの結末】", "【幕】", "【フィナーレ】", "");
        kick("market.listed", "【売買速報】", "【出品情報】", "【売買サイト】", "【新着】", "【売り出し】", "【市場だより】", "【馬市場】", "【掘り出し】", "【出品】", "【新着情報】", "");
        kick("market.bought", "【売買速報】", "【成約】", "【売買サイト】", "【取引成立】", "【市場だより】", "【馬市場】", "【購入】", "【新オーナー】", "【移籍】", "【成立情報】", "");
        kick("pickup.horse", "【注目馬】", "【この馬に注目】", "【ターフの顔】", "【ピックアップ】", "【今週の一頭】", "【馬を追う】", "【一頭に迫る】", "【密着】", "【ズームアップ】", "【追跡】", "");
        kick("pickup.owner", "【馬主に注目】", "【オーナー訪問】", "【ピックアップ】", "【勝負服の人】", "【馬主の素顔】", "【厩舎をのぞく】", "【密着】", "【ズームアップ】", "【オーナー列伝】", "【今週の馬主】", "");
        kick("pickup.farm", "【牧場に注目】", "【牧場訪問】", "【ピックアップ】", "【ふるさと】", "【牧場の素顔】", "【生産者の声】", "【密着】", "【ズームアップ】", "【牧場列伝】", "【今週の牧場】", "");
    }

    private static void kick(String id, String... kickers) {
        String name = "k_" + id.replace('.', '_');
        Tpl.vocab(name, kickers);
        String[] h = ALL.get(id).head;
        for (int i = 0; i < h.length; i++) h[i] = "<" + name + ">" + h[i].replaceFirst("^【[^】]*】", "");
    }

    static {
    }

    public static Set of(String id) { return ALL.get(id); }
}
