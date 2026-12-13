package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 勝負師(予想屋)。競馬場のモーテルにそれぞれ小さな部屋と窓口があり、お金を払うとそのレースのおすすめ馬券を教えてくれる。
 * <ul>
 * <li>腕前(skill)・得意な型(style)・こだわりの強さ(bias)・料金(fee)を管理画面で変えられる。</li>
 * <li>おすすめは (勝負師, レース) で決まる。何度聞いても同じ答えで、乱数は使わない(再起動しても変わらない)。</li>
 * <li>お金は「レースごと」に払う。同じレース・同じ勝負師なら2回目以降は無料で見直せる。</li>
 * <li>おすすめは出走表(新聞)と予想の勝率をもとに作る。騎手の名前は出さない。</li>
 * </ul>
 */
public final class Tipsters {

    /** 得意な型(好み)。 */
    public enum Taste {
        POPULAR("人気馬党", "人気上位を信じる。外れにくいが配当は控えめ"),
        BLOOD("血統・適性派", "距離と馬場の適性が合う馬を重く見る"),
        LONGSHOT("大穴狙い", "人気薄の一発を狙う。当たれば大きいが外れも多い"),
        FRONT("逃げ・先行党", "前に行ける馬を買う。ペースが緩むと強い"),
        CLOSER("差し・追込党", "終いの脚に賭ける。ハイペースの日に冴える"),
        STEADY("堅実派", "3着以内に来る馬を選ぶ。複勝とワイドが中心"),
        FORM("調子重視", "いまの気配・調子がいい馬を買う"),
        BALANCED("万能型", "偏りなく実力どおりに選ぶ");
        public final String label, desc;
        Taste(String l, String d) { label = l; desc = d; }
    }

    public static final class Def {
        public String id = "";
        public String name = "";
        public String title = "";
        public String catchcopy = "";
        public Taste style = Taste.BALANCED;
        /** 腕前 0〜100(高いほど実力どおりに見抜く。低いと好みや勘に流される) */
        public int skill = 50;
        /** こだわりの強さ 0〜100(高いほど得意な型にこだわる) */
        public int bias = 60;
        /** 料金(G。レースごと)。実際の請求は設定「tip.feeMult」を掛ける */
        public long fee = 50_000;
        public boolean enabled = true;
        /** 地下の勝負師(競馬場の地下の怪しい部屋にいる。裏パスポートのランクが minRank 以上の人だけが雇える。腕前が高く、料金もとても高い) */
        public boolean underground = false;
        public int minRank = 1;
        /** 表示色(#RRGGBB) */
        public String color = "#C8A24A";
        public int order = 0;

        public Map<String, Object> toMap() {
            return Json.map("id", id, "name", name, "title", title, "catchcopy", catchcopy, "style", style.name(), "skill", skill, "bias", bias,
                    "fee", fee, "enabled", enabled, "color", color, "order", order, "underground", underground, "minRank", minRank);
        }

        public static Def fromMap(Map<String, Object> m) {
            Def d = new Def();
            d.id = Json.str(m, "id", ""); d.name = Json.str(m, "name", ""); d.title = Json.str(m, "title", ""); d.catchcopy = Json.str(m, "catchcopy", "");
            d.style = Json.en(m, "style", Taste.class, Taste.BALANCED);
            d.skill = Math.max(0, Math.min(100, Json.i(m, "skill", 50))); d.bias = Math.max(0, Math.min(100, Json.i(m, "bias", 60)));
            d.fee = Math.max(0, Json.l(m, "fee", 50_000)); d.enabled = Json.b(m, "enabled", true);
            d.color = Json.str(m, "color", "#C8A24A"); d.order = Json.i(m, "order", 0);
            d.underground = Json.b(m, "underground", false); d.minRank = Math.max(1, Math.min(SpecialItems.MAX_RANK, Json.i(m, "minRank", 1)));
            return d;
        }

        /** 問題があればその説明、無ければ null。 */
        public String validate() {
            if (!id.matches("[a-z0-9_-]{1,24}")) return "IDは半角の英小文字・数字・_ - で24字までです";
            if (name.isBlank() || name.length() > 16) return "名前は1〜16字で入れてください";
            if (title.length() > 20) return "肩書きは20字までです";
            if (catchcopy.length() > 60) return "ひとことは60字までです";
            if (skill < 0 || skill > 100 || bias < 0 || bias > 100) return "腕前・こだわりは0〜100です";
            if (fee < 0 || fee > 1_000_000_000_000L) return "料金が範囲外です";
            if (!color.matches("#[0-9A-Fa-f]{6}")) return "色は #RRGGBB の形で入れてください";
            return null;
        }
    }

