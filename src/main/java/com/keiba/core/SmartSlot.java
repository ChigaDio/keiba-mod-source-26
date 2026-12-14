package com.keiba.core;

import java.util.*;

/**
 * ハイランク(3階)のスロット「NEON ZERO」。ふつうのスロット({@link Slot})とは別の遊び方のスマスロ風の台。
 * お金やチップの出し入れはしない(Babel が行う)。乱数は呼び出し側から渡す。
 *
 * ■ 流れ
 *   通常時 → (前兆 1〜3G) → チャンスゾーン「GATE DRIVE」8G → AT「ZERO RUSH」 → 継続バトル → ZERO OVER(超高継続)
 *   ・通常時は、役(弱/強チェリー・弱/強スイカ・チャンス目)で、隠れた「モード」(通常→チャンス→天国→超天国)が上がり、チャンスゾーンに入りやすくなる。
 *   ・天井(888G)で AT 直行。
 *   ・チャンスゾーンは8G。役でATを抽選する。賭け金はかかる。
 *   ・AT は、ゲーム数のあいだ賭け金がかからず、役で払い出す。役で「上乗せ」(ゲーム数が増える)、「OVERDRIVE」(上乗せ特化)、「ゼロチャージ」(+100G)。
 *     ゲーム数が尽きると「継続バトル」。勝てば 30G を足してループ。連続で勝ち続けると「ZERO OVER」(10Gを1セット、継続率が高い)に入る。
 *   ・ごくまれに「BLACKOUT」(リールが止まって AT 確定)・「JACKPOT」(払い出しが跳ね上がって ZERO OVER 直行)。
 *   ・設定 1〜6 で、チャンスゾーンの入りやすさ・AT 当選率・継続率・上乗せが変わる(お客さんには見えない)。
 *
 * ■ 出目(中段のみ有効)
 *   役を先に抽選し、役に合う出目を選んで止める。ゼロ7×3=AT確定、王冠×3=ZERO OVER 直行。
 */
public final class SmartSlot {
    private SmartSlot() {}

    public static final int Z7 = 0, CROWN = 1, BELL = 2, MELON = 3, CHERRY = 4, REPLAY = 5, BLANK = 6;
    public static final String[] SYM = {"Z7", "CROWN", "BELL", "MELON", "CHERRY", "REPLAY", "BLANK"};
    public static final String[] SYM_LABEL = {"ゼロ7", "王冠", "ベル", "スイカ", "チェリー", "リプレイ", "ブランク"};
    public static final int STRIP_LEN = 21;
    private static final int[] COUNTS = {2, 2, 5, 3, 3, 4, 2};
    public static final int[][] STRIPS = buildStrips();

