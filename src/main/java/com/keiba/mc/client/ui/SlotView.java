package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.*;

/**
 * スロットの画面の中身(台・リール・上のステージの演出)。結果の計算はサーバー(core.Slot)。ここは「見せ方」だけ。
 *  ・絵柄は文字ではなくドット絵(SlotArt)。リールは1コマ目から回り、左→中→右の順に止まる。有効ラインは中段だけ。
 *  ・上のステージ: ふだんは夕暮れの走路を馬が駆ける。予告(馬群・稲妻・瞳・砂煙・カットイン)が出る。
 *    ボーナスが揃うと花火とともに告知。BIG/REG中は夜空の花火。バトルは2頭の競り合い。ホースラッシュは赤い疾走と連チャン表示。
 *  ・台枠のランプ(青・緑・赤・虹)は予告のしるし。リールが止まる前に一度止まるフリーズもある。
 * UNVERIFIED: 26.4 の実機未確認。描画は fill / text / pose().scale だけで、CasinoScreen と同じ作法。
 */
final class SlotView {
    static final int GOLD = 0xFFE3B64F, TEXT = 0xFFE8EFE9, DIM = 0xFF93AA9A, GREEN = 0xFF4FBF7F, RED = 0xFFE0645C, FELT = 0xFF14402A, LINE = 0xFF2B4A39;
    static final int CELL = 44, RW = 84, GAP = 8, REEL_TOTAL = RW * 3 + GAP * 2;
    static final String[] ROLE_NAME = {"赤7", "馬", "BAR", "ベル", "スイカ", "チェリー", "リプレイ"};

    private static final class Phase {
        final String kind; final long s, e; final Map<String, Object> data;
        Phase(String kind, long s, long e, Map<String, Object> data) { this.kind = kind; this.s = s; this.e = e; this.data = data; }
    }

    final int[][] strips = new int[3][21];
    int[] reels = {0, 6, 12};
    Map<String, Object> info = new HashMap<>();
    boolean running;
    long t0, tEnd;
    private final long[] stopAt = new long[3];
    private String role = "NONE", yokoku = "", lamp = "", modeBefore = "NORMAL", modeAfter = "NORMAL", label = "";
    private int yokokuLv, left, sets;
    private boolean freeze, free, chance;
    long payout, charged, bonusTotal, bet;
    private final List<Phase> phases = new ArrayList<>();
    private long shake;