    static final String NS = "tipsters", NS_BUY = "tipbuys", NS_STAT = "tipstat";

    private final GameData data;
    private final Map<String, Def> defs = new ConcurrentHashMap<>();
    private volatile boolean loaded = false;
    /** 購入記録の索引(遅延で作る): 利用者 → キー、レース → キー */
    private Map<String, List<String>> byUser, byInst;

    public Tipsters(GameData data) { this.data = data; }

    // ================================================================ 定義
    public synchronized void load() {
        defs.clear();
        for (String id : data.store.ids(NS)) {
            Map<String, Object> m = data.store.getMap(NS, id);
            if (m != null) { try { Def d = Def.fromMap(m); if (d.validate() == null) defs.put(d.id, d); } catch (RuntimeException e) { /* 壊れた定義は無視 */ } }
        }
        if (defs.isEmpty() && data.store.getMap(Store.NS_META, "tipstersSeeded") == null) {
            for (Def d : defaults()) { defs.put(d.id, d); data.store.putMap(NS, d.id, d.toMap()); }
            data.store.putMap(Store.NS_META, "tipstersSeeded", Json.map("done", true));
        }
        // 既存のワールドにも、地下の勝負師を1度だけ足す
        if (data.store.getMap(Store.NS_META, "tipstersUg1") == null) {
            for (Def d : undergroundDefaults()) if (!defs.containsKey(d.id)) { defs.put(d.id, d); data.store.putMap(NS, d.id, d.toMap()); }
            data.store.putMap(Store.NS_META, "tipstersUg1", Json.map("done", true));
        }
        loaded = true;
    }

    private void ensure() { if (!loaded) synchronized (this) { if (!loaded) load(); } }

    public List<Def> all() {
        ensure();
        List<Def> l = new ArrayList<>(defs.values());
        l.sort(Comparator.comparingInt((Def d) -> d.order).thenComparing(d -> d.id));
        return l;
    }

    /** 営業中の勝負師(部屋の順)。 */
    public List<Def> active() {
        List<Def> l = new ArrayList<>();
        for (Def d : all()) if (d.enabled && !d.underground) l.add(d);
        return l;
    }

    /** 営業中の地下の勝負師(地下の部屋の順)。 */
    public List<Def> undergroundActive() {
        List<Def> l = new ArrayList<>();
        for (Def d : all()) if (d.enabled && d.underground) l.add(d);
        return l;
    }

    /** 裏パスポートのランクを返す関数(TradeHub が闇市に結ぶ)。持っていなければ0。 */
    public java.util.function.ToIntFunction<String> rankOf = u -> 0;

    public Def get(String id) { ensure(); return defs.get(id); }

    public synchronized String save(Def d) {
        ensure();
        String e = d.validate();
        if (e != null) return e;
        defs.put(d.id, d);
        data.store.putMap(NS, d.id, d.toMap());
        return null;
    }

    public synchronized void delete(String id) { ensure(); defs.remove(id); data.store.delete(NS, id); }

