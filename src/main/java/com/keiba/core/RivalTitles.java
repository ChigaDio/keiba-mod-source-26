package com.keiba.core;

import java.util.*;

/**
 * 関係異名(ライバルの呼び名)の「短い形式」。「G1の紙一重のデッドヒート」のように「の」が続く長い形式(Rivals.makeTitle)に加えて、
 * 競馬の歴史で実際にあった呼ばれ方をお手本にした、次のような形を作る。
 *   ・名詞だけ …… 「宿敵」「双璧」「光と影」(昔から2頭を並べて呼ぶ言い方)
 *   ・頭文字 ……… 馬名の頭文字を並べる「TT時代」「OG対決」「BNW」風の呼び方 → 「テト時代」「ア・ヒ対決」
 *   ・馬名 ……… 「◯◯・◯◯時代」「打倒◯◯」「◯◯包囲網」
 *   ・毛色 ……… 「芦毛対決」「黒と白の二強」
 *   ・開催地・距離 …… 「東京の双璧」「マイルの二強」(関東馬と関西馬の「東西対決」のように地域で呼ぶ習わし)
 *   ・脚質・世代・牡牝 …… 「逃げと追込の宿命」「同期の二強」「牡牝対決」
 *   ・馬主 ……… 「◯◯対◯◯の代理戦争」「同門対決」
 * 型は Tpl の書き方([a|b] と &lt;言い回し&gt;)で書き、通り数は count() で数える。
 */
public final class RivalTitles {
    private RivalTitles() {}

    /** 短い形式の材料。 */
    public static final class In {
        public String nameA = "", nameB = "", coatA = "", coatB = "", styleA = "", styleB = "", venue = "", ownerA = "", ownerB = "", leader = "", trailer = "";
        public Enums.Sex sexA = Enums.Sex.COLT, sexB = Enums.Sex.COLT;
        public int ageGap = 0, bornGapMonths = 0;
        public boolean sameOwner, bothCpu;
        public Enums.Grade grade = Enums.Grade.COND;
        public Enums.Surface surface = Enums.Surface.TURF;
        public Enums.DistanceType dist = Enums.DistanceType.MILE;
        public Enums.Weather weather = Enums.Weather.SUNNY;
    }

    static {
        Tpl.vocab("era", "令和", "平成", "昭和", "ターフの", "競馬場の", "世代の", "ひとつの時代の", "現代の");
        Tpl.vocab("noun2", "二強", "双璧", "両雄", "ツートップ", "二枚看板", "両横綱", "二大巨頭", "龍虎", "二強時代", "双頭");
        Tpl.vocab("duel", "対決", "決戦", "一騎打ち", "名勝負", "宿命の一戦", "直接対決", "頂上決戦", "叩き合い", "再戦", "雌雄決戦");
        Tpl.vocab("bond", "宿命", "因縁", "好敵手", "宿敵", "ライバル", "腐れ縁", "切磋琢磨", "好カード", "名コンビ", "良き敵");
        Tpl.vocab("age", "時代", "時代到来", "時代の幕開け", "戦争", "物語", "伝説", "世界", "ロード", "クロニクル", "ストーリー");
        Tpl.vocab("place", "名物", "看板", "風物詩", "定番", "主役", "顔", "華", "花形", "二大スター", "二枚看板");
    }

    // ---- 名詞だけ(昔から並べて呼ぶ言い方。「の」を含まない・または1つだけ)
    static final String[] NOUN_ONLY = {
        "宿敵", "好敵手", "双璧", "二強", "両雄", "天敵", "盟友", "雌雄", "龍虎", "竜虎", "好対照", "表裏", "光と影", "矛と盾", "太陽と月", "陰と陽", "犬猿", "火と水",
        "鏡", "影", "壁", "磁石", "火花", "嵐", "因縁", "腐れ縁", "宿命", "一騎打ち", "死闘", "叩き合い", "追走劇", "好カード", "名勝負", "両横綱", "二枚看板", "二大巨頭",
        "東西横綱", "ツートップ", "水と油", "犬と猿", "剣と盾", "鬼と神", "天と地", "月と太陽", "春と秋", "雪と炎", "朝と夜", "動と静", "柔と剛", "守と攻"
    };

