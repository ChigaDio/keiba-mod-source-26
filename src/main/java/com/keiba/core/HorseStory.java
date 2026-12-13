package com.keiba.core;

import java.util.*;

/**
 * 馬の物語。ヒストリー(年表と戦績)を、章立ての読み物にする。
 * 章の種類: 誕生 / デビュー / 初勝利 / 連勝 / 苦しい時期 / 怪我からの復活 / ライバルとの勝負 / 波乱の主役 / 頂点(G1) / 称号 /
 *           遅咲き・早咲き / 衰えとの戦い / ラストラン / 殿堂入り / 次の世代へ / 旅立ち / 物語はつづく。
 * 事実(戦績・怪我の記録・ライバル)がそろった章だけが出る。文章は、見出し・書き出し・ひとことの型を組み合わせて作る(同じ馬・同じ戦績なら同じ文章)。
 */
public final class HorseStory {
    private HorseStory() {}

    // ---- 型。{slot} は差し込み、[a|b] はどれか1つ。
    static final String[] BIRTH_T = {"誕生", "はじまりの日", "この世に生まれて", "{name}、生まれる"};
    static final String[] BIRTH_O = {
            "{sire}と{dam}の間に、{name}は生まれた。",
            "父は{sire}、母は{dam}。{name}は、その[血を引いて|子として]この世に生を受けた。",
            "{breeder}の牧場に、[新しい命|一頭の仔馬]が加わった。{name}と名づけられた{coat}の{sexWord}である。",
            "{coat}の[小さな|細身の|凜とした]{sexWord}。それが、{name}の最初の姿だった。",
            "[物語|{name}の物語]は、ひとつの[誕生|命]から始まる。"};
    static final String[] BIRTH_D = {
            "{lineage}の[流れ|系統]を[受け継ぐ|汲む]血筋で、[期待|注目]も[少なくなかった|静かに集まった]。",
            "母の父は{damsire}。血統表には、その名が[刻まれている|並んでいる]。",
            "[きょうだい|兄弟姉妹]は{sibCount}頭。同じ血を分けた[仲間たち|馬たち]も、それぞれの道を歩んでいる。",
            "{breeder}の[手で|もとで]、[のびのびと|すくすくと]育てられた。"};

    static final String[] DEBUT_T = {"はじめてのゲート", "デビュー戦", "初陣", "{debutRace}、初陣"};
    static final String[] DEBUT_T_WIN = {"鮮烈なデビュー", "初陣を飾る", "デビュー勝ち", "{debutRace}、いきなりの白星"};
    static final String[] DEBUT_O = {
            "{age0}、{debutRace}で[デビュー|初陣]を迎えた。",
            "[ゲートの向こうには|はじめて立つ|初めての]{debutVenue}の[芝|コース|舞台]。{age0}の{name}は、{debutRace}に[挑んだ|臨んだ]。",
            "{field}頭が[顔をそろえた|ゲートに並んだ]{debutRace}。その中に、{name}の姿があった。"};
    static final String[] DEBUT_D = {
            "結果は{debutRank}着。[まずは|最初の]一歩を[踏み出した|刻んだ]。",
            "結果は{debutRank}着。[この日の経験|はじめてのレース]が、[のちの|これからの]糧になる。",
            "{debutPop}番人気の支持を受けて、{debutRank}着に[入った|まとめた]。"};
    static final String[] DEBUT_D_WIN = {
            "[堂々の|鮮やかな]1着。[いきなり|初陣から]白星を[挙げた|つかんだ]。",
            "デビュー戦を勝利で[飾り|終え]、{name}の名は[一気に|少しずつ][知られはじめた|広まりはじめた]。",
            "{debutPop}番人気ながら、[初陣を勝ち切った|ゴール板を真っ先に駆け抜けた]。"};

    static final String[] FIRST_T = {"初勝利", "ようやくつかんだ白星", "{firstWinN}戦目の勝利", "長いトンネルの先に"};
    static final String[] FIRST_O = {
            "[勝利は|白星は]、{firstWinN}戦目の{firstWinRace}で[訪れた|やってきた]。",
            "{firstWinRace}で、{name}は[初めて|ついに]ゴール板を先頭で[駆け抜けた|通過した]。",
            "[それまでの|積み重ねた]{firstWinBefore}[戦|度の挑戦]は、無駄ではなかった。{firstWinRace}で[初勝利|初白星]。"};
    static final String[] FIRST_D = {
            "[ここから|この勝利から]、{name}の[歯車|流れ]が[かみ合いはじめる|変わりはじめる]。",
            "[勝てる|やれる]という[自信|手応え]が、[この日|この一勝]から[生まれた|芽生えた]。",
            "[待った|重ねた]分だけ、[勝利の味|白星]は[格別だった|重かった]。"};