    /** 標準の8人。名前・好み・腕前・料金はあとから管理画面で変えられる。 */
    public static List<Def> defaults() {
        Object[][] t = {
                {"kuroda", "黒田の大将", "人気馬一筋の古株", "「みんなが選ぶには理由がある」", Taste.POPULAR, 62, 75, 30_000L, "#D9A441"},
                {"shiranui", "不知火 玲", "血統と適性の研究家", "「走る距離と馬場には、血が答えを持っている」", Taste.BLOOD, 78, 70, 80_000L, "#7FB7E6"},
                {"ana", "穴馬の銀次", "万馬券だけを追う男", "「当たらねえから面白えんだ」", Taste.LONGSHOT, 48, 85, 40_000L, "#E0644F"},
                {"hayate", "疾風のカズ", "逃げ先行の鬼", "「前に行った者勝ち。それだけだ」", Taste.FRONT, 58, 80, 50_000L, "#6ED39A"},
                {"kiwami", "終いの極み", "直線一気を愛する", "「ゴール前、全部まとめて差し切る」", Taste.CLOSER, 60, 80, 50_000L, "#B58CE6"},
                {"manabe", "堅実の真鍋", "複勝で稼ぐ堅物", "「勝たなくていい、3着までに来い」", Taste.STEADY, 70, 70, 20_000L, "#9CB3C9"},
                {"asahi", "朝日ほまれ", "パドックの気配読み", "「顔つきを見れば、今日の出来がわかる」", Taste.FORM, 66, 70, 60_000L, "#F2A7C3"},
                {"gensei", "玄斎", "全てを見通す老人", "「欲を捨て、数字を見よ」", Taste.BALANCED, 92, 40, 300_000L, "#E8E3D3"},
        };
        List<Def> l = new ArrayList<>();
        for (int i = 0; i < t.length; i++) {
            Def d = new Def();
            d.id = (String) t[i][0]; d.name = (String) t[i][1]; d.title = (String) t[i][2]; d.catchcopy = (String) t[i][3];
            d.style = (Taste) t[i][4]; d.skill = (Integer) t[i][5]; d.bias = (Integer) t[i][6]; d.fee = (Long) t[i][7]; d.color = (String) t[i][8];
            d.order = i;
            l.add(d);
        }
        l.addAll(undergroundDefaults());
        return l;
    }

    /** 地下の勝負師(競馬場の地下の怪しい部屋)。腕前が高く、料金はとても高い。雇うには裏パスポートのランクが要る。 */
    public static List<Def> undergroundDefaults() {
        Object[][] t = {
                {"ug_mitsume", "三つ目", "地下の目利き", "「表の連中には、見えないものが見える」", Taste.BALANCED, 96, 20, 6_000_000L, "#B71C1C", 2},
                {"ug_hakama", "袴の男", "全てを数字で見通す", "「迷うな。数字は嘘をつかない」", Taste.BLOOD, 99, 25, 20_000_000L, "#6A1B9A", 3},
                {"ug_kasumi", "霞", "まだ誰も当て損ねたことがない", "「……ただ、相手が悪いときは外れる」", Taste.FORM, 100, 15, 60_000_000L, "#212121", 5},
        };
        List<Def> l = new ArrayList<>();
        for (int i = 0; i < t.length; i++) {
            Def d = new Def();
            d.id = (String) t[i][0]; d.name = (String) t[i][1]; d.title = (String) t[i][2]; d.catchcopy = (String) t[i][3];
            d.style = (Taste) t[i][4]; d.skill = (Integer) t[i][5]; d.bias = (Integer) t[i][6]; d.fee = (Long) t[i][7]; d.color = (String) t[i][8];
            d.minRank = (Integer) t[i][9]; d.underground = true; d.order = 100 + i;
            l.add(d);
        }
        return l;
    }

    /** 実際の請求額(設定の倍率込み)。 */
    public static long feeOf(Def d) { return Math.max(0, Math.round(d.fee * TradeSettings.get("tip.feeMult") * (d.underground ? TradeSettings.get("black.tipsterPriceScale") : 1.0))); }

    // ================================================================ おすすめを作る
    public static final class Pick {
        public int number;
        public String name, mark, reason, styleLabel;
        public int pop;
        public double winOdds, winProb;

        Map<String, Object> toMap() {
            return Json.map("number", number, "name", name, "mark", mark, "reason", reason, "style", styleLabel, "pop", pop, "winOdds", winOdds, "winProb", winProb);
        }
    }

    public static final class Bet {
        public BetType type;
        public int[] picks;
        public String note;
        public boolean hit;

        Map<String, Object> toMap() {
            List<Object> p = new ArrayList<>();
            for (int x : picks) p.add(x);
            return Json.map("type", type.name(), "label", type.label, "picks", p, "note", note, "hit", hit);
        }
    }

    public static final class Tip {
        public Def def;
        public List<Pick> picks = new ArrayList<>();
        public List<Bet> bets = new ArrayList<>();
        public String comment = "";
        public List<String> lines = new ArrayList<>();
    }

    private static long hash(String s) {
        long h = 1125899906842597L;
        for (int i = 0; i < s.length(); i++) h = 31 * h + s.charAt(i);
        return h;
    }

    private static double gauss(Rng r) { return (r.nextDouble() + r.nextDouble() + r.nextDouble() - 1.5) * 2.0; }