    static final String[] PREFIX = {
        "永遠の", "生涯の", "運命の", "宿命の", "不滅の", "伝説の", "究極の", "最強の", "最後の", "真の", "本物の", "歴史に残る", "語り継がれる", "天下無双の", "唯一の", "終わらない"
    };

    // ---- 型の一覧(家族ごと)。[a|b]=選択肢、<v>=言い回し、{x}=差し込み
    static final String[] F_PREFIXED = {
        "<pfx><nn>",
        "[永遠の|生涯の|運命の|宿命の|不滅の|伝説の|究極の|最強の|最後の|真の|本物の|唯一の|終わらない|歴史に残る][宿敵|好敵手|双璧|二強|両雄|天敵|盟友|雌雄|龍虎|好対照|一騎打ち|名勝負|好カード|二枚看板]",
        "<era>[二強|双璧|両雄|ツートップ|二枚看板|二大巨頭]",
        "[世紀|夢|伝説|歴史|頂上|因縁|最後]の[一戦|対決|決戦|名勝負|直接対決]",
        "[終わらない|果てしない|絶えない|消えない]<bond>",
        "[ひとつ|もうひとつ]の[二強|宿命|因縁|名勝負|時代]"
    };

    static final String[] F_NAME = {
        "{a}・{b}<age>", "{a}・{b}[二強|両雄|双璧|対決|決戦|ツートップ|コンビ]", "{a}対{b}", "{a}×{b}", "{a}と{b}[の二強|の宿命|の因縁|の再戦]",
        "{a}と{b}の<duel>", "打倒{lead}", "{lead}包囲網", "{lead}の[影|壁|天敵|好敵手|宿敵]", "{trail}の[逆襲|挑戦|雪辱|リベンジ]", "{lead}を追う{trail}",
        "{lead}と{trail}の<bond>", "{lead}[一強|王国|時代]に挑む{trail}", "{a}と{b}の<noun2>", "{a}VS{b}"
    };

    static final String[] F_INITIAL = {
        "{ia}{ib}<age>", "{ia}・{ib}<age>", "{ia}{ib}[対決|決戦|頂上決戦|一騎打ち]", "{ia}・{ib}[対決|決戦|頂上決戦|一騎打ち]", "{ia}{ib}の<duel>", "{ia}{ib}<noun2>", "{ia}{ib}[ライン|戦線|王国|コンビ|ダービー|クラシック|戦争|劇場|ロード]",
        "{ia}対{ib}", "{ia}{ib}<place>カード", "{ib}{ia}[対決|時代|二強]", "[令和|ターフ]の{ia}{ib}[時代|対決|二強]"
    };

    static final String[] F_COAT = {
        "{coatA}対{coatB}", "{coatA}と{coatB}の[二強|対決|宿命|因縁|好対照|両雄]", "{coatA}と{coatB}の<duel>", "{coatA}・{coatB}[二強|両雄|対決|ツートップ]",
        "{coat}の[二強|双璧|両雄|ツートップ|二枚看板|二大巨頭]", "{coat}の<duel>", "同じ{coat}の[好敵手|宿敵|ライバル|因縁]", "{coat}[同士の|の]<bond>", "{coat}<noun2>時代"
    };

    static final String[] F_PLACE = {
        "{venue}の[二強|双璧|両雄|二枚看板|主役|顔|花形|看板カード|名物カード]", "{venue}の<duel>", "{venue}[名物|の風物詩|の定番]の[対決|決戦|名勝負|一騎打ち|頂上決戦|叩き合い]", "{venue}[決戦|最前線|の覇権争い]",
        "{surf}の[二強|双璧|両雄|二枚看板|頂上決戦]", "{dist}の[二強|双璧|両雄|二枚看板|主役|頂上決戦|覇権争い]", "{dist}[王|戦線]を競う<noun2>", "{surf}{dist}の<duel>",
        "{wx}の[好敵手|名勝負|一騎打ち|因縁]", "{grade}[級の二強|の双璧|の両雄|の主役|の二枚看板]"
    };