    static final String[] STREAK_T = {"{streakN}連勝", "連勝街道", "止まらない快進撃", "勝利の波に乗って"};
    static final String[] STREAK_O = {
            "{streakFrom}から{streakTo}まで、{name}は[勝ちつづけた|負け知らずだった]。{streakN}連勝である。",
            "[走れば勝つ|出れば勝つ]。{name}は{streakN}連勝の[波|勢い]に乗っていた。",
            "[誰も|どの馬も]止められない。{streakN}戦[連続で|続けて]ゴール板を[一番に|先頭で]駆け抜けた。"};
    static final String[] STREAK_D = {
            "[ファンの|スタンドの]期待は[日ごとに|レースごとに]膨らんでいった。",
            "[勢い|勝ち方]に[も]磨きがかかり、[人気|注目]も[集まった|高まった]。",
            "[その連勝は|この快進撃は]、{name}の[名を|名前を][広く|一気に]知らしめた。"};

    static final String[] SLUMP_T = {"苦しい時期", "雲の中", "勝てない日々", "{slumpN}戦の試練"};
    static final String[] SLUMP_O = {
            "{slumpFrom}から{slumpTo}までの{slumpN}戦、[白星から遠ざかった|勝ち星がなかった]。",
            "[歯車が|流れが]かみ合わない。{slumpN}戦[続けて|連続で]、勝利に[届かなかった|手が届かなかった]。",
            "[出ても|走っても]勝てない日々が、{slumpN}戦[続いた|つづいた]。"};
    static final String[] SLUMP_D = {
            "それでも[走るのをやめなかった|あきらめなかった]。",
            "[悔しさ|もどかしさ]を[飲み込んで|抱えながら]、次のゲートへ向かった。",
            "[長いトンネル|暗い時期]にも、必ず出口はある。"};
    static final String[] SLUMP_E = {
            "そして{slumpEnd}。{name}は[ついに|再び]勝利を[つかんだ|取り戻した]。",
            "トンネルを抜けたのは{slumpEnd}だった。[待ちわびた|取り戻した]白星である。"};

    static final String[] INJ_T = {"怪我からの復活", "再び、ゲートへ", "脚元の不安を越えて", "戻ってきた{name}"};
    static final String[] INJ_T_BAD = {"再起のレース", "もう一度、ターフへ", "長い休養のあとで"};
    static final String[] INJ_O = {
            "{injBefore}のあと、{name}は[脚元を痛め|怪我に見舞われ]、[療養|休養]に入った。",
            "[順調に|懸命に]走っていた{name}を、[怪我|脚部の不安]が[襲った|待ち受けていた]。",
            "{injBefore}のあと、[脚部不安が|怪我が]見つかった。[しばらく|しばしの間]、ターフを離れることになる。"};
    static final String[] INJ_D_GOOD = {
            "[復帰戦の|戻ってきた]{retRace}で{retRank}着。[不安を|心配を][吹き飛ばす|はねのける][走り|レース]だった。",
            "{retRace}で[ターフに戻り|復帰し]、{retRank}着。[待っていた|見守った]人々の[胸を打った|拍手を集めた]。",
            "[迎えた復帰戦|復帰戦となった]{retRace}は{retRank}着。[怪我を|休養を]感じさせない[力強さ|走り]だった。"};
    static final String[] INJ_D_WIN = {
            "[復帰戦の|戻ってきた]{retRace}で、[見事な|鮮やかな]勝利。[復活の|待望の]白星である。",
            "{retRace}で[ターフに戻り|復帰し]、[そのまま|いきなり]1着。[見守った|待っていた]人々の[胸を打った|拍手を集めた]。"};
    static final String[] INJ_D_BAD = {
            "復帰戦の{retRace}は{retRank}着。[まだ|すぐには]本来の[走り|力]とは[いかなかった|言えなかった]が、[一歩|再び]踏み出した。",
            "{retRace}で[復帰|ターフに戻る]。結果は{retRank}着だったが、[走れる|戻ってこれた]ことが何よりだった。"};

    static final String[] RIVAL_T3 = {"ライバルとの三番勝負", "{rivalName}との三番勝負", "三度の対決"};
    static final String[] RIVAL_TN = {"{meets}度の対決", "宿命のライバル", "{rivalName}との{meets}番勝負"};
    static final String[] RIVAL_T2 = {"ライバル出現", "{rivalName}という存在", "ふたたびの対決"};
    static final String[] RIVAL_O = {
            "{rivalName}。{estRace}で[顔を合わせて以来|初めて競り合って以来]、二頭は[何度も|たびたび]ぶつかった。",
            "[宿敵|好敵手]の名は{rivalName}。{estRace}で[実力が拮抗していた|競り合った]二頭は、のちに「{rivalTitle}」と呼ばれる[間柄|関係]になる。",
            "{estRace}で[はじめて|早くも]火花を散らした{rivalName}。この[二頭|ふたり]の[物語|勝負]は、[そこから|そのときから]始まった。"};
    static final String[] RIVAL_D_LEAD = {
            "対戦成績は{myWins}勝{otherWins}敗。{name}が[一歩|わずかに][リード|上回って]いる。",
            "{meets}度の対決で{myWins}勝{otherWins}敗。{name}が[優位|やや有利]に[進めている|立っている]。"};
    static final String[] RIVAL_D_TRAIL = {
            "対戦成績は{myWins}勝{otherWins}敗。{name}は[追う立場|挑戦者]として[リベンジ|雪辱]を[誓う|狙う]。",
            "{meets}度の対決で{myWins}勝{otherWins}敗。[分は悪いが|劣勢だが]、[勝負はまだ終わっていない|差は縮められる]。"};
    static final String[] RIVAL_D_EVEN = {
            "対戦成績は{myWins}勝{otherWins}敗の[五分|互角]。[決着|勝負]は[まだ|いまも]ついていない。",
            "{meets}度の対決は{myWins}勝{otherWins}敗。[どちらが強いか|優劣]は、[まだ|いまも]分からない。"};