    /** (勝負師, 準備できたレース) のおすすめ。同じ入力なら必ず同じ答え。 */
    public static Tip tip(Def d, RaceFactory.Prepared pr) {
        Tip t = new Tip();
        t.def = d;
        List<Entrant> field = pr.field;
        int n = field.size();
        Forecast fc = pr.forecast;
        Map<Integer, Newspaper.Entry> paper = new HashMap<>();
        if (pr.paper != null) for (Newspaper.Entry e : pr.paper.entries) paper.put(e.number, e);
        // 人気順(勝率の高い順)
        Integer[] byProb = new Integer[n];
        for (int i = 0; i < n; i++) byProb[i] = i;
        Arrays.sort(byProb, (a, b) -> Double.compare(fc.winProb[b], fc.winProb[a]));
        int[] pop = new int[n];
        for (int r = 0; r < n; r++) pop[byProb[r]] = r + 1;
        DistanceType dt = DistanceType.of(pr.def.distance);
        Surface sf = pr.def.surface;
        double skill = d.skill / 100.0, bias = d.bias / 100.0;
        double wTruth = 0.35 + 0.65 * skill, bonusScale = 0.4 + 1.6 * bias, noiseSd = 0.15 + (1 - skill) * 0.9;
        Rng rng = Rng.derive(pr.inst == null ? 0 : pr.inst.seed ^ hash(d.id), 0x7195);
        double[] score = new double[n];
        for (int i = 0; i < n; i++) {
            Entrant e = field.get(i);
            double truth = d.style == Taste.STEADY ? Math.log(fc.placeProb[i] + 0.01) : Math.log(fc.winProb[i] + 0.005);
            double bonus = 0;
            switch (d.style) {
                case POPULAR: bonus = -Math.min(1.5, (pop[i] - 1) * 0.25); break;
                case LONGSHOT: bonus = pop[i] >= 4 ? Math.min(1.5, (pop[i] - 3) * 0.3) + (fc.placeProb[i] > 0.15 ? 0.5 : 0) : -0.8; break;
                case BLOOD: {
                    int ad = Math.min(6, e.apt.distance(dt).ordinal()), as = Math.min(6, e.apt.surface(sf).ordinal());
                    bonus = ((6 - ad) + (6 - as)) / 12.0 * 2 - 1;
                    break;
                }
                case FRONT: bonus = e.style == Enums.Style.NIGE ? 1.2 : e.style == Enums.Style.SENKO ? 0.9 : e.style == Enums.Style.SASHI ? -0.2 : -0.6; break;
                case CLOSER: bonus = e.style == Enums.Style.OIKOMI ? 1.2 : e.style == Enums.Style.SASHI ? 1.0 : e.style == Enums.Style.SENKO ? -0.1 : -0.7; break;
                case FORM: bonus = e.condition * 0.6; break;
                default: break;
            }
            score[i] = wTruth * truth + bonusScale * bonus + noiseSd * gauss(rng);
        }
        Integer[] ord = new Integer[n];
        for (int i = 0; i < n; i++) ord[i] = i;
        Arrays.sort(ord, (a, b) -> Double.compare(score[b], score[a]));
        String[] marks = {"◎", "○", "▲", "△"};
        double[] win = pr.pool == null ? new double[n] : pr.pool.winOdds();
        int np = Math.min(n, d.style == Taste.POPULAR || d.style == Taste.STEADY ? 4 : 4);
        for (int r = 0; r < np; r++) {
            int i = ord[r];
            Entrant e = field.get(i);
            Pick p = new Pick();
            p.number = e.number; p.name = e.name; p.mark = marks[r]; p.pop = pop[i]; p.styleLabel = e.style.label;
            p.winProb = fc.winProb[i]; p.winOdds = i < win.length ? win[i] : 0;
            Newspaper.Entry pe = paper.get(e.number);
            p.reason = reason(d, e, pop[i], fc, i, pe, rng);
            t.picks.add(p);
        }
        // 買い目
        if (!t.picks.isEmpty()) {
            Pick a = t.picks.get(0), b = t.picks.size() > 1 ? t.picks.get(1) : null, c = t.picks.size() > 2 ? t.picks.get(2) : null;
            switch (d.style) {
                case STEADY:
                    addBet(t, BetType.PLACE, new int[]{a.number}, "3着以内に来る本命");
                    if (b != null) addBet(t, BetType.WIDE, new int[]{a.number, b.number}, "堅く2頭で");
                    break;
                case LONGSHOT:
                    addBet(t, BetType.WIN, new int[]{a.number}, "一発に賭ける");
                    if (b != null) addBet(t, BetType.WIDE, new int[]{a.number, b.number}, "ひもに保険");
                    break;
                case POPULAR:
                    if (b != null) addBet(t, BetType.QUINELLA, new int[]{a.number, b.number}, "人気2頭で決まる");
                    if (c != null) addBet(t, BetType.TRIO, new int[]{a.number, b.number, c.number}, "上位3頭の組み合わせ");
                    break;
                default:
                    if (b != null) addBet(t, BetType.QUINELLA, new int[]{a.number, b.number}, "本線");
                    if (c != null) addBet(t, BetType.WIDE, new int[]{a.number, c.number}, "押さえ");
                    if (b == null) addBet(t, BetType.WIN, new int[]{a.number}, "本命");
                    break;
            }
        }
        compose(t, pr, rng);
        return t;
    }

