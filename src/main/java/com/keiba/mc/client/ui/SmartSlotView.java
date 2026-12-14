package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.*;

/**
 * ハイランク(3階)のスマスロ「NEON ZERO」の画面。ふつうのスロット(SlotView)とは別物で、黒いガラスとネオン・デジタル表示の台。
 * 結果の計算はサーバー(core.SmartSlot)。ここは「見せ方」だけ。
 *  ・絵柄はネオンのドット絵(ゼロ7・王冠・ベル・スイカ・チェリー・リプレイ)。リールは左→中→右の順に止まる。有効ラインは中段。
 *  ・上のステージ(デジタル液晶): 通常=青い遠近グリッド / チャンスゾーン=紫のゲート / AT=マトリックスの雨と7セグの残りG / ZERO OVER=金の放射。
 *  ・予告: ビーム・グリッチ・スキャン・ヘキサ・カットイン(弱→強)。台枠のLEDも予告の色(白・青・緑・赤・金・虹)。
 *  ・イベント: チャンスゾーン突入/失敗・AT告知・上乗せ・OVERDRIVE・継続バトル・ZERO OVER・BLACKOUT(暗転)・JACKPOT(コインの雨)・終了。
 * UNVERIFIED: 26.4 の実機未確認。描画は fill / text / pose().scale だけで、CasinoScreen と同じ作法。
 */
final class SmartSlotView {
    static final int CELL = 44, RW = 84, GAP = 8, REEL_TOTAL = RW * 3 + GAP * 2;
    static final int GOLD = 0xFFFFD34D, CYAN = 0xFF38D8FF, MAG = 0xFFE04AFF, WHITE = 0xFFEAF6FF, DIM = 0xFF6F86A0, GREEN = 0xFF4FE08F, RED = 0xFFFF4A5A;

    // ---- ドット絵(a/b/c/d は絵柄ごとの色)
    static final String[][] ICON = {
            {"aaaaaaaaa", "bbbbbbbaa", ".......aa", "......aa.", ".....aa..", "....aa...", "...aa....", "...aa...."},
            {"a...a...a", "aa.aaa.aa", "aaaaaaaaa", "aaaaaaaaa", "bbbbbbbbb", "acacacaca"},
            {"...aaa...", "..aaaaa..", ".aabbaaa.", ".aabaaaa.", ".aaaaaaa.", "aaaaaaaaa", "bbbbbbbbb", "...ccc..."},
            {"..aaaaa..", ".aabaaba.", "aabaabaab", "aabaabaab", "aabaabaab", "aabaabaab", ".aabaaba.", "..aaaaa.."},
            {"....b..b..", "...b....b.", "..b......b", ".cccc.cccc", "ccdcc.ccdc", "ccccc.cccc", ".ccc..ccc."},
            {"..aaaaa..", ".aa...aa.", "aa.....aa", "a.......a", "aa.....aa", ".aa..aaaa", "..aaaa.aa", "......aaa"},
            {".........", "...a.a...", ".........", ".a.....a.", ".........", "...a.a...", ".........", "........."}};
    static final int[][] PAL = {
            {0xFF2EC6FF, 0xFFD4F6FF}, {0xFFFFC83A, 0xFFFFF0A0, 0xFFE04060}, {0xFFFFB03A, 0xFFFFEDB0, 0xFFE0702A},
            {0xFF1F9A3A, 0xFF8BF07A}, {0, 0xFF2EAA4A, 0xFFFF3A5A, 0xFFFFC8D0}, {0xFF4AFFC8}, {0xFF2B3A55}};
    static final String[] SYM_NAME = {"ゼロ7", "王冠", "ベル", "スイカ", "チェリー", "リプレイ", "ブランク"};

    private static final class Phase {
        final String kind; final long s, e; final Map<String, Object> data;
        Phase(String kind, long s, long e, Map<String, Object> data) { this.kind = kind; this.s = s; this.e = e; this.data = data; }
    }

    final int[][] strips = new int[3][21];
    int[] reels = {0, 5, 10};
    Map<String, Object> info = new HashMap<>();
    boolean running;
    long t0, tEnd;
    private final long[] stopAt = new long[3];
    private String role = "NONE", sRole = "NONE", yokoku = "", lamp = "", modeBefore = "NORMAL", modeAfter = "NORMAL", label = "", startKind = "";
    private int yokokuLv, left, sets, loop, od, pts, addG, navi = -1;
    private boolean freeze, free, chance, hit;
    long payout, charged, bonusTotal, bet;
    private final List<Phase> phases = new ArrayList<>();

    SmartSlotView() {
        for (int r = 0; r < 3; r++) for (int i = 0; i < 21; i++) strips[r][i] = (i + r * 2) % 7;
    }

    // ------------------------------------------------------------------ サーバーからの受け取り
    @SuppressWarnings("unchecked")
    void load(Map<String, Object> vm) {
        List<Object> st = Json.list(vm, "strips");
        for (int r = 0; r < 3 && r < st.size(); r++) {
            Object o = st.get(r);
            if (o instanceof List) { List<Object> l = (List<Object>) o; for (int i = 0; i < 21 && i < l.size(); i++) strips[r][i] = ((Number) l.get(i)).intValue(); }
        }
        if (!running) {
            List<Object> last = Json.list(vm, "last");
            for (int i = 0; i < 3 && i < last.size(); i++) reels[i] = ((Number) last.get(i)).intValue();
        }
        Object in = vm.get("info");
        if (in instanceof Map) {
            info = (Map<String, Object>) in;
            if (!running) { modeAfter = Json.str(info, "mode", "NORMAL"); left = Json.i(info, "left", 0); sets = Json.i(info, "sets", 0); loop = Json.i(info, "loop", 0); od = Json.i(info, "od", 0); bonusTotal = Json.l(info, "bonusTotal", 0); }
        }
    }