    static final String[] UPSET_T = {"波乱の主役", "{upsetPop}番人気の下剋上", "誰も予想しなかった勝利"};
    static final String[] UPSET_O = {
            "{upsetRace}。{upsetPop}番人気の{name}が、[人気馬を|強豪を]抑えて[勝ち切った|先頭でゴールした]。",
            "[誰もが|多くの人が]{name}を[選ばなかった|軽視していた]{upsetRace}。結果は[1着|勝利]。{upsetPop}番人気の[波乱|大金星]だった。"};
    static final String[] UPSET_D = {
            "[配当は|馬券は]{upsetOdds}倍。[スタンドが|会場が][どよめいた|ざわついた]。",
            "{upsetOdds}倍の[高配当|オッズ]。この[一戦|勝利]で、[人気だけでは測れない|侮れない]馬として[名を残した|記憶された]。"};

    static final String[] G1_T = {"頂点へ", "G1の栄冠", "{g1Race}、戴冠", "夢の舞台で"};
    static final String[] G1_O = {
            "{g1Race}。{g1Age}の{name}は、[頂点の舞台|最高峰のレース]で[栄冠を手にした|先頭でゴールした]。",
            "[ついに|とうとう]、その[日|時]が[来た|訪れた]。{g1Race}を制し、{name}は[G1ホースの仲間入りを果たした|G1馬の称号を手にした]。",
            "{g1Race}[のゴール板|のゴール]を[真っ先に|最初に]駆け抜けたのは、{name}だった。"};
    static final String[] G1_D = {
            "{g1Pop}番人気。[期待に応えた|その期待に違わぬ]走りだった。",
            "[積み重ねてきた|これまでの]{g1Before}戦が、この[勝利|一戦]に[つながった|結実した]。",
            "G1は[通算|これで]{g1Wins}勝目。[王者の風格|格]が[出てきた|備わってきた]。"};
    static final String[] G1_T2 = {"王者の貫禄", "G1ホースの証明", "二つ目の栄冠"};
    static final String[] G1_O2 = {
            "[さらに|その後も]{name}は勝ちつづけ、G1は通算{g1Wins}勝。直近の勝利は{g1LastRace}だった。",
            "{g1LastRace}も制し、G1[通算|累計]{g1Wins}勝。{name}の[強さ|名声]は[本物|揺るがない]ものになった。"};

    static final String[] TITLE_T = {"栄光の称号", "刻まれた名", "「{title1}」"};
    static final String[] TITLE_O = {
            "{name}は、「{title1}」と[呼ばれる|称される]ようになった。",
            "[その走りは|その戦いぶりは]、「{title1}」という[称号|異名]で[語られる|刻まれた]。"};
    static final String[] TITLE_D = {
            "さらに「{title2}」の名も[加わる|並ぶ]。",
            "[ファンは|人々は][いつしか|やがて]、その名で{name}を[呼ぶ|語る]ようになった。"};

    static final String[] LATE_T = {"遅咲きの花", "待った甲斐の白星", "ゆっくり、確実に"};
    static final String[] LATE_O = {
            "{name}が初めて勝ったのは{firstWinAge}。[ゆっくりと|じっくりと]力をつけた[遅咲きの|晩成の]馬だった。",
            "[若いうちは|デビューから]結果が出なかった{name}だが、{firstWinAge}で[ついに|ようやく]花を開かせた。"};
    static final String[] LATE_D = {
            "[焦らず|あきらめず]に[待った|育てた]時間が、[実を結んだ|報われた]。",
            "[年齢を重ねるほど|走るごとに]、[力強さ|走り]が[増していった|磨かれていった]。"};
    static final String[] EARLY_T = {"早咲きの才", "若き天才", "いきなりの輝き"};
    static final String[] EARLY_O = {
            "{name}は、{firstWinAge}で[もう|早くも]勝ち星を[挙げた|手にした]。[完成度|仕上がり]の[高さ|早さ]は[際立っていた|群を抜いていた]。",
            "[若くして|デビューまもなく]結果を出した{name}。{firstWinAge}での[勝利|白星]は、[早熟の|早咲きの]才を[感じさせた|物語っていた]。"};
    static final String[] EARLY_D = {
            "[勢いのあるうちに|若いうちに]、[どこまで|どれだけ]勝ちを[重ねられる|積み上げられる]か。",
            "[その輝きが|この勢いが]、[いつまで|どこまで]続くのか[に注目が集まった|を誰もが見守った]。"};

