package com.keiba.core;

import java.util.*;

/**
 * カジノのスロット(本格版)。お金やチップの出し入れはしない(Babel が行う)。乱数は呼び出し側から渡す。
 *
 * ■ 台(Machine)
 *   ・台ごとに「設定 1〜6」があり、大きいほどボーナスが入りやすく、バトルや連チャンにも勝ちやすい(お客さんには見えない)。
 *   ・台は「状態」を持つ: 通常 / BIG / REG / ラッシュ。ボーナスを引くと、その人が打ち切るまで続く(席を立つと自動で消化して精算)。
 *   ・「内部当選(フラグ)」: ボーナスは、引いた瞬間ではなく、3〜7ゲームの「前兆」のあとで揃う。前兆中は予告演出が強くなる。
 *     前兆中に席を立つと、次の人が引き継ぐ(ヤメ打ち)。
 *   ・天井: ボーナスなしで一定ゲーム数を超えると、強制的に内部当選。ボーナス後は「ゾーン」でしばらく入りやすい。
 *
 * ■ 出目(中段のみ有効)
 *   ・役を先に抽選し、役に合う出目を選んで止める。リプレイ・ベル・スイカ・チェリー(左リール)。
 *   ・赤7×3=BIG(30G)、BAR×3=REG(12G)、馬×3=ホースラッシュ直撃。
 *   ・BIGが終わると「バトル」。勝てばホースラッシュ(10Gを1セットとして、継続率で連チャン)。
 *   ・ボーナス中は賭け金がかからない(ゲームごとに払い出しだけ)。
 */
public final class Slot {
    private Slot() {}

    public static final int SEVEN = 0, HORSE = 1, BAR = 2, BELL = 3, MELON = 4, CHERRY = 5, REPLAY = 6;
    public static final String[] SYM = {"SEVEN", "HORSE", "BAR", "BELL", "MELON", "CHERRY", "REPLAY"};
    public static final String[] SYM_LABEL = {"赤7", "馬", "BAR", "ベル", "スイカ", "チェリー", "リプレイ"};
    public static final int STRIP_LEN = 21;
    /** 各リール21コマの中身(7:2 馬:2 BAR:2 ベル:5 スイカ:3 チェリー:3 リプレイ:4)。 */
    private static final int[] COUNTS = {2, 2, 2, 5, 3, 3, 4};
    public static final int[][] STRIPS = buildStrips();

    private static int[][] buildStrips() {
        int[][] s = new int[3][];
        for (int r = 0; r < 3; r++) {
            Random g = new Random(7001 + 31 * r);
            int[] best = null;
            for (int tries = 0; tries < 5000; tries++) {
                List<Integer> l = new ArrayList<>();
                for (int sym = 0; sym < COUNTS.length; sym++) for (int k = 0; k < COUNTS[sym]; k++) l.add(sym);
                Collections.shuffle(l, g);
                boolean ok = true;
                for (int i = 0; i < l.size(); i++) if (l.get(i).equals(l.get((i + 1) % l.size()))) { ok = false; break; }
                if (ok) { best = new int[l.size()]; for (int i = 0; i < best.length; i++) best[i] = l.get(i); break; }
            }
            s[r] = best;
        }
        return s;
    }

    public static List<Object> symList() {
        List<Object> l = new ArrayList<>();
        for (int i = 0; i < SYM.length; i++) l.add(Json.map("id", SYM[i], "label", SYM_LABEL[i]));
        return l;
    }

    public static List<Object> stripList() {
        List<Object> out = new ArrayList<>();
        for (int[] st : STRIPS) { List<Object> l = new ArrayList<>(); for (int v : st) l.add((long) v); out.add(l); }
        return out;
    }

    public enum Role { NONE, REPLAY, BELL, MELON, CHERRY, CHANCE, BIG, REG, RUSH }

    public static String roleLabel(Role r) {
        switch (r) {
            case REPLAY: return "リプレイ";
            case BELL: return "ベル";
            case MELON: return "スイカ";
            case CHERRY: return "チェリー";
            case CHANCE: return "チャンス目";
            case BIG: return "BIG BONUS";
            case REG: return "REG BONUS";
            case RUSH: return "ホースラッシュ直撃";
            default: return "はずれ";
        }
    }