    static final String[] F_STYLE = {
        "{styleA}と{styleB}の[宿命|因縁|対決|二強|好対照|名勝負|好カード|攻防|綱引き]", "{styleA}対{styleB}", "{styleA}×{styleB}の<duel>",
        "{styleA}{styleB}[対決|二強|両雄|の宿命|の因縁|コンビ]", "{styleA}[と|対]{styleB}の[心理戦|駆け引き|読み合い|せめぎ合い]"
    };

    static final String[] F_PEER = {
        "同期の[二強|双璧|両雄|好敵手|宿敵|ライバル|二枚看板|二大巨頭|ツートップ|名勝負]", "同い年の[好敵手|宿敵|ライバル|二強|双璧]", "同世代の[二強|双璧|両雄|好敵手|宿敵]",
        "[古馬|若駒|新世代|旧世代]の[二強|双璧|両雄]", "世代交代の[好カード|名勝負|主役|旗手|因縁]", "ベテランと新鋭の[対決|宿命|因縁|名勝負]"
    };

    static final String[] F_SEX = {
        "牡牝[対決|の宿命|の因縁|の名勝負|の二強|の好敵手|の両雄|の頂上決戦]", "男女[対決|の宿命|の名勝負]", "牡馬に挑む牝馬の[宿命|因縁|名勝負]", "牝馬に挑む牡馬の[宿命|因縁|名勝負]", "紅一点の[好敵手|宿敵|ライバル|挑戦者]",
        "牝馬の[二強|双璧|両雄|好敵手|宿敵|二枚看板]", "牡馬の[二強|双璧|両雄|好敵手|宿敵|二枚看板]"
    };

    static final String[] F_OWNER = {
        "{oa}対{ob}の[代理戦争|頂上決戦|因縁|対決|直接対決]", "{oa}と{ob}の[代理戦争|看板勝負|意地の張り合い|宿命]", "{oa}・{ob}[対決|戦争|時代]", "[馬主|オーナー|勝負服]<duel>", "[馬主同士の|オーナー同士の]<bond>",
        "{oa}[対|vs]{ob}"
    };

    static final String[] F_SAME = {
        "同門[対決|の宿命|のライバル|の二強|の好敵手|の両雄|の双璧|の名勝負|の頂上決戦]", "[身内|仲間|一家]の[ライバル|好敵手|宿命|二強|名勝負]", "[ひとつ屋根の下の|同じ勝負服の]<bond>", "同じ馬主の[二枚看板|両雄|二強|双璧]"
    };

    static final String[] F_CPU = {
        "[名門|大物]馬主同士の<duel>", "[名門牧場|名門厩舎|大牧場]の<noun2>", "コンピューター馬主の[二強|双璧|両雄|頂上決戦|代理戦争]", "[強豪|名門]対[強豪|名門]の<duel>"
    };

    /** 種類ごとの名詞(2頭の関係の中身に合うもの)。「の」を含まない形。 */
    static final String[][] KIND_NOUN = {
        {"ハナ差の宿命", "写真判定コンビ", "ゴール前の名物", "ハナ差", "首の上げ下げ", "ゴール板の宿敵", "紙一重", "叩き合い", "デッドヒート", "死闘", "写真判定", "一寸の差", "接戦の達人", "せめぎ合い"},
        {"五分の星", "勝ち負けの綱引き", "シーソー", "星の取り合い", "互角", "実力伯仲", "勝ったり負けたり", "星の貸し借り", "五分と五分", "引き分け続き", "鏡合わせ", "いたちごっこ"},
        {"追う者", "追われる者", "挑戦者", "雪辱", "リベンジ", "越えられない壁", "高い壁", "永遠の2番手", "背中", "追跡者", "ストーカー", "刺客", "王者と挑戦者"},
        {"頂上決戦", "二強", "ツートップ", "王座争い", "覇権争い", "二強時代", "天下分け目", "二大巨頭", "両雄並び立たず", "頂点の二頭", "表彰台の常連", "上位の指定席"},
        {"よきライバル", "切磋琢磨", "ライバル", "好敵手", "互いの鏡", "磨き合い", "並走者", "同じ道の二頭", "出会いと再会", "ターフの友", "好敵手同士", "友であり敵"}
    };