    static final String[] TWI_T = {"衰えとの戦い", "黄昏の挑戦", "それでも走る"};
    static final String[] TWI_O = {
            "{lastAge}。{name}の走りに、[年齢の影|かつての鋭さの陰り]が[見えはじめた|差してきた]。",
            "[さすがに|やはり]、[盛りの頃の|かつての]切れ味は[薄れて|影を潜めて]きた。{lastAge}、{name}は[なおも|それでも]走りつづけた。"};
    static final String[] TWI_D = {
            "それでも、[ゲートに入る|走る]たびに[全力を尽くす|ひたむきに走る]姿は[変わらなかった|変わらない]。",
            "[勝ち負けだけでは|数字だけでは]語れない、[味わい深い|胸に残る]レースが[続いた|増えた]。"};

    static final String[] LAST_T = {"ラストラン", "最後のゲート", "引退レース", "ターフに別れを"};
    static final String[] LAST_O = {
            "{lastAge}、{lastRace}。{name}は、[現役最後のレース|ラストラン]に[臨んだ|挑んだ]。",
            "[その日|最後の日]、{name}は{lastRace}の[ゲート|スタート]に[立った|並んだ]。[現役最後の|引退の]一戦である。"};
    static final String[] LAST_D = {
            "結果は{lastRank}着。通算{runs}戦{wins}勝、[堂々たる|立派な]キャリアに[幕を下ろした|区切りをつけた]。",
            "{lastRank}着で[ゴール|レースを終え]、{runs}戦{wins}勝の[競走生活|現役生活]を[終えた|締めくくった]。",
            "[ゴール板を過ぎると|レースが終わると]、スタンドからは[温かい拍手|大きな拍手]が[送られた|降りそそいだ]。"};

    static final String[] HOF_T = {"殿堂入り", "永遠に語り継がれる名", "殿堂にその名を"};
    static final String[] HOF_O = {
            "その[功績|活躍]は[高く評価され|認められ]、{name}は[殿堂入り|殿堂馬]を[果たした|栄誉を受けた]。",
            "[競馬の歴史|この世界]に[名を残す|名を刻む]馬として、{name}は[殿堂|顕彰馬]に[迎えられた|選ばれた]。"};
    static final String[] HOF_D = {"{name}の走りは、これからも[語り継がれる|人々の記憶に残る]だろう。", "G1{g1}勝、通算{wins}勝。その[足跡|数字]が、[何より|雄弁に][物語る|語っている]。"};

    static final String[] LEG_T = {"次の世代へ", "血は受け継がれる", "産駒たちの時代"};
    static final String[] LEG_O = {
            "{name}の[血を引く馬は|子どもたちは]{offspring}頭。[産駒|その子たち]は、[通算|合計]{offWins}勝を[挙げている|積み上げた]。",
            "[ターフを去った|引退した]あとも、{name}の[物語|血]は[続いている|生きている]。産駒{offspring}頭が{offWins}勝。"};
    static final String[] LEG_D = {
            "[その中には|産駒には]G1[馬|ホース]も[いる|名を連ねる]。[父の|{name}の][夢|血]は、[確かに|しっかりと]受け継がれている。",
            "[親から子へ|血統表の中で]、{name}の[名前|血]は[これからも|さらに]広がっていく。"};

    static final String[] END_T = {"旅立ち", "静かな別れ", "ありがとう"};
    static final String[] END_O = {
            "{endAge}、{name}は[天寿を全うした|静かに旅立った]。",
            "[長い|充実した]一生を[終え|駆け抜け]、{name}は{endAge}で[天に召された|旅立った]。"};
    static final String[] END_D = {"[ターフを駆けた|走り抜けた]日々は、[ファンの|人々の]胸に[生きつづける|刻まれている]。", "[ありがとう|お疲れさま]、{name}。"};

    static final String[] NOW_T = {"物語はつづく", "いま、この瞬間も", "現役、まっ最中"};
    static final String[] NOW_O = {
            "{name}は[いまも|現在も]ターフを駆けている。ここまで{runs}戦{wins}勝。",
            "ここまで{runs}戦{wins}勝。{name}の物語は、[まだ|いまも]書き進められている。"};
    static final String[] NOW_D = {
            "[次のレースで|これから]、どんな[ページ|章]が[加わる|書き足される]のか。",
            "{streakNow}連勝中。[勢い|流れ]は[続くのか|どこまで続くのか]。",
            "[これからの|次の]走りに、[期待|注目]が[かかる|集まる]。"};

    // ----------------------------------------------------------------