    // ---------------------------------------------------------------- 数字(設定ごと)
    /** 通常時の役の確率(合計の残りがはずれ)。 */
    static final double P_REPLAY = 0.135, P_BELL = 0.115, P_MELON = 0.028, P_CHERRY = 0.045, P_CHANCE = 0.008;
    /** 通常時の払い出し(賭け金に対する倍率)。 */
    static final double M_REPLAY = 1.0, M_BELL = 2.4, M_MELON = 3.0, M_CHERRY = 1.2;
    /** ボーナス中の役の確率と、払い出し。 */
    static final double B_REPLAY = 0.12, B_BELL = 0.52, B_MELON = 0.10, B_CHERRY = 0.06;
    static final double BM_REPLAY = 1.0, BM_BELL = 3.0, BM_MELON = 3.0, BM_CHERRY = 1.0;
    /** ラッシュ中はベルが多い。 */
    static final double R_BELL = 0.58, R_MELON = 0.10, R_REPLAY = 0.10, R_CHERRY = 0.05;
    public static final int BIG_GAMES = 30, REG_GAMES = 12, RUSH_SET_GAMES = 10, RUSH_MAX_SETS = 30, TENJO = 777;
    /** ボーナスの内訳(BIG:REG:ラッシュ直撃)。 */
    static final double K_BIG = 0.52, K_REG = 0.40;
    /** 設定1〜6: 1ゲームあたりの内部当選率、バトルに勝つ確率、ラッシュ継続率(還元率は約93%・96%・99%・104%・109%・115%。設定6はしっかり勝てる)。 */
    public static final double[] P_BONUS = {1 / 208.4, 1 / 200.7, 1 / 196.0, 1 / 184.0, 1 / 177.0, 1 / 171.0};
    public static final double[] BATTLE_WIN = {0.54, 0.57, 0.60, 0.64, 0.675, 0.71};
    public static final double[] RUSH_CONT = {0.62, 0.65, 0.68, 0.71, 0.735, 0.76};
    /** チャンス目が出たときの内部当選率と、ボーナス直後のゾーン中の倍率。 */
    static final double P_CHANCE_WIN = 0.12, ZONE_MULT = 3.0;
    public static final int ZONE_AFTER_BONUS = 10, ZONE_AFTER_RUSH = 5;

    public static int clampSetting(long s) { return (int) Math.max(1, Math.min(6, s)); }

    // ---------------------------------------------------------------- 出目の判定
    public static Role evaluate(int a, int b, int c) {
        if (a == b && b == c) {
            switch (a) {
                case SEVEN: return Role.BIG;
                case BAR: return Role.REG;
                case HORSE: return Role.RUSH;
                case BELL: return Role.BELL;
                case MELON: return Role.MELON;
                case REPLAY: return Role.REPLAY;
                default: return Role.CHERRY;
            }
        }
        if (a == CHERRY) return Role.CHERRY;
        if ((a == BELL && b == MELON && c == BELL) || (a == MELON && b == BELL && c == MELON)) return Role.CHANCE;
        return Role.NONE;
    }

    private static int pickIndex(Random rng, int reel, int sym) {
        int n = 0;
        for (int v : STRIPS[reel]) if (v == sym) n++;
        int k = rng.nextInt(n);
        for (int i = 0; i < STRIP_LEN; i++) if (STRIPS[reel][i] == sym && k-- == 0) return i;
        return 0;
    }