    private static int[][] buildStrips() {
        int[][] s = new int[3][];
        for (int r = 0; r < 3; r++) {
            Random g = new Random(9101 + 53 * r);
            int[] best = null;
            for (int tries = 0; tries < 5000 && best == null; tries++) {
                List<Integer> l = new ArrayList<>();
                for (int sym = 0; sym < COUNTS.length; sym++) for (int k = 0; k < COUNTS[sym]; k++) l.add(sym);
                Collections.shuffle(l, g);
                boolean ok = true;
                for (int i = 0; i < l.size(); i++) if (l.get(i).equals(l.get((i + 1) % l.size()))) { ok = false; break; }
                if (ok) { best = new int[l.size()]; for (int i = 0; i < best.length; i++) best[i] = l.get(i); }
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

    // ---------------------------------------------------------------- 役
    public static final String[] ROLES = {"REPLAY", "BELL", "MELON_W", "MELON_S", "CHERRY_W", "CHERRY_S", "CHANCE"};
    public static final String[] ROLE_LABEL = {"リプレイ", "ベル", "弱スイカ", "強スイカ", "弱チェリー", "強チェリー", "チャンス目"};
    private static final int NR = ROLES.length;

    public static String roleLabel(String role) {
        for (int i = 0; i < NR; i++) if (ROLES[i].equals(role)) return ROLE_LABEL[i];
        if ("Z7".equals(role)) return "ゼロ7揃い";
        if ("CROWN".equals(role)) return "王冠揃い";
        return "はずれ";
    }

    /** 3つのリールの中段から、役を決める。 */
    public static String evaluate(int a, int b, int c) {
        if (a == b && b == c) {
            switch (a) {
                case Z7: return "Z7";
                case CROWN: return "CROWN";
                case BELL: return "BELL";
                case MELON: return "MELON_S";
                case REPLAY: return "REPLAY";
                case CHERRY: return "CHERRY_S";
                default: return "NONE";
            }
        }
        if (a == CHERRY && b == CHERRY) return "CHERRY_S";
        if (a == CHERRY) return "CHERRY_W";
        if (a == MELON && c == MELON) return "MELON_W";
        if (a == BELL && c == BELL && (b == MELON || b == CROWN)) return "CHANCE";
        return "NONE";
    }

    private static int pickIndex(Random rng, int reel, int sym) {
        int n = 0;
        for (int v : STRIPS[reel]) if (v == sym) n++;
        int k = rng.nextInt(n);
        for (int i = 0; i < STRIP_LEN; i++) if (STRIPS[reel][i] == sym && k-- == 0) return i;
        return 0;
    }

    /** 役に合う出目(各リールの中段のコマの番号)。 */
    public static int[] display(String role, Random rng) {
        int[] idx = new int[3];
        int sym = -1;
        switch (role) {
            case "REPLAY": sym = REPLAY; break;
            case "BELL": sym = BELL; break;
            case "MELON_S": sym = MELON; break;
            case "Z7": sym = Z7; break;
            case "CROWN": sym = CROWN; break;
            default: break;
        }
        if (sym >= 0) { for (int r = 0; r < 3; r++) idx[r] = pickIndex(rng, r, sym); return idx; }
        if ("CHANCE".equals(role)) {
            boolean f = rng.nextBoolean();
            idx[0] = pickIndex(rng, 0, BELL); idx[1] = pickIndex(rng, 1, f ? MELON : CROWN); idx[2] = pickIndex(rng, 2, BELL);
            return idx;
        }
        for (int tries = 0; tries < 800; tries++) {
            for (int r = 0; r < 3; r++) idx[r] = rng.nextInt(STRIP_LEN);
            if ("MELON_W".equals(role)) { idx[0] = pickIndex(rng, 0, MELON); idx[2] = pickIndex(rng, 2, MELON); }
            else if ("CHERRY_W".equals(role)) idx[0] = pickIndex(rng, 0, CHERRY);
            else if ("CHERRY_S".equals(role)) { idx[0] = pickIndex(rng, 0, CHERRY); idx[1] = pickIndex(rng, 1, CHERRY); }
            if (evaluate(STRIPS[0][idx[0]], STRIPS[1][idx[1]], STRIPS[2][idx[2]]).equals(role)) return idx;
        }
        idx[0] = pickIndex(rng, 0, BLANK); idx[1] = pickIndex(rng, 1, Z7); idx[2] = pickIndex(rng, 2, CROWN);
        return idx;
    }

    // ---------------------------------------------------------------- 数字
    /** 役の確率: 通常 / チャンスゾーン / AT / ZERO OVER(残りがはずれ)。順は ROLES。 */
    static final double[] P_NORMAL = {0.135, 0.115, 0.020, 0.008, 0.035, 0.010, 0.006};
    static final double[] P_CZ = {0.120, 0.180, 0.030, 0.012, 0.040, 0.012, 0.008};
    static final double[] P_AT = {0.100, 0.500, 0.030, 0.015, 0.040, 0.015, 0.010};
    static final double[] P_ZERO = {0.080, 0.620, 0.030, 0.020, 0.040, 0.020, 0.010};
    /** 払い出し(賭け金の倍率)。 */
    static final double[] M_NORMAL = {1.0, 2.4, 2.0, 5.0, 1.0, 3.0, 1.0};
    static final double[] M_AT = {1.0, 1.3, 2.0, 5.0, 1.5, 3.0, 4.0};
    static final double[] M_ZERO = {1.0, 1.6, 2.0, 6.0, 2.0, 4.0, 5.0};
    /** 通常時: 役でチャンスゾーンの前兆に入る確率(はずれ・Z7・王冠は別)。 */
    static final double[] CZ_TRIG = {0.0011, 0.0003, 0.028, 0.165, 0.023, 0.155, 0.300};
    static final double CZ_TRIG_NONE = 0.0006;
    static final double[] MODE_MUL = {1.0, 1.6, 3.0, 6.0};
    /** 設定1〜6。 */
    public static final double[] CZ_MUL = {0.94, 0.97, 1.0, 1.05, 1.10, 1.16};
    public static final double[] CONT = {0.43, 0.44, 0.45, 0.47, 0.49, 0.51};
    public static final double[] ZERO_CONT = {0.70, 0.705, 0.71, 0.715, 0.72, 0.725};
    public static final int[] AT_START = {35, 36, 37, 39, 41, 43};
    public static final double[] ADD_MUL = {0.97, 0.985, 1.0, 1.03, 1.06, 1.10};
    /** チャンスゾーン: 役ごとにATに入る確率。 */
    static final double[] CZ_WIN = {0.010, 0.040, 0.400, 1.0, 0.300, 1.0, 1.0};
    static final double CZ_WIN_NONE = 0.015;
    /** AT: 役ごとの上乗せ(確率・最小・幅)。 */
    static final double[] ADD_P = {0.002, 0.004, 0.08, 0.25, 0.08, 0.30, 0.50};
    static final int[] ADD_MIN = {3, 3, 5, 10, 3, 5, 15};
    static final int[] ADD_RANGE = {1, 1, 3, 11, 5, 10, 26};
    public static final int CZ_GAMES = 8, AT_RENEW = 20, ZERO_SET_GAMES = 10, ZERO_MAX_SETS = 20, ZERO_LOOP = 5, TENJO = 888;
    static final double P_BLACKOUT = 1 / 2000.0, P_JACKPOT = 1 / 10000.0, P_CHARGE = 0.0005, P_OD_IN = 0.25, P_OD_RANDOM = 0.004;
    static final int OD_GAMES = 8, JACKPOT_X = 30;

    // ---------------------------------------------------------------- 台
    public static final class Machine extends Slot.Machine {
        public int hm;          // 隠れたモード 0=通常 1=チャンス 2=天国 3=超天国
        public int loop;        // ATの継続バトルに連続で勝った数
        public int od;          // OVERDRIVE の残りゲーム数
        public long cz, at, zero, jackpots, blackouts, atGames, maxAddGames;
        public int pts;         // チャンスゾーンの獲得ポイント(見た目用)
        @Override public boolean inBonus() { return "AT".equals(mode) || "ZERO".equals(mode); }
        @Override public boolean smart() { return true; }

        @Override public Map<String, Object> toMap() {
            Map<String, Object> m = super.toMap();
            m.put("smart", true); m.put("hm", (long) hm); m.put("loop", (long) loop); m.put("od", (long) od);
            m.put("cz", cz); m.put("at", at); m.put("zero", zero); m.put("jackpots", jackpots); m.put("blackouts", blackouts); m.put("atGames", atGames); m.put("maxAddGames", maxAddGames);
            m.put("pts", (long) pts);
            return m;
        }

        public static Machine fromMap(Map<String, Object> m, int defaultSetting) {
            Machine x = new Machine();
            Slot.Machine.fill(x, m, defaultSetting);
            if (m == null) return x;
            x.hm = Json.i(m, "hm", 0); x.loop = Json.i(m, "loop", 0); x.od = Json.i(m, "od", 0); x.pts = Json.i(m, "pts", 0);
            x.cz = Json.l(m, "cz", 0); x.at = Json.l(m, "at", 0); x.zero = Json.l(m, "zero", 0); x.jackpots = Json.l(m, "jackpots", 0); x.blackouts = Json.l(m, "blackouts", 0);
            x.atGames = Json.l(m, "atGames", 0); x.maxAddGames = Json.l(m, "maxAddGames", 0);
            if (!"NORMAL".equals(x.mode) && !"CZ".equals(x.mode) && !"AT".equals(x.mode) && !"ZERO".equals(x.mode)) x.mode = "NORMAL";
            return x;
        }

        @Override public Map<String, Object> publicInfo() {
            return Json.map("smart", true, "since", (long) since, "cz", cz, "at", at, "zero", zero, "games", games, "mode", mode, "left", (long) left, "loop", (long) loop,
                    "sets", (long) sets, "bonusTotal", bonusTotal, "maxChain", maxChain, "diff", sumOut - sumBet, "od", (long) od, "jackpots", jackpots,
                    "hist", new ArrayList<>(hist), "today", todayGames(), "todayDiff", todayDiff(), "prev", prevG, "prevDiff", prevD, "maxOut", maxOut);
        }
    }

    private static String lottery(double[] p, Random rng) {
        double x = rng.nextDouble();
        for (int i = 0; i < NR; i++) if ((x -= p[i]) < 0) return ROLES[i];
        return "NONE";
    }

    private static int idx(String role) { for (int i = 0; i < NR; i++) if (ROLES[i].equals(role)) return i; return -1; }

    private static Slot.Role baseRole(String role) {
        switch (role) {
            case "REPLAY": return Slot.Role.REPLAY;
            case "BELL": return Slot.Role.BELL;
            case "MELON_W": case "MELON_S": return Slot.Role.MELON;
            case "CHERRY_W": case "CHERRY_S": return Slot.Role.CHERRY;
            case "CHANCE": return Slot.Role.CHANCE;
            case "Z7": return Slot.Role.BIG;
            case "CROWN": return Slot.Role.RUSH;
            default: return Slot.Role.NONE;
        }
    }

    private static double mult(String role, String mode) {
        int i = idx(role);
        if (i < 0) return 0;
        if ("AT".equals(mode)) return M_AT[i];
        if ("ZERO".equals(mode)) return M_ZERO[i];
        return M_NORMAL[i];
    }

    // ---------------------------------------------------------------- 1ゲーム
    public static final double[] BASE_RTP = {91.2, 94.2, 96.6, 104.3, 110.5, 119.2};

    public static Slot.Result spin(Machine m, Random rng, long bet, double pct) {
        if (m.ov("payPct", 0) > 0) pct = m.ov("payPct", 0);
        Slot.Result r = new Slot.Result();
        int s = Slot.clampSetting(m.setting) - 1;
        pct *= Slot.rtpScale(true, s);
        r.modeBefore = m.mode; r.free = m.inBonus();
        long useBet = r.free ? m.bonusBet : bet;
        r.bet = useBet; r.charged = r.free ? 0 : bet;
        m.games++; m.sumBet += r.charged;
        String role = "NONE";
        String startKind = "";   // 今回のゲームで始まる: CZ(前兆あけ) / AT / ATD(直行) / ZERO / JACKPOT / BLACKOUT
        long extraPay = 0;
        String x = "";           // r.extra の簡易メモ
        int addG = 0; String addSrc = "";
        boolean czHit = false;
        double cz = CZ_MUL[s] * m.ov("czMul", 100) / 100.0;
        double bm = m.ov("bonusMul", 100) / 100.0;

        switch (m.mode) {
            case "AT": case "ZERO": {
                role = lottery("AT".equals(m.mode) ? P_AT : P_ZERO, rng);
                break;
            }
            case "CZ": {
                role = lottery(P_CZ, rng);
                break;
            }
            default: {
                m.since++;
                if (m.zone > 0) m.zone--;
                if (m.flag.isEmpty()) {
                    role = lottery(P_NORMAL, rng);
                    // 超レア: BLACKOUT / JACKPOT
                    double u = rng.nextDouble();
                    if (u < P_JACKPOT * bm) { role = "CROWN"; startKind = "JACKPOT"; }
                    else if (u < (P_JACKPOT + P_BLACKOUT) * bm) { role = "Z7"; startKind = "BLACKOUT"; }
                    else if (m.since >= m.ovI("tenjo", TENJO)) { role = "Z7"; startKind = "ATD"; }
                    else {
                        int i = idx(role);
                        double p = (i >= 0 ? CZ_TRIG[i] : CZ_TRIG_NONE) * MODE_MUL[m.hm] * cz * bm;
                        if (rng.nextDouble() < p) { m.flag = "CZ"; m.flagLeft = 1 + rng.nextInt(3); r.hot = true; }
                        // 隠れたモードの移行
                        if (i >= 0 && i >= 2) { double up = i == 3 || i == 5 || i == 6 ? 0.20 : 0.04; if (m.hm < 3 && rng.nextDouble() < up) m.hm++; }
                        else if (m.hm > 0 && rng.nextInt(24) == 0) m.hm--;
                    }
                } else {
                    m.flagLeft--;
                    role = lottery(P_NORMAL, rng);
                    if (m.flagLeft <= 0) { startKind = "CZ"; }
                }
                break;
            }
        }
        r.chance = "CHANCE".equals(role);

        // ---- 出目と払い出し
        int ri = idx(role);
        String mode = m.mode;
        if (!startKind.isEmpty() && !"CZ".equals(startKind) && !"CZWIN".equals(startKind)) mode = "NORMAL";
        double mu = mult(role, mode);
        if ("CZ".equals(m.mode) || "NORMAL".equals(m.mode)) mu = ri >= 0 ? M_NORMAL[ri] : 0;
        if (startKind.equals("JACKPOT")) { mu = 0; extraPay = Math.round(useBet * m.ov("jackpotX", JACKPOT_X)); }
        if (startKind.equals("BLACKOUT") || startKind.equals("ATD")) mu = 0;
        r.reels = display(role, rng);
        m.last = r.reels.clone();
        r.mult = mu;
        r.payout = Math.round(useBet * mu * pct / 100.0) + Math.round(extraPay * pct / 100.0);
        m.sumOut += r.payout;
        if (r.free) m.bonusTotal += r.payout;
        r.big = false;

        // ---- 状態の進行
        switch (m.mode) {
            case "CZ": {
                m.left--;
                double w = ri >= 0 ? CZ_WIN[ri] : CZ_WIN_NONE;
                czHit = rng.nextDouble() < Math.min(1.0, w * cz * bm);
                if (czHit) { startKind = "CZWIN"; }
                else if (m.left <= 0) {
                    r.events.add(Json.map("t", "czEnd", "win", false));
                    m.mode = "NORMAL"; m.left = 0; m.pts = 0;
                    if (m.hm < 2 && rng.nextInt(4) == 0) m.hm++;
                } else if (ri >= 2) m.pts++;
                break;
            }
            case "AT": {
                m.left--;
                // 上乗せ
                if (ri >= 0 && rng.nextDouble() < Math.min(1.0, ADD_P[ri] * (m.od > 0 ? 2.5 : 1.0))) {
                    double mul = ADD_MUL[s] * m.ov("addMul", 100) / 100.0 * (m.od > 0 ? 1.5 : 1.0);
                    addG = (int) Math.round((ADD_MIN[ri] + rng.nextInt(ADD_RANGE[ri])) * mul);
                    addSrc = role;
                }
                if (rng.nextDouble() < P_CHARGE * m.ov("addMul", 100) / 100.0) { addG += 100; addSrc = "CHARGE"; }
                if (m.od > 0) m.od--;
                else if ((role.equals("CHANCE") || role.equals("MELON_S")) && rng.nextDouble() < P_OD_IN || rng.nextDouble() < P_OD_RANDOM) { m.od = OD_GAMES; r.events.add(Json.map("t", "overdrive", "games", (long) OD_GAMES)); }
                if (addG > 0) {
                    m.left += addG; m.atGames += addG; if (addG > m.maxAddGames) m.maxAddGames = addG;
                    r.events.add(Json.map("t", "add", "n", (long) addG, "src", addSrc, "left", (long) m.left));
                }
                if (m.left <= 0) {
                    double win = Math.max(0, Math.min(1, CONT[s] + m.ovAdd("contAdd") / 100.0));
                    boolean ok = rng.nextDouble() < win;
                    r.events.add(Json.map("t", "atJudge", "win", ok, "loop", (long) (m.loop + (ok ? 1 : 0))));
                    if (ok) {
                        m.loop++;
                        int zl = m.ovI("zeroLoop", ZERO_LOOP);
                        if (m.loop >= zl) { m.mode = "ZERO"; m.left = ZERO_SET_GAMES; m.sets = 1; m.zero++; m.od = 0;
                            r.events.add(Json.map("t", "zeroStart", "loop", (long) m.loop)); }
                        else { m.left = AT_RENEW + 3 * Math.min(m.loop, 4); m.atGames += m.left; }
                    } else end(m, r, "AT", 12);
                }
                break;
            }
            case "ZERO": {
                m.left--;
                if (m.left <= 0) {
                    boolean ok = m.sets < ZERO_MAX_SETS && rng.nextDouble() < Math.max(0, Math.min(1, ZERO_CONT[s] + m.ovAdd("contAdd") / 100.0));
                    r.events.add(Json.map("t", "zeroSet", "n", (long) m.sets, "cont", ok));
                    if (ok) { m.sets++; m.left = ZERO_SET_GAMES; } else end(m, r, "ZERO", 14);
                }
                break;
            }
            default: break;
        }

        // ---- 始まる
        if ("CZ".equals(startKind) && "NORMAL".equals(r.modeBefore)) {
            m.flag = ""; m.flagLeft = 0; m.mode = "CZ"; m.left = CZ_GAMES; m.pts = 0; m.cz++;
            r.events.add(Json.map("t", "czStart", "games", (long) CZ_GAMES));
        } else if (!startKind.isEmpty() && !"CZ".equals(startKind) && !"CZWIN".equals(startKind)) {
            boolean zero = "JACKPOT".equals(startKind);
            m.flag = ""; m.flagLeft = 0; m.since = 0; m.zone = 0; m.hm = 0;
            m.bonusBet = useBet; m.bonusTotal = 0; m.chain = 0; m.loop = 0; m.od = 0; m.pts = 0;
            if (zero) { m.mode = "ZERO"; m.left = ZERO_SET_GAMES; m.sets = 1; m.zero++; m.jackpots++; }
            else {
                m.mode = "AT"; m.sets = 0; m.at++; m.rush++;
                int g = m.ovI("atGames", AT_START[s]);
                if ("BLACKOUT".equals(startKind)) g += 20;
                m.left = g; m.atGames = g;
                if ("BLACKOUT".equals(startKind)) m.blackouts++;
            }
            if ("BLACKOUT".equals(startKind)) r.freeze = true;
            r.events.add(Json.map("t", "bonusStart", "kind", m.mode, "games", (long) m.left, "from", startKind));
            if ("JACKPOT".equals(startKind)) r.events.add(Json.map("t", "jackpot", "payout", r.payout));
            if ("BLACKOUT".equals(startKind)) r.events.add(Json.map("t", "blackout"));
        } else if ("CZWIN".equals(startKind)) {   // チャンスゾーンから
            m.flag = ""; m.flagLeft = 0; m.since = 0; m.zone = 0; m.hm = 0;
            m.bonusBet = bet; m.bonusTotal = 0; m.chain = 0; m.loop = 0; m.od = 0; m.pts = 0;
            m.mode = "AT"; m.sets = 0; m.at++; m.rush++;
            int g = m.ovI("atGames", AT_START[s]);
            m.left = g; m.atGames = g;
            r.events.add(Json.map("t", "czEnd", "win", true));
            r.events.add(Json.map("t", "bonusStart", "kind", "AT", "games", (long) m.left, "from", "CZ"));
        }

        r.role = baseRole(role);
        if (r.events.stream().anyMatch(e -> e instanceof Map && "bonusStart".equals(((Map<?, ?>) e).get("t")))) r.role = "ZERO".equals(m.mode) ? Slot.Role.RUSH : Slot.Role.BIG;
        r.modeAfter = m.mode; r.left = m.left; r.sets = m.sets; r.bonusTotal = m.bonusTotal;
        directions(m, r, rng, role, startKind, czHit, addG);
        r.extra.put("sRole", role); r.extra.put("loop", (long) m.loop); r.extra.put("od", (long) m.od); r.extra.put("pts", (long) m.pts);
        r.extra.put("hit", czHit); r.extra.put("add", (long) addG); r.extra.put("addSrc", addSrc);
        if ("AT".equals(r.modeBefore) && role.equals("BELL")) r.extra.put("navi", (long) rng.nextInt(6));
        if (!startKind.isEmpty()) r.extra.put("start", startKind);
        if (startKind.isEmpty() && "CZ".equals(m.mode) && !"CZ".equals(r.modeBefore)) r.extra.put("start", "CZ");
        // ラベル
        boolean started = r.events.stream().anyMatch(e -> e instanceof Map && "bonusStart".equals(((Map<?, ?>) e).get("t")));
        if (started) r.label = "ZERO".equals(m.mode) ? "ZERO OVER!!" : "ZERO RUSH!!";
        else if (r.payout > 0) r.label = roleLabel(role) + (r.free ? "" : " +" + r.payout);
        else r.label = r.chance ? "チャンス目…?" : "はずれ";
        return r;
    }

    private static void end(Machine m, Slot.Result r, String kind, int zone) {
        r.events.add(Json.map("t", "bonusEnd", "kind", kind, "total", m.bonusTotal, "loop", (long) m.loop));
        m.hist.add(0, Json.map("kind", kind, "total", m.bonusTotal, "sets", (long) (m.loop + (m.sets > 0 ? m.sets : 0))));
        while (m.hist.size() > 8) m.hist.remove(m.hist.size() - 1);
        if (m.bonusTotal > m.maxChain) m.maxChain = m.bonusTotal;
        m.mode = "NORMAL"; m.left = 0; m.sets = 0; m.zone = zone; m.owner = ""; m.bonusBet = 0; m.chain = 0; m.loop = 0; m.od = 0;
        m.hm = 1 + (zone >= 14 ? 1 : 0) + (m.setting >= 4 && new Random(m.games).nextInt(3) == 0 ? 1 : 0);
        if (m.hm > 3) m.hm = 3;
    }

    // ---------------------------------------------------------------- 演出
    static final String[] YOKOKU = {"beam", "glitch", "scan", "hex", "cutin"};

    private static void directions(Machine m, Slot.Result r, Random rng, String role, String startKind, boolean czHit, int addG) {
        if (r.free) {
            // AT・ZERO OVER 中は、ゲームごとに派手さがある
            r.lamp = addG > 0 ? "gold" : m.od > 0 ? "red" : "blue";
            if (addG >= 30) r.yokokuLv = 3; else if (addG > 0) r.yokokuLv = 2;
            if (addG > 0) r.yokoku = YOKOKU[rng.nextInt(YOKOKU.length)];
            return;
        }
        if (!startKind.isEmpty() && !"CZ".equals(startKind) && !"CZWIN".equals(startKind)) {   // 直行
            r.yokoku = YOKOKU[rng.nextInt(YOKOKU.length)]; r.yokokuLv = 3; r.lamp = "rainbow"; r.freeze = true;
            return;
        }
        if ("CZ".equals(startKind) || czHit) {
            r.yokoku = YOKOKU[rng.nextInt(YOKOKU.length)]; r.yokokuLv = 3; r.lamp = czHit ? "rainbow" : "gold"; r.freeze = czHit && rng.nextInt(3) == 0;
            return;
        }
        double pShow, pMid, pStrong; String lamp;
        boolean inCz = "CZ".equals(m.mode);
        if (!m.flag.isEmpty() || inCz) {
            int level = inCz ? (m.left <= 2 ? 3 : 2) : (m.flagLeft >= 3 ? 1 : m.flagLeft == 2 ? 2 : 3);
            pShow = level == 1 ? 0.50 : level == 2 ? 0.72 : 0.92;
            pMid = level == 1 ? 0.18 : level == 2 ? 0.34 : 0.45;
            pStrong = level == 1 ? 0.04 : level == 2 ? 0.14 : 0.30;
            double x = rng.nextDouble();
            lamp = x < 0.30 ? "white" : x < 0.62 ? "blue" : x < 0.84 ? "green" : x < 0.97 ? "red" : "gold";
        } else {
            pShow = 0.07; pMid = 0.12; pStrong = 0.02;
            double x = rng.nextDouble();
            lamp = x < 0.93 ? "white" : x < 0.985 ? "blue" : "green";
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
    /** 試し打ち: 設定 setting で games ゲーム(賭け金100)回したときの還元率と、ATに入った回数。 */
    public static double[] simulate(int setting, long games, long seed) {
        Random rng = new Random(seed);
        Machine m = new Machine(); m.setting = setting;
        long in = 0, out = 0;
        for (long i = 0; i < games; i++) {
            Slot.Result r = spin(m, rng, 100, 100);
            in += r.charged; out += r.payout;
        }
        return new double[]{out / (double) Math.max(1, in), m.at, m.cz, m.zero, m.jackpots};
    }
}