    /** すべての型の一覧(家族名つき)。 */
    static final Map<String, String[]> FAMILY = new LinkedHashMap<>();
    static {
        Tpl.vocab("pfx", PREFIX); Tpl.vocab("nn", NOUN_ONLY);
        FAMILY.put("noun", NOUN_ONLY);
        FAMILY.put("prefixed", F_PREFIXED);
        FAMILY.put("name", F_NAME);
        FAMILY.put("initial", F_INITIAL);
        FAMILY.put("coat", F_COAT);
        FAMILY.put("place", F_PLACE);
        FAMILY.put("style", F_STYLE);
        FAMILY.put("peer", F_PEER);
        FAMILY.put("sex", F_SEX);
        FAMILY.put("owner", F_OWNER);
        FAMILY.put("same", F_SAME);
        FAMILY.put("cpu", F_CPU);
        for (int i = 0; i < KIND_NOUN.length; i++) FAMILY.put("kind" + i, KIND_NOUN[i]);
    }

    /** 家族の重み(場面で使える型がある家族だけから、この重みで選ぶ)。 */
    static double weight(String fam) {
        switch (fam) {
            case "noun": return 3; case "prefixed": return 3; case "name": return 4; case "initial": return 3; case "coat": return 2; case "place": return 2;
            case "style": return 1.5; case "peer": return 1.5; case "sex": return 1.5; case "owner": return 1; case "same": return 3; case "cpu": return 1.5;
            default: return 3;   // kind*
        }
    }

    static Map<String, String> slots(In c) {
        Map<String, String> s = new HashMap<>();
        if (!c.nameA.isEmpty() && !c.nameB.isEmpty()) {
            s.put("a", c.nameA); s.put("b", c.nameB);
            s.put("ia", head(c.nameA)); s.put("ib", head(c.nameB));
            s.put("lead", c.leader.isEmpty() ? c.nameA : c.leader); s.put("trail", c.trailer.isEmpty() ? c.nameB : c.trailer);
        }
        if (!c.coatA.isEmpty() && !c.coatB.isEmpty()) {
            if (c.coatA.equals(c.coatB)) s.put("coat", c.coatA); else { s.put("coatA", c.coatA); s.put("coatB", c.coatB); }
        }
        if (!c.styleA.isEmpty() && !c.styleB.isEmpty() && !c.styleA.equals(c.styleB)) { s.put("styleA", c.styleA); s.put("styleB", c.styleB); }
        if (!c.venue.isEmpty()) s.put("venue", c.venue);
        if (!c.ownerA.isEmpty() && !c.ownerB.isEmpty() && !c.ownerA.equals(c.ownerB)) { s.put("oa", c.ownerA); s.put("ob", c.ownerB); }
        s.put("surf", c.surface.label); s.put("dist", c.dist.label);
        if (c.grade.rank <= Enums.Grade.G3.rank) s.put("grade", c.grade.label);
        if (c.weather == Enums.Weather.RAIN || c.weather == Enums.Weather.SNOW) s.put("wx", c.weather == Enums.Weather.RAIN ? "雨" : "雪");
        return s;
    }

    /** 馬名の頭の1文字(「テンポイント」→「テ」)。濁点・長音は気にせずそのまま。 */
    static String head(String name) {
        if (name == null || name.isEmpty()) return "";
        int cp = name.codePointAt(0);
        return new String(Character.toChars(cp));
    }