    private static void addBet(Tip t, BetType type, int[] picks, String note) {
        Bet b = new Bet();
        b.type = type; b.picks = picks; b.note = note;
        t.bets.add(b);
    }

    private static String pick(Rng r, String... s) { return s[r.nextInt(s.length)]; }

    private static String reason(Def d, Entrant e, int pop, Forecast fc, int i, Newspaper.Entry pe, Rng rng) {
        String p = pop + "番人気";
        switch (d.style) {
            case POPULAR: return pick(rng, p + "。支持を集めるだけの力がある", p + "。大きく崩れる姿が浮かばない", p + "。まずここから入るのが筋だ");
            case LONGSHOT: return pop >= 4 ? pick(rng, p + "。美味しい配当が眠っている", p + "。誰も見ていないが、侮れない", p + "。ここが来たら大騒ぎだぜ")
                    : pick(rng, p + "だが、相手には外せない", p + "。穴ばかりでは勝負にならない");
            case BLOOD: return pick(rng, "この距離・馬場は血統的にぴったり", "適性の高さが数字に出ている", "条件替わりでも対応できる血だ");
            case FRONT: return e.style == Enums.Style.NIGE || e.style == Enums.Style.SENKO ? pick(rng, e.style.label + "で運べるのが強み", "前に行ける脚質。展開に恵まれそう", "先手を取れれば粘りこめる")
                    : pick(rng, "脚質は" + e.style.label + "だが、実力で相手に", "前を捕まえる力はある");
            case CLOSER: return e.style == Enums.Style.SASHI || e.style == Enums.Style.OIKOMI ? pick(rng, "終いの脚が確かだ", "直線で一気に伸びる" , "後ろから全部まとめて差す")
                    : pick(rng, "脚質は" + e.style.label + "だが、地力は上位", "前でも止まらない底力がある");
            case STEADY: return pick(rng, "3着以内に入る確率が高い", "大崩れしない安定感", "複勝圏内は堅い");
            case FORM: return e.condition >= 1 ? pick(rng, "気配が抜群。今日は仕上がっている", "毛ヅヤもよく気合十分", "状態は上向きだ") : e.condition <= -1 ? pick(rng, "気配はいまひとつだが、地力でカバー", "調子は割り引くが、相手には")
                    : pick(rng, "落ち着いていて普段どおり", "大きな変化はないが、状態は悪くない");
            default: {
                String c = pe == null ? "" : pe.comment;
                if (c != null && !c.isEmpty()) { int k = c.indexOf('。'); return k > 0 ? c.substring(0, k) : c; }
                return pick(rng, "総合力で一歩リード", "バランスよくまとまっている");
            }
        }
    }