    @SuppressWarnings("unchecked")
    void start(Map<String, Object> s, long now) {
        List<Object> r = Json.list(s, "reels");
        for (int i = 0; i < 3 && i < r.size(); i++) reels[i] = ((Number) r.get(i)).intValue();
        role = Json.str(s, "role", "NONE"); yokoku = Json.str(s, "yokoku", ""); yokokuLv = Json.i(s, "yokokuLv", 0); lamp = Json.str(s, "lamp", "");
        freeze = Json.b(s, "freeze", false); free = Json.b(s, "free", false); chance = Json.b(s, "chance", false); label = Json.str(s, "label", "");
        modeBefore = Json.str(s, "modeBefore", "NORMAL"); modeAfter = Json.str(s, "modeAfter", "NORMAL");
        left = Json.i(s, "left", 0); sets = Json.i(s, "sets", 0); bonusTotal = Json.l(s, "bonusTotal", 0);
        payout = Json.l(s, "payout", 0); charged = Json.l(s, "charged", 0); bet = Json.l(s, "bet", 0);
        Map<String, Object> x = Json.obj(s, "x");
        sRole = Json.str(x, "sRole", "NONE"); loop = Json.i(x, "loop", 0); od = Json.i(x, "od", 0); pts = Json.i(x, "pts", 0);
        hit = Json.b(x, "hit", false); addG = Json.i(x, "add", 0); navi = x.containsKey("navi") ? Json.i(x, "navi", -1) : -1; startKind = Json.str(x, "start", "");
        Object in = s.get("info");
        if (in instanceof Map) info = (Map<String, Object>) in;
        t0 = now; running = true; phases.clear();
        long fz = freeze ? 1300 : 0;
        stopAt[0] = 1200 + fz; stopAt[1] = 1800 + fz; stopAt[2] = 2400 + fz;
        long cur = stopAt[2] + 250;
        for (Object o : Json.list(s, "events")) {
            Map<String, Object> e = Json.obj0(o);
            String t = Json.str(e, "t", "");
            long d = 0; String k = "";
            switch (t) {
                case "czStart": k = "czStart"; d = 1900; break;
                case "czEnd": if (!Json.b(e, "win", false)) { k = "czFail"; d = 1300; } break;
                case "bonusStart": {
                    String from = Json.str(e, "from", "");
                    k = from.equals("BLACKOUT") ? "blackout" : from.equals("JACKPOT") ? "jackpot" : from.equals("ATD") ? "tenjo" : "at"; d = k.equals("jackpot") ? 4200 : k.equals("blackout") ? 3000 : 2700;
                    break;
                }
                case "overdrive": k = "overdrive"; d = 1600; break;
                case "add": k = "add"; d = Json.l(e, "n", 0) >= 30 ? 2100 : 1400; break;
                case "atJudge": k = "judge"; d = 4000; break;
                case "zeroStart": k = "zeroStart"; d = 3400; break;
                case "zeroSet": k = "zeroSet"; d = Json.b(e, "cont", false) ? 1700 : 1000; break;
                case "bonusEnd": k = "end"; d = 3000; break;
                default: break;
            }
            if (d > 0) { phases.add(new Phase(k, t0 + cur, t0 + cur + d, e)); cur += d; }
        }
        tEnd = t0 + cur;
    }

    boolean finished(long now) { return running && now >= tEnd; }
    void finish() { running = false; }
    long bet() { return bet; }
    boolean bonusMode() { return modeAfter.equals("AT") || modeAfter.equals("ZERO"); }