    /** 登録した型の総数(テスト用): 見出し・書き出し・ひとことの型の数 */
    public static List<String> allTemplates() {
        List<String> l = new ArrayList<>();
        for (String[] p : new String[][]{BIRTH_T, BIRTH_O, BIRTH_D, DEBUT_T, DEBUT_T_WIN, DEBUT_O, DEBUT_D, DEBUT_D_WIN, FIRST_T, FIRST_O, FIRST_D, STREAK_T, STREAK_O, STREAK_D, SLUMP_T, SLUMP_O, SLUMP_D, SLUMP_E,
                INJ_T, INJ_T_BAD, INJ_O, INJ_D_GOOD, INJ_D_WIN, INJ_D_BAD, RIVAL_T3, RIVAL_TN, RIVAL_T2, RIVAL_O, RIVAL_D_LEAD, RIVAL_D_TRAIL, RIVAL_D_EVEN, UPSET_T, UPSET_O, UPSET_D,
                G1_T, G1_O, G1_D, G1_T2, G1_O2, TITLE_T, TITLE_O, TITLE_D, LATE_T, LATE_O, LATE_D, EARLY_T, EARLY_O, EARLY_D, TWI_T, TWI_O, TWI_D, LAST_T, LAST_O, LAST_D, HOF_T, HOF_O, HOF_D,
                LEG_T, LEG_O, LEG_D, END_T, END_O, END_D, NOW_T, NOW_O, NOW_D}) l.addAll(Arrays.asList(p));
        return l;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }
    private static String s(Object o) { return o == null ? "" : o.toString(); }
    private static String age(double y) { return String.format("%.1f歳", Math.max(0.5, y)); }

    private static final class Ctx {
        final Horse h; final Rng rng; final long yearMs; final Set<String> used = new HashSet<>();
        final List<Map<String, Object>> chapters = new ArrayList<>();
        Ctx(Horse h, long seed) { this.h = h; this.rng = new Rng(seed); this.yearMs = Training.CFG.yearMs; }
        String one(String[] pool, Map<String, String> sl) { String t = Tpl.pick(pool, rng, sl, used); return t == null ? "" : t; }
        void add(String kind, long ms, Map<String, String> sl, String[] titles, String[] open, String[] detail, String[] extra, List<Object> facts, String race) {
            List<Object> body = new ArrayList<>();
            String o = one(open, sl), d = detail == null ? "" : one(detail, sl), e = extra == null ? "" : one(extra, sl);
            String p1 = o + d; if (!p1.isEmpty()) body.add(p1);
            if (!e.isEmpty()) body.add(e);
            if (body.isEmpty()) return;
            String title = one(titles, sl);
            chapters.add(Json.map("kind", kind, "title", title.isEmpty() ? kind : title, "ms", ms, "age", age(h.ageYears(ms, yearMs)), "body", body, "facts", facts == null ? new ArrayList<Object>() : facts, "race", race == null ? "" : race));
        }
    }

    private static Object fact(String k, String v) { return Json.map("k", k, "v", v); }