    private static void compose(Tip t, RaceFactory.Prepared pr, Rng rng) {
        Def d = t.def;
        StringBuilder sb = new StringBuilder();
        if (t.picks.isEmpty()) { t.comment = "今日は見送りだ。"; return; }
        Pick a = t.picks.get(0);
        String race = pr.def == null ? "このレース" : pr.def.name;
        switch (d.style) {
            case POPULAR: sb.append(race).append("は素直にいけ。").append(a.number).append("番").append(a.name).append("が中心だ。"); break;
            case BLOOD: sb.append(pr.def.surface.label).append(pr.def.distance).append("mなら、").append(a.number).append("番").append(a.name).append("の適性は一枚上だ。"); break;
            case LONGSHOT: sb.append("狙うは").append(a.number).append("番").append(a.name).append("。").append(a.pop).append("番人気が来たら美味しいぞ。"); break;
            case FRONT: sb.append("このメンバーなら、").append(a.number).append("番").append(a.name).append("の先行力が活きる。"); break;
            case CLOSER: sb.append("直線の勝負なら、").append(a.number).append("番").append(a.name).append("の末脚だ。"); break;
            case STEADY: sb.append(a.number).append("番").append(a.name).append("は、まず崩れない。馬券圏内は堅いよ。"); break;
            case FORM: sb.append("今日いちばん気配がいいのは").append(a.number).append("番").append(a.name).append("だ。"); break;
            default: sb.append("数字を見れば、").append(a.number).append("番").append(a.name).append("が中心だ。"); break;
        }
        if (pr.paper != null) {
            if (pr.paper.pace > 0.45) sb.append("ペースは速くなりそうだ。");
            else if (pr.paper.pace < -0.45) sb.append("ペースは遅くなりそうだ。");
        }
        sb.append(d.skill >= 85 ? "これは自信がある。" : d.skill <= 40 ? "まあ、当たるも八卦だがな。" : "");
        t.comment = sb.toString();
        for (Pick p : t.picks) t.lines.add(p.mark + " " + p.number + "番 " + p.name + " … " + p.reason);
    }

    // ================================================================ 公開用の表示
    private static Map<String, Object> view(Def d) {
        return Json.map("id", d.id, "name", d.name, "title", d.title, "catchcopy", d.catchcopy, "style", d.style.name(), "styleLabel", d.style.label,
                "styleDesc", d.style.desc, "stars", Math.max(1, Math.min(5, (int) Math.round(d.skill / 20.0))), "fee", feeOf(d), "color", d.color, "order", d.order);
    }

    /** 管理画面向け(腕前・こだわりなどの数字も含む)。 */
    public Map<String, Object> adminView(Def d) {
        Map<String, Object> m = new LinkedHashMap<>(d.toMap());
        m.put("styleLabel", d.style.label); m.put("styleDesc", d.style.desc); m.put("fee", d.fee); m.put("feeNow", feeOf(d));
        m.put("stats", statView(d.id));
        return m;
    }

    public Map<String, Object> statView(String id) {
        Map<String, Object> s = data.store.getMap(NS_STAT, id);
        long sold = s == null ? 0 : Json.l(s, "sold", 0), rev = s == null ? 0 : Json.l(s, "revenue", 0), judged = s == null ? 0 : Json.l(s, "judged", 0),
                win = s == null ? 0 : Json.l(s, "win", 0), top3 = s == null ? 0 : Json.l(s, "top3", 0), bet = s == null ? 0 : Json.l(s, "bet", 0);
        return Json.map("sold", sold, "revenue", rev, "judged", judged, "win", win, "top3", top3, "betHit", bet,
                "winRate", judged == 0 ? 0.0 : (double) win / judged, "top3Rate", judged == 0 ? 0.0 : (double) top3 / judged, "betRate", judged == 0 ? 0.0 : (double) bet / judged);
    }

    /** 一覧(閲覧用)。instId が空でなければ、そのレースですでに聞いたかも付ける。 */
    public Map<String, Object> list(String uuid, String instId) {
        ensure();
        List<Object> items = new ArrayList<>();
        for (Def d : all()) {
            if (!d.enabled || d.underground) continue;   // 地下の勝負師は表の一覧に出さない
            Map<String, Object> v = new LinkedHashMap<>(view(d));
            v.put("stats", statView(d.id));
            v.put("bought", uuid != null && instId != null && !instId.isEmpty() && data.store.getMap(NS_BUY, key(uuid, instId, d.id)) != null);
            items.add(v);
        }
        return Json.map("items", items, "enabled", TradeSettings.i("tip.enabled") == 1);
    }

    private static String key(String uuid, String instId, String tid) { return uuid + "~" + instId + "~" + tid; }

    // ================================================================ 購入
    /** いま聞けるレースか。聞けなければ理由、聞けるなら null。 */
    public static String availability(Scheduler sch, String instId) {
        if (TradeSettings.i("tip.enabled") != 1) return "勝負師は、いまお休みです";
        RaceInstance inst = sch.instance(instId);
        RaceFactory.Prepared pr = sch.prepared(instId);
        if (inst == null || pr == null || pr.paper == null) return "そのレースは、まだ出走表ができていません";
        if (!Scheduler.bettingOpen(inst.state)) return "そのレースの馬券の発売は終わっています";
        return null;
    }