    /** 役に合う出目(各リールの中段のコマの番号)を選ぶ。 */
    public static int[] display(Role role, Random rng) {
        int[] idx = new int[3];
        switch (role) {
            case REPLAY: case BELL: case MELON: case BIG: case REG: case RUSH: {
                int sym = role == Role.REPLAY ? REPLAY : role == Role.BELL ? BELL : role == Role.MELON ? MELON : role == Role.BIG ? SEVEN : role == Role.REG ? BAR : HORSE;
                for (int r = 0; r < 3; r++) idx[r] = pickIndex(rng, r, sym);
                return idx;
            }
            case CHANCE: {
                boolean f = rng.nextBoolean();
                idx[0] = pickIndex(rng, 0, f ? BELL : MELON); idx[1] = pickIndex(rng, 1, f ? MELON : BELL); idx[2] = pickIndex(rng, 2, f ? BELL : MELON);
                return idx;
            }
            default: break;
        }
        for (int tries = 0; tries < 400; tries++) {
            for (int r = 0; r < 3; r++) idx[r] = rng.nextInt(STRIP_LEN);
            if (evaluate(STRIPS[0][idx[0]], STRIPS[1][idx[1]], STRIPS[2][idx[2]]) == role) return idx;
        }
        // 見つからなかったとき(起きない想定): チェリーなら左リールにチェリー、それ以外は確実なはずれ目
        if (role == Role.CHERRY) { idx[0] = pickIndex(rng, 0, CHERRY); return idx; }
        idx[0] = pickIndex(rng, 0, BAR); idx[1] = pickIndex(rng, 1, SEVEN); idx[2] = pickIndex(rng, 2, HORSE);
        return idx;
    }

    // ---------------------------------------------------------------- 台
    /** 台ごとの個別設定(未設定は標準)。管理画面から台ごとに変えられる。 */
    public static final class OvrDef {
        public final String key, label, note; public final double def, min, max; public final boolean smartOnly, normalOnly;
        OvrDef(String key, String label, double def, double min, double max, String note, boolean smartOnly, boolean normalOnly) {
            this.key = key; this.label = label; this.def = def; this.min = min; this.max = max; this.note = note; this.smartOnly = smartOnly; this.normalOnly = normalOnly;
        }
    }

    /** 台ごとの設定の一覧。def は「標準」の値(0=ふつうの設定どおり)。 */
    public static final List<OvrDef> OVR = Collections.unmodifiableList(Arrays.asList(
            new OvrDef("payPct", "払い戻し係数(%)", 0, 0, 300, "0=カジノ全体の設定どおり。台だけ別にしたいときに入れる(100で標準)", false, false),
            new OvrDef("bonusMul", "ボーナスの入りやすさ(%)", 100, 10, 1000, "100で標準。200なら、内部当選が2倍入りやすい", false, false),
            new OvrDef("minBet", "最低の賭け金(枚)", 0, 0, 1_000_000, "0=カジノ全体の設定どおり", false, false),
            new OvrDef("maxBet", "最高の賭け金(枚)", 0, 0, 100_000_000, "0=カジノ全体の設定どおり", false, false),
            new OvrDef("tenjo", "天井のゲーム数", 0, 0, 5000, "0=標準(通常台777・スマスロ888)。これを超えると、確実に当たります", false, false),
            new OvrDef("bigGames", "BIGのゲーム数", 0, 0, 200, "0=標準(30)", false, true),
            new OvrDef("regGames", "REGのゲーム数", 0, 0, 100, "0=標準(12)", false, true),
            new OvrDef("rushGames", "ホースラッシュ1セットのゲーム数", 0, 0, 100, "0=標準(10)", false, true),
            new OvrDef("rushMax", "ホースラッシュの最大セット数", 0, 0, 200, "0=標準(30)", false, true),
            new OvrDef("battleAdd", "バトルに勝つ確率の加減(ポイント)", 0, -50, 50, "設定ごとの確率に足します", false, true),
            new OvrDef("rushAdd", "ラッシュ継続率の加減(ポイント)", 0, -50, 50, "設定ごとの確率に足します", false, true),
            new OvrDef("atGames", "AT(ゼロラッシュ)の最初のゲーム数", 0, 0, 500, "0=標準(設定ごとに40〜60)", true, false),
            new OvrDef("contAdd", "ATの継続率の加減(ポイント)", 0, -50, 50, "設定ごとの継続率に足します", true, false),
            new OvrDef("addMul", "上乗せの量(%)", 100, 0, 1000, "100で標準", true, false),
            new OvrDef("czMul", "チャンスゾーンに入りやすさ(%)", 100, 10, 1000, "100で標準", true, false),
            new OvrDef("zeroLoop", "ZERO OVERに入る連続勝利の数", 0, 0, 50, "0=標準(5)", true, false),
            new OvrDef("jackpotX", "ジャックポットの倍率(賭け金の何倍)", 0, 0, 100_000, "0=標準(100)。「0にしたい」ときは 1 にしてください", true, false)));

