package com.keiba.mc.client;

import com.keiba.core.Json;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.*;

/** レース中の HUD: 順位表+進行バー+実況字幕。サーバーが RaceHudS2C/CommentaryS2C で送る内容をそのまま描く。 */
public final class RaceHud {
    private RaceHud() {
    }

    private static final class Line {
        final String text;
        final int emph;
        final long until;

        Line(String t, int e, long u) {
            text = t;
            emph = e;
            until = u;
        }
    }

    private static Map<String, Object> hud = null;
    private static long hudAt = 0;
    private static final Deque<Line> lines = new ArrayDeque<>();
    private static boolean visible = true;

    public static void toggle() {
        visible = !visible;
    }

    // ---- 観戦ヘルプの ON/OFF(コマンドで切り替え。設定は config/keiba-client.properties に残す)
    private static Boolean helpOn = null;

    private static java.nio.file.Path helpFile() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("keiba-client.properties");
    }

    public static boolean helpEnabled() {
        if (helpOn == null) {
            helpOn = Boolean.TRUE;
            try {
                java.nio.file.Path f = helpFile();
                if (java.nio.file.Files.exists(f)) {
                    java.util.Properties pr = new java.util.Properties();
                    try (java.io.InputStream in = java.nio.file.Files.newInputStream(f)) {
                        pr.load(in);
                    }
                    helpOn = !"false".equals(pr.getProperty("help", "true"));
                }
            } catch (java.io.IOException | RuntimeException ignored) {
            }
        }
        return helpOn;
    }

    /** on=true/false、null なら切り替え。返り値は変更後。 */
    public static boolean setHelp(Boolean on) {
        helpOn = on == null ? !helpEnabled() : on;
        try {
            java.nio.file.Path f = helpFile();
            java.nio.file.Files.createDirectories(f.getParent());
            java.util.Properties pr = new java.util.Properties();
            pr.setProperty("help", String.valueOf(helpOn));
            try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(f)) {
                pr.store(out, "keiba client");
            }
        } catch (java.io.IOException | RuntimeException ignored) {
        }
        return helpOn;
    }

    // ---- 左上の状態ゲージ(馬券受付中・パドック・ゲート入り・レース中・次のレース)
    // 上から順に: レースのゲージ / セール会場のゲージ / 競り中の1頭ごとのゲージ(出ているものだけ詰めて並べる)
    private static final class BarState {
        String label = "", time = "", sub = "";
        int color = 0xE3B64F;
        double frac = 0;
        long at = 0;

        boolean visible() {
            return at > 0 && System.currentTimeMillis() - at < 4000;
        }
    }

    // 席に座っている間に、いまのセール馬と値段を画面上に出す(サーバーが1秒おきに送る)
    private static Map<String, Object> sale = null;
    private static long saleAt = 0;

    /** いま席のパネルが出ているか(入札のキー・ボタンが使えるか)。 */
    public static boolean saleVisible() {
        return sale != null && System.currentTimeMillis() - saleAt < 4000;
    }

    public static Map<String, Object> saleData() {
        return saleVisible() ? sale : null;
    }

    private static final String[] BAR_KEYS = { "bar", "sbar", "lbar" };
    private static final BarState[] BARS = { new BarState(), new BarState(), new BarState() };

    public static void reset() {
        hud = null;
        train = null;
        lines.clear();
    }

    /** 観客席のヘルプ(右上)。サーバーが観客席にいる間だけ送り続け、途切れたら数秒で消す。 */
    private static List<String> help = new ArrayList<>();
    private static long helpAt = 0;

    // ---- 左下の、消えていくログ(ファンレター・請求書など)
    private static final class LogLine {
        final String kind, text;
        final long at;
        LogLine(String kind, String text, long at) { this.kind = kind; this.text = text; this.at = at; }
    }
    private static final java.util.LinkedList<LogLine> LOGS = new java.util.LinkedList<>();
    private static final long LOG_LIFE_MS = 9000, LOG_FADE_MS = 1500;

    private static void renderLog(GuiGraphicsExtractor g) {
        if (LOGS.isEmpty())
            return;
        long now = System.currentTimeMillis();
        LOGS.removeIf(l -> now - l.at > LOG_LIFE_MS);
        Font f = Minecraft.getInstance().font;
        int y = g.guiHeight() - 48;
        for (int i = LOGS.size() - 1; i >= 0; i--) {   // 新しいものを下に、古いものを上へ
            LogLine l = LOGS.get(i);
            long age = now - l.at;
            int a = age > LOG_LIFE_MS - LOG_FADE_MS ? (int) (255 * (LOG_LIFE_MS - age) / LOG_FADE_MS) : 255;
            if (a <= 8)
                continue;
            int w = Math.min(g.guiWidth() / 2, f.width(l.text) + 10);
            String t = f.width(l.text) > w - 10 ? f.plainSubstrByWidth(l.text, w - 14) + "…" : l.text;
            int accent = l.kind.equals("letter") ? 0xF4A6C7 : l.kind.equals("invoice") ? 0x8EC5FF : l.kind.equals("warn") ? 0xE0645C : 0xE3B64F;
            g.fill(4, y - 2, 4 + w, y + 10, ((a * 176 / 255) << 24) | 0x101C16);
            g.fill(4, y - 2, 6, y + 10, (a << 24) | accent);
            g.text(f, t, 10, y, (a << 24) | 0xE8EFE9, false);
            y -= 14;
        }
    }

    public static void onHud(String json) {
        try {
            Map<String, Object> m = Json.parseObject(json);
            if (m.containsKey("log")) {
                Map<String, Object> lm = Json.obj(m, "log");
                LOGS.addLast(new LogLine(Json.str(lm, "kind", "info"), Json.str(lm, "text", ""), System.currentTimeMillis()));
                while (LOGS.size() > 8)
                    LOGS.removeFirst();
                return;
            }
            if (m.containsKey("helpEnable")) {
                String hm = Json.str(m, "helpMode", "on");
                boolean on = hm.equals("toggle") ? setHelp(null) : setHelp(hm.equals("on"));
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null)
                    mc.player.sendSystemMessage(net.minecraft.network.chat.Component
                            .literal("観戦ヘルプを" + (on ? "表示" : "非表示") + "にしました"));
                return;
            }
            if (m.containsKey("train")) {   // 訓練場(坂路ダッシュ・ポスト巡り)の走っている間の表示
                Map<String, Object> tm = Json.obj(m, "train");
                train = tm.isEmpty() ? null : tm;
                trainAt = System.currentTimeMillis();
                return;
            }
            if (m.containsKey("sale")) {
                Map<String, Object> sm = Json.obj(m, "sale");
                sale = sm.isEmpty() ? null : sm;
                saleAt = System.currentTimeMillis();
                return;
            }
            for (int bi = 0; bi < BAR_KEYS.length; bi++) {
                if (!m.containsKey(BAR_KEYS[bi]))
                    continue;
                Map<String, Object> b = Json.obj(m, BAR_KEYS[bi]);
                BarState bs = BARS[bi];
                if (b.isEmpty()) {
                    bs.at = 0;
                } else {
                    bs.label = Json.str(b, "label", "");
                    bs.time = Json.str(b, "time", "");
                    bs.sub = Json.str(b, "sub", "");
                    bs.color = Json.i(b, "color", 0xE3B64F);
                    bs.frac = Json.d(b, "frac", 0);
                    bs.at = System.currentTimeMillis();
                }
                return;
            }
            if (m.containsKey("help")) {
                List<String> hl = new ArrayList<>();
                for (Object o : Json.list(m, "help"))
                    hl.add(String.valueOf(o));
                help = hl;
                helpAt = System.currentTimeMillis();
                return;
            }
            hud = m.isEmpty() || Json.b(m, "end", false) ? null : m;
            hudAt = System.currentTimeMillis();
        } catch (RuntimeException e) {
            hud = null;
        }
    }

    public static void onCommentary(String text, int emphasis, double raceTimeSec) {
        long now = System.currentTimeMillis();
        lines.addLast(new Line(text, emphasis, now + 5500 + Math.min(4000, text.length() * 60L)));
        while (lines.size() > 6)
            lines.removeFirst(); // 順位の読み上げは1回で4〜5行出るので、少し多めに残す
    }

    private static String fmt(double t) {
        int m = (int) (t / 60);
        double s = t - m * 60;
        return m + ":" + String.format("%04.1f", s);
    }

    /** キー名の目印({camera} など)を、いまの割り当てに置き換える。 */
    private static String keys(String s) {
        return s.replace("{camera}", ClientSetup.KEY_CAMERA.getTranslatedKeyMessage().getString())
                .replace("{hud}", ClientSetup.KEY_HUD.getTranslatedKeyMessage().getString())
                .replace("{terminal}", ClientSetup.KEY_TERMINAL.getTranslatedKeyMessage().getString());
    }

    /** 画面右上の観戦ヘルプ。観戦中(カメラが動いている間)は出さない。 */
    private static void renderHelp(GuiGraphicsExtractor g) {
        if (!helpEnabled() || help.isEmpty() || System.currentTimeMillis() - helpAt > 3500 || RaceCamera.active())
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null)
            return;
        Font f = mc.font;
        List<net.minecraft.network.chat.Component> cs = new ArrayList<>();
        int w = 0;
        for (String s : help) {
            net.minecraft.network.chat.Component c = net.minecraft.network.chat.Component.literal(keys(s));
            cs.add(c);
            w = Math.max(w, f.width(c.getVisualOrderText()));
        }
        int sw = g.guiWidth(), x = sw - w - 10, y = 6, hgt = cs.size() * 11 + 6;
        g.fill(x - 4, y - 3, sw - 3, y - 3 + hgt, 0xA0101C16);
        g.fill(x - 4, y - 3, x - 3, y - 3 + hgt, 0xFFE3B64F);
        for (net.minecraft.network.chat.Component c : cs) {
            g.text(f, c.getVisualOrderText(), x, y, 0xFFE8EFE9, false);
            y += 11;
        }
    }

    private static final int BAR_H = 34;

    private static boolean barVisible() {
        for (BarState b : BARS)
            if (b.visible())
                return true;
        return false;
    }

    /** ゲージが出ている分の下端(順位表などをその下に置く)。 */
    private static int barsBottom() {
        int y = 6;
        for (BarState b : BARS)
            if (b.visible())
                y += BAR_H + 4;
        return y + 2;
    }

    /** 画面左上: 状態ごとのゲージ(段階名・残り時間・レース名・進み具合)。レース → セール → 1頭ごと、の順に下へ並べる。 */
    private static void renderBar(GuiGraphicsExtractor g) {
        if (!barVisible())
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null)
            return;
        Font f = mc.font;
        int sw = g.guiWidth(), bw = Math.max(170, Math.min(230, sw / 3)), x = 6, y = 6;
        for (BarState bs : BARS) {
            if (!bs.visible())
                continue;
            int col = 0xFF000000 | bs.color;
            g.fill(x, y, x + bw, y + BAR_H, 0xB0101C16);
            g.fill(x, y, x + 3, y + BAR_H, col);
            g.text(f, bs.label, x + 8, y + 4, col, false);
            if (!bs.time.isEmpty())
                g.text(f, bs.time, x + bw - 6 - f.width(bs.time), y + 4, 0xFFE8EFE9, false);
            String sub = bs.sub;
            if (f.width(sub) > bw - 14)
                sub = f.plainSubstrByWidth(sub, bw - 22) + "…";
            g.text(f, sub, x + 8, y + 16, 0xFFA7B6AD, false);
            g.fill(x + 8, y + 27, x + bw - 6, y + 31, 0xFF0C1712);
            g.fill(x + 8, y + 27, x + 8 + (int) ((bw - 14) * Math.max(0, Math.min(1, bs.frac))), y + 31, col);
            y += BAR_H + 4;
        }
    }

    /** 画面上部の中央: 席に座っている間の、いまの馬と値段。操作キーも書く。 */
    private static void renderSale(GuiGraphicsExtractor g) {
        Map<String, Object> s = saleData();
        if (s == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof com.keiba.mc.client.ui.SaleBidScreen))
            return;
        if (mc.gui.screen() instanceof com.keiba.mc.client.ui.SaleBidScreen)
            return; // ボタン画面が自分で描く
        Font f = mc.font;
        int sw = g.guiWidth(), bw = Math.max(230, Math.min(360, sw / 2)), x = (sw - bw) / 2, y = 4, h = 52;
        String phase = Json.str(s, "phase", "BID");
        long bid = Json.l(s, "bid", 0);
        g.fill(x, y, x + bw, y + h, 0xC0101C16);
        g.fill(x, y, x + bw, y + 2, 0xFFB58BE8);
        String head = "No." + Json.i(s, "no", 0) + "/" + Json.i(s, "total", 0) + "  " + Json.str(s, "name", "");
        g.text(f, f.plainSubstrByWidth(head, bw - 70), x + 6, y + 6, 0xFFE3B64F, false);
        String ph = phase.equals("PRESENT") ? "紹介" : phase.equals("BID") ? "競り" : "結果";
        String tm = (Json.l(s, "left", 0) / 1000 / 60) + ":" + String.format("%02d", (Json.l(s, "left", 0) / 1000) % 60);
        g.text(f, ph + " " + tm, x + bw - 6 - f.width(ph + " " + tm), y + 6, 0xFFE8EFE9, false);
        g.text(f, f.plainSubstrByWidth(Json.str(s, "sub", ""), bw - 12), x + 6, y + 17, 0xFFA7B6AD, false);
        String price;
        if (phase.equals("RESULT"))
            price = "SOLD".equals(Json.str(s, "status", "")) ? Json.str(s, "bidder", "") + " さんが " + com.keiba.core.Money.fmt(Json.l(s, "sold", 0)) + " で落札" : "売れ残り";
        else if (bid > 0)
            price = "現在 " + com.keiba.core.Money.fmt(bid) + "(" + Json.str(s, "bidder", "") + (Json.b(s, "leading", false) ? "・あなた" : "") + ")"
                    + (Json.b(s, "reserveMet", false) ? "" : "  最低価格未到達");
        else
            price = "開始 " + com.keiba.core.Money.fmt(Json.l(s, "start", 0));
        g.text(f, f.plainSubstrByWidth(price, bw - 12), x + 6, y + 28, Json.b(s, "leading", false) ? 0xFF4FBF7F : 0xFFE8EFE9, false);
        String toast = Json.str(s, "toast", "");
        String hint;
        if (!toast.isEmpty())
            hint = toast;
        else if (Json.b(s, "mine", false))
            hint = "あなたの出品馬です";
        else if (phase.equals("BID"))
            hint = "[" + ClientSetup.KEY_SALE_BID.getTranslatedKeyMessage().getString() + "] 入札 " + com.keiba.core.Money.fmt(Json.l(s, "minNext", 0))
                    + "  [" + ClientSetup.KEY_SALE_UP.getTranslatedKeyMessage().getString() + "] +10%  ["
                    + ClientSetup.KEY_SALE_UI.getTranslatedKeyMessage().getString() + "] ボタン画面";
        else
            hint = "";
        g.text(f, f.plainSubstrByWidth(hint, bw - 12), x + 6, y + 40, !toast.isEmpty() ? 0xFFE3B64F : 0xFF93AA9A, false);
    }

    @SuppressWarnings("unchecked")
    // ---- 訓練場の表示(坂路ダッシュ: タイムとレーンの進み・障害物の位置 / ポスト巡り: タイムと次のポスト)
    private static Map<String, Object> train = null;
    private static long trainAt = 0;

    private static void bigText(GuiGraphicsExtractor g, Font f, String s, int cx, int y, float k, int c) {
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        g.text(f, s, Math.round(cx / k - f.width(s) / 2f), Math.round(y / k), c, false);
        g.pose().popMatrix();
    }

    private static void renderTrain(GuiGraphicsExtractor g) {
        if (train == null) return;
        long now = System.currentTimeMillis();
        if (now - trainAt > 5000) { train = null; return; }
        Font f = Minecraft.getInstance().font;
        int w = g.guiWidth();
        long el = Json.l(train, "el", 0) + (now - trainAt);
        boolean sprint = "SPRINT".equals(Json.str(train, "game", ""));
        int cw = 250, x = (w - cw) / 2, y = 6;
        g.fill(x - 1, y - 1, x + cw + 1, y + 59, 0xFFFFC928);
        g.fill(x, y, x + cw, y + 58, 0xE0101114);
        g.fill(x, y, x + cw, y + 3, 0xFFFFC928);
        g.text(f, sprint ? "坂路ダッシュ" : "ポスト巡り", x + 8, y + 8, 0xFFF2F3F5, false);
        double par = Json.d(train, "par", 0);
        boolean good = !sprint || par <= 0 || el / 1000.0 <= par;
        String ts = String.format("%.1f", el / 1000.0);
        bigText(g, f, ts, x + cw - 40, y + 8, 2f, good ? 0xFF3FCF8E : 0xFFFF9F2E);
        g.text(f, "秒", x + cw - 14, y + 16, 0xFF9097A3, false);
        if (sprint) {
            int bx = x + 10, bw = cw - 20, by = y + 30;
            double frac = Json.d(train, "frac", 0);
            g.fill(bx, by, bx + bw, by + 7, 0xFF0C0D10);
            g.fill(bx, by, bx + (int) (bw * frac), by + 7, 0xFF3FCF8E);
            for (Object o : Json.list(train, "hurdles")) {
                double hf = ((Number) o).doubleValue();
                int hx = bx + (int) (bw * hf);
                g.fill(hx - 1, by - 3, hx + 1, by + 10, hf < frac ? 0xFF6B4A1F : 0xFFFF9F2E);
            }
            g.fill(bx + bw, by - 4, bx + bw + 2, by + 11, 0xFFFFFFFF);
            int mx = bx + (int) (bw * frac);
            g.fill(mx - 3, by - 4, mx + 4, by + 11, 0xFFFFC928);
            if (par > 0) g.text(f, "Sの目安 " + String.format("%.1f", par) + "秒", x + 8, y + 19, 0xFF9097A3, false);
        } else {
            int nx = (int) Json.l(train, "next", 2), tot = (int) Json.l(train, "total", 4);
            for (int i = 1; i <= tot; i++) {
                int cx = x + 14 + (i - 1) * 24, cy = y + 36;
                boolean done = i < nx, next = i == nx;
                int c = done ? 0xFF3FCF8E : next ? (((now / 250) % 2 == 0) ? 0xFFFFC928 : 0xFFFFE27A) : 0xFF3A3F49;
                g.fill(cx - 7, cy - 7, cx + 8, cy + 8, c);
                g.text(f, String.valueOf(i), cx - f.width(String.valueOf(i)) / 2, cy - 4, 0xFF111111, false);
            }
            g.text(f, "光っているポストへ", x + 8, y + 19, 0xFF9097A3, false);
            if (train.containsKey("dist")) {   // 次のポストの方向(矢印)と距離
                double ang = Json.d(train, "ang", 0), dist = Json.d(train, "dist", 0);
                String[] ar = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
                int ai = (int) Math.floorMod(Math.round(ang / 45.0), 8L);
                bigText(g, f, ar[ai], x + cw - 64, y + 26, 2f, (Math.abs(ang) < 25) ? 0xFF3FCF8E : 0xFFFFC928);
                g.text(f, String.format("%.0fm", dist), x + cw - 44, y + 34, 0xFFF2F3F5, false);
            }
            long lim = Json.l(train, "limit", 0);
            if (lim > 0) g.text(f, "制限 " + lim + "秒", x + 8, y + 49, el / 1000.0 > lim * 0.8 ? 0xFFFF9F2E : 0xFF9097A3, false);
        }
        g.text(f, "[" + ClientSetup.KEY_TRAIN_QUIT.getTranslatedKeyMessage().getString() + "] 強制終了", x + cw - 70, y + 49, 0xFF6B7280, false);
        if (el < 1300) {
            int a = 255 - (int) (el * 255 / 1300);
            bigText(g, f, "GO!", w / 2, g.guiHeight() / 3, 4f, (Math.max(0, a) << 24) | 0x3FCF8E);
        }
    }

    public static void render(GuiGraphicsExtractor g, float pt) {
        renderTrain(g);
        renderLog(g);
        renderBar(g);
        renderSale(g);
        renderHelp(g);
        if (!visible)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (!com.keiba.mc.client.RaceCamera.active())
            return;
        Font f = mc.font;
        int w = g.guiWidth(), h = g.guiHeight();
        long now = System.currentTimeMillis();
        if (hud != null && now - hudAt > 4000)
            hud = null;
        if (hud != null) {
            double dist = Json.d(hud, "dist", 2000), lead = Json.d(hud, "lead", 0), t = Json.d(hud, "t", 0);
            // 上部: レース名 / タイム / 残り距離
            int bw = 260, bx = (w - bw) / 2;
            g.fill(bx, 4, bx + bw, 30, 0xC0101C16);
            g.fill(bx, 30, bx + bw, 31, 0xFFE3B64F);
            g.text(f, Json.str(hud, "race", ""), bx + 6, 7, 0xFFE3B64F, false);
            String right = fmt(t) + "  残り" + Math.max(0, (int) (dist - lead)) + "m";
            g.text(f, right, bx + bw - 6 - f.width(right), 7, 0xFFE8EFE9, false);
            double prog = Math.max(0, Math.min(1, lead / dist));
            g.fill(bx + 6, 20, bx + bw - 6, 25, 0xFF0C1712);
            g.fill(bx + 6, 20, bx + 6 + (int) ((bw - 12) * prog), 25, 0xFF4FBF7F);
            // 左: 順位
            List<Object> rows = Json.list(hud, "rows");
            int y = barVisible() ? barsBottom() : 36, shown = Math.min(rows.size(), 18);
            g.fill(4, y - 2, 120, y + shown * 11 + 2, 0xA0101C16);
            int rank = 1;
            for (int i = 0; i < shown; i++) {
                Map<String, Object> r = (Map<String, Object>) rows.get(i);
                int silks = 0xFF000000 | Json.i(r, "silks", 0xFFFFFF);
                boolean mine = Json.b(r, "mine", false);
                g.text(f, String.valueOf(rank++), 7, y + 1, 0xFFA0A8A4, false);
                g.fill(20, y, 34, y + 10, silks);
                int lum = ((silks >> 16) & 255) + ((silks >> 8) & 255) + (silks & 255);
                String no = String.valueOf(Json.i(r, "no", 0));
                g.text(f, no, 27 - f.width(no) / 2, y + 1, lum > 380 ? 0xFF000000 : 0xFFFFFFFF, false);
                String nm = Json.str(r, "name", "");
                if (f.width(nm) > 76)
                    nm = f.plainSubstrByWidth(nm, 72) + "…";
                g.text(f, nm, 38, y + 1, mine ? 0xFFE3B64F : 0xFFE8EFE9, false);
                y += 11;
            }
            if (rows.size() > shown)
                g.text(f, "…", 38, y, 0xFF93AA9A, false);
        }
        // 実況字幕(長い行は画面幅で折り返す。emphasis 3 = 前から順の読み上げ)
        while (!lines.isEmpty() && lines.peekFirst().until < now)
            lines.removeFirst();
        // 右下に寄せる(中央は被るため)。左上のゲージ・左の順位表・右上のヘルプとも被らない
        int maxW = Math.max(150, Math.min(w / 3, 300));
        List<Object[]> out = new ArrayList<>(); // {FormattedCharSequence, 色}
        for (Line l : lines) {
            int c = l.emph >= 3 ? 0xFF9FD8FF : l.emph >= 2 ? 0xFFFF6B5E : l.emph == 1 ? 0xFFFFD66B : 0xFFE8EFE9;
            for (net.minecraft.util.FormattedCharSequence seq : f
                    .split(net.minecraft.network.chat.Component.literal(l.text), maxW))
                out.add(new Object[] { seq, c });
        }
        while (out.size() > 8)
            out.remove(0);
        int ly = h - 10 - out.size() * 12;
        for (Object[] o : out) {
            net.minecraft.util.FormattedCharSequence seq = (net.minecraft.util.FormattedCharSequence) o[0];
            int tw = f.width(seq);
            g.fill(w - tw - 11, ly - 2, w - 3, ly + 10, 0x90000000);
            g.text(f, seq, w - tw - 7, ly, (Integer) o[1], false);
            ly += 12;
        }
    }
}