    /** 払って聞く(聞き直しは無料)。戻りは {ok, error?, paid, fee, balance, tip{...}}。 */
    public Map<String, Object> buy(Scheduler sch, String uuid, String playerName, String tipsterId, String instId, long now, String source) {
        ensure();
        Def d = defs.get(tipsterId);
        if (d == null || !d.enabled) return Json.map("ok", false, "error", "その勝負師はいません");
        if (d.underground) {
            if (!"black".equals(source)) return Json.map("ok", false, "error", "その勝負師はいません");
            if (!SpecialItems.enabled()) return Json.map("ok", false, "error", "いまは取り扱っていません");
            int rk = rankOf.applyAsInt(uuid);
            if (rk < 1) return Json.map("ok", false, "error", "……裏パスポートを見せろ");
            if (rk < d.minRank) return Json.map("ok", false, "error", "……お前にはまだ早い(裏パスポートのランク" + d.minRank + "から)");
        }
        String why = availability(sch, instId);
        if (why != null) return Json.map("ok", false, "error", why);
        RaceFactory.Prepared pr = sch.prepared(instId);
        synchronized (this) {
            String k = key(uuid, instId, tipsterId);
            Map<String, Object> old = data.store.getMap(NS_BUY, k);
            if (old != null) return Json.map("ok", true, "paid", false, "fee", 0L, "balance", sch.economy.balance(uuid), "tip", old);
            long fee = feeOf(d);
            if (!sch.economy.withdraw(uuid, fee)) return Json.map("ok", false, "error", "お金が足りません(" + Money.fmt(fee) + "必要です)", "balance", sch.economy.balance(uuid));
            Tip t = tip(d, pr);
            List<Object> picks = new ArrayList<>(), bets = new ArrayList<>(), nums = new ArrayList<>();
            for (Pick p : t.picks) { picks.add(p.toMap()); nums.add(p.number); }
            for (Bet b : t.bets) bets.add(b.toMap());
            Map<String, Object> rec = Json.map("key", k, "uuid", uuid, "name", playerName == null ? "" : playerName, "instId", instId, "tipsterId", d.id, "tipsterName", d.name,
                    "color", d.color, "style", d.style.label, "race", pr.def.name, "venue", pr.venue == null ? "" : pr.venue.name, "fee", fee, "at", now,
                    "picks", picks, "bets", bets, "comment", t.comment, "numbers", nums, "judged", false, "win", false, "top3", false, "betHit", false);
            data.store.putMap(NS_BUY, k, rec);
            List<String> ul = index().computeIfAbsent(uuid, x -> new ArrayList<>());
            if (!ul.contains(k)) ul.add(k);   // 索引をいま作ったなら、すでに入っている
            List<String> il = indexInst().computeIfAbsent(instId, x -> new ArrayList<>());
            if (!il.contains(k)) il.add(k);
            Map<String, Object> st = new LinkedHashMap<>(Optional.ofNullable(data.store.getMap(NS_STAT, d.id)).orElse(new LinkedHashMap<>()));
            st.put("sold", Json.l(st, "sold", 0) + 1); st.put("revenue", Json.l(st, "revenue", 0) + fee);
            data.store.putMap(NS_STAT, d.id, st);
            try { data.kpi.log("tip", uuid, playerName == null ? "" : playerName, instId, fee, d.id, source == null ? "web" : source, now); } catch (RuntimeException e) { /* 記録の失敗で止めない */ }
            return Json.map("ok", true, "paid", true, "fee", fee, "balance", sch.economy.balance(uuid), "tip", rec);
        }
    }

    private synchronized Map<String, List<String>> index() {
        if (byUser == null) buildIndex();
        return byUser;
    }

    private synchronized Map<String, List<String>> indexInst() {
        if (byInst == null) buildIndex();
        return byInst;
    }

    private void buildIndex() {
        byUser = new HashMap<>(); byInst = new HashMap<>();
        for (String k : data.store.ids(NS_BUY)) {
            Map<String, Object> m = data.store.getMap(NS_BUY, k);
            if (m == null) continue;
            byUser.computeIfAbsent(Json.str(m, "uuid", ""), x -> new ArrayList<>()).add(k);
            byInst.computeIfAbsent(Json.str(m, "instId", ""), x -> new ArrayList<>()).add(k);
        }
    }