    public static OvrDef ovrDef(String key) { for (OvrDef d : OVR) if (d.key.equals(key)) return d; return null; }

    public static List<Object> ovrDefs(boolean smart) {
        List<Object> l = new ArrayList<>();
        for (OvrDef d : OVR) {
            if (smart ? d.normalOnly : d.smartOnly) continue;
            l.add(Json.map("key", d.key, "label", d.label, "note", d.note, "def", d.def, "min", d.min, "max", d.max));
        }
        return l;
    }

    public static class Machine {
        public final Map<String, Double> ovr = new LinkedHashMap<>();
        /** 台ごとの個別設定。0 や未設定なら def を返す(加減の項目は 0 が標準)。 */
        public double ov(String key, double def) { Double v = ovr.get(key); return v == null || v == 0.0 ? def : v; }
        public int ovI(String key, int def) { return (int) Math.round(ov(key, def)); }
        public double ovAdd(String key) { Double v = ovr.get(key); return v == null ? 0.0 : v; }
        public int setting = 2;
        public String mode = "NORMAL";           // NORMAL / BIG / REG / RUSH
        public int left, sets, since, zone;
        public long bonusBet, bonusTotal, chain;
        public String flag = "";                 // 内部当選しているボーナス(BIG/REG/RUSH)。お客さんには見えない
        public int flagLeft;
        public String owner = "";                // ボーナスを打っている人
        public long games, sumBet, sumOut, big, reg, rush, rushSets, maxChain;
        /** ホールのデータカウンタ用: 1日の区切り(dayKey)・その日の始まりの総ゲーム数と差枚・前日の結果・1回の払い出しの最大。 */
        public long dayKey, dayG0, dayD0, prevG, prevD, maxOut;
        public long diff() { return sumOut - sumBet; }
        /** 日が変わっていたら、前日の結果をしまって、きょうの数え始めを決める。 */
        public void roll(long day) {
            if (dayKey == day) return;
            if (dayKey != 0) { prevG = games - dayG0; prevD = diff() - dayD0; }
            dayKey = day; dayG0 = games; dayD0 = diff();
        }
        public long todayGames() { return games - dayG0; }
        public long todayDiff() { return diff() - dayD0; }
        public int[] last = {0, 6, 12};
        public final List<Object> hist = new ArrayList<>();   // 直近のボーナス(新しい順): {kind, games, total}

        public boolean inBonus() { return !"NORMAL".equals(mode); }
        public boolean smart() { return false; }

        public Map<String, Object> toMap() {
            Map<String, Object> mm = base();
            Map<String, Object> o = new LinkedHashMap<>();
            for (Map.Entry<String, Double> e : ovr.entrySet()) o.put(e.getKey(), e.getValue());
            mm.put("ovr", o);
            return mm;
        }

        Map<String, Object> base() {
            return Json.map("setting", (long) setting, "mode", mode, "left", (long) left, "sets", (long) sets, "since", (long) since, "zone", (long) zone,
                    "bonusBet", bonusBet, "bonusTotal", bonusTotal, "chain", chain, "flag", flag, "flagLeft", (long) flagLeft, "owner", owner,
                    "games", games, "sumBet", sumBet, "sumOut", sumOut, "big", big, "reg", reg, "rush", rush, "rushSets", rushSets, "maxChain", maxChain,
                    "dayKey", dayKey, "dayG0", dayG0, "dayD0", dayD0, "prevG", prevG, "prevD", prevD, "maxOut", maxOut,
                    "last", Arrays.asList((long) last[0], (long) last[1], (long) last[2]), "hist", new ArrayList<>(hist));
        }

        public static Machine fromMap(Map<String, Object> m, int defaultSetting) { return fill(new Machine(), m, defaultSetting); }

