package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import com.keiba.core.Money;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * 銀行の受付(女性の行員に話しかけたとき)の専用画面。紺と金の落ち着いたデザインで、左に口座とランクのカード、右にタブ
 * (預け入れ / 引き出し / 融資 / 会員ランク / 明細)。残高はカウントアップし、成功するとコインが舞う。
 * 計算(手数料・利子・融資枠・昇格)は全部サーバー。ここは「見せ方」と「操作」だけ。
 * UNVERIFIED: 26.4 の実機未確認(TrainScreen / CasinoScreen と同じ描画の作法で書いている)。
 */
public final class BankScreen extends Screen {
    private static final int PW = 400, PH = 250;
    private static final int BG = 0xF20B1020, PANEL = 0xFF121A30, PANEL2 = 0xFF1A2442, LINE = 0xFF2E3A60, GOLD = 0xFFE0B83A, GOLD2 = 0xFF8A6D1C,
            TEXT = 0xFFF1EFE6, DIM = 0xFF98A2BE, RED = 0xFFE5646A, GREEN = 0xFF4CD6A0, BLUE = 0xFF6AA8FF, ORANGE = 0xFFFFA84A;
    private static final String[] TABS = {"預け入れ", "引き出し", "融資", "会員ランク", "明細"};

    private static final class Hit {
        final int x1, y1, x2, y2; final Runnable r;
        Hit(int x1, int y1, int x2, int y2, Runnable r) { this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2; this.r = r; }
    }

    private static final class P {
        float x, y, vx, vy; long born; int life, color, size;
    }

    private final List<Hit> hits = new ArrayList<>();
    private final List<P> parts = new ArrayList<>();
    private final Random rnd = new Random();
    private Map<String, Object> vm = new HashMap<>();
    private float sc = 1f;
    private int ox, oy;
    private boolean closing;
    private long lastFrame = now(), openAt = now();

    private int tab = 0;
    private float tabX = 0;
    private long amount = 0;
    private int loanPick = -1;
    // 演出
    private double shownBal = -1;
    private long lastEvN = -1, msgAt;
    private String msg = "";
    private boolean msgOk = true;
    private long flashAt;
    private int flashColor = GOLD;

    public BankScreen(Map<String, Object> vm) {
        super(Component.literal("keiba-bank"));
        update(vm);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (!closing) { closing = true; ClientActions.send("bank.close"); }
        UiManager.clearCurrent(null);
        super.onClose();
    }

    private static long now() { return System.currentTimeMillis(); }

    // ------------------------------------------------------------------ サーバーからの更新

    public void update(Map<String, Object> v) {
        vm = v;
        if (shownBal < 0) shownBal = Json.l(v, "balance", 0);
        String m = Json.str(v, "msg", "");
        long evN = Json.l(v, "evN", 0);
        if (!m.isEmpty()) { msg = m; msgOk = Json.b(v, "ok", true); msgAt = now(); }
        if (evN != 0 && evN != lastEvN) {
            lastEvN = evN;
            String ev = Json.str(v, "ev", "");
            amount = 0; loanPick = -1;
            if (ev.equals("upgrade")) { burst(PW / 2, 120, 46, GOLD, 120); flashAt = now(); flashColor = GOLD; }
            else if (ev.equals("dep")) { burst(70, 70, 22, GOLD, 80); flashAt = now(); flashColor = GREEN; }
            else if (ev.equals("wd")) { burst(300, 140, 22, GOLD, 80); flashAt = now(); flashColor = BLUE; }
            else burst(PW / 2, 100, 16, GOLD, 70);
        }
    }

    // ------------------------------------------------------------------ 道具(描画)