    /** 章のリスト(古い順)。results は新しい順。 */
    public static List<Object> chapters(Horse h, List<Object> resultsNewestFirst, List<Object> rivals, int siblingCount, int offspringCount, long now) {
        long seed = h.id.hashCode() * 17L + h.runs * 31L + h.wins * 131L + h.g1Wins * 1009L + h.injuryLog.size() * 7L;
        Ctx c = new Ctx(h, seed);
        long Y = c.yearMs;
        List<Map<String, Object>> rs = new ArrayList<>();
        for (Object o : resultsNewestFirst) rs.add(mp(o));
        Collections.reverse(rs);
        int n = rs.size();
        Map<String, String> base = new HashMap<>();
        base.put("name", h.name);
        if (!h.sireName.isEmpty()) base.put("sire", h.sireName);
        if (!h.damName.isEmpty()) base.put("dam", h.damName);
        if (!h.breederName.isEmpty()) base.put("breeder", h.breederName);
        if (h.coat != null && !h.coat.japaneseName().isEmpty()) base.put("coat", h.coat.japaneseName());
        base.put("sexWord", h.sex == Enums.Sex.FILLY ? "牝馬" : "牡馬");
        if (!h.lineage.isEmpty()) base.put("lineage", h.lineage);
        if (h.ped != null && h.ped.length > 6 && h.ped[6] != null && !Genetics.pedName(h.ped[6]).isEmpty()) base.put("damsire", Genetics.pedName(h.ped[6]));
        if (siblingCount > 0) base.put("sibCount", String.valueOf(siblingCount));
        base.put("runs", String.valueOf(h.runs)); base.put("wins", String.valueOf(h.wins)); base.put("g1", String.valueOf(h.g1Wins));

        // ---- 誕生
        List<Object> bf = new ArrayList<>();
        if (!h.sireName.isEmpty()) bf.add(fact("父", h.sireName)); if (!h.damName.isEmpty()) bf.add(fact("母", h.damName)); if (!h.breederName.isEmpty()) bf.add(fact("生産", h.breederName));
        c.add("birth", h.birthMs, base, BIRTH_T, BIRTH_O, BIRTH_D, null, bf, "");
        if (n == 0) { tail(c, h, rs, rivals, offspringCount, now, base); return finish(c); }

        // ---- 事実の下ごしらえ
        int firstWin = -1; for (int i = 0; i < n; i++) if (Json.i(rs.get(i), "rank", 0) == 1) { firstWin = i; break; }
        // デビュー
        Map<String, Object> d0 = rs.get(0);
        Map<String, String> sl = new HashMap<>(base);
        sl.put("debutRace", s(d0.get("race"))); sl.put("debutRank", String.valueOf(Json.i(d0, "rank", 0))); sl.put("age0", age(h.ageYears(Json.l(d0, "ms", 0), Y)));
        sl.put("debutVenue", s(d0.get("venue")).isEmpty() ? "競馬場" : s(d0.get("venue")));
        if (Json.i(d0, "field", 0) > 0) sl.put("field", String.valueOf(Json.i(d0, "field", 0)));
        if (Json.i(d0, "pop", 0) > 0) sl.put("debutPop", String.valueOf(Json.i(d0, "pop", 0)));
        boolean debutWin = Json.i(d0, "rank", 0) == 1;
        c.add("debut", Json.l(d0, "ms", 0), sl, debutWin ? DEBUT_T_WIN : DEBUT_T, DEBUT_O, debutWin ? DEBUT_D_WIN : DEBUT_D, null,
                list(fact("レース", s(d0.get("race"))), fact("着順", Json.i(d0, "rank", 0) + "着")), s(d0.get("race")));

        // 初勝利(デビュー勝ちでなければ)
        if (firstWin > 0) {
            Map<String, Object> w = rs.get(firstWin);
            Map<String, String> f = new HashMap<>(base);
            f.put("firstWinRace", s(w.get("race"))); f.put("firstWinN", String.valueOf(firstWin + 1)); f.put("firstWinBefore", String.valueOf(firstWin));
            double wa = h.ageYears(Json.l(w, "ms", 0), Y); f.put("firstWinAge", age(wa));
            c.add("first", Json.l(w, "ms", 0), f, FIRST_T, FIRST_O, FIRST_D, null, list(fact("レース", s(w.get("race"))), fact("戦目", (firstWin + 1) + "戦目")), s(w.get("race")));
            // 遅咲き・早咲き(戦績と年齢だけで言える)
            double peakSoon = GrowthModel.peakFrom(Enums.Growth.NORMAL);
            if (wa >= peakSoon + 0.4 && firstWin >= 3) {
                c.add("late", Json.l(w, "ms", 0) + 1, f, LATE_T, LATE_O, LATE_D, null, list(fact("初勝利", age(wa))), s(w.get("race")));
            }
        } else if (debutWin) {
            Map<String, String> f = new HashMap<>(base); f.put("firstWinAge", age(h.ageYears(Json.l(d0, "ms", 0), Y)));
            if (h.ageYears(Json.l(d0, "ms", 0), Y) <= 2.6 && h.wins >= 2) c.add("early", Json.l(d0, "ms", 0) + 1, f, EARLY_T, EARLY_O, EARLY_D, null, list(fact("初勝利", f.get("firstWinAge"))), s(d0.get("race")));
        }

        // 連勝(最長)と、勝てない時期(最長)
        int bestS = 0, bestSEnd = -1, curS = 0, bestL = 0, bestLEnd = -1, curL = 0;
        for (int i = 0; i < n; i++) {
            boolean win = Json.i(rs.get(i), "rank", 0) == 1;
            if (win) { curS++; if (curS > bestS) { bestS = curS; bestSEnd = i; } curL = 0; }
            else { curL++; if (curL > bestL) { bestL = curL; bestLEnd = i; } curS = 0; }
        }
        if (bestS >= 3) {
            Map<String, Object> a = rs.get(bestSEnd - bestS + 1), z = rs.get(bestSEnd);
            Map<String, String> f = new HashMap<>(base); f.put("streakN", String.valueOf(bestS)); f.put("streakFrom", s(a.get("race"))); f.put("streakTo", s(z.get("race")));
            c.add("streak", Json.l(z, "ms", 0), f, STREAK_T, STREAK_O, STREAK_D, null, list(fact("連勝", bestS + "連勝"), fact("最後", s(z.get("race")))), s(z.get("race")));
        }
        // 怪我からの復活
        int injChapters = 0; Set<Integer> comebackIdx = new HashSet<>();
        List<long[]> inj = new ArrayList<>(h.injuryLog);
        for (int pass = 0; pass < 2 && injChapters < 2; pass++) {
            for (long[] ij : inj) {
                if (injChapters >= 2) break;
                int j = -1; for (int i = 0; i < n; i++) if (Json.l(rs.get(i), "ms", 0) > ij[0]) { j = i; break; }
                if (j < 1 || comebackIdx.contains(j)) continue;
                int rk = Json.i(rs.get(j), "rank", 0); boolean good = rk >= 1 && rk <= 3;
                if (pass == 0 && !good) continue;
                if (pass == 1 && good) continue;
                Map<String, Object> ret = rs.get(j), before = rs.get(j - 1);
                Map<String, String> f = new HashMap<>(base);
                f.put("injBefore", s(before.get("race"))); f.put("retRace", s(ret.get("race"))); f.put("retRank", String.valueOf(rk));
                String[] d = rk == 1 ? INJ_D_WIN : good ? INJ_D_GOOD : INJ_D_BAD;
                c.add("injury", Json.l(ret, "ms", 0), f, good ? INJ_T : INJ_T_BAD, INJ_O, d, null, list(fact("復帰戦", s(ret.get("race"))), fact("着順", rk + "着")), s(ret.get("race")));
                comebackIdx.add(j); injChapters++;
            }
        }
        if (bestL >= 5) {
            int from = bestLEnd - bestL + 1, endIdx = bestLEnd + 1;
            if (!comebackIdx.contains(endIdx)) {
                Map<String, String> f = new HashMap<>(base);
                f.put("slumpN", String.valueOf(bestL)); f.put("slumpFrom", s(rs.get(from).get("race"))); f.put("slumpTo", s(rs.get(bestLEnd).get("race")));
                boolean ended = endIdx < n && Json.i(rs.get(endIdx), "rank", 0) == 1;
                if (ended) f.put("slumpEnd", s(rs.get(endIdx).get("race")));
                c.add("slump", Json.l(rs.get(bestLEnd), "ms", 0), f, SLUMP_T, SLUMP_O, SLUMP_D, ended ? SLUMP_E : null, list(fact("未勝利", bestL + "戦")), "");
            }
        }
        // ライバル
        if (rivals != null) {
            List<Map<String, Object>> rv = new ArrayList<>();
            for (Object o : rivals) { Map<String, Object> r = mp(o); if (Json.i(r, "meets", 0) >= 2) rv.add(r); }
            rv.sort((a, b) -> Json.i(b, "meets", 0) - Json.i(a, "meets", 0));
            for (int i = 0; i < Math.min(2, rv.size()); i++) {
                Map<String, Object> r = rv.get(i);
                int meets = Json.i(r, "meets", 0), mw = Json.i(r, "myWins", 0), ow = Json.i(r, "otherWins", 0);
                Map<String, String> f = new HashMap<>(base);
                f.put("rivalName", s(r.get("otherName"))); f.put("rivalTitle", s(r.get("title"))); f.put("meets", String.valueOf(meets));
                f.put("myWins", String.valueOf(mw)); f.put("otherWins", String.valueOf(ow)); f.put("estRace", s(r.get("estRace")).isEmpty() ? "あるレース" : s(r.get("estRace")));
                String[] t = meets == 3 ? RIVAL_T3 : meets > 3 ? RIVAL_TN : RIVAL_T2;
                String[] d = mw > ow ? RIVAL_D_LEAD : mw < ow ? RIVAL_D_TRAIL : RIVAL_D_EVEN;
                long ms = Json.l(r, "estMs", 0); if (ms <= 0) ms = Json.l(rs.get(n - 1), "ms", 0);
                c.add("rival", ms, f, t, RIVAL_O, d, null, list(fact("ライバル", s(r.get("otherName"))), fact("対戦", meets + "度 " + mw + "勝" + ow + "敗")), s(r.get("estRace")));
            }
        }
        // 波乱の勝利(最大の人気薄)
        Map<String, Object> up = null;
        for (Map<String, Object> r : rs) if (Json.i(r, "rank", 0) == 1 && Json.i(r, "pop", 0) >= 6 && (up == null || Json.i(r, "pop", 0) > Json.i(up, "pop", 0))) up = r;
        if (up != null) {
            Map<String, String> f = new HashMap<>(base);
            f.put("upsetRace", s(up.get("race"))); f.put("upsetPop", String.valueOf(Json.i(up, "pop", 0)));
            if (Json.d(up, "odds", 0) > 0) f.put("upsetOdds", String.format("%.1f", Json.d(up, "odds", 0)));
            c.add("upset", Json.l(up, "ms", 0), f, UPSET_T, UPSET_O, f.containsKey("upsetOdds") ? UPSET_D : null, null, list(fact("人気", Json.i(up, "pop", 0) + "番人気")), s(up.get("race")));
        }
        // G1
        int g1Idx = -1, g1Last = -1, g1Cnt = 0;
        for (int i = 0; i < n; i++) if (Json.i(rs.get(i), "rank", 0) == 1 && "G1".equals(s(rs.get(i).get("grade")))) { if (g1Idx < 0) g1Idx = i; g1Last = i; g1Cnt++; }
        if (g1Idx >= 0) {
            Map<String, Object> g = rs.get(g1Idx);
            Map<String, String> f = new HashMap<>(base);
            f.put("g1Race", s(g.get("race"))); f.put("g1Age", age(h.ageYears(Json.l(g, "ms", 0), Y))); f.put("g1Wins", String.valueOf(Math.max(g1Cnt, h.g1Wins))); f.put("g1Before", String.valueOf(g1Idx));
            if (Json.i(g, "pop", 0) > 0) f.put("g1Pop", String.valueOf(Json.i(g, "pop", 0)));
            c.add("g1", Json.l(g, "ms", 0), f, G1_T, G1_O, G1_D, null, list(fact("G1", s(g.get("race")))), s(g.get("race")));
            if (g1Cnt >= 2) {
                Map<String, Object> g2 = rs.get(g1Last); f.put("g1LastRace", s(g2.get("race")));
                c.add("g1more", Json.l(g2, "ms", 0), f, G1_T2, G1_O2, null, null, list(fact("G1", Math.max(g1Cnt, h.g1Wins) + "勝")), s(g2.get("race")));
            }
        }
        if (!h.titles.isEmpty()) {
            Map<String, String> f = new HashMap<>(base); f.put("title1", h.titles.get(0)); if (h.titles.size() > 1) f.put("title2", h.titles.get(1));
            long ms = g1Idx >= 0 ? Json.l(rs.get(g1Idx), "ms", 0) + 2 : Json.l(rs.get(n - 1), "ms", 0);
            c.add("title", ms, f, TITLE_T, TITLE_O, TITLE_D, null, list(fact("称号", h.titles.get(0))), "");
        }
        tail(c, h, rs, rivals, offspringCount, now, base);
        return finish(c);
    }