        static Machine fill(Machine x, Map<String, Object> m, int defaultSetting) {
            x.setting = clampSetting(m == null || !m.containsKey("setting") ? defaultSetting : Json.l(m, "setting", defaultSetting));
            if (m == null) return x;
            x.mode = Json.str(m, "mode", "NORMAL"); x.left = Json.i(m, "left", 0); x.sets = Json.i(m, "sets", 0); x.since = Json.i(m, "since", 0); x.zone = Json.i(m, "zone", 0);
            x.bonusBet = Json.l(m, "bonusBet", 0); x.bonusTotal = Json.l(m, "bonusTotal", 0); x.chain = Json.l(m, "chain", 0);
            x.flag = Json.str(m, "flag", ""); x.flagLeft = Json.i(m, "flagLeft", 0); x.owner = Json.str(m, "owner", "");
            x.games = Json.l(m, "games", 0); x.sumBet = Json.l(m, "sumBet", 0); x.sumOut = Json.l(m, "sumOut", 0);
            x.big = Json.l(m, "big", 0); x.reg = Json.l(m, "reg", 0); x.rush = Json.l(m, "rush", 0); x.rushSets = Json.l(m, "rushSets", 0); x.maxChain = Json.l(m, "maxChain", 0);
            x.dayKey = Json.l(m, "dayKey", 0); x.dayG0 = Json.l(m, "dayG0", 0); x.dayD0 = Json.l(m, "dayD0", 0); x.prevG = Json.l(m, "prevG", 0); x.prevD = Json.l(m, "prevD", 0); x.maxOut = Json.l(m, "maxOut", 0);
            List<Object> l = Json.list(m, "last");
            for (int i = 0; i < 3 && i < l.size(); i++) x.last[i] = ((Number) l.get(i)).intValue();
            for (Object o : Json.list(m, "hist")) x.hist.add(o);
            Object ov = m.get("ovr");
            if (ov instanceof Map) for (Map.Entry<?, ?> e : ((Map<?, ?>) ov).entrySet())
                if (e.getValue() instanceof Number) x.ovr.put(String.valueOf(e.getKey()), ((Number) e.getValue()).doubleValue());
            return x;
        }

        /** 台データ(お客さんにも見せる)。設定・内部当選は含めない。 */
        public Map<String, Object> publicInfo() {
            return Json.map("since", (long) since, "big", big, "reg", reg, "rush", rush, "games", games, "mode", mode, "left", (long) left, "sets", (long) sets,
                    "bonusTotal", bonusTotal, "maxChain", maxChain, "hist", new ArrayList<>(hist),
                    "diff", diff(), "today", todayGames(), "todayDiff", todayDiff(), "prev", prevG, "prevDiff", prevD, "maxOut", maxOut);
        }
    }

    // ---------------------------------------------------------------- 1ゲーム
    public static final class Result {
        public int[] reels = new int[3];
        public Role role = Role.NONE;
        public long bet, charged, payout;
        public double mult;
        public String modeBefore = "NORMAL", modeAfter = "NORMAL";
        public int left, sets;
        public long bonusTotal;
        public boolean big, free;
        public String label = "";
        // 演出
        public String yokoku = "";   // gallop / thunder / eyes / dust / cutin
        public int yokokuLv;         // 1〜3
        public String lamp = "";     // blue / green / red / rainbow
        public boolean freeze;       // リールがいちど止まる(期待度高め)
        public boolean chance;       // チャンス目
        public boolean hot;          // 前兆に入った(最後の確定演出用。お客さんには出さない)
        public final List<Object> events = new ArrayList<>();
        public final Map<String, Object> extra = new LinkedHashMap<>();   // 台の種類ごとの追加の演出データ(スマスロ用)

        public Map<String, Object> toMap() {
            List<Object> r = new ArrayList<>();
            for (int v : reels) r.add((long) v);
            Map<String, Object> m = Json.map("reels", r, "role", role.name(), "roleLabel", roleLabel(role), "bet", bet, "charged", charged, "payout", payout, "mult", mult,
                    "modeBefore", modeBefore, "modeAfter", modeAfter, "left", (long) left, "sets", (long) sets, "bonusTotal", bonusTotal,
                    "big", big, "free", free, "label", label, "yokoku", yokoku, "yokokuLv", (long) yokokuLv, "lamp", lamp, "freeze", freeze, "chance", chance);
            m.put("events", new ArrayList<>(events));
            if (!extra.isEmpty()) m.put("x", new LinkedHashMap<>(extra));
            return m;
        }
    }