    SlotView() {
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
            if (!running) { modeAfter = Json.str(info, "mode", "NORMAL"); left = Json.i(info, "left", 0); sets = Json.i(info, "sets", 0); bonusTotal = Json.l(info, "bonusTotal", 0); }
        }
    }

    /** 1ゲームぶんの結果を受け取って、演出の時間割をつくる。 */
    @SuppressWarnings("unchecked")
    void start(Map<String, Object> s, long now) {
        List<Object> r = Json.list(s, "reels");
        for (int i = 0; i < 3 && i < r.size(); i++) reels[i] = ((Number) r.get(i)).intValue();
        role = Json.str(s, "role", "NONE"); yokoku = Json.str(s, "yokoku", ""); yokokuLv = Json.i(s, "yokokuLv", 0); lamp = Json.str(s, "lamp", "");
        freeze = Json.b(s, "freeze", false); free = Json.b(s, "free", false); chance = Json.b(s, "chance", false); label = Json.str(s, "label", "");
        modeBefore = Json.str(s, "modeBefore", "NORMAL"); modeAfter = Json.str(s, "modeAfter", "NORMAL");
        left = Json.i(s, "left", 0); sets = Json.i(s, "sets", 0); bonusTotal = Json.l(s, "bonusTotal", 0);
        payout = Json.l(s, "payout", 0); charged = Json.l(s, "charged", 0); bet = Json.l(s, "bet", 0);
        Object in = s.get("info");
        if (in instanceof Map) info = (Map<String, Object>) in;
        t0 = now; running = true; phases.clear();
        long fz = freeze ? 900 : 0;
        stopAt[0] = 1200 + fz; stopAt[1] = 1800 + fz; stopAt[2] = 2400 + fz;
        long cur = stopAt[2] + 250;
        boolean bonusRole = role.equals("BIG") || role.equals("REG") || role.equals("RUSH");
        if (bonusRole) { phases.add(new Phase("announce", t0 + cur, t0 + cur + 2200, Json.map("kind", role))); cur += 2200; }
        for (Object o : Json.list(s, "events")) {
            Map<String, Object> e = Json.obj0(o);
            String t = Json.str(e, "t", "");
            if (t.equals("battle")) { phases.add(new Phase("battle", t0 + cur, t0 + cur + 3600, e)); cur += 3600; }
            else if (t.equals("rushStart")) { phases.add(new Phase("rushStart", t0 + cur, t0 + cur + 1600, e)); cur += 1600; }
            else if (t.equals("add")) { phases.add(new Phase("add", t0 + cur, t0 + cur + 1100, e)); cur += 1100; }
            else if (t.equals("rushSet")) { long d = Json.b(e, "cont", false) ? 1600 : 900; phases.add(new Phase("rushSet", t0 + cur, t0 + cur + d, e)); cur += d; }
            else if (t.equals("bonusEnd")) { phases.add(new Phase("end", t0 + cur, t0 + cur + 2400, e)); cur += 2400; }
        }
        tEnd = t0 + cur;   // 時間割(phases・tEnd)は壁時計の絶対時刻。stopAt は t0 からの経過ms
    }

    boolean finished(long now) { return running && now >= tEnd; }
    void finish() { running = false; }
    long total() { return bonusTotal; }
    long bet() { return bet; }
    String mode() { return modeAfter; }
    boolean bonusMode() { return !modeAfter.equals("NORMAL"); }

    // ------------------------------------------------------------------ 描画の部品
    private static int lerp(int a, int b, double k) {
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * k), gg = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * k), bb = (int) ((a & 255) + ((b & 255) - (a & 255)) * k);
        return 0xFF000000 | (r << 16) | (gg << 8) | bb;
    }

    private static int alpha(int c, int a) { return (a << 24) | (c & 0xFFFFFF); }

    /** ドット絵を描く。縦は [cy1, cy2) の範囲だけ(リールの窓からはみ出さない)。 */
    static void sprite(GuiGraphicsExtractor g, String[] rows, int x, int y, int s, boolean flip, int cy1, int cy2) {
        for (int ry = 0; ry < rows.length; ry++) {
            int y0 = y + ry * s, y1 = y0 + s;
            if (y1 <= cy1 || y0 >= cy2) continue;
            y0 = Math.max(y0, cy1); y1 = Math.min(y1, cy2);
            String row = rows[ry];
            int n = row.length();
            int i = 0;
            while (i < n) {
                char c = row.charAt(i);
                int j = i;
                while (j < n && row.charAt(j) == c) j++;
                if (c != '.') {
                    int a = flip ? n - j : i, b = flip ? n - i : j;
                    g.fill(x + a * s, y0, x + b * s, y1, SlotArt.color(c));
                }
                i = j;
            }
        }
    }

    private void bigText(CasinoScreen h, GuiGraphicsExtractor g, String s, int cx, int y, float sc, int color) {
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        int w = h.tWidth(s);
        g.text(h.fontOf(), s, Math.round((cx - w * sc / 2f) / sc) + 1, Math.round(y / sc) + 1, 0xFF000000, false);
        g.text(h.fontOf(), s, Math.round((cx - w * sc / 2f) / sc), Math.round(y / sc), color, false);
        g.pose().popMatrix();
    }

    private static double rnd(long seed) {   // 決まった疑似乱数(0〜1)
        long x = seed * 0x9E3779B97F4A7C15L; x ^= x >>> 29; x *= 0xBF58476D1CE4E5B9L; x ^= x >>> 32;
        return ((x >>> 11) & 0xFFFFFFL) / (double) 0x1000000L;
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
            if (age < 0.5) g.fill(cx + (int) (Math.cos(a) * r * 0.55), cy + (int) (Math.sin(a) * r * 0.55), cx + (int) (Math.cos(a) * r * 0.55) + 2, cy + (int) (Math.sin(a) * r * 0.55) + 2, alpha(0xFFFFFF, (int) (200 * (1 - age))));
        }
    }

    // ------------------------------------------------------------------ ステージ
    private String stageMode(long t) {
        if (!running) return modeAfter;
        // 止まるまでは前の状態、止まったあとの演出(告知・バトル)は新しい状態
        return t - t0 < stopAt[2] + 250 ? modeBefore : modeAfter;
    }

    private void drawBackground(GuiGraphicsExtractor g, int x, int y, int w, int h, long t, String mode, boolean fast) {
        long clock = t;
        int top, bot;
        switch (mode) {
            case "BIG": case "REG": top = 0xFF070B22; bot = mode.equals("BIG") ? 0xFF3B2B6E : 0xFF1F4A7A; break;
            case "RUSH": top = 0xFF2A0606; bot = 0xFFD2481E; break;
            default: top = 0xFF2B3A67; bot = 0xFFE39A62; break;
        }
        for (int i = 0; i < h; i += 4) g.fill(x, y + i, x + w, y + Math.min(h, i + 4), lerp(top, bot, i / (double) h));
        if (mode.equals("NORMAL")) {   // 夕日と山
            g.fill(x + w - 90, y + 14, x + w - 62, y + 42, 0xFFFFE6A8);
            g.fill(x + w - 86, y + 10, x + w - 66, y + 46, 0xFFFFE6A8);
            double sc1 = clock * (fast ? 0.10 : 0.02), sc2 = clock * (fast ? 0.22 : 0.05);
            for (int px = 0; px < w; px += 3) {
                int hh = 12 + (int) (7 * Math.sin((px + sc1) * 0.035) + 4 * Math.sin((px + sc1) * 0.11));
                g.fill(x + px, y + h - 20 - hh, x + px + 3, y + h - 20, 0xFF3A3560);
                int h2 = 6 + (int) (4 * Math.sin((px + sc2) * 0.07) + 2 * Math.sin((px + sc2) * 0.21));
                g.fill(x + px, y + h - 20 - h2, x + px + 3, y + h - 20, 0xFF241F42);
            }
        } else if (mode.equals("RUSH")) {   // 疾走の線
            for (int i = 0; i < 22; i++) {
                double sp = 0.9 + rnd(i * 7) * 1.4;
                int ly = y + 4 + (int) (rnd(i * 13) * (h - 24)), len = 30 + (int) (rnd(i * 17) * 70);
                int lx = x + w - (int) ((clock * sp + rnd(i * 19) * w * 3) % (w + len)) ;
                g.fill(Math.max(x, lx), ly, Math.min(x + w, lx + len), ly + 1 + (i % 3 == 0 ? 1 : 0), i % 2 == 0 ? 0xFFFFD0A0 : 0xFFFF7A3A);
            }
            for (int px = 0; px < w; px += 6) {   // 地平線の炎
                int fh = 4 + (int) (6 * rnd(px * 3 + clock / 90));
                g.fill(x + px, y + h - 20 - fh, x + px + 6, y + h - 20, 0xAAFF8A2A);
            }
        } else {   // 夜空: 星と花火
            for (int i = 0; i < 26; i++) {
                int sx = x + (int) (rnd(i * 3) * w), sy = y + (int) (rnd(i * 5) * (h - 30));
                if ((clock / 300 + i) % 4 != 0) g.fill(sx, sy, sx + 1, sy + 1, 0xFFFFFFFF);
            }
            int[] cols = mode.equals("BIG") ? new int[]{0xFFFF5A5A, 0xFFFFD34D, 0xFFFF7BE0, 0xFFFFFFFF} : new int[]{0xFF66E0FF, 0xFF8FC4FF, 0xFFFFFFFF, 0xFF7BFFB0};
            for (int k = 0; k < 4; k++) {
                long per = 1500, ph = (clock + k * 380) % per, round = (clock + k * 380) / per;
                int cx = x + 40 + (int) (rnd(round * 11 + k) * (w - 80)), cy = y + 14 + (int) (rnd(round * 13 + k) * (h - 62));
                burst(g, cx, cy, ph / (double) per * 1.25, cols[(int) ((round + k) % 4)], 14, 22 + (int) (rnd(round + k * 5) * 12));
            }
        }
        // 走路
        g.fill(x, y + h - 20, x + w, y + h, 0xFF6B4A2A);
        g.fill(x, y + h - 20, x + w, y + h - 18, 0xFFB98B55);
        g.fill(x, y + h - 2, x + w, y + h, 0xFF3A2812);
        int dash = 36;
        long off = (long) (clock * (fast ? 0.55 : 0.12));
        for (int px = -dash; px < w + dash; px += dash) {
            int lx = x + px + (int) (dash - off % dash);
            g.fill(lx, y + h - 11, lx + 16, y + h - 9, 0xFFE8D3A8);
        }
    }

    private void drawHorse(GuiGraphicsExtractor g, int x, int y, int s, long t, boolean fast, boolean flip, int seed) {
        int frame = (int) (((fast ? t / 90 : t / 170) + seed) & 1);
        int bob = fast ? ((t / 90 + seed) % 2 == 0 ? 0 : -1) : 0;
        sprite(g, SlotArt.HORSE_RUN[frame], x, y + bob, s, flip, -10000, 10000);
    }

    private void drawStage(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t) {
        String mode = stageMode(t);
        boolean spinning = running && t - t0 < stopAt[2];
        boolean fast = spinning || mode.equals("RUSH");
        int sx = x, sy = y;
        if (running && shake > t) { sx += (int) (rnd(t / 40) * 5) - 2; sy += (int) (rnd(t / 40 + 99) * 5) - 2; }
        drawBackground(g, sx, sy, w, hh, t, mode, fast);
        // 馬たち
        int groundY = sy + hh - 20 - 32 + 6;
        switch (mode) {
            case "RUSH": for (int i = 0; i < 4; i++) drawHorse(g, sx + 40 + i * 78 + (int) ((t / 40 + i * 5) % 6), groundY - (i % 2) * 5, 2, t, true, false, i); break;
            case "BIG": case "REG": for (int i = 0; i < 2; i++) drawHorse(g, sx + 90 + i * 190, groundY, 2, t, false, false, i); break;
            default: drawHorse(g, sx + 70 + (spinning ? (int) (20 * Math.sin(t / 120.0)) : 0), groundY, 2, t, fast, false, 0);
        }
        long dt = t - t0;
        if (running && dt >= 250 && dt < stopAt[2] + 100 && !yokoku.isEmpty()) drawYokoku(h, g, sx, sy, w, hh, dt - 250, yokoku, yokokuLv);
        if (running) for (Phase p : phases) if (t >= p.s && t < p.e) drawPhase(h, g, sx, sy, w, hh, t, p);
        // 文字(通常時のロゴ・ボーナス中の表示): 予告や告知が出ている間は出さない
        boolean overlay = false;
        if (running) {
            if (dt >= 250 && dt < stopAt[2] + 100 && !yokoku.isEmpty()) overlay = true;
            for (Phase p : phases) if (t >= p.s && t < p.e) overlay = true;
        }
        if (!overlay) drawModeText(h, g, x, y, w, hh, t, mode);
        // 枠
        g.fill(x, y, x + w, y + 2, 0xFF2B4A39); g.fill(x, y + hh - 2, x + w, y + hh, 0xFF2B4A39);
        g.fill(x, y, x + 2, y + hh, 0xFF2B4A39); g.fill(x + w - 2, y, x + w, y + hh, 0xFF2B4A39);
    }

    private void drawModeText(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t, String mode) {
        switch (mode) {
            case "BIG": bigText(h, g, "BIG BONUS  残り " + left + "G", x + w / 2, y + 8, 1.6f, GOLD); h.tCenter(g, "獲得 +" + bonusTotal + "枚", x + w / 2, y + 32, 0xFFFFFFFF); break;
            case "REG": bigText(h, g, "REG BONUS  残り " + left + "G", x + w / 2, y + 8, 1.6f, 0xFF8FE0FF); h.tCenter(g, "獲得 +" + bonusTotal + "枚", x + w / 2, y + 32, 0xFFFFFFFF); break;
            case "RUSH": bigText(h, g, "HORSE RUSH  " + sets + "セット目 残り" + left + "G", x + w / 2, y + 8, 1.4f, 0xFFFFE08A); h.tCenter(g, "獲得 +" + bonusTotal + "枚", x + w / 2, y + 30, 0xFFFFFFFF); break;
            default: bigText(h, g, "ホースラッシュ", x + w / 2, y + 8, 1.8f, 0xFFFFF0C8); break;
        }
    }

    // ---- 予告演出(0=弱 ... 3=強)。e は演出の経過ミリ秒
    private void drawYokoku(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long e, String kind, int lv) {
        lv = Math.max(1, Math.min(3, lv));
        int groundY = y + hh - 20 - 32 + 6;
        switch (kind) {
            case "gallop": {   // 馬群が横切る
                int n = lv == 1 ? 1 : lv == 2 ? 3 : 6;
                for (int i = 0; i < n; i++) {
                    long le = e - i * 150L;
                    if (le < 0 || le > 1500) continue;
                    int hx = x + w - (int) (le * (w + 60) / 1500.0);
                    drawHorse(g, hx, groundY - (i % 3) * 7, 2, e, true, false, i);
                    for (int d = 0; d < 3; d++) g.fill(hx + 40 + d * 7, groundY + 26 - d * 3, hx + 44 + d * 7, groundY + 30 - d * 3, alpha(0xD8C8A0, 160 - d * 40));
                }
                if (lv >= 3) { shake = System.currentTimeMillis() + 60; if ((e / 120) % 2 == 0) g.fill(x, y, x + w, y + hh, alpha(0xFF3030, 40)); }
                break;
            }
            case "gate": {   // スタートゲートが開く(左右の扉)
                double open = Math.min(1, e / 700.0);
                int half = (int) (w / 2 * (1 - open));
                g.fill(x, y, x + half, y + hh, 0xFF5A4630); g.fill(x + w - half, y, x + w, y + hh, 0xFF5A4630);
                for (int b = 0; b < 5; b++) { g.fill(x + half - 3, y + b * hh / 5, x + half, y + b * hh / 5 + 3, 0xFFC8C0A8); g.fill(x + w - half, y + b * hh / 5, x + w - half + 3, y + b * hh / 5 + 3, 0xFFC8C0A8); }
                if (e > 700) {
                    int n = lv;
                    for (int i = 0; i < n + 1; i++) drawHorse(g, x + w - (int) ((e - 700 + i * 120) * 0.5) % (w + 60), groundY - (i % 3) * 7, 2, e, true, false, i);
                    if (lv >= 3) h.tCenter(g, "ゲート開放!!", x + w / 2, y + 10, 0xFFFFD34D);
                }
                break;
            }
            case "photo": {   // 写真判定
                if ((e / 140) % 2 == 0 || e > 900) g.fill(x, y, x + w, y + hh, alpha(0xFFFFFF, e < 200 ? 200 : 60));
                g.fill(x + w / 2 - 60, y + 12, x + w / 2 + 60, y + hh - 12, 0xCC101418);
                g.fill(x + w / 2 - 60, y + 12, x + w / 2 + 60, y + 14, 0xFFFFD34D); g.fill(x + w / 2 - 60, y + hh - 14, x + w / 2 + 60, y + hh - 12, 0xFFFFD34D);
                bigText(h, g, "写真判定", x + w / 2, y + 22, 1.8f, 0xFFFFFFFF);
                if (e > 900) bigText(h, g, lv >= 3 ? "ハナ差で 1着!" : lv == 2 ? "…ほぼ同着?" : "判定中…", x + w / 2, y + 48, 1.2f, lv >= 3 ? 0xFFFFD34D : 0xFFB8C4CC);
                break;
            }
            case "fanfare": {   // ファンファーレ(音符が駆け上がる)
                int n = 3 + lv * 2;
                for (int i = 0; i < n; i++) {
                    long le = e - i * 120L;
                    if (le < 0 || le > 1300) continue;
                    int nx = x + 30 + (int) (rnd(i * 5) * (w - 60)), ny = y + hh - 8 - (int) (le * (hh - 10) / 1300.0);
                    g.fill(nx, ny, nx + 6, ny + 5, i % 2 == 0 ? 0xFFFFD34D : 0xFFFF7BE0); g.fill(nx + 5, ny - 10, nx + 7, ny + 3, 0xFFFFFFFF);
                }
                if (lv >= 2) bigText(h, g, lv >= 3 ? "ファンファーレ!!" : "パッパカパー", x + w / 2, y + 10, lv >= 3 ? 2.0f : 1.4f, 0xFFFFE08A);
                break;
            }
            case "premium": {   // GOLDEN HORSE(金の馬が駆け抜ける)
                g.fill(x, y, x + w, y + hh, alpha(0xFFC83A, 60 + (int) (40 * Math.sin(e / 80.0))));
                for (int i = 0; i < 4; i++) {
                    int hx = x + w - (int) (((e + i * 260) % 1400) * (w + 80) / 1400.0);
                    drawHorse(g, hx, groundY - (i % 2) * 6, 2, e, true, false, i);
                    g.fill(hx, groundY + 24, hx + 40, groundY + 28, 0xAAFFE08A);
                }
                bigText(h, g, "GOLDEN HORSE!!", x + w / 2, y + 6, 2.0f + (float) (0.15 * Math.sin(e / 70.0)), 0xFFFFE08A);
                for (int i = 0; i < 4; i++) burst(g, x + 60 + (int) (rnd(i * 23) * (w - 120)), y + 30, ((e + i * 200) % 900) / 900.0, 0xFFFFD34D, 14, 26);
                break;
            }
            case "thunder": {   // 稲妻と閃光
                long[] flash = lv == 1 ? new long[]{400} : lv == 2 ? new long[]{300, 700} : new long[]{200, 420, 800, 1000};
                for (long f : flash) if (e >= f && e < f + 110) {
                    g.fill(x, y, x + w, y + hh, alpha(lv >= 3 ? 0xFFB0B0 : 0xFFFFFF, e < f + 40 ? 230 : 120));
                    int bx = x + 60 + (int) (rnd(f) * (w - 120)), by = y;
                    for (int s = 0; s < 8; s++) {
                        int nx = bx + (int) (rnd(f + s * 7) * 24) - 12;
                        g.fill(Math.min(bx, nx), by, Math.max(bx, nx) + 3, by + hh / 8 + 2, 0xFFFFF58A);
                        bx = nx; by += hh / 8;
                    }
                }
                if (lv >= 2 && e > 200 && e < 1400) h.tCenter(g, lv == 2 ? "ゴロゴロ…" : "ドォォン!!", x + w / 2, y + hh / 2 - 4, lv == 2 ? 0xFFFFFFFF : 0xFFFFD34D);
                break;
            }
            case "eyes": {   // 大きな瞳がひらく
                double open = Math.min(1, e / 450.0);
                if (e > 1500) open = Math.max(0, 1 - (e - 1500) / 300.0);
                int cx = x + w / 2, cy = y + hh / 2 - 6, rx = 46, ry = (int) (20 * open);
                g.fill(x, y, x + w, y + hh, 0x88000000);
                for (int dy = -ry; dy <= ry; dy++) {
                    int half = (int) (rx * Math.sqrt(1 - (dy / (double) Math.max(1, ry)) * (dy / (double) Math.max(1, ry))));
                    g.fill(cx - half, cy + dy, cx + half, cy + dy + 1, 0xFFF4F0E4);
                }
                int ir = (int) (14 * open);
                int ic = lv == 1 ? 0xFF3A78D8 : lv == 2 ? 0xFFF29A2E : ((e / 120) % 2 == 0 ? 0xFFE0302A : 0xFFFF7A6A);
                for (int dy = -ir; dy <= ir; dy++) { int half = (int) Math.sqrt(Math.max(0, ir * ir - dy * dy)); g.fill(cx - half, cy + dy, cx + half, cy + dy + 1, ic); }
                int pr = (int) (6 * open);
                g.fill(cx - pr, cy - pr, cx + pr, cy + pr, 0xFF101010);
                if (lv >= 2 && e > 500) h.tCenter(g, lv == 2 ? "!" : "!!!", cx, y + 4, 0xFFFFD34D);
                break;
            }
            case "dust": {   // 砂煙の中から馬が飛び出す
                int n = 10 + lv * 4;
                for (int i = 0; i < n; i++) {
                    long le = e - i * 60L;
                    if (le < 0 || le > 1400) continue;
                    double k = le / 1400.0;
                    int px = x + w - 30 - (int) (k * (w - 40)) + (int) (rnd(i) * 30), py = y + hh - 28 - (int) (rnd(i + 50) * 22), sz = 6 + (int) (k * 14);
                    g.fill(px, py, px + sz, py + sz, alpha(lv >= 3 ? 0xF2D27A : 0xD8D0C4, (int) (200 * (1 - k))));
                }
                if (e > 600 && e < 1500) drawHorse(g, x + w - (int) ((e - 600) * (w + 40) / 900.0), groundY, 2, e, true, false, 1);
                if (lv >= 2 && e > 300 && e < 1300) h.tCenter(g, "ドドドド…", x + w / 2, y + 6, 0xFFFFFFFF);
                break;
            }
            default: {   // カットイン: 騎手の叫び
                double k = Math.min(1, e / 260.0);
                if (e > 1650) k = Math.max(0, 1 - (e - 1650) / 250.0);
                int bandH = 44, by = y + (hh - bandH) / 2 - 8, bw = (int) (w * k);
                int c1 = lv == 1 ? 0xFF2A4A8A : lv == 2 ? 0xFF8A4A1A : 0xFF8A1A1A, c2 = lv == 1 ? 0xFF5A8AE0 : lv == 2 ? 0xFFFFB84A : 0xFFFF5A4A;
                g.fill(x, by, x + bw, by + bandH, c1);
                for (int i = -2; i < w / 16 + 2; i++) { int lx = x + i * 16 + (int) ((e / 12) % 16); g.fill(Math.max(x, lx), by + 2, Math.min(x + bw, lx + 5), by + bandH - 2, alpha(c2, 130)); }
                // 騎手の顔(ヘルメットと顔)
                int fx = x + 24 + (int) ((1 - k) * -80);
                g.fill(fx, by + 6, fx + 30, by + 14, lv >= 3 ? 0xFFE0302A : 0xFF3A78D8); g.fill(fx - 3, by + 12, fx + 33, by + 16, 0xFF202020);
                g.fill(fx + 2, by + 16, fx + 28, by + 38, 0xFFF0C8A0); g.fill(fx + 6, by + 22, fx + 11, by + 26, 0xFF202020); g.fill(fx + 19, by + 22, fx + 24, by + 26, 0xFF202020);
                g.fill(fx + 9, by + 30, fx + 21, by + 33, 0xFF8E1B1B);
                String[] says = {"いくぞ!", "まくれっ!", "ここだぁッ!!"};
                if (e > 200) bigText(h, g, says[lv - 1], x + w / 2 + 30, by + 10, lv >= 3 ? 2.2f : 1.8f, lv >= 3 ? 0xFFFFE08A : 0xFFFFFFFF);
                break;
            }
        }
    }

    // ---- 告知・バトル・ラッシュ・終了
    private void drawPhase(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t, Phase p) {
        long e = t - p.s, d = p.e - p.s;
        switch (p.kind) {
            case "announce": {
                String k = Json.str(p.data, "kind", "BIG");
                int c = k.equals("BIG") ? 0xFFFFD34D : k.equals("REG") ? 0xFF8FE0FF : 0xFFFF9A4A;
                if ((e / 90) % 2 == 0) g.fill(x, y, x + w, y + hh, alpha(c, 70));
                for (int i = 0; i < 5; i++) burst(g, x + 60 + (int) (rnd(i * 31) * (w - 120)), y + 16 + (int) (rnd(i * 37) * (hh - 60)), ((e + i * 170) % 900) / 900.0, i % 2 == 0 ? c : 0xFFFFFFFF, 16, 30);
                String txt = k.equals("BIG") ? "BIG BONUS!!" : k.equals("REG") ? "REG BONUS!" : "HORSE RUSH!!";
                float sc = 2.6f + (float) (0.25 * Math.sin(e / 90.0));
                bigText(h, g, txt, x + w / 2, y + hh / 2 - 20, sc, c);
                h.tCenter(g, k.equals("RUSH") ? "ホースラッシュ 直撃!  10Gを1セットとして連チャンを狙え" : k.equals("BIG") ? "30G  終わったらバトル。勝てばホースラッシュ!" : "12G  ボーナスゲーム", x + w / 2, y + hh / 2 + 18, 0xFFFFFFFF);
                break;
            }
            case "battle": {
                boolean win = Json.b(p.data, "win", false);
                g.fill(x, y, x + w, y + hh, 0xAA000000);
                bigText(h, g, "BATTLE!!", x + w / 2, y + 4, 1.8f, (e / 100) % 2 == 0 ? 0xFFFF5A4A : 0xFFFFD34D);
                // 2本のレーン: 青=あなたの馬 赤=ライバル。ゴールに向かって競る
                long run = 2600;
                double k = Math.min(1.0, e / (double) run);
                double lead = Math.sin(k * Math.PI * 3) * 0.06 * (1 - k);   // 抜きつ抜かれつ
                double me = k * 0.9 + (win ? lead + 0.04 * k : lead - 0.04 * k), rv = k * 0.9 - (win ? lead + 0.04 * k : lead - 0.04 * k);
                int laneW = w - 80;
                for (int lane = 0; lane < 2; lane++) {
                    int ly = y + 34 + lane * 22;
                    g.fill(x + 20, ly + 18, x + w - 20, ly + 20, 0xFFB98B55);
                    double pos = lane == 0 ? me : rv;
                    int hx = x + 20 + (int) (pos * laneW);
                    drawHorse(g, hx, ly - 12, 1, e, true, false, lane);
                    g.fill(hx + 2, ly + 2, hx + 10, ly + 6, lane == 0 ? 0xFF3A78D8 : 0xFFE0302A);
                }
                g.fill(x + w - 22, y + 30, x + w - 18, y + hh - 22, 0xFFFFFFFF);
                if (e > run) { bigText(h, g, win ? "WIN!!  ホースラッシュへ" : "LOSE…", x + w / 2, y + hh - 26, 1.6f, win ? 0xFFFFE08A : 0xFF9AA6B0); }
                break;
            }
            case "add": {
                g.fill(x, y, x + w, y + hh, alpha(0xFFD34D, (int) (60 * (1 - e / (double) d))));
                bigText(h, g, "+" + Json.l(p.data, "n", 0) + "G 上乗せ!", x + w / 2, y + hh / 2 - 14, 2.2f + (float) Math.min(0.8, e / 300.0), 0xFFFFE08A);
                for (int i = 0; i < 2; i++) burst(g, x + 80 + i * (w - 160), y + hh / 2, ((e + i * 150) % 800) / 800.0, 0xFFFFD34D, 14, 26);
                break;
            }
            case "rushStart": {
                g.fill(x, y, x + w, y + hh, alpha(0xFF4A1A, 90));
                bigText(h, g, "HORSE RUSH 突入!", x + w / 2, y + hh / 2 - 14, 2.2f + (float) (0.2 * Math.sin(e / 80.0)), 0xFFFFE08A);
                break;
            }
            case "rushSet": {
                boolean cont = Json.b(p.data, "cont", false);
                g.fill(x, y, x + w, y + hh, alpha(cont ? 0xFFB02A : 0x202830, 90));
                bigText(h, g, cont ? "継続!!  " + (Json.i(p.data, "n", 1) + 1) + "セット目へ" : "ラッシュ終了", x + w / 2, y + hh / 2 - 14, cont ? 2.0f : 1.8f, cont ? 0xFFFFE08A : 0xFFB8C4CC);
                if (cont) for (int i = 0; i < 3; i++) burst(g, x + 70 + i * (w - 140) / 2, y + hh / 2, ((e + i * 150) % 800) / 800.0, 0xFFFFD34D, 14, 26);
                break;
            }
            default: {   // end
                g.fill(x, y, x + w, y + hh, 0xAA000000);
                bigText(h, g, "BONUS END", x + w / 2, y + 10, 1.8f, 0xFFFFFFFF);
                bigText(h, g, "合計 +" + Json.l(p.data, "total", 0) + "枚", x + w / 2, y + 36, 2.2f, 0xFFFFE08A);
                if (e < 1500) for (int i = 0; i < 3; i++) burst(g, x + 90 + i * (w - 180) / 2, y + 40, ((e + i * 220) % 900) / 900.0, i % 2 == 0 ? 0xFFFFD34D : 0xFFFF7BE0, 16, 30);
                break;
            }
        }
    }

    // ------------------------------------------------------------------ 台の全体
    private int symAt(int reel, long pos) { return strips[reel][(int) Math.floorMod(pos, 21L)]; }

    private static double easeOut(double x) { x = Math.max(0, Math.min(1, x)); return 1 - Math.pow(1 - x, 3); }

    /** リールの位置(コマ数)。回転中はほぼ一定の速さで進み、止まる直前に減速して目標に合う。フリーズ中は止まって見える。 */
    private double reelPos(int i, long t) {
        if (!running) return reels[i];
        long dt = t - t0;
        if (dt >= stopAt[i]) return reels[i];
        long te = dt;
        if (freeze) te = dt <= 700 ? dt : dt <= 1600 ? 700 : dt - 900;   // 700msでぴたっと止まり、0.9秒後にまた回る
        long base = 1200 + 600L * i;
        double travel = 36 + 12 * i;
        double k = Math.max(0, Math.min(1, te / (double) base));
        double f = k < 0.72 ? k / 0.72 * 0.86 : 0.86 + 0.14 * easeOut((k - 0.72) / 0.28);
        return reels[i] - travel * (1 - f);
    }

    /** 台枠の色(予告のランプ)。 */
    private int lampColor(long t) {
        if (!running) return 0;
        long dt = t - t0;
        if (lamp.isEmpty() || dt > stopAt[2] + 800) return 0;
        switch (lamp) {
            case "blue": return 0xFF3A8AFF;
            case "green": return 0xFF3FD06A;
            case "red": return (dt / 140) % 2 == 0 ? 0xFFFF3A3A : 0xFFFF9A9A;
            default: { int[] cs = {0xFFFF4A4A, 0xFFFFD34D, 0xFF4AFF7A, 0xFF4AB8FF, 0xFFD04AFF}; return cs[(int) ((dt / 90) % 5)]; }
        }
    }

    private void marquee(GuiGraphicsExtractor g, int x, int y, int w, int h, long t, boolean fast, int lampC) {
        int step = 10, nx = w / step, ny = h / step;
        int total = 2 * (nx + ny);
        long phase = t / (fast ? 70 : 260);
        int[] cols = {0xFFFFD34D, 0xFFFF5A5A, 0xFF66E0FF, 0xFFFF7BE0};
        for (int i = 0; i < total; i++) {
            int bx, by;
            if (i < nx) { bx = x + i * step; by = y; }
            else if (i < nx + ny) { bx = x + w - 4; by = y + (i - nx) * step; }
            else if (i < 2 * nx + ny) { bx = x + w - 4 - (i - nx - ny) * step; by = y + h - 4; }
            else { bx = x; by = y + h - 4 - (i - 2 * nx - ny) * step; }
            boolean on = Math.floorMod(i - phase, 3) == 0 || lampC != 0;
            int c = lampC != 0 ? lampC : fast ? cols[(int) Math.floorMod(i / 3 + phase / 3, 4)] : 0xFFFFD34D;
            g.fill(bx, by, bx + 4, by + 4, on ? c : 0xFF3A2A12);
        }
    }

    /** 台を描く。(px,py)=パネルの左上。戻り値は使わない。 */
    void draw(CasinoScreen h, GuiGraphicsExtractor g, int px, int py, int pw, int ph, long t) {
        int sw = pw - 24;
        drawStage(h, g, px + 12, py + 30, sw, 84, t);
        int rx = px + (pw - REEL_TOTAL) / 2, ry = py + 130;
        int lampC = lampColor(t);
        boolean spinning = running && t - t0 < stopAt[2];
        marquee(g, rx - 14, ry - 14, REEL_TOTAL + 28, CELL * 3 + 28, t, spinning || (running && !phases.isEmpty()), lampC);
        g.fill(rx - 6, ry - 6, rx + REEL_TOTAL + 6, ry + CELL * 3 + 6, 0xFF0C1410);
        for (int i = 0; i < 3; i++) {
            int x = rx + i * (RW + GAP);
            g.fill(x, ry, x + RW, ry + CELL * 3, 0xFF202620);
            double pos = reelPos(i, t);
            int base = (int) Math.floor(pos);
            double frac = pos - base;
            int clip1 = ry, clip2 = ry + CELL * 3;
            for (int r = -2; r <= 2; r++) {
                int sy = ry + CELL + (int) Math.round((r - frac) * CELL);
                if (sy + CELL <= clip1 || sy >= clip2) continue;
                int sym = symAt(i, base + r);
                int a = Math.max(sy + 1, clip1), b = Math.min(sy + CELL - 1, clip2);
                if (b <= a) continue;
                g.fill(x + 2, a, x + RW - 2, b, 0xFFF4EFD8);
                g.fill(x + 2, a, x + RW - 2, Math.min(b, a + 1), 0xFFFFFFFF);
                sprite(g, SlotArt.ICON[sym], x + (RW - 42) / 2, sy + 1, 3, false, clip1, clip2);
            }
            // 中段以外は暗くして、有効ラインをはっきり
            g.fill(x, ry, x + RW, ry + CELL, 0x99000000);
            g.fill(x, ry + CELL * 2, x + RW, ry + CELL * 3, 0x99000000);
            boolean stopped = !running || t - t0 >= stopAt[i];
            if (stopped) {   // 止まったコマに光
                g.fill(x, ry + CELL, x + RW, ry + CELL + 1, 0xFFFFD34D); g.fill(x, ry + CELL * 2 - 1, x + RW, ry + CELL * 2, 0xFFFFD34D);
            }
        }
        // 有効ラインの目印(中段)
        g.fill(rx - 12, ry + CELL + CELL / 2 - 1, rx - 4, ry + CELL + CELL / 2 + 1, 0xFFFF5A4A);
        g.fill(rx + REEL_TOTAL + 4, ry + CELL + CELL / 2 - 1, rx + REEL_TOTAL + 12, ry + CELL + CELL / 2 + 1, 0xFFFF5A4A);
        // 左: 台のデータ  右: 状態
        drawData(h, g, px + 10, ry - 6, rx - 28 - px, CELL * 3 + 12);
        drawState(h, g, rx + REEL_TOTAL + 20, ry - 6, px + pw - 10 - (rx + REEL_TOTAL + 20), CELL * 3 + 12, t);
        h.tCenter(g, "有効ライン: 中段のみ  /  赤7・BAR・馬の3つ揃いでボーナス", px + pw / 2, ry + CELL * 3 + 12, DIM);
    }

    private void drawData(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh) {
        g.fill(x, y, x + w, y + hh, 0xFF0F1A14); g.fill(x, y, x + w, y + 1, LINE); g.fill(x, y + hh - 1, x + w, y + hh, LINE);
        int ty = y + 6;
        h.tText(g, "台データ", x + 6, ty, GOLD); ty += 13;
        long games = Json.l(info, "games", 0), bc = Json.l(info, "big", 0) + Json.l(info, "reg", 0) + Json.l(info, "rush", 0), diff = Json.l(info, "diff", 0);
        h.tText(g, h.fit("総回転 " + games + "G", w - 10), x + 6, ty, TEXT); ty += 11;
        h.tText(g, h.fit("ハマり " + Json.l(info, "since", 0) + "G", w - 10), x + 6, ty, TEXT); ty += 11;
        h.tText(g, h.fit("BIG " + Json.l(info, "big", 0) + " REG " + Json.l(info, "reg", 0), w - 10), x + 6, ty, 0xFFFF7A6A); ty += 11;
        h.tText(g, h.fit("RUSH " + Json.l(info, "rush", 0) + " 1/" + (bc > 0 ? Math.round(games / (double) bc) : 0), w - 10), x + 6, ty, 0xFFFFE08A); ty += 11;
        h.tText(g, h.fit("当日 " + Json.l(info, "today", 0) + "G", w - 10), x + 6, ty, DIM); ty += 11;
        h.tText(g, h.fit("差枚 " + (diff > 0 ? "+" : "") + diff, w - 10), x + 6, ty, diff >= 0 ? GREEN : 0xFFFF7A6A); ty += 11;
        h.tText(g, h.fit("最大 " + Json.l(info, "maxOut", 0) + "枚", w - 10), x + 6, ty, DIM); ty += 11;
        List<Object> hist = Json.list(info, "hist");
        if (!hist.isEmpty()) {
            h.tText(g, "直近", x + 6, ty, DIM); ty += 10;
            for (int i = 0; i < hist.size() && i < 3 && ty < y + hh - 8; i++) {
                Map<String, Object> m = Json.obj0(hist.get(i));
                h.tText(g, Json.str(m, "kind", "") + " +" + Json.l(m, "total", 0), x + 6, ty, DIM); ty += 10;
            }
        }
    }

    private void drawState(CasinoScreen h, GuiGraphicsExtractor g, int x, int y, int w, int hh, long t) {
        g.fill(x, y, x + w, y + hh, 0xFF0F1A14); g.fill(x, y, x + w, y + 1, LINE); g.fill(x, y + hh - 1, x + w, y + hh, LINE);
        String mode = running ? (t - t0 < stopAt[2] + 250 ? modeBefore : modeAfter) : modeAfter;
        int ty = y + 6;
        h.tText(g, "いまの状態", x + 6, ty, GOLD); ty += 14;
        switch (mode) {
            case "BIG": h.tText(g, "BIG BONUS", x + 6, ty, 0xFFFF7A6A); ty += 12; h.tText(g, "残り " + left + "G", x + 6, ty, TEXT); break;
            case "REG": h.tText(g, "REG BONUS", x + 6, ty, 0xFF8FE0FF); ty += 12; h.tText(g, "残り " + left + "G", x + 6, ty, TEXT); break;
            case "RUSH": h.tText(g, "HORSE RUSH", x + 6, ty, 0xFFFFE08A); ty += 12; h.tText(g, sets + "セット目", x + 6, ty, TEXT); ty += 11; h.tText(g, "残り " + left + "G", x + 6, ty, TEXT); break;
            default: h.tText(g, "通常", x + 6, ty, TEXT); ty += 12; h.tText(g, "ボーナスを", x + 6, ty, DIM); ty += 11; h.tText(g, "ねらえ", x + 6, ty, DIM);
        }
        ty += 14;
        if (!mode.equals("NORMAL")) { h.tText(g, "獲得", x + 6, ty, DIM); ty += 11; h.tText(g, "+" + bonusTotal, x + 6, ty, 0xFFFFE08A); ty += 13; h.tText(g, "賭け金なし", x + 6, ty, GREEN); }
        else if (running && !label.isEmpty() && t - t0 >= stopAt[2]) { h.tText(g, h.fit(label, w - 10), x + 6, ty, payout > 0 ? GREEN : DIM); }
    }

    /** 払い出しの説明(2行)。 */
    static String[] payTable() {
        return new String[]{
                "ベル×3=2.4倍  スイカ×3=3倍  左のチェリー=1.2倍  リプレイ×3=賭け金が戻る  チャンス目はボーナスのチャンス",
                "ボーナス中は賭け金がかからず、ベルがよく出る。席を立つと、残りは自動で消化して精算します"};
    }
}