    /** 家族ごとに「その場面で使える型」があるか(slots の値がそろうか)。 */
    private static boolean familyOk(String fam, In c, Map<String, String> s) {
        switch (fam) {
            case "same": if (!c.sameOwner) return false; break;
            case "cpu": if (!c.bothCpu) return false; break;
            case "sex": if (c.sexA == c.sexB && (c.sexA == Enums.Sex.GELDING)) return false; break;
            case "peer": break;
            default: break;
        }
        if (fam.equals("sex")) {
            // 牡牝が違うときは対決系、同じときは「牝馬の」「牡馬の」系だけが当てはまる
        }
        for (String t : FAMILY.get(fam)) if (Articles.usable(t, s)) return true;
        return false;
    }

    /** 牡牝の型の細かい当てはめ。 */
    private static boolean sexTemplateFits(String t, In c) {
        boolean mixed = c.sexA != c.sexB;
        boolean fillyPair = c.sexA == Enums.Sex.FILLY && c.sexB == Enums.Sex.FILLY;
        boolean coltPair = (c.sexA == Enums.Sex.COLT || c.sexA == Enums.Sex.GELDING) && (c.sexB == Enums.Sex.COLT || c.sexB == Enums.Sex.GELDING);
        if (t.startsWith("牝馬の")) return fillyPair;
        if (t.startsWith("牡馬の")) return coltPair;
        return mixed;     // 牡牝対決・男女対決・紅一点など
    }

    /** 短い形式の関係異名を作る。kind=関係の種類(種類専用の名詞のとき使う)。 */
    public static String make(In c, Rivals.Kind kind, Rng rng) {
        Map<String, String> s = slots(c);
        List<String> fams = new ArrayList<>();
        List<Double> ws = new ArrayList<>();
        for (String fam : FAMILY.keySet()) {
            if (fam.startsWith("kind")) { if (!fam.equals("kind" + kind.ordinal())) continue; }
            else if (!familyOk(fam, c, s)) continue;
            fams.add(fam); ws.add(weight(fam));
        }
        for (int attempt = 0; attempt < 12; attempt++) {
            double tot = 0; for (double w : ws) tot += w;
            double r = rng.nextDouble() * tot; int pick = 0;
            for (int i = 0; i < ws.size(); i++) { r -= ws.get(i); if (r <= 0) { pick = i; break; } }
            String fam = fams.get(pick);
            String[] pool = FAMILY.get(fam);
            List<String> ok = new ArrayList<>();
            for (String t : pool) if (Articles.usable(t, s) && (!fam.equals("sex") || sexTemplateFits(t, c))) ok.add(t);
            if (ok.isEmpty()) continue;
            String t = ok.get(rng.nextInt(ok.size()));
            String out = Articles.fill(Tpl.render(t, rng), s);
            if (!out.isEmpty() && out.length() <= 28) return out;
        }
        return NOUN_ONLY[rng.nextInt(NOUN_ONLY.length)];
    }

    // ------------------------------------------------------------------ 数え上げ

    /** 型の通り数(馬名・毛色など差し込みの違いは数えない)。 */
    public static long patternCount() {
        long c = 0;
        for (String[] pool : FAMILY.values()) c += Tpl.count(pool);
        return c;
    }

    /** 数え上げ用: 差し込みを実例で埋めて全展開した、重複のない異名(上限つき)。 */
    public static Set<String> samples(int limitPerTemplate) {
        Map<String, String> s = new HashMap<>();
        String[][] kv = {{"a", "アキラ"}, {"b", "ヒカリ"}, {"ia", "ア"}, {"ib", "ヒ"}, {"lead", "アキラ"}, {"trail", "ヒカリ"}, {"coatA", "芦毛"}, {"coatB", "黒鹿毛"}, {"coat", "栗毛"},
                {"styleA", "逃げ"}, {"styleB", "追込"}, {"venue", "東京"}, {"oa", "青山"}, {"ob", "赤坂"}, {"surf", "芝"}, {"dist", "マイル"}, {"grade", "G1"}, {"wx", "雨"}};
        for (String[] x : kv) s.put(x[0], x[1]);
        Set<String> out = new LinkedHashSet<>();
        for (String[] pool : FAMILY.values()) for (String t : pool) for (String e : Tpl.expandAll(t, limitPerTemplate)) out.add(Articles.fill(e, s));
        return out;
    }
}