    private static Role bonusRole(String mode, Random rng) {
        double x = rng.nextDouble();
        boolean rush = "RUSH".equals(mode);
        double pr = rush ? R_REPLAY : B_REPLAY, pb = rush ? R_BELL : B_BELL, pm = rush ? R_MELON : B_MELON, pc = rush ? R_CHERRY : B_CHERRY;
        if ((x -= pr) < 0) return Role.REPLAY;
        if ((x -= pb) < 0) return Role.BELL;
        if ((x -= pm) < 0) return Role.MELON;
        if ((x -= pc) < 0) return Role.CHERRY;
        return Role.NONE;
    }

    private static Role smallRole(Random rng) {
        double x = rng.nextDouble();
        if ((x -= P_REPLAY) < 0) return Role.REPLAY;
        if ((x -= P_BELL) < 0) return Role.BELL;
        if ((x -= P_MELON) < 0) return Role.MELON;
        if ((x -= P_CHERRY) < 0) return Role.CHERRY;
        if ((x -= P_CHANCE) < 0) return Role.CHANCE;
        return Role.NONE;
    }

    private static double mult(Role r, boolean bonus) {
        switch (r) {
            case REPLAY: return bonus ? BM_REPLAY : M_REPLAY;
            case BELL: return bonus ? BM_BELL : M_BELL;
            case MELON: return bonus ? BM_MELON : M_MELON;
            case CHERRY: return bonus ? BM_CHERRY : M_CHERRY;
            default: return 0;
        }
    }

    private static String pickKind(Random rng) {
        double x = rng.nextDouble();
        return x < K_BIG ? "BIG" : x < K_BIG + K_REG ? "REG" : "RUSH";
    }

    /**
     * 1ゲーム回す。bet は通常時にかかる賭け金(ボーナス中は台に記録した賭け金で、チップは減らない)。
     * pct は払い戻し係数(100=標準)。台の状態を書き換えるので、呼び出し側が保存する。
     */
    /** 設定1〜6ごとの理論還元率(%)の、プログラムが持つ基準値(長く回して測った平均)。管理画面の「還元率」はこれに対する比で払い戻しを調整する。 */
    public static final double[] BASE_RTP = {93.0, 96.0, 98.9, 104.2, 108.8, 114.3};

    /** 管理画面の設定(casino.slot.rtpN / casino.smart.rtpN)が基準値と同じなら 1.0。 */
    public static double rtpScale(boolean smart, int s0) {
        int i = Math.max(0, Math.min(5, s0));
        double base = smart ? SmartSlot.BASE_RTP[i] : BASE_RTP[i];
        double t = TradeSettings.get("casino." + (smart ? "smart" : "slot") + ".rtp" + (i + 1));
        return base <= 0 || t <= 0 ? 1.0 : t / base;
    }