    // ------------------------------------------------------------------ 描画の部品
    private static int alpha(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF); }

    private static int lerp(int a, int b, double k) {
        k = Math.max(0, Math.min(1, k));
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * k), gg = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * k), bb = (int) ((a & 255) + ((b & 255) - (a & 255)) * k);
        return 0xFF000000 | (r << 16) | (gg << 8) | bb;
    }

    private static double rnd(long seed) {
        long x = seed * 0x9E3779B97F4A7C15L; x ^= x >>> 29; x *= 0xBF58476D1CE4E5B9L; x ^= x >>> 32;
        return ((x >>> 11) & 0xFFFFFFL) / (double) 0x1000000L;
    }

    private static int rainbow(long t) {
        int[] cs = {0xFFFF4A4A, 0xFFFFD34D, 0xFF4AFF7A, 0xFF4AB8FF, 0xFFD04AFF};
        return cs[(int) ((t / 90) % 5)];
    }

    /** 光る文字(ネオン)。 */
    private void glow(CasinoScreen h, GuiGraphicsExtractor g, String s, int cx, int y, float sc, int color) {
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        int w = h.tWidth(s);
        int x = Math.round((cx - w * sc / 2f) / sc), yy = Math.round(y / sc);
        int halo = alpha(color, 70);
        g.text(h.fontOf(), s, x - 1, yy, halo, false); g.text(h.fontOf(), s, x + 1, yy, halo, false);
        g.text(h.fontOf(), s, x, yy - 1, halo, false); g.text(h.fontOf(), s, x, yy + 1, halo, false);
        g.text(h.fontOf(), s, x, yy, lerp(color, 0xFFFFFFFF, 0.35), false);
        g.pose().popMatrix();
    }

    private void small(CasinoScreen h, GuiGraphicsExtractor g, String s, int x, int y, int c) { h.tText(g, s, x, y, c); }

    // 7セグ
    private static final String[] SEG = {"abcdef", "bc", "abdeg", "abcdg", "bcfg", "acdfg", "acdefg", "abc", "abcdefg", "abcdfg"};

    private static void seg(GuiGraphicsExtractor g, int d, int x, int y, int w, int h, int c) {
        int t = Math.max(2, h / 9), mid = y + h / 2 - t / 2;
        String s = SEG[Math.max(0, Math.min(9, d))];
        int off = alpha(c, 28);
        for (char ch = 'a'; ch <= 'g'; ch++) {
            boolean on = s.indexOf(ch) >= 0;
            int cc = on ? c : off;
            switch (ch) {
                case 'a': g.fill(x + t, y, x + w - t, y + t, cc); break;
                case 'b': g.fill(x + w - t, y + t, x + w, mid, cc); break;
                case 'c': g.fill(x + w - t, mid + t, x + w, y + h - t, cc); break;
                case 'd': g.fill(x + t, y + h - t, x + w - t, y + h, cc); break;
                case 'e': g.fill(x, mid + t, x + t, y + h - t, cc); break;
                case 'f': g.fill(x, y + t, x + t, mid, cc); break;
                default: g.fill(x + t, mid, x + w - t, mid + t, cc);
            }
        }
    }

    /** 数字を7セグで描く(右寄せで cx を中心)。 */
    private static void digits(GuiGraphicsExtractor g, long v, int cx, int y, int w, int h, int c, int minDigits) {
        String s = String.valueOf(Math.max(0, v));
        while (s.length() < minDigits) s = "0" + s;
        int gap = Math.max(2, w / 4), total = s.length() * w + (s.length() - 1) * gap;
        int x = cx - total / 2;
        for (int i = 0; i < s.length(); i++) { seg(g, s.charAt(i) - '0', x, y, w, h, c); x += w + gap; }
    }

    static void icon(GuiGraphicsExtractor g, int sym, int cx, int top, int s, int clip1, int clip2) {
        String[] rows = ICON[sym];
        int[] pal = PAL[sym];
        int w = rows[0].length();
        int x0 = cx - w * s / 2;
        for (int ry = 0; ry < rows.length; ry++) {
            int y0 = top + ry * s, y1 = y0 + s;
            if (y1 <= clip1 || y0 >= clip2) continue;
            y0 = Math.max(y0, clip1); y1 = Math.min(y1, clip2);
            String row = rows[ry];
            for (int i = 0; i < row.length(); i++) {
                char c = row.charAt(i);
                if (c == '.') continue;
                int idx = c - 'a';
                int col = idx < pal.length ? pal[idx] : pal[0];
                if (col == 0) col = pal[1];
                g.fill(x0 + i * s, y0, x0 + (i + 1) * s, y1, col);
            }
        }
    }

    private void burst(GuiGraphicsExtractor g, int cx, int cy, double age, int color, int n, int rad) {
        if (age < 0 || age > 1) return;
        double r = rad * (1 - Math.pow(1 - age, 2));
        int sz = age < 0.6 ? 3 : 2;
        int c = alpha(color, (int) (255 * (1 - age * age)));
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            int px = cx + (int) (Math.cos(a) * r), py = cy + (int) (Math.sin(a) * r + age * age * 8);
            g.fill(px, py, px + sz, py + sz, c);
        }
    }

    // ------------------------------------------------------------------ ステージ
    private String stageMode(long t) {
        if (!running) return modeAfter;
        return t - t0 < stopAt[2] + 250 ? modeBefore : modeAfter;
    }

    private void background(GuiGraphicsExtractor g, int x, int y, int w, int h, long t, String mode, boolean fast) {
        int top, bot;
        switch (mode) {
            case "CZ": top = 0xFF12041F; bot = 0xFF4A0F6E; break;
            case "AT": top = 0xFF00131C; bot = 0xFF04364A; break;
            case "ZERO": top = 0xFF1C1000; bot = 0xFF6E4A06; break;
            default: top = 0xFF05080F; bot = 0xFF0B1B33; break;
        }
        for (int i = 0; i < h; i += 3) g.fill(x, y + i, x + w, y + Math.min(h, i + 3), lerp(top, bot, i / (double) h));
        switch (mode) {
            case "AT": {   // マトリックスの雨
                for (int c = 0; c < w / 9; c++) {
                    double sp = 0.05 + rnd(c * 7) * 0.09;
                    int len = 3 + (int) (rnd(c * 11) * 6);
                    long head = (long) (t * sp + rnd(c * 3) * 400) % (h / 7 + len + 4);
                    for (int k = 0; k < len; k++) {
                        int yy = (int) (head - k) * 7;
                        if (yy < 0 || yy >= h) continue;
                        g.fill(x + c * 9 + 2, y + yy, x + c * 9 + 6, y + yy + 5, alpha(k == 0 ? 0xFFD8FFFF : 0xFF18C8E8, k == 0 ? 220 : 110 - k * 14));
                    }
                }
                break;
            }
            case "ZERO": {   // 金の放射
                int cx = x + w / 2, cy = y + h / 2;
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8 + t / 900.0;
                    for (int rr = 12; rr < w / 2; rr += 6) {
                        int px = cx + (int) (Math.cos(a) * rr * 1.6), py = cy + (int) (Math.sin(a) * rr * 0.55);
                        if (px < x || px >= x + w - 3 || py < y || py >= y + h - 3) continue;
                        g.fill(px, py, px + 3, py + 3, alpha(i % 2 == 0 ? 0xFFFFD34D : 0xFFFF8A2A, 110 - rr / 2));
                    }
                }
                break;
            }
            case "CZ": {   // 紫のゲート
                int cx = x + w / 2;
                for (int i = 0; i < 6; i++) {
                    double k = ((t * (fast ? 0.0012 : 0.0005)) + i / 6.0) % 1.0;
                    int ww = (int) (w * 0.12 + w * 0.8 * k * k), hh = (int) (h * 0.2 + h * 0.8 * k * k);
                    int c = alpha(MAG, (int) (60 + 150 * k));
                    g.fill(cx - ww / 2, y + h / 2 - hh / 2, cx + ww / 2, y + h / 2 - hh / 2 + 1, c); g.fill(cx - ww / 2, y + h / 2 + hh / 2 - 1, cx + ww / 2, y + h / 2 + hh / 2, c);
                    g.fill(cx - ww / 2, y + h / 2 - hh / 2, cx - ww / 2 + 1, y + h / 2 + hh / 2, c); g.fill(cx + ww / 2 - 1, y + h / 2 - hh / 2, cx + ww / 2, y + h / 2 + hh / 2, c);
                }
                break;
            }
            default: {   // 遠近グリッド
                int hy = y + h * 2 / 5;
                double sp = fast ? 0.0016 : 0.0005;
                for (int i = 0; i < 9; i++) {
                    double k = ((t * sp) + i / 9.0) % 1.0;
                    int yy = hy + (int) ((h - (hy - y)) * k * k);
                    if (yy < y + h) g.fill(x, yy, x + w, yy + 1, alpha(CYAN, (int) (40 + 140 * k)));
                }
                int cx = x + w / 2;
                for (int i = -10; i <= 10; i++) {
                    int bx = cx + i * (w / 12);
                    int ex = cx + i * (w / 3);
                    for (int s = 0; s < 14; s++) {
                        double k = s / 14.0;
                        int px = (int) (bx + (ex - bx) * k), py = hy + (int) ((y + h - hy) * k);
                        if (px >= x && px < x + w && py < y + h) g.fill(px, py, px + 1, py + 2, alpha(CYAN, (int) (30 + 90 * k)));
                    }
                }
                g.fill(x, hy - 1, x + w, hy, alpha(0xFF6EE8FF, 160));
            }
        }
        // 走査線
        for (int i = 0; i < h; i += 3) g.fill(x, y + i, x + w, y + i + 1, 0x22000000);
    }

    private void modeText(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t, String mode) {
        switch (mode) {
            case "CZ": {
                glow(h, g, "GATE DRIVE", x + w / 2, y + 6, 1.8f, MAG);
                digits(g, left, x + w / 2 - 70, y + 36, 14, 26, MAG, 1);
                small(h, g, "G", x + w / 2 - 44, y + 52, MAG);
                for (int i = 0; i < 3; i++) {
                    int bx = x + w / 2 + 6 + i * 30;
                    g.fill(bx, y + 40, bx + 24, y + 64, i < pts ? alpha(GOLD, 255) : 0x55302040);
                    g.fill(bx, y + 40, bx + 24, y + 42, 0xFFE9B6FF);
                }
                small(h, g, "チャンス役でポイントを貯めよう", x + w / 2 + 6, y + 68, 0xFFCFA8E8);
                break;
            }
            case "AT": {
                glow(h, g, "ZERO RUSH" + (loop > 0 ? "  " + loop + "連" : ""), x + w / 2, y + 4, 1.6f, CYAN);
                digits(g, left, x + w / 2 - 30, y + 30, 18, 34, CYAN, 3);
                small(h, g, "G", x + w / 2 + 28, y + 56, CYAN);
                small(h, g, "獲得 +" + bonusTotal, x + 10, y + hh - 14, GOLD);
                if (od > 0) { if ((t / 160) % 2 == 0) g.fill(x, y + hh - 6, x + w, y + hh - 2, RED); glow(h, g, "OVER DRIVE  あと" + od + "G", x + w - 90, y + hh - 16, 1.0f, 0xFFFF8A8A); }
                break;
            }
            case "ZERO": {
                glow(h, g, "ZERO OVER", x + w / 2, y + 4, 2.0f, GOLD);
                glow(h, g, sets + "セット目   残り " + left + "G", x + w / 2, y + 40, 1.3f, 0xFFFFE9A8);
                small(h, g, "獲得 +" + bonusTotal, x + w / 2 - 30, y + 62, WHITE);
                break;
            }
            default: {
                glow(h, g, "NEON ZERO", x + w / 2, y + 12, 2.2f, CYAN);
                small(h, g, "通常時  " + Json.l(info, "since", 0) + "G", x + w / 2 - 28, y + 46, DIM);
                small(h, g, "ゼロ7 / 王冠 が揃えば 激アツ", x + w / 2 - 62, y + 62, 0xFF5A8BB0);
            }
        }
    }

    // ---- 予告(0=弱 ... 3=強)。e は演出の経過ms
    private void yokokuFx(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long e, String kind, int lv) {
        lv = Math.max(1, Math.min(3, lv));
        int col = lv >= 3 ? GOLD : lv == 2 ? MAG : CYAN;
        switch (kind) {
            case "beam": {
                int n = lv;
                for (int i = 0; i < n; i++) {
                    int by = y + 8 + (int) (rnd(i * 5 + 3) * (hh - 24));
                    double k = ((e + i * 220) % 700) / 700.0;
                    int bx = x + (int) (k * (w + 120)) - 120;
                    g.fill(Math.max(x, bx), by, Math.min(x + w, bx + 120), by + 4, alpha(col, 230));
                    g.fill(Math.max(x, bx), by - 2, Math.min(x + w, bx + 120), by + 6, alpha(col, 70));
                }
                if (lv >= 3 && (e / 100) % 2 == 0) g.fill(x, y, x + w, y + hh, alpha(col, 40));
                break;
            }
            case "glitch": {
                for (int i = 0; i < 4 + lv * 3; i++) {
                    long seed = e / 70 * 13 + i;
                    int by = y + (int) (rnd(seed) * (hh - 6)), bw = 30 + (int) (rnd(seed + 1) * 180), bx = x + (int) (rnd(seed + 2) * (w - bw));
                    g.fill(bx, by, bx + bw, by + 3 + (int) (rnd(seed + 3) * 5), alpha(i % 3 == 0 ? RED : i % 3 == 1 ? CYAN : MAG, 170));
                }
                if (lv >= 2) {
                    String s = lv >= 3 ? "ZERO LINK" : "ERROR?";
                    int off = (e / 60) % 2 == 0 ? 2 : -2;
                    glow(h, g, s, x + w / 2 + off, y + hh / 2 - 8, 1.8f, RED);
                    glow(h, g, s, x + w / 2 - off, y + hh / 2 - 8, 1.8f, CYAN);
                }
                break;
            }
            case "scan": {
                double k = (e % 900) / 900.0;
                int sx = x + (int) (k * w);
                g.fill(sx, y, sx + 3, y + hh, alpha(col, 230));
                g.fill(sx - 12, y, sx, y + hh, alpha(col, 50));
                for (int gx = 0; gx < w; gx += 24) g.fill(x + gx, y, x + gx + 1, y + hh, alpha(col, 40));
                for (int gy = 0; gy < hh; gy += 16) g.fill(x, y + gy, x + w, y + gy + 1, alpha(col, 40));
                if (lv >= 3 && e > 500) glow(h, g, "HIT?!", x + w / 2, y + hh / 2 - 10, 2.2f, GOLD);
                break;
            }
            case "hex": {
                int cx = x + w / 2, cy = y + hh / 2;
                for (int ring = 0; ring < lv + 1; ring++) {
                    double k = ((e + ring * 260) % 1000) / 1000.0;
                    int rr = (int) (k * w * 0.55);
                    for (int i = 0; i < 6; i++) {
                        double a1 = Math.PI / 3 * i, a2 = Math.PI / 3 * (i + 1);
                        for (int s = 0; s <= 8; s++) {
                            double a = a1 + (a2 - a1) * s / 8.0;
                            int px = cx + (int) (Math.cos(a) * rr), py = cy + (int) (Math.sin(a) * rr * 0.55);
                            if (px >= x && px < x + w - 2 && py >= y && py < y + hh - 2) g.fill(px, py, px + 2, py + 2, alpha(col, (int) (255 * (1 - k))));
                        }
                    }
                }
                break;
            }
            default: {   // cutin
                double k = Math.min(1.0, e / 260.0);
                int bw = (int) (w * 0.8 * (1 - Math.pow(1 - k, 3)));
                int bx = x + w - bw, by = y + hh / 2 - 18;
                g.fill(bx, by, x + w, by + 36, alpha(0xFF0A0F1C, 235));
                g.fill(bx, by, x + w, by + 2, col); g.fill(bx, by + 34, x + w, by + 36, col);
                for (int i = 0; i < 8; i++) g.fill(bx + i * 26 - (int) ((e / 30) % 26), by + 2, bx + i * 26 + 8 - (int) ((e / 30) % 26), by + 34, alpha(col, 30));
                if (e > 220) glow(h, g, lv >= 3 ? "ZERO OVER ?!" : lv == 2 ? "チャンス!" : "GO", bx + bw / 2, by + 10, lv >= 3 ? 1.9f : 1.6f, col);
            }
        }
    }

    // ---- イベント
    private void phase(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t, Phase p) {
        long e = t - p.s, d = p.e - p.s;
        double k = e / (double) d;
        int cx = x + w / 2;
        switch (p.kind) {
            case "czStart": {
                g.fill(x, y, x + w, y + hh, alpha(0xFF1A0630, 190));
                int gap = (int) (w / 2 * Math.max(0, 1 - e / 700.0));
                g.fill(x, y, x + gap, y + hh, 0xFF40106A); g.fill(x + w - gap, y, x + w, y + hh, 0xFF40106A);
                glow(h, g, "GATE DRIVE", cx, y + 14, 2.4f + (float) (0.2 * Math.sin(e / 80.0)), MAG);
                glow(h, g, "8G以内に、ATをつかめ!", cx, y + 56, 1.1f, WHITE);
                break;
            }
            case "czFail": {
                g.fill(x, y, x + w, y + hh, 0xCC000000);
                glow(h, g, "GATE CLOSED", cx, y + hh / 2 - 10, 1.8f, 0xFF8A93A8);
                break;
            }
            case "at": case "tenjo": {
                int c = p.kind.equals("tenjo") ? GOLD : CYAN;
                if ((e / 80) % 2 == 0) g.fill(x, y, x + w, y + hh, alpha(c, 70));
                for (int i = 0; i < 6; i++) burst(g, x + 50 + (int) (rnd(i * 31) * (w - 100)), y + 14 + (int) (rnd(i * 37) * (hh - 40)), ((e + i * 160) % 900) / 900.0, i % 2 == 0 ? c : WHITE, 16, 32);
                glow(h, g, p.kind.equals("tenjo") ? "天井到達!  ZERO RUSH" : "ZERO RUSH !!", cx, y + 14, 2.6f + (float) (0.25 * Math.sin(e / 90.0)), c);
                glow(h, g, left + "G  ゲーム数がなくなる前に、上乗せしよう", cx, y + 62, 1.0f, WHITE);
                break;
            }
            case "overdrive": {
                g.fill(x, y, x + w, y + hh, alpha(0xFF500010, 150));
                if ((e / 100) % 2 == 0) g.fill(x, y, x + w, y + 4, RED); else g.fill(x, y + hh - 4, x + w, y + hh, RED);
                glow(h, g, "OVER DRIVE !!", cx, y + 14, 2.4f, 0xFFFF6A6A);
                glow(h, g, "上乗せ特化ゾーン 8G  上乗せ率アップ", cx, y + 56, 1.0f, WHITE);
                break;
            }
            case "add": {
                long n = Json.l(p.data, "n", 0);
                int c = n >= 30 ? GOLD : n >= 10 ? MAG : CYAN;
                g.fill(x, y, x + w, y + hh, alpha(c, (int) (60 * (1 - k))));
                float sc = 2.0f + (float) (Math.min(1.0, e / 220.0) * 1.2) + (n >= 30 ? 0.6f : 0);
                glow(h, g, "+" + n + "G", cx, y + hh / 2 - (int) (8 * sc), sc, c);
                String src = Json.str(p.data, "src", "");
                glow(h, g, src.equals("CHARGE") ? "ZERO CHARGE!!" : "上乗せ!", cx, y + hh - 18, 1.0f, WHITE);
                for (int i = 0; i < (n >= 30 ? 5 : 2); i++) burst(g, x + 60 + (int) (rnd(i * 17) * (w - 120)), y + hh / 2, ((e + i * 100) % 800) / 800.0, c, 14, 28);
                break;
            }
            case "judge": {
                boolean win = Json.b(p.data, "win", false);
                g.fill(x, y, x + w, y + hh, 0xCC000008);
                glow(h, g, "継続バトル", cx, y + 2, 1.5f, (e / 100) % 2 == 0 ? RED : GOLD);
                long run = 2800;
                double kk = Math.min(1.0, e / (double) run);
                double lead = Math.sin(kk * Math.PI * 4) * 0.07 * (1 - kk);
                double me = 0.5 + (win ? 0.5 * kk : -0.5 * kk) * 0.9 + lead, rv = 1 - me;
                int gx = x + 24, gw = w - 48;
                g.fill(gx, y + 30, gx + gw, y + 46, 0xFF1A2230);
                g.fill(gx, y + 30, gx + (int) (gw * Math.max(0.02, Math.min(0.98, me))), y + 46, win || e < 900 ? alpha(CYAN, 230) : alpha(CYAN, 150));
                g.fill(gx + (int) (gw * Math.max(0.02, Math.min(0.98, me))), y + 30, gx + gw, y + 46, alpha(RED, 200));
                int mx = gx + (int) (gw * Math.max(0.02, Math.min(0.98, me)));
                g.fill(mx - 2, y + 26, mx + 2, y + 50, WHITE);
                small(h, g, "ZERO", gx, y + 52, CYAN); small(h, g, "ENEMY", gx + gw - 32, y + 52, RED);
                if (e > run) {
                    glow(h, g, win ? "WIN!!  " + Json.i(p.data, "loop", 1) + "連" : "LOSE…", cx, y + 60, 1.8f, win ? GOLD : 0xFF9AA6B0);
                    if (win) for (int i = 0; i < 3; i++) burst(g, x + 70 + i * (w - 140) / 2, y + 60, ((e + i * 150) % 800) / 800.0, GOLD, 14, 28);
                }
                break;
            }
            case "zeroStart": {
                g.fill(x, y, x + w, y + hh, alpha(0xFF000000, e < 700 ? 230 : 120));
                if (e > 600) {
                    for (int i = 0; i < 24; i++) {
                        double a = i * Math.PI / 12 + e / 500.0;
                        int len = (int) (w * 0.5 * Math.min(1.0, (e - 600) / 700.0));
                        for (int r = 8; r < len; r += 7) g.fill(cx + (int) (Math.cos(a) * r * 1.5), y + hh / 2 + (int) (Math.sin(a) * r * 0.5), cx + (int) (Math.cos(a) * r * 1.5) + 3, y + hh / 2 + (int) (Math.sin(a) * r * 0.5) + 3, alpha(GOLD, 200));
                    }
                    glow(h, g, "Z E R O   O V E R", cx, y + hh / 2 - 22, 2.5f + (float) (0.2 * Math.sin(e / 80.0)), GOLD);
                    glow(h, g, "超高継続 10G×セット", cx, y + hh - 16, 1.0f, WHITE);
                }
                break;
            }
            case "zeroSet": {
                boolean cont = Json.b(p.data, "cont", false);
                g.fill(x, y, x + w, y + hh, alpha(cont ? 0xFF8A5A00 : 0xFF202830, 150));
                glow(h, g, cont ? "継続!!  " + (Json.i(p.data, "n", 1) + 1) + "セット目へ" : "ZERO OVER 終了", cx, y + hh / 2 - 12, cont ? 2.0f : 1.7f, cont ? GOLD : 0xFFB8C4CC);
                if (cont) for (int i = 0; i < 3; i++) burst(g, x + 70 + i * (w - 140) / 2, y + hh / 2, ((e + i * 150) % 800) / 800.0, GOLD, 14, 28);
                break;
            }
            case "blackout": {
                if (e < 1100) {
                    g.fill(x, y, x + w, y + hh, (e / 90) % 3 == 0 ? 0xFF1A0000 : 0xFF000000);
                    if ((e / 120) % 2 == 1) glow(h, g, "B L A C K O U T", cx, y + hh / 2 - 10, 1.6f, 0xFFB01020);
                } else {
                    double kk = (e - 1100) / (double) (d - 1100);
                    g.fill(x, y, x + w, y + hh, alpha(WHITE, (int) (255 * Math.max(0, 1 - kk * 2))));
                    glow(h, g, "ZERO RUSH 確定!!", cx, y + 14, 2.4f, GOLD);
                    glow(h, g, "+20G スタート", cx, y + 60, 1.2f, WHITE);
                    for (int i = 0; i < 6; i++) burst(g, x + 50 + (int) (rnd(i * 31) * (w - 100)), y + 30 + (int) (rnd(i * 37) * 20), ((e + i * 170) % 900) / 900.0, i % 2 == 0 ? GOLD : CYAN, 16, 34);
                }
                break;
            }
            case "jackpot": {
                g.fill(x, y, x + w, y + hh, alpha(0xFF200800, 200));
                for (int i = 0; i < 46; i++) {
                    double sp = 0.05 + rnd(i * 3) * 0.1;
                    int cxp = x + (int) (rnd(i * 7) * w), cyp = y + (int) ((e * sp + rnd(i * 11) * hh * 2) % (hh + 10)) - 4;
                    int s = 3 + (int) (rnd(i * 13) * 3);
                    g.fill(cxp, cyp, cxp + s, cyp + s, (i % 3 == 0) ? 0xFFFFE08A : 0xFFFFC83A);
                }
                glow(h, g, "JACKPOT", cx, y + 6, 3.0f + (float) (0.3 * Math.sin(e / 70.0)), rainbow(t));
                long shown = (long) (payout * Math.min(1.0, e / 2200.0));
                glow(h, g, "+" + shown + "枚", cx, y + 56, 1.8f, WHITE);
                break;
            }
            default: {   // end
                g.fill(x, y, x + w, y + hh, 0xCC000000);
                glow(h, g, "ZERO RUSH END", cx, y + 8, 1.7f, WHITE);
                long shown = (long) (Json.l(p.data, "total", 0) * Math.min(1.0, e / 1600.0));
                glow(h, g, "合計 +" + shown + "枚", cx, y + 36, 2.4f, GOLD);
                if (e < 1500) for (int i = 0; i < 3; i++) burst(g, x + 90 + i * (w - 180) / 2, y + 40, ((e + i * 220) % 900) / 900.0, i % 2 == 0 ? GOLD : MAG, 16, 30);
            }
        }
    }

    private void drawStage(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t) {
        String mode = stageMode(t);
        boolean spinning = running && t - t0 < stopAt[2];
        boolean fast = spinning || mode.equals("AT") || mode.equals("ZERO");
        long dt = t - t0;
        int sx = x, sy = y;
        boolean blackout = false;
        for (Phase p : phases) if (running && t >= p.s && t < p.e && p.kind.equals("blackout") && t - p.s < 1100) blackout = true;
        // フリーズ: 暗転して、リールが止まっている間に不穏な点滅
        boolean frozen = running && freeze && dt >= 700 && dt < 2000;
        background(g, sx, sy, w, hh, t, mode, fast);
        if (running && dt >= 250 && dt < stopAt[2] + 100 && !yokoku.isEmpty()) yokokuFx(h, g, sx, sy, w, hh, dt - 250, yokoku, yokokuLv);
        boolean overlay = frozen;
        if (running && dt >= 250 && dt < stopAt[2] + 100 && !yokoku.isEmpty()) overlay = true;
        if (running) for (Phase p : phases) if (t >= p.s && t < p.e) { phase(h, g, sx, sy, w, hh, t, p); overlay = true; }
        if (frozen) {
            g.fill(sx, sy, sx + w, sy + hh, (dt / 110) % 2 == 0 ? 0xE0000000 : 0xC0200008);
            glow(h, g, (dt / 220) % 2 == 0 ? "F R E E Z E" : "…!?", sx + w / 2, sy + hh / 2 - 12, 2.0f, 0xFFFF3A4A);
        }
        if (!overlay) modeText(h, g, x, y, w, hh, t, mode);
        if (blackout) g.fill(sx, sy, sx + w, sy + hh, 0xFF000000);
        // 枠(ネオン)
        int lamp = lampColor(t), fc = lamp != 0 ? lamp : CYAN;
        g.fill(x, y, x + w, y + 2, fc); g.fill(x, y + hh - 2, x + w, y + hh, fc);
        g.fill(x, y, x + 2, y + hh, fc); g.fill(x + w - 2, y, x + w, y + hh, fc);
    }

    private int lampColor(long t) {
        if (!running) return 0;
        long dt = t - t0;
        if (lamp.isEmpty() || dt > stopAt[2] + 800) return 0;
        switch (lamp) {
            case "blue": return 0xFF3A8AFF;
            case "green": return 0xFF3FD06A;
            case "red": return (dt / 140) % 2 == 0 ? 0xFFFF3A3A : 0xFFFF9A9A;
            case "gold": return (dt / 120) % 2 == 0 ? GOLD : 0xFFFFF0B0;
            case "rainbow": return rainbow(dt);
            default: return 0xFFE8F4FF;
        }
    }

    // ------------------------------------------------------------------ 台
    private int symAt(int reel, long pos) { return strips[reel][(int) Math.floorMod(pos, 21L)]; }

    private static double easeOut(double x) { x = Math.max(0, Math.min(1, x)); return 1 - Math.pow(1 - x, 3); }

    private double reelPos(int i, long t) {
        if (!running) return reels[i];
        long dt = t - t0;
        if (dt >= stopAt[i]) return reels[i];
        long te = dt;
        if (freeze) te = dt <= 700 ? dt : dt <= 2000 ? 700 : dt - 1300;
        long base = 1200 + 600L * i;
        double travel = 36 + 12 * i;
        double k = Math.max(0, Math.min(1, te / (double) base));
        double f = k < 0.72 ? k / 0.72 * 0.86 : 0.86 + 0.14 * easeOut((k - 0.72) / 0.28);
        return reels[i] - travel * (1 - f);
    }

    void draw(CasinoScreen h, GuiGraphicsExtractor g, int px, int py, int pw, int ph, long t) {
        // 台全体: 黒いカーボンと、ゆっくり動くネオンの縁
        g.fill(px + 1, py + 25, px + pw - 1, py + ph - 1, 0xFF04060C);
        int sw = pw - 24;
        drawStage(h, g, px + 12, py + 30, sw, 84, t);
        int rx = px + (pw - REEL_TOTAL) / 2, ry = py + 130;
        int lampC = lampColor(t);
        boolean spinning = running && t - t0 < stopAt[2];
        led(g, rx - 14, ry - 14, REEL_TOTAL + 28, CELL * 3 + 28, t, spinning || (running && !phases.isEmpty()), lampC);
        g.fill(rx - 6, ry - 6, rx + REEL_TOTAL + 6, ry + CELL * 3 + 6, 0xFF020308);
        for (int i = 0; i < 3; i++) {
            int x = rx + i * (RW + GAP);
            g.fill(x, ry, x + RW, ry + CELL * 3, 0xFF060A14);
            double pos = reelPos(i, t);
            int base = (int) Math.floor(pos);
            double frac = pos - base;
            int clip1 = ry, clip2 = ry + CELL * 3;
            boolean stopped = !running || t - t0 >= stopAt[i];
            for (int r = -2; r <= 2; r++) {
                int sy = ry + CELL + (int) Math.round((r - frac) * CELL);
                if (sy + CELL <= clip1 || sy >= clip2) continue;
                int sym = symAt(i, base + r);
                int a = Math.max(sy + 1, clip1), b = Math.min(sy + CELL - 1, clip2);
                if (b <= a) continue;
                g.fill(x + 2, a, x + RW - 2, b, 0xFF0C1626);
                g.fill(x + 2, a, x + RW - 2, Math.min(b, a + 1), 0xFF1E3A5C);
                icon(g, sym, x + RW / 2, sy + (CELL - ICON[sym].length * 4) / 2, 4, clip1, clip2);
                if (!stopped) g.fill(x + 2, a, x + RW - 2, b, 0x30000000);   // 回転中は、うっすら流れる
            }
            // 中段以外は暗く
            g.fill(x, ry, x + RW, ry + CELL, 0xB0000000);
            g.fill(x, ry + CELL * 2, x + RW, ry + CELL * 3, 0xB0000000);
            // 走査線
            for (int sl = ry; sl < ry + CELL * 3; sl += 3) g.fill(x, sl, x + RW, sl + 1, 0x18000000);
            if (stopped) {
                int hl = running && !sRole.equals("NONE") && t - t0 > stopAt[2] + 100 && (t / 160) % 2 == 0 ? GOLD : CYAN;
                g.fill(x, ry + CELL, x + RW, ry + CELL + 1, hl); g.fill(x, ry + CELL * 2 - 1, x + RW, ry + CELL * 2, hl);
            }
            g.fill(x, ry, x + 1, ry + CELL * 3, 0xFF14243A); g.fill(x + RW - 1, ry, x + RW, ry + CELL * 3, 0xFF14243A);
        }
        // ガラスの反射
        g.fill(rx - 4, ry - 4, rx + REEL_TOTAL + 4, ry - 3, 0x40FFFFFF);
        // 有効ラインの目印
        g.fill(rx - 12, ry + CELL + CELL / 2 - 1, rx - 4, ry + CELL + CELL / 2 + 1, RED);
        g.fill(rx + REEL_TOTAL + 4, ry + CELL + CELL / 2 - 1, rx + REEL_TOTAL + 12, ry + CELL + CELL / 2 + 1, RED);
        drawData(h, g, px + 10, ry - 6, rx - 28 - px, CELL * 3 + 12);
        drawState(h, g, rx + REEL_TOTAL + 20, ry - 6, px + pw - 10 - (rx + REEL_TOTAL + 20), CELL * 3 + 12, t);
        h.tCenter(g, "有効ライン: 中段のみ  /  ゼロ7=AT確定  王冠=ZERO OVER直行", px + pw / 2, ry + CELL * 3 + 12, DIM);
    }

    private void led(GuiGraphicsExtractor g, int x, int y, int w, int h, long t, boolean fast, int lampC) {
        int step = 8, nx = w / step, ny = h / step, total = 2 * (nx + ny);
        long phase = t / (fast ? 50 : 200);
        for (int i = 0; i < total; i++) {
            int bx, by;
            if (i < nx) { bx = x + i * step; by = y; }
            else if (i < nx + ny) { bx = x + w - 3; by = y + (i - nx) * step; }
            else if (i < 2 * nx + ny) { bx = x + w - 3 - (i - nx - ny) * step; by = y + h - 3; }
            else { bx = x; by = y + h - 3 - (i - 2 * nx - ny) * step; }
            boolean on = Math.floorMod(i - phase, 4) < 2 || lampC != 0;
            int c = lampC != 0 ? lampC : fast ? lerp(CYAN, MAG, (Math.sin(i * 0.3 + phase * 0.2) + 1) / 2) : CYAN;
            g.fill(bx, by, bx + 3, by + 3, on ? c : 0xFF0A1420);
        }
    }

    private void drawData(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh) {
        g.fill(x, y, x + w, y + hh, 0xFF050A14);
        g.fill(x, y, x + w, y + 1, 0xFF1E3A5C); g.fill(x, y + hh - 1, x + w, y + hh, 0xFF1E3A5C);
        small(h, g, "DATA", x + 4, y + 3, CYAN);
        long diff = Json.l(info, "diff", 0);
        long gamesAll = Json.l(info, "games", 0), bc = Json.l(info, "at", 0) + Json.l(info, "zero", 0);
        String[][] rows = {{"回転", gamesAll + "G"}, {"通常", Json.l(info, "since", 0) + "G"}, {"CZ", String.valueOf(Json.l(info, "cz", 0))}, {"AT", String.valueOf(Json.l(info, "at", 0))},
                {"ZERO", String.valueOf(Json.l(info, "zero", 0))}, {"確率", bc > 0 ? "1/" + Math.round(gamesAll / (double) bc) : "-"}, {"当日", Json.l(info, "today", 0) + "G"}};
        int yy = y + 16;
        for (String[] r : rows) {
            small(h, g, r[0], x + 4, yy, DIM);
            small(h, g, h.fit(r[1], w - 38), x + 34, yy, WHITE);
            yy += 13;
        }
        small(h, g, "差枚", x + 4, yy + 2, DIM);
        small(h, g, h.fit((diff > 0 ? "+" : "") + diff, w - 38), x + 34, yy + 2, diff >= 0 ? GREEN : RED);
        List<Object> hist = Json.list(info, "hist");
        yy += 18;
        for (int i = 0; i < 3 && i < hist.size() && yy < y + hh - 10; i++) {
            Map<String, Object> hm = Json.obj0(hist.get(i));
            small(h, g, h.fit(("AT".equals(Json.str(hm, "kind", "")) ? "AT " : "ZERO ") + Json.l(hm, "total", 0), w - 8), x + 4, yy, i == 0 ? GOLD : 0xFF8AA0B8);
            yy += 11;
        }
    }

    private void drawState(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t) {
        g.fill(x, y, x + w, y + hh, 0xFF050A14);
        g.fill(x, y, x + w, y + 1, 0xFF1E3A5C); g.fill(x, y + hh - 1, x + w, y + hh, 0xFF1E3A5C);
        String mode = running ? (t - t0 < stopAt[2] + 250 ? modeBefore : modeAfter) : modeAfter;
        small(h, g, "MODE", x + 4, y + 3, CYAN);
        String nm = mode.equals("AT") ? "ZERO RUSH" : mode.equals("ZERO") ? "ZERO OVER" : mode.equals("CZ") ? "GATE DRIVE" : "NORMAL";
        int col = mode.equals("AT") ? CYAN : mode.equals("ZERO") ? GOLD : mode.equals("CZ") ? MAG : DIM;
        small(h, g, h.fit(nm, w - 8), x + 4, y + 16, col);
        if (!mode.equals("NORMAL")) {
            small(h, g, "残り", x + 4, y + 32, DIM);
            digits(g, left, x + w / 2, y + 44, 10, 18, col, 1);
            small(h, g, "G", x + w - 12, y + 56, col);
        }
        if (mode.equals("AT")) small(h, g, loop + "連  ×  次回 +" + (20 + 3 * Math.min(loop + 1, 4)) + "G", x + 4, y + 70, 0xFFAEE8FF);
        if (bonusMode()) small(h, g, "獲得 +" + bonusTotal, x + 4, y + 84, GOLD);
        // ナビ(押し順)
        if (running && navi >= 0 && t - t0 < stopAt[2]) {
            String[] ord = {"左中右", "左右中", "中左右", "中右左", "右左中", "右中左"};
            small(h, g, "NAVI", x + 4, y + 100, GREEN);
            small(h, g, ord[navi % 6], x + 34, y + 100, WHITE);
        }
    }

    static String[] payTable() {
        return new String[]{
                "ベル×3=2.4倍  強スイカ=5倍  強チェリー=3倍  リプレイ×3=賭け金が戻る  チャンス目・強い役はチャンスゾーンのチャンス",
                "ATの間は賭け金がかかりません。席を立つと、残りは自動で消化して精算します"};
    }
}