    private static int al(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF); }

    private static int mix(int a, int b, float k) {
        k = Math.max(0, Math.min(1, k));
        int r = (int) (((a >> 16) & 255) * (1 - k) + ((b >> 16) & 255) * k), gg = (int) (((a >> 8) & 255) * (1 - k) + ((b >> 8) & 255) * k), bb = (int) ((a & 255) * (1 - k) + (b & 255) * k);
        return 0xFF000000 | (r << 16) | (gg << 8) | bb;
    }

    private void rect(GuiGraphicsExtractor g, int x, int y, int w, int h, int c) { g.fill(ox + x, oy + y, ox + x + w, oy + y + h, c); }

    private void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int border) {
        rect(g, x, y, w, h, border); rect(g, x + 1, y + 1, w - 2, h - 2, fill);
    }

    private void text(GuiGraphicsExtractor g, String s, int x, int y, int c) { g.text(font, s, ox + x, oy + y, c, false); }

    private void center(GuiGraphicsExtractor g, String s, int cx, int y, int c) { g.text(font, s, ox + cx - font.width(s) / 2, oy + y, c, false); }

    private void right(GuiGraphicsExtractor g, String s, int rx, int y, int c) { g.text(font, s, ox + rx - font.width(s), oy + y, c, false); }

    private void big(GuiGraphicsExtractor g, String s, int cx, int y, float k, int c) {
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        g.text(font, s, Math.round((ox + cx) / k - font.width(s) / 2f), Math.round((oy + y) / k), c, false);
        g.pose().popMatrix();
    }

    private void bigLeft(GuiGraphicsExtractor g, String s, int x, int y, float k, int c) {
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        g.text(font, s, Math.round((ox + x) / k), Math.round((oy + y) / k), c, false);
        g.pose().popMatrix();
    }

    private void bigShadow(GuiGraphicsExtractor g, String s, int cx, int y, float k, int c) {
        big(g, s, cx + 1, y + 1, k, 0xCC000000);
        big(g, s, cx, y, k, c);
    }

    private void icon(GuiGraphicsExtractor g, String name, int x, int y, float k, int rgb) {
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        PixelIcons.draw(g, name, Math.round((ox + x) / k), Math.round((oy + y) / k), rgb);
        g.pose().popMatrix();
    }

    private void disc(GuiGraphicsExtractor g, int cx, int cy, int r, int c) {
        for (int dy = -r; dy <= r; dy++) { int dx = (int) Math.sqrt(Math.max(0, r * r - dy * dy)); rect(g, cx - dx, cy + dy, dx * 2 + 1, 1, c); }
    }

    private void glow(GuiGraphicsExtractor g, int cx, int cy, int r, int rgb, int alpha) {
        for (int i = 3; i >= 1; i--) disc(g, cx, cy, r + i * 3, al(rgb, alpha * (4 - i) / 10));
    }

    private void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, double frac, int c) {
        box(g, x, y, w, h, 0xFF080C18, LINE);
        int fw = (int) Math.round((w - 2) * Math.max(0, Math.min(1, frac)));
        if (fw > 0) { rect(g, x + 1, y + 1, fw, h - 2, c); rect(g, x + 1, y + 1, fw, Math.max(1, (h - 2) / 3), al(0xFFFFFF, 60)); }
    }

    private void btn(GuiGraphicsExtractor g, String label, int x, int y, int w, int h, int color, boolean enabled, Runnable r) {
        int base = enabled ? color : 0xFF3A4260;
        rect(g, x, y + 2, w, h, 0xFF060914);
        rect(g, x, y, w, h, enabled ? mix(base, 0xFF000000, 0.35f) : 0xFF222A44);
        rect(g, x + 1, y + 1, w - 2, h - 2, enabled ? mix(base, 0xFF000000, 0.15f) : 0xFF283050);
        rect(g, x + 1, y + 1, w - 2, 2, enabled ? al(0xFFFFFF, 70) : al(0xFFFFFF, 20));
        rect(g, x, y, 3, h, enabled ? base : 0xFF4A5170);
        center(g, label, x + w / 2, y + (h - 8) / 2 + 1, enabled ? 0xFFFFFFFF : DIM);
        if (enabled) hits.add(new Hit(x, y, x + w, y + h, r));
    }

    private void chip(GuiGraphicsExtractor g, String label, int x, int y, int w, boolean on, Runnable r) {
        box(g, x, y, w, 16, on ? mix(GOLD, 0xFF000000, 0.55f) : PANEL2, on ? GOLD : LINE);
        center(g, label, x + w / 2, y + 4, on ? TEXT : DIM);
        hits.add(new Hit(x, y, x + w, y + 16, r));
    }

    private String fit(String s, int w) { return font.width(s) <= w ? s : font.plainSubstrByWidth(s, w - 6) + "…"; }

    private void burst(int x, int y, int n, int rgb, float speed) {
        long t = now();
        for (int i = 0; i < n; i++) {
            P p = new P();
            double a = rnd.nextDouble() * Math.PI * 2, s = speed * (0.35 + rnd.nextDouble() * 0.9);
            p.x = x; p.y = y; p.vx = (float) (Math.cos(a) * s); p.vy = (float) (Math.sin(a) * s - 30); p.born = t; p.life = 800 + rnd.nextInt(700);
            p.color = rnd.nextInt(3) == 0 ? 0xFFFFFF : rgb; p.size = 1 + rnd.nextInt(2);
            parts.add(p);
        }
    }

    private void drawParts(GuiGraphicsExtractor g, float dt) {
        long t = now();
        for (Iterator<P> it = parts.iterator(); it.hasNext(); ) {
            P p = it.next();
            long age = t - p.born;
            if (age > p.life) { it.remove(); continue; }
            p.vy += 150f * dt; p.x += p.vx * dt; p.y += p.vy * dt;
            rect(g, Math.round(p.x), Math.round(p.y), p.size + 1, p.size + 1, al(p.color, 255 - (int) (255L * age / p.life)));
        }
    }

    private static String pctText(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        while (s.endsWith("0") && s.contains(".")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s + "%";
    }

    // ------------------------------------------------------------------ 描画の入口

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        hits.clear();
        long t = now();
        float dt = Math.min(0.1f, (t - lastFrame) / 1000f);
        lastFrame = t;
        g.fill(0, 0, width, height, 0xCC000000);
        sc = Math.max(0.3f, Math.min(1.5f, Math.min((width - 8f) / PW, (height - 8f) / PH)));
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        ox = Math.round((width / sc - PW) / 2f); oy = Math.round((height / sc - PH) / 2f);
        box(g, 0, 0, PW, PH, BG, GOLD2);
        rect(g, 0, 0, PW, 3, GOLD);
        // 残高のカウントアップ
        double target = Json.l(vm, "balance", 0);
        if (shownBal < 0) shownBal = target;
        shownBal += (target - shownBal) * Math.min(1.0, dt * 6.0);
        if (Math.abs(target - shownBal) < 1) shownBal = target;
        // 受付ページ
        if (!Json.str(vm, "error", "").isEmpty()) {
            center(g, Json.str(vm, "error", ""), PW / 2, 110, RED);
            btn(g, "閉じる", PW / 2 - 40, 140, 80, 20, 0xFF5A6384, true, this::onClose);
        } else {
            header(g, t);
            leftCard(g, t);
            tabs(g, t);
            switch (tab) {
                case 0: tabMoney(g, t, true); break;
                case 1: tabMoney(g, t, false); break;
                case 2: tabLoan(g, t); break;
                case 3: tabRank(g, t); break;
                default: tabHistory(g, t); break;
            }
            footer(g, t);
        }
        drawParts(g, dt);
        long fl = t - flashAt;
        if (fl < 450) rect(g, 0, 0, PW, PH, al(flashColor, (int) (60 * (1 - fl / 450f))));
        g.pose().popMatrix();
        super.extractRenderState(g);
    }

    private int rankRgb() { return 0xFF000000 | (int) Json.l(Json.obj(vm, "rank"), "rgb", 0x9AA3AE); }

    private void header(GuiGraphicsExtractor g, long t) {
        rect(g, 0, 3, PW, 28, 0xFF0E1530);
        // 金貨のエンブレム
        disc(g, 20, 17, 10, GOLD2); disc(g, 20, 17, 8, GOLD); disc(g, 20, 17, 6, mix(GOLD, 0xFF000000, 0.25f));
        center(g, "銀", 20, 13, 0xFFFFE9A0);
        text(g, "銀行", 38, 8, TEXT);
        Map<String, Object> br = Json.obj(vm, "branch");
        text(g, Json.str(br, "name", ""), 38, 19, DIM);
        Map<String, Object> rk = Json.obj(vm, "rank");
        int rc = rankRgb();
        String rt = "ランク" + Json.l(rk, "rank", 1) + " " + Json.str(rk, "name", "");
        box(g, PW - 200, 8, 136, 16, mix(rc, 0xFF000000, 0.65f), rc);
        center(g, rt, PW - 132, 12, TEXT);
        btn(g, "閉じる", PW - 56, 7, 48, 18, 0xFF5A6384, true, this::onClose);
        rect(g, 0, 31, PW, 1, LINE);
    }

    private void leftCard(GuiGraphicsExtractor g, long t) {
        box(g, 10, 38, 122, 170, PANEL, LINE);
        rect(g, 10, 38, 122, 2, GOLD);
        text(g, "あなたの預金", 18, 46, DIM);
        String bs = Money.fmt((long) Math.round(shownBal));
        float k = font.width(bs) * 1.5f > 106 ? 1.0f : 1.5f;
        bigLeft(g, bs, 18, 58, k, GOLD);
        text(g, "財布", 18, 82, DIM);
        text(g, Money.fmt(Json.l(vm, "wallet", 0)), 18, 92, TEXT);
        // 利子の見込み
        Map<String, Object> rk = Json.obj(vm, "rank");
        rect(g, 18, 108, 106, 1, LINE);
        text(g, "この時間の利子(見込み)", 18, 114, DIM);
        text(g, Money.fmt(Json.l(rk, "perEst", 0)), 18, 124, GREEN);
        text(g, "利率 " + pctText(Json.d(rk, "pct", 0)) + " ・ 残り" + Json.l(rk, "perLeftMin", 0) + "分", 18, 134, DIM);
        // ランクのメダル
        int rc = rankRgb();
        glow(g, 40, 170, 14, rc & 0xFFFFFF, 60);
        disc(g, 40, 170, 15, mix(rc, 0xFF000000, 0.4f)); disc(g, 40, 170, 12, rc);
        center(g, String.valueOf(Json.l(rk, "rank", 1)), 40, 166, 0xFF111111);
        text(g, Json.str(rk, "name", ""), 62, 160, TEXT);
        long nc = Json.l(rk, "nextCost", 0);
        text(g, Json.l(rk, "rank", 1) >= Json.l(rk, "max", 5) ? "最高ランク" : "次 " + Money.fmt(nc), 62, 171, DIM);
        long loan = Json.l(vm, "loan", 0);
        if (loan > 0) text(g, "借入 " + Money.fmt(Json.l(vm, "owed", 0)), 18, 192, Json.b(vm, "overdue", false) ? RED : ORANGE);
    }

    private void tabs(GuiGraphicsExtractor g, long t) {
        int x0 = 140, w = 50;
        float want = x0 + tab * (w + 2);
        tabX += (want - tabX) * 0.35f;
        if (Math.abs(tabX - want) < 0.5f) tabX = want;
        rect(g, x0 - 2, 56, 262, 1, LINE);
        for (int i = 0; i < TABS.length; i++) {
            int x = x0 + i * (w + 2);
            boolean on = i == tab;
            rect(g, x, 38, w, 18, on ? PANEL2 : PANEL);
            rect(g, x, 38, w, 1, on ? GOLD : LINE);
            center(g, TABS[i], x + w / 2, 43, on ? TEXT : DIM);
            final int ti = i;
            hits.add(new Hit(x, 38, x + w, 56, () -> { tab = ti; amount = 0; loanPick = -1; }));
        }
        rect(g, Math.round(tabX), 54, w, 2, GOLD);
    }

    private void footer(GuiGraphicsExtractor g, long t) {
        rect(g, 0, 214, PW, 1, LINE);
        long age = t - msgAt;
        if (!msg.isEmpty() && age < 5000) {
            int a = age < 4200 ? 255 : (int) (255 * (5000 - age) / 800);
            center(g, fit(msg, 380), PW / 2, 224, al(msgOk ? GREEN : RED, a));
        } else {
            boolean here = Json.b(vm, "here", false);
            center(g, here ? "窓口でのお取り引きです。手数料はお得です" : "窓口から離れています。受付に話しかけ直してください", PW / 2, 224, here ? DIM : RED);
        }
        center(g, "ESC で閉じる", PW / 2, 236, al(DIM, 140));
    }

    // ------------------------------------------------------------------ 預け入れ・引き出し

    private void tabMoney(GuiGraphicsExtractor g, long t, boolean dep) {
        long wallet = Json.l(vm, "wallet", 0), bal = Json.l(vm, "balance", 0);
        long maxAmt = dep ? wallet : bal;
        boolean here = Json.b(vm, "here", false);
        box(g, 140, 62, 252, 146, PANEL, LINE);
        text(g, dep ? "預ける金額" : "引き出す金額", 150, 70, DIM);
        right(g, (dep ? "財布 " : "預金 ") + Money.fmt(maxAmt), 382, 70, DIM);
        // 金額表示
        box(g, 150, 82, 232, 30, 0xFF080C18, amount > 0 ? GOLD2 : LINE);
        String as = Money.fmt(amount);
        bigShadow(g, as, 266, 90, font.width(as) * 1.6f > 220 ? 1.1f : 1.6f, amount > maxAmt ? RED : amount > 0 ? GOLD : DIM);
        // チップ
        List<Object> ps = Json.list(vm, "presets");
        int cx = 150;
        for (int i = 0; i < ps.size() && i < 4; i++) {
            long add = ((Number) ps.get(i)).longValue();
            String lb = "+" + Money.fmt(add);
            int cw = Math.max(42, font.width(lb) + 10);
            chip(g, lb, cx, 118, cw, false, () -> amount = Math.min(9_000_000_000_000L, amount + add));
            cx += cw + 4;
        }
        chip(g, "全額", 150, 138, 44, false, () -> amount = maxAmt);
        chip(g, "半分", 198, 138, 44, false, () -> amount = maxAmt / 2);
        chip(g, "クリア", 246, 138, 50, false, () -> amount = 0);
        // 見積もり
        double fee = dep ? Json.d(vm, "feeDepositEff", 0) : Json.d(vm, "feeWithdrawEff", 0);
        long feeAmt = Math.round(amount * fee / 100.0);
        Map<String, Object> rk = Json.obj(vm, "rank");
        text(g, "手数料 " + pctText(fee) + (Json.d(rk, "feeMul", 100) < 100 ? "(ランク割引 " + Math.round(Json.d(rk, "feeMul", 100)) + "%)" : "") + "  " + Money.fmt(feeAmt), 150, 162, DIM);
        text(g, dep ? "預かる額 " + Money.fmt(Math.max(0, amount - feeAmt)) : "受け取る額 " + Money.fmt(Math.max(0, amount - feeAmt)), 150, 174, TEXT);
        boolean ok = here && amount > 0 && amount <= maxAmt;
        String why = !here ? "窓口から離れています" : amount <= 0 ? "金額を入れてください" : amount > maxAmt ? (dep ? "財布より多いです" : "預金より多いです") : "";
        if (!why.isEmpty()) text(g, why, 150, 190, amount > maxAmt || !here ? RED : DIM);
        final long a = amount; final String branch = Json.str(vm, "branchArg", "");
        btn(g, dep ? "預け入れる" : "引き出す", 292, 184, 92, 20, dep ? GREEN : BLUE, ok, () -> ClientActions.send(dep ? "bank.dep" : "bank.wd", "amt", a, "branch", branch));
    }

    // ------------------------------------------------------------------ 融資

    private void tabLoan(GuiGraphicsExtractor g, long t) {
        boolean here = Json.b(vm, "here", false);
        box(g, 140, 62, 252, 146, PANEL, LINE);
        Map<String, Object> rk = Json.obj(vm, "rank");
        long loan = Json.l(vm, "loan", 0), lim = Json.l(vm, "loanLimit", 0);
        final String branch = Json.str(vm, "branchArg", "");
        if (!Json.b(vm, "loanOn", true)) { center(g, "融資は、いまお休み中です", 266, 120, DIM); return; }
        if (loan > 0) {
            text(g, "借りているお金", 150, 70, DIM);
            text(g, "元金 " + Money.fmt(loan), 150, 84, TEXT);
            bigShadow(g, Money.fmt(Json.l(vm, "owed", 0)), 266, 98, 1.5f, Json.b(vm, "overdue", false) ? RED : GOLD);
            text(g, "↑ いま返す額(利息こみ)", 200, 118, DIM);
            text(g, Json.b(vm, "overdue", false) ? "期限切れ: 預金・財布から回収されます" : "期限まで あと" + Json.l(vm, "dueMin", 0) / 60 + "時間(営業時間)", 150, 134, Json.b(vm, "overdue", false) ? RED : DIM);
            text(g, "返すと信用が上がり、借りられる額が増えます", 150, 146, DIM);
            boolean can = Json.l(vm, "wallet", 0) >= Json.l(vm, "owed", 0);
            btn(g, "まとめて返す", 150, 178, 110, 22, GREEN, can, () -> ClientActions.send("bank.repay", "branch", branch));
            if (!can) text(g, "財布が足りません", 270, 184, RED);
            return;
        }
        if (Json.l(rk, "rank", 1) < Json.l(vm, "loanMin", 1)) {
            center(g, "融資は ランク" + Json.l(vm, "loanMin", 1) + "から", 266, 110, RED);
            center(g, "会員ランクを上げると、借りられます", 266, 124, DIM);
            return;
        }
        text(g, "借りられる上限(信用 " + Json.l(vm, "score", 0) + " ・ ランクで " + rankLoanMul() + "%)", 150, 70, DIM);
        bigShadow(g, Money.fmt(lim), 266, 84, 1.5f, GOLD);
        String[] lb = {"1/4", "1/2", "3/4", "上限"};
        long[] val = {lim / 4, lim / 2, lim * 3 / 4, lim};
        for (int i = 0; i < 4; i++) { final int ii = i; chip(g, lb[i], 150 + i * 54, 112, 50, loanPick == i, () -> loanPick = ii); }
        long want = loanPick < 0 ? 0 : val[loanPick];
        text(g, "借りる額 " + Money.fmt(want), 150, 138, TEXT);
        text(g, "利息 1日 " + pctText(Json.d(vm, "loanPct", 0)) + " ・ 期限 " + Json.l(vm, "loanDays", 5) + "日(営業日)", 150, 150, DIM);
        text(g, "期限までに返さないと、預金・財布から回収されて信用が下がります", 150, 162, DIM);
        final long fw = want;
        btn(g, "借りる", 292, 184, 92, 20, GOLD, here && want > 0, () -> ClientActions.send("bank.borrow", "amt", fw, "branch", branch));
        if (!here) text(g, "窓口から離れています", 150, 190, RED);
    }

    private long rankLoanMul() {
        Map<String, Object> rk = Json.obj(vm, "rank");
        int r = (int) Json.l(rk, "rank", 1);
        for (Object o : Json.list(rk, "ladder")) {
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
            if (Json.l(m, "rank", 0) == r) return Math.round(Json.d(m, "loanMul", 100));
        }
        return 100;
    }

    // ------------------------------------------------------------------ 会員ランク

    private void tabRank(GuiGraphicsExtractor g, long t) {
        Map<String, Object> rk = Json.obj(vm, "rank");
        long cur = Json.l(rk, "rank", 1);
        box(g, 140, 62, 252, 146, PANEL, LINE);
        text(g, "ランク", 160, 67, DIM);
        text(g, "利率", 232, 67, DIM); text(g, "手数料", 262, 67, DIM); text(g, "融資枠", 300, 67, DIM); text(g, "タブレット", 338, 67, DIM);
        int y = 78;
        for (Object o : Json.list(rk, "ladder")) {
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
            long r = Json.l(m, "rank", 1);
            int rc = 0xFF000000 | (int) Json.l(m, "rgb", 0x9AA3AE);
            boolean mine = r == cur;
            rect(g, 142, y - 2, 248, 19, mine ? al(rc, 50) : (r % 2 == 0 ? 0x10FFFFFF : 0));
            if (mine) rect(g, 142, y - 2, 2, 19, rc);
            disc(g, 152, y + 7, 6, mix(rc, 0xFF000000, 0.4f)); disc(g, 152, y + 7, 5, rc);
            center(g, String.valueOf(r), 152, y + 3, 0xFF111111);
            text(g, Json.str(m, "name", ""), 162, y + 3, mine ? TEXT : DIM);
            text(g, pctText(Json.d(m, "pct", 0)), 232, y + 3, mine ? GREEN : DIM);
            text(g, Math.round(Json.d(m, "feeMul", 100)) + "%", 262, y + 3, mine ? TEXT : DIM);
            text(g, Json.b(m, "loan", true) ? Math.round(Json.d(m, "loanMul", 100)) + "%" : "—", 300, y + 3, mine ? TEXT : DIM);
            text(g, Json.b(m, "remote", false) ? "できる" : "見るだけ", 338, y + 3, Json.b(m, "remote", false) ? (mine ? GREEN : DIM) : (mine ? RED : DIM));
            y += 21;
        }
        // 昇格
        boolean top = cur >= Json.l(rk, "max", 5);
        final String branch = Json.str(vm, "branchArg", "");
        if (top) {
            center(g, "いちばん上のランクです", 266, 190, GOLD);
        } else {
            long cost = Json.l(rk, "nextCost", 0), wallet = Json.l(vm, "wallet", 0);
            text(g, "次は「" + Json.str(rk, "nextName", "") + "」", 150, 186, TEXT);
            text(g, "費用 " + Money.fmt(cost) + (wallet < cost ? "(財布が足りません)" : ""), 150, 197, wallet < cost ? RED : DIM);
            boolean ok = Json.b(vm, "here", false) && wallet >= cost && Json.b(rk, "on", true);
            int pulse = (int) (40 * (0.5 + 0.5 * Math.sin(t / 240.0)));
            btn(g, "ランクアップ", 292, 184, 92, 20, ok ? mix(GOLD, 0xFFFFFFFF, pulse / 255f) : GOLD, ok, () -> ClientActions.send("bank.upgrade", "branch", branch));
        }
    }

    // ------------------------------------------------------------------ 明細

    private void tabHistory(GuiGraphicsExtractor g, long t) {
        box(g, 140, 62, 252, 146, PANEL, LINE);
        text(g, "最近のできごと", 150, 68, DIM);
        List<Object> h = Json.list(vm, "history");
        if (h.isEmpty()) { center(g, "まだありません", 266, 120, DIM); return; }
        int y = 82;
        for (int i = 0; i < h.size() && i < 10; i++) {
            String s = String.valueOf(h.get(i));
            int c = s.startsWith("預け入れ") || s.startsWith("利息") || s.startsWith("会員の利子") || s.startsWith("融資") ? GREEN : s.startsWith("引き出し") || s.startsWith("返済") || s.startsWith("取り立て") ? BLUE : TEXT;
            rect(g, 148, y + 1, 2, 8, c);
            text(g, fit(s, 230), 154, y, TEXT);
            y += 12;
        }
    }

    // ------------------------------------------------------------------ 入力

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x() / sc - ox, my = event.y() / sc - oy;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mx >= h.x1 && mx < h.x2 && my >= h.y1 && my < h.y2) { h.r.run(); return true; }
        }
        return super.mouseClicked(event, doubleClick);
    }
}