    public static Result spin(Machine m, Random rng, long bet, double pct) {
        if (m instanceof SmartSlot.Machine) return SmartSlot.spin((SmartSlot.Machine) m, rng, bet, pct);
        if (m.ov("payPct", 0) > 0) pct = m.ov("payPct", 0);
        Result r = new Result();
        int s = clampSetting(m.setting) - 1;
        pct *= rtpScale(false, s);
        r.modeBefore = m.mode; r.free = m.inBonus();
        long useBet = r.free ? m.bonusBet : bet;
        r.bet = useBet; r.charged = r.free ? 0 : bet;
        m.games++; m.sumBet += r.charged;
        Role role;
        boolean align = false, premium = false;
        if (r.free) {
            role = bonusRole(m.mode, rng);
        } else {
            m.since++;
            if (m.zone > 0) m.zone--;
            if (!m.flag.isEmpty()) {
                m.flagLeft--;
                if (m.flagLeft <= 0) { role = Role.valueOf(m.flag); align = true; }
                else role = smallRole(rng);
            } else {
                role = smallRole(rng);
                double p = P_BONUS[s] * (m.zone > 0 ? ZONE_MULT : 1.0) * m.ov("bonusMul", 100) / 100.0;
                if (role == Role.CHANCE) p = Math.max(p, P_CHANCE_WIN);
                if (m.since >= m.ovI("tenjo", TENJO) || rng.nextDouble() < p) {
                    m.flag = pickKind(rng);
                    if ("REG".equals(m.flag) && rng.nextDouble() < P_PREMIUM) { m.flag = "BIG"; premium = true; }
                    else if ("BIG".equals(m.flag) && rng.nextDouble() < P_PREMIUM) premium = true;
                    m.flagLeft = "REG".equals(m.flag) ? 2 + rng.nextInt(4) : 3 + rng.nextInt(5);
                    r.hot = true;
                }
            }
        }
        r.role = role;
        r.chance = role == Role.CHANCE;
        r.reels = display(role, rng);
        m.last = r.reels.clone();
        r.mult = mult(role, r.free);
        r.payout = Math.round(useBet * r.mult * pct / 100.0);
        m.sumOut += r.payout;
        if (r.free) m.bonusTotal += r.payout;
        r.big = false;
        directions(m, r, rng, align);
        if (premium) { r.yokoku = "premium"; r.yokokuLv = 3; r.lamp = "rainbow"; r.freeze = true; r.events.add(Json.map("t", "premium")); }
        // BIG中の上乗せ(ゲーム数が増える)
        if (r.free && "BIG".equals(m.mode) && !align && (role == Role.CHERRY || role == Role.MELON || role == Role.CHANCE) && rng.nextDouble() < P_BIG_ADD) {
            int n = 3 + rng.nextInt(5);
            m.left += n;
            r.events.add(Json.map("t", "add", "n", (long) n));
        }
        if (align) startBonus(m, r, role, useBet);
        else if (r.free) advanceBonus(m, r, rng, s);
        r.modeAfter = m.mode; r.left = m.left; r.sets = m.sets; r.bonusTotal = m.bonusTotal;
        if (role == Role.BIG || role == Role.REG || role == Role.RUSH) r.label = roleLabel(role) + "!!";
        else if (r.payout > 0) r.label = roleLabel(role) + (r.free ? "" : " +" + r.payout);
        else r.label = role == Role.CHANCE ? "チャンス目…?" : "はずれ";
        return r;
    }

    private static void startBonus(Machine m, Result r, Role role, long bet) {
        m.flag = ""; m.flagLeft = 0; m.since = 0; m.zone = 0;
        m.bonusBet = bet; m.bonusTotal = 0; m.chain = 0;
        switch (role) {
            case BIG: m.mode = "BIG"; m.left = m.ovI("bigGames", BIG_GAMES); m.big++; break;
            case REG: m.mode = "REG"; m.left = m.ovI("regGames", REG_GAMES); m.reg++; break;
            default: m.mode = "RUSH"; m.left = m.ovI("rushGames", RUSH_SET_GAMES); m.sets = 1; m.rush++; m.rushSets++; break;
        }
        r.events.add(Json.map("t", "bonusStart", "kind", m.mode, "games", (long) m.left));
    }

    private static void endBonus(Machine m, Result r, String kind, int zone) {
        r.events.add(Json.map("t", "bonusEnd", "kind", kind, "total", m.bonusTotal));
        m.hist.add(0, Json.map("kind", kind, "total", m.bonusTotal, "sets", (long) m.sets));
        while (m.hist.size() > 8) m.hist.remove(m.hist.size() - 1);
        if (m.bonusTotal > m.maxChain) m.maxChain = m.bonusTotal;
        m.mode = "NORMAL"; m.left = 0; m.sets = 0; m.zone = zone; m.owner = "";
        m.bonusBet = 0; m.chain = 0;
    }

    private static void advanceBonus(Machine m, Result r, Random rng, int s) {
        m.left--;
        if (m.left > 0) return;
        switch (m.mode) {
            case "BIG": {
                boolean win = rng.nextDouble() < Math.max(0, Math.min(1, BATTLE_WIN[s] + m.ovAdd("battleAdd") / 100.0));
                r.events.add(Json.map("t", "battle", "win", win));
                if (win) { m.mode = "RUSH"; m.left = m.ovI("rushGames", RUSH_SET_GAMES); m.sets = 1; m.rush++; m.rushSets++; r.events.add(Json.map("t", "rushStart", "sets", 1L)); }
                else endBonus(m, r, "BIG", ZONE_AFTER_BONUS);
                break;
            }
            case "REG": endBonus(m, r, "REG", ZONE_AFTER_BONUS); break;
            default: {   // RUSH: セットの終わり
                boolean cont = m.sets < m.ovI("rushMax", RUSH_MAX_SETS) && rng.nextDouble() < Math.max(0, Math.min(1, RUSH_CONT[s] + m.ovAdd("rushAdd") / 100.0));
                r.events.add(Json.map("t", "rushSet", "n", (long) m.sets, "cont", cont));
                if (cont) { m.sets++; m.rushSets++; m.left = m.ovI("rushGames", RUSH_SET_GAMES); }
                else endBonus(m, r, "RUSH", ZONE_AFTER_RUSH);
                break;
            }
        }
    }