    /** 自分が聞いた予想(新しい順)。 */
    public synchronized Map<String, Object> mine(String uuid, int limit) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (String k : index().getOrDefault(uuid, List.of())) { Map<String, Object> m = data.store.getMap(NS_BUY, k); if (m != null) l.add(m); }
        l.sort((a, b) -> Long.compare(Json.l(b, "at", 0), Json.l(a, "at", 0)));
        if (l.size() > limit) l = new ArrayList<>(l.subList(0, limit));
        long spent = 0, judged = 0, hit = 0;
        for (Map<String, Object> m : l) { spent += Json.l(m, "fee", 0); if (Json.b(m, "judged", false)) { judged++; if (Json.b(m, "betHit", false)) hit++; } }
        return Json.map("items", new ArrayList<Object>(l), "spent", spent, "judged", judged, "hit", hit);
    }

    // ================================================================ 結果の判定
    private static boolean hits(BetType t, int[] picks, int[] order) {
        if (order.length == 0) return false;
        Set<Integer> top2 = new HashSet<>(), top3 = new HashSet<>();
        for (int i = 0; i < Math.min(2, order.length); i++) top2.add(order[i]);
        for (int i = 0; i < Math.min(3, order.length); i++) top3.add(order[i]);
        Set<Integer> p = new HashSet<>();
        for (int x : picks) p.add(x);
        switch (t) {
            case WIN: return picks.length == 1 && picks[0] == order[0];
            case PLACE: return picks.length == 1 && top3.contains(picks[0]);
            case QUINELLA: return p.equals(top2) && order.length >= 2;
            case EXACTA: return picks.length == 2 && order.length >= 2 && picks[0] == order[0] && picks[1] == order[1];
            case WIDE: return picks.length == 2 && top3.containsAll(p);
            case TRIO: return order.length >= 3 && p.equals(top3);
            case TRIFECTA: return picks.length == 3 && order.length >= 3 && picks[0] == order[0] && picks[1] == order[1] && picks[2] == order[2];
            default: return false;
        }
    }

    /** レースが確定したら、そのレースで売った予想の当たり外れを記録する。 */
    @SuppressWarnings("unchecked")
    public synchronized void onSettled(RaceInstance inst, RaceFactory.Prepared pr) {
        ensure();
        List<String> keys = indexInst().get(inst.id);
        if (keys == null || inst.finishNumbers == null || inst.finishNumbers.length == 0) return;
        int[] order = inst.finishNumbers;
        for (String k : keys) {
            Map<String, Object> m = data.store.getMap(NS_BUY, k);
            if (m == null || Json.b(m, "judged", false)) continue;
            List<Object> nums = Json.list(m, "numbers");
            int main = nums.isEmpty() ? -1 : ((Number) nums.get(0)).intValue();
            boolean win = order.length > 0 && main == order[0], top3 = false;
            for (int i = 0; i < Math.min(3, order.length); i++) if (order[i] == main) top3 = true;
            boolean anyBet = false;
            List<Object> bets = Json.list(m, "bets");
            for (Object o : bets) {
                Map<String, Object> b = (Map<String, Object>) o;
                BetType bt = Json.en(b, "type", BetType.class, BetType.WIN);
                List<Object> pk = Json.list(b, "picks");
                int[] arr = new int[pk.size()];
                for (int i = 0; i < arr.length; i++) arr[i] = ((Number) pk.get(i)).intValue();
                boolean h = hits(bt, arr, order);
                b.put("hit", h);
                anyBet |= h;
            }
            m.put("judged", true); m.put("win", win); m.put("top3", top3); m.put("betHit", anyBet);
            List<Object> fin = new ArrayList<>();
            for (int x : order) fin.add(x);
            m.put("finish", fin);
            data.store.putMap(NS_BUY, k, m);
            String tid = Json.str(m, "tipsterId", "");
            Map<String, Object> st = new LinkedHashMap<>(Optional.ofNullable(data.store.getMap(NS_STAT, tid)).orElse(new LinkedHashMap<>()));
            st.put("judged", Json.l(st, "judged", 0) + 1);
            if (win) st.put("win", Json.l(st, "win", 0) + 1);
            if (top3) st.put("top3", Json.l(st, "top3", 0) + 1);
            if (anyBet) st.put("bet", Json.l(st, "bet", 0) + 1);
            data.store.putMap(NS_STAT, tid, st);
        }
        byInst.remove(inst.id);
    }
}