    /** 引退・殿堂・産駒・旅立ち・現役中の最終章(衰えもここで) */
    private static void tail(Ctx c, Horse h, List<Map<String, Object>> rs, List<Object> rivals, int offspringCount, long now, Map<String, String> base) {
        long Y = c.yearMs; int n = rs.size();
        if (n >= 4) {
            // 衰え: 充実期のあとで、直近3走が通算の平均より悪い
            Map<String, Object> last = rs.get(n - 1);
            double lastAge = h.ageYears(Json.l(last, "ms", 0), Y);
            double avg = 0; for (Map<String, Object> r : rs) avg += Json.i(r, "rank", 0); avg /= n;
            double rec = 0; for (int i = n - 3; i < n; i++) rec += Json.i(rs.get(i), "rank", 0); rec /= 3;
            if (lastAge > GrowthModel.peakTo(h.growth) + 0.3 && rec > avg + 1.0 && h.wins >= 1) {
                Map<String, String> f = new HashMap<>(base); f.put("lastAge", age(lastAge));
                c.add("twilight", Json.l(last, "ms", 0) - 1, f, TWI_T, TWI_O, TWI_D, null, list(fact("年齢", age(lastAge))), "");
            }
        }
        if (h.retired && n > 0) {
            Map<String, Object> last = rs.get(n - 1);
            Map<String, String> f = new HashMap<>(base);
            f.put("lastRace", s(last.get("race"))); f.put("lastRank", String.valueOf(Json.i(last, "rank", 0))); f.put("lastAge", age(h.ageYears(Json.l(last, "ms", 0), Y)));
            c.add("last", Json.l(last, "ms", 0), f, LAST_T, LAST_O, LAST_D, null, list(fact("最後のレース", s(last.get("race"))), fact("通算", h.runs + "戦" + h.wins + "勝")), s(last.get("race")));
        }
        if (h.hallOfFameMs > 0) c.add("hof", h.hallOfFameMs, base, HOF_T, HOF_O, HOF_D, null, list(fact("G1", h.g1Wins + "勝")), "");
        if (offspringCount > 0 && h.retired) {
            Map<String, String> f = new HashMap<>(base); f.put("offspring", String.valueOf(offspringCount)); f.put("offWins", String.valueOf(h.offspringWins));
            long ms = Math.max(h.hallOfFameMs, n > 0 ? Json.l(rs.get(n - 1), "ms", 0) : h.birthMs) + 3;
            c.add("legacy", ms, f, LEG_T, LEG_O, h.offspringG1 > 0 ? LEG_D : null, null, list(fact("産駒", offspringCount + "頭 " + h.offspringWins + "勝")), "");
        }
        if (h.deceased && h.diedMs > 0) {
            Map<String, String> f = new HashMap<>(base); f.put("endAge", age(h.ageYears(h.diedMs, Y)));
            c.add("end", h.diedMs, f, END_T, END_O, END_D, null, new ArrayList<>(), "");
        } else if (!h.retired && n > 0) {
            Map<String, String> f = new HashMap<>(base); f.put("streakNow", String.valueOf(h.winStreak));
            String[] d = h.winStreak >= 2 ? NOW_D : new String[]{NOW_D[0], NOW_D[2]};
            c.add("now", now, f, NOW_T, NOW_O, d, null, list(fact("通算", h.runs + "戦" + h.wins + "勝")), "");
        }
    }

    private static List<Object> list(Object... a) { return new ArrayList<>(Arrays.asList(a)); }

    private static List<Object> finish(Ctx c) {
        List<Map<String, Object>> ch = c.chapters;
        ch.sort(Comparator.comparingLong(m -> Json.l(m, "ms", 0)));
        List<Object> out = new ArrayList<>();
        int no = 0;
        for (Map<String, Object> m : ch) { no++; m.put("no", no); m.put("id", "c" + no); out.add(m); }
        return out;
    }
}