    // ---------------------------------------------------------------- 演出(予告)
    static final String[] YOKOKU = {"gallop", "thunder", "eyes", "dust", "cutin", "gate", "photo", "fanfare"};
    /** 前兆に入ったとき、一定の確率で「GOLDEN HORSE(プレミアム)」。ボーナスの種類がBIGになり、金の馬が駆け抜ける。 */
    static final double P_PREMIUM = 0.02;
    /** BIG中に、チェリー・スイカ・チャンス目で、ゲーム数が増える(上乗せ)確率と量。 */
    static final double P_BIG_ADD = 0.04;

    private static void directions(Machine m, Result r, Random rng, boolean align) {
        double pShow, pMid, pStrong;
        String lamp = "";
        boolean flagged = !m.flag.isEmpty() || align;
        if (r.free) {
            // ボーナス中は、いつも通り派手(予告は出さない。ステージの演出)
            return;
        }
        if (align) {
            r.yokoku = YOKOKU[rng.nextInt(YOKOKU.length)]; r.yokokuLv = 3; r.lamp = "rainbow"; r.freeze = true;
            return;
        }
        if (flagged) {
            int level = m.flagLeft >= 5 ? 1 : m.flagLeft >= 3 ? 2 : 3;   // ボーナスが近いほど、強い
            pShow = level == 1 ? 0.50 : level == 2 ? 0.72 : 0.92;
            pMid = level == 1 ? 0.18 : level == 2 ? 0.34 : 0.45;
            pStrong = level == 1 ? 0.04 : level == 2 ? 0.14 : 0.30;
            double x = rng.nextDouble();
            lamp = x < 0.30 ? "" : x < 0.62 ? "blue" : x < 0.84 ? "green" : x < 0.97 ? "red" : "rainbow";
            if (level == 3 && rng.nextDouble() < 0.25) r.freeze = true;
        } else {
            // ガセ(ボーナスの前兆ではない演出)。弱いものがたまに出る
            pShow = 0.07; pMid = 0.12; pStrong = 0.02;
            double x = rng.nextDouble();
            lamp = x < 0.93 ? "" : x < 0.985 ? "blue" : "green";
            if (rng.nextDouble() < 0.004) r.freeze = true;
        }
        if (r.chance && r.yokokuLv == 0) { pShow = 1.0; pMid = Math.max(pMid, 0.2); }
        if (rng.nextDouble() < pShow) {
            r.yokoku = YOKOKU[rng.nextInt(YOKOKU.length)];
            double y = rng.nextDouble();
            r.yokokuLv = y < pStrong ? 3 : y < pStrong + pMid ? 2 : 1;
        }
        r.lamp = lamp;
    }

    // ---------------------------------------------------------------- まとめて
    /** 席を立つとき: 進行中のボーナスを最後まで消化して、払い出しの合計を返す(状態は通常に戻る)。 */
    public static long autoFinish(Machine m, Random rng, double pct) {
        long total = 0;
        int guard = 0;
        while (m.inBonus() && guard++ < 5000) total += spin(m, rng, m.bonusBet, pct).payout;
        return total;
    }

    /** 試し打ちの統計: 設定 setting で games ゲーム回したときの還元率(=払い出し/賭け金)。賭け金は1。 */
    public static double simulate(int setting, long games, long seed) {
        Random rng = new Random(seed);
        Machine m = new Machine(); m.setting = setting;
        long in = 0, out = 0;
        for (long i = 0; i < games; i++) {
            Result r = spin(m, rng, 100, 100);
            in += r.charged; out += r.payout;
        }
        return out / (double) Math.max(1, in);
    }
}
