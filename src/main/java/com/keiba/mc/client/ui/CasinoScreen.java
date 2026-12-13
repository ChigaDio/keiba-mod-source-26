package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * 競馬協会のカジノの画面(スロット・ブラックジャック・ルーレット)。結果の計算はサーバー。ここは「見せ方」だけ。
 *  ・スロット: 3本のリールが順に止まる(1.2/1.8/2.4秒)。当たりは枠が点滅し、コインが噴き出す。大当たりは大きな帯。
 *  ・ブラックジャック: カードが山札から1枚ずつ配られ、勝負がついたらディーラーの伏せ札がめくれる。
 *  ・ルーレット: 盤の数字の帯が回って減速し、中央の針で止まる(4.2秒)。当たった数字は光る。
 *  ・チップの数字は、演出が終わってから変わる(先に結果が分からないように)。
 * UNVERIFIED: 26.4 の実機未確認(SaleBidScreen / ViewScreen と同じ描画の作法で書いている)。
 */
public final class CasinoScreen extends Screen {
    private static final int BG = 0xF00F1F17, FELT = 0xFF14402A, GOLD = 0xFFE3B64F, TEXT = 0xFFE8EFE9, DIM = 0xFF93AA9A, GREEN = 0xFF4FBF7F, RED = 0xFFE0645C, LINE = 0xFF2B4A39;
    private static final int[] SYM_BG = { 0xFFB82A22, 0xFF7A4A1E, 0xFF202020, 0xFFD9A93A, 0xFF2E8B57, 0xFFC2316A, 0xFFCFC93A };
    private static final int[] SYM_FG = { 0xFFFFFFFF, 0xFFFFFFFF, 0xFFE3B64F, 0xFF3A2A00, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF3A3A00 };
    private static final int[] WHEEL = { 0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26 };
    private static final String[] SUIT = { "♠", "♥", "♦", "♣" };
    private static final String[] RANK = { "", "A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K" };
    private static final Set<Integer> REDS = new HashSet<>(Arrays.asList(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36));

    private static final class Hit {
        final int x1, y1, x2, y2; final Runnable r;
        Hit(int x1, int y1, int x2, int y2, Runnable r) { this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2; this.r = r; }
    }

    private static final class Coin {
        float x, y, vx, vy; long born; int color;
    }

    private static final class Card {
        int v; long at, flipAt; boolean hidden;
    }

    private final List<Hit> hits = new ArrayList<>();
    private final List<Coin> coins = new ArrayList<>();
    private Map<String, Object> vm;
    private String arg = "", game = "slot", err = "", msg = "";
    private boolean msgOk = true, vip, enabled = true;
    private long minBet = 1, maxBet = 1, bet = 1, chips, shownChips, lastSeq = -1, chipsAt, finalChips;
    private final String[] symLabel = { "７", "馬", "BAR", "ベル", "四つ葉", "さくらんぼ", "レモン" };
    private final long[] symTriple = new long[7];
    // 共通の演出
    private long animStart, animEnd;
    private long payout, lastBet;
    private boolean big, anim;
    private String banner = "";
    private int bannerColor = GOLD;
    // スロット
    private int[] reels = { 0, 1, 2 };
    private boolean slotRun;
    // ブラックジャック
    private final List<Card> pc = new ArrayList<>(), dc = new ArrayList<>();
    private boolean bjActive, bjCanDouble;
    private int bjPTotal, bjDTotal;
    // ルーレット
    private final LinkedHashMap<String, Long> rlBets = new LinkedHashMap<>();
    private int rlNumber = -1;
    private boolean rlRun;
    private long lastTick = System.currentTimeMillis();

    public CasinoScreen(Map<String, Object> vm) {
        super(Component.literal("keiba-casino"));
        update(vm);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        ClientActions.send("casino.leave", "arg", arg);
        UiManager.clearCurrent(null);
        super.onClose();
    }

    private static long now() { return System.currentTimeMillis(); }

    // ------------------------------------------------------------------ サーバーからの更新

    public void update(Map<String, Object> vm) {
        this.vm = vm;
        arg = Json.str(vm, "arg", arg);
        game = Json.str(vm, "game", game);
        vip = Json.b(vm, "vip", false);
        enabled = Json.b(vm, "enabled", true);
        err = Json.str(vm, "error", "");
        minBet = Math.max(1, Json.l(vm, "min", 1));
        maxBet = Math.max(minBet, Json.l(vm, "max", minBet));
        bet = Math.max(minBet, Math.min(maxBet, bet <= 1 ? minBet : bet));
        chips = Json.l(vm, "chips", 0);
        for (Map<String, Object> s : listOf(vm, "symbols")) {
            int i = indexOfSym(Json.str(s, "id", ""));
            if (i >= 0) { symLabel[i] = Json.str(s, "label", symLabel[i]); symTriple[i] = Json.l(s, "triple", 0); }
        }
        long seq = Json.l(vm, "seq", 0);
        String action = Json.str(vm, "action", "");
        boolean fresh = seq != lastSeq;
        lastSeq = seq;
        String m = Json.str(vm, "msg", "");
        if (!m.isEmpty()) { msg = m; msgOk = Json.b(vm, "ok", true); }
        if (action.isEmpty() || !fresh) {
            if (!anim) shownChips = chips;
            if (game.equals("bj") && !anim) loadBjStatic();
            return;
        }
        if (!Json.b(vm, "ok", true)) { shownChips = chips; return; }
        long t = now();
        anim = true; animStart = t; banner = ""; coins.clear();
        try {
            switch (action) {
                case "casino.slot": startSlot(); break;
                case "casino.rl.spin": startRoulette(); break;
                default: startBj(action); break;
            }
        } catch (RuntimeException e) {   // 想定外のデータ: 演出なしで結果だけ出す
            anim = false; shownChips = chips;
        }
        finalChips = chips;
    }

    private static int indexOfSym(String id) {
        String[] s = { "SEVEN", "HORSE", "BAR", "BELL", "CLOVER", "CHERRY", "LEMON" };
        for (int i = 0; i < s.length; i++) if (s[i].equals(id)) return i;
        return -1;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOf(Map<String, Object> m, String k) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.list(m, k)) if (o instanceof Map) out.add((Map<String, Object>) o);
        return out;
    }

    private void startSlot() {
        Map<String, Object> s = Json.obj(vm, "slot");
        List<Object> r = Json.list(s, "reels");
        for (int i = 0; i < 3 && i < r.size(); i++) reels[i] = ((Number) r.get(i)).intValue();
        payout = Json.l(s, "payout", 0); lastBet = Json.l(s, "bet", 0); big = Json.b(s, "big", false);
        shownChips = Json.l(vm, "chipsBefore", chips) ; // 賭け金は引かれたあと
        shownChips = Json.l(vm, "chipsBefore", chips) - lastBet;
        slotRun = true; animEnd = animStart + 2600;
    }

    private void startRoulette() {
        Map<String, Object> s = Json.obj(vm, "rl");
        rlNumber = Json.i(s, "number", 0);
        payout = Json.l(s, "payout", 0); lastBet = Json.l(s, "totalBet", 0); big = payout >= lastBet * 10 && payout > 0;
        shownChips = Json.l(vm, "chipsBefore", chips) - lastBet;
        rlRun = true; animEnd = animStart + 4600;
    }

    private void startBj(String action) {
        Map<String, Object> d = Json.obj(vm, "bjResult");
        List<Object> p = Json.list(d, "player"), dl = Json.list(d, "dealer");
        boolean done = "DONE".equals(Json.str(d, "state", ""));
        bjPTotal = Json.i(d, "playerTotal", 0); bjDTotal = Json.i(d, "dealerTotal", 0);
        long t = animStart;
        int prevP = pc.size();
        if (action.equals("casino.bj.deal")) { pc.clear(); dc.clear(); prevP = 0; }
        int prevD = dc.size();
        long bet0 = Json.l(d, "bet", 0), extra = Json.l(d, "extra", 0);
        payout = Json.l(d, "payout", 0); lastBet = bet0 + extra;
        // 先に出ているカードはそのまま、新しいカードだけ時間をずらして出す
        long cur = t;
        if (action.equals("casino.bj.deal")) {
            addCard(pc, ((Number) p.get(0)).intValue(), cur); cur += 300;
            addCard(dc, ((Number) dl.get(0)).intValue(), cur); cur += 300;
            addCard(pc, ((Number) p.get(1)).intValue(), cur); cur += 300;
            addCard(dc, ((Number) dl.get(1)).intValue(), cur); cur += 400;
            prevD = 2;
        } else {
            for (int i = prevP; i < p.size(); i++) { addCard(pc, ((Number) p.get(i)).intValue(), cur); cur += 350; }
            cur += 150;
        }
        if (done) {
            // ディーラーの伏せ札をめくり、足りない分を1枚ずつ配る
            if (dc.size() >= 2 && dc.get(1).hidden) {
                Card h = dc.get(1);
                h.v = ((Number) dl.get(1)).intValue(); h.flipAt = cur; cur += 400;
            }
            for (int i = Math.max(2, prevD); i < dl.size(); i++) { addCard(dc, ((Number) dl.get(i)).intValue(), cur); cur += 500; }
            animEnd = cur + 500;
            String oc = Json.str(d, "outcome", "");
            long dedu = action.equals("casino.bj.deal") ? bet0 : action.equals("casino.bj.double") ? extra : 0;
            shownChips = Json.l(vm, "chipsBefore", chips) - dedu;
            bjActive = false;
            banner = bannerOf(oc, payout - lastBet);
            bannerColor = oc.equals("BLACKJACK") ? GOLD : (oc.equals("WIN") || oc.equals("DEALER_BUST")) ? GREEN : oc.equals("PUSH") ? TEXT : RED;
            big = oc.equals("BLACKJACK");
            if (!(oc.equals("BLACKJACK") || oc.equals("WIN") || oc.equals("DEALER_BUST"))) payout = Math.min(payout, 0);
        } else {
            animEnd = cur + 100;
            shownChips = chips;
            bjActive = true;
            payout = 0;
        }
        bjCanDouble = Json.b(d, "canDouble", false);
    }

    private static String bannerOf(String oc, long net) {
        switch (oc) {
            case "BLACKJACK": return "BLACKJACK!  +" + net;
            case "WIN": return "勝ち  +" + net;
            case "DEALER_BUST": return "ディーラー バースト  +" + net;
            case "PUSH": return "引き分け";
            case "BUST": return "バースト  " + net;
            default: return "負け  " + net;
        }
    }

    private void addCard(List<Card> l, int v, long at) {
        Card c = new Card();
        c.v = v; c.at = at; c.hidden = v < 0;
        l.add(c);
    }

    private void loadBjStatic() {
        Map<String, Object> d = Json.obj(vm, "bj");
        pc.clear(); dc.clear();
        bjActive = Json.b(d, "active", false);
        if (!bjActive) return;
        for (Object o : Json.list(d, "player")) addCard(pc, ((Number) o).intValue(), 0);
        for (Object o : Json.list(d, "dealer")) addCard(dc, ((Number) o).intValue(), 0);
        bjPTotal = Json.i(d, "playerTotal", 0); bjDTotal = Json.i(d, "dealerTotal", 0);
        bjCanDouble = Json.b(d, "canDouble", false);
    }

    // ------------------------------------------------------------------ 描画の部品

    private void center(GuiGraphicsExtractor g, String s, int cx, int y, int c) { g.text(font, s, cx - font.width(s) / 2, y, c, false); }

    private void btn(GuiGraphicsExtractor g, String label, int x, int y, int w, boolean enabled, int color, Runnable r) {
        g.fill(x, y, x + w, y + 16, enabled ? 0xF01B3025 : 0xF03A4A41);
        g.fill(x, y, x + w, y + 2, enabled ? color : 0xFF2B4A39);
        center(g, label, x + w / 2, y + 5, enabled ? TEXT : DIM);
        if (enabled) hits.add(new Hit(x, y, x + w, y + 16, r));
    }

    private boolean busy() { return anim; }

    private void finishAnim() {
        anim = false; slotRun = false; rlRun = false;
        shownChips = finalChips;
        if (payout > 0) {
            if (banner.isEmpty()) { banner = (big ? "BIG WIN!  +" : "WIN  +") + payout; bannerColor = big ? GOLD : GREEN; }
            spawnCoins(big ? 90 : Math.min(40, 8 + (int) Math.min(30, payout / Math.max(1, lastBet) * 3)));
        }
    }

    private int cx0() { return width / 2; }

    private void spawnCoins(int n) {
        Random r = new Random();
        for (int i = 0; i < n; i++) {
            Coin c = new Coin();
            c.x = width / 2f + (r.nextFloat() - 0.5f) * 40; c.y = height * 0.62f;
            c.vx = (r.nextFloat() - 0.5f) * 220; c.vy = -120 - r.nextFloat() * 220;
            c.born = now(); c.color = r.nextInt(3) == 0 ? 0xFFFFF0A0 : GOLD;
            coins.add(c);
        }
    }

    private void drawCoins(GuiGraphicsExtractor g, float dt) {
        for (Iterator<Coin> it = coins.iterator(); it.hasNext(); ) {
            Coin c = it.next();
            c.vy += 520 * dt; c.x += c.vx * dt; c.y += c.vy * dt;
            if (now() - c.born > 2400 || c.y > height + 10) { it.remove(); continue; }
            g.fill((int) c.x, (int) c.y, (int) c.x + 4, (int) c.y + 4, c.color);
            g.fill((int) c.x + 1, (int) c.y + 1, (int) c.x + 3, (int) c.y + 3, 0xFFFFFFFF & (c.color | 0x00404040));
        }
    }

    private void betBar(GuiGraphicsExtractor g, int x, int y, int w, boolean label) {
        boolean can = !busy() && err.isEmpty();
        center(g, (label ? "賭け金 " : "チップ1枚の額 ") + bet + "枚  (" + minBet + "〜" + maxBet + ")", x + w / 2, y, TEXT);
        int bw = Math.max(34, (w - 6 * 4) / 7);
        long[] steps = { -100, -10, 10, 100, 1000 };
        int bx = x;
        btn(g, "最小", bx, y + 12, bw, can, GOLD, () -> bet = minBet); bx += bw + 4;
        for (long st : steps) {
            final long s2 = st;
            btn(g, (st > 0 ? "+" : "") + st, bx, y + 12, bw, can, GOLD, () -> bet = Math.max(minBet, Math.min(maxBet, bet + s2)));
            bx += bw + 4;
        }
        btn(g, "最大", bx, y + 12, bw, can, GOLD, () -> bet = maxBet);
    }

    // ------------------------------------------------------------------ 全体

    @Override
    public void tick() {
        if (anim && now() >= animEnd) finishAnim();
    }

    public void extractRenderState(GuiGraphicsExtractor g) {
        hits.clear();
        long t = now();
        float dt = Math.min(0.1f, (t - lastTick) / 1000f);
        lastTick = t;
        if (anim && t >= animEnd) finishAnim();
        g.fill(0, 0, width, height, 0xC0000000);
        int pw = Math.min(width - 12, game.equals("rl") ? 470 : 420), ph = Math.min(height - 12, game.equals("slot") ? 262 : game.equals("bj") ? 270 : 292);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, vip ? 0xFFC58CFF : GOLD);
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 24, 0xF0182A21);
        g.text(font, Json.str(vm, "title", "カジノ"), px + 10, py + 8, vip ? 0xFFE9D7FF : GOLD, false);
        String cs = "チップ " + shownChips + "枚";
        g.text(font, cs, px + pw - 66 - font.width(cs), py + 8, 0xFF9BE0B4, false);
        btn(g, "閉じる", px + pw - 56, py + 4, 50, true, RED, this::onClose);
        if (!err.isEmpty()) {
            center(g, err, px + pw / 2, py + 60, RED);
            center(g, "1階の受付奥(チップ交換所)でパスポートを手に入れてください", px + pw / 2, py + 76, DIM);
            super.extractRenderState(g);
            return;
        }
        if (!enabled) center(g, "いまカジノはお休みです", px + pw / 2, py + 40, RED);
        switch (game) {
            case "slot": drawSlot(g, px, py, pw, ph, t); break;
            case "bj": drawBj(g, px, py, pw, ph, t); break;
            default: drawRl(g, px, py, pw, ph, t); break;
        }
        if (!msg.isEmpty() && !anim) g.text(font, font.plainSubstrByWidth(msg, pw - 20), px + 10, py + ph - 14, msgOk ? 0xFF9BE0B4 : RED, false);
        drawCoins(g, dt);
        if (!banner.isEmpty() && !anim) {
            boolean flash = (t / 200) % 2 == 0;
            int bx = px + pw / 2, by = py + 30;
            int bw = font.width(banner) + 30;
            g.fill(bx - bw / 2, by - 3, bx + bw / 2, by + 15, 0xE0101C16);
            g.fill(bx - bw / 2, by - 3, bx + bw / 2, by - 1, flash ? bannerColor : 0xFF5A4A1F);
            g.fill(bx - bw / 2, by + 13, bx + bw / 2, by + 15, flash ? bannerColor : 0xFF5A4A1F);
            center(g, banner, bx, by + 3, bannerColor);
        }
        super.extractRenderState(g);
    }

    // ------------------------------------------------------------------ スロット

    private static double easeOut(double x) { x = Math.max(0, Math.min(1, x)); return 1 - Math.pow(1 - x, 3); }

    private void drawSym(GuiGraphicsExtractor g, int idx, int x, int y, int w, int h) {
        idx = Math.floorMod(idx, 7);
        g.fill(x, y, x + w, y + h, SYM_BG[idx]);
        g.fill(x, y, x + w, y + 1, 0x66FFFFFF);
        g.fill(x, y + h - 1, x + w, y + h, 0x66000000);
        center(g, symLabel[idx], x + w / 2, y + h / 2 - 4, SYM_FG[idx]);
    }

    /** 台の窓のまわりを流れる電球(回転中と当たりの間は速く、色もかわる。ふだんはゆっくり)。 */
    private void marquee(GuiGraphicsExtractor g, int x, int y, int w, int h, long t, boolean fast) {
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
            boolean on = Math.floorMod(i - phase, 3) == 0;
            int c = fast ? cols[(int) Math.floorMod(i / 3 + phase / 3, 4)] : 0xFFFFD34D;
            g.fill(bx, by, bx + 4, by + 4, on ? c : 0xFF3A2A12);
        }
    }

    private void drawSlot(GuiGraphicsExtractor g, int px, int py, int pw, int ph, long t) {
        int cell = 44, rw = 84, gap = 8, total = rw * 3 + gap * 2;
        int rx = px + (pw - total) / 2, ry = py + 52;
        g.fill(rx - 6, ry - 6, rx + total + 6, ry + cell * 3 + 6, FELT);
        boolean won = !anim && payout > 0;
        boolean flash = won && (t / 180) % 2 == 0;
        g.fill(rx - 8, ry - 8, rx + total + 8, ry - 6, flash ? GOLD : LINE);
        g.fill(rx - 8, ry + cell * 3 + 6, rx + total + 8, ry + cell * 3 + 8, flash ? GOLD : LINE);
        marquee(g, rx - 14, ry - 14, total + 28, cell * 3 + 28, t, anim || won);
        for (int i = 0; i < 3; i++) {
            int x = rx + i * (rw + gap);
            g.enableScissor(x, ry, x + rw, ry + cell * 3);
            double pos;
            if (slotRun && anim) {
                long stopAt = 1200 + 600L * i;
                double k = (t - animStart) / (double) stopAt;
                double D = 21 + 7 * i;
                pos = reels[i] - D * (1 - easeOut(k));
                if (t - animStart >= stopAt) pos = reels[i];
            } else {
                pos = reels[i];
            }
            int base = (int) Math.floor(pos);
            double frac = pos - base;
            for (int r = -2; r <= 2; r++) {
                int sy = ry + cell + (int) ((r - frac) * cell);   // 中央の行が基準
                drawSym(g, base + r, x + 2, sy + 1, rw - 4, cell - 2);
            }
            g.fill(x, ry, x + rw, ry + 14, 0x66000000);
            g.fill(x, ry + cell * 3 - 14, x + rw, ry + cell * 3, 0x66000000);
            g.disableScissor();
        }
        g.fill(rx - 8, ry + cell, rx - 2, ry + cell + 2, GOLD);   // 当たりの線の目印
        g.fill(rx + total + 2, ry + cell, rx + total + 8, ry + cell + 2, GOLD);
        g.fill(rx - 8, ry + cell * 2 - 2, rx - 2, ry + cell * 2, GOLD);
        g.fill(rx + total + 2, ry + cell * 2 - 2, rx + total + 8, ry + cell * 2, GOLD);
        int by = ry + cell * 3 + 14;
        betBar(g, px + 16, by, pw - 32, true);
        int sw = 96, sx = px + pw / 2 - sw / 2;
        btn(g, anim ? "回転中…" : "回す!", sx, by + 34, sw, !busy() && enabled && chips >= bet, GREEN, () -> ClientActions.send("casino.slot", "arg", arg, "bet", bet));
        // 配当の一覧
        StringBuilder sb = new StringBuilder("3つそろい: ");
        for (int i = 0; i < 7; i++) sb.append(symLabel[i]).append(symTriple[i] > 0 ? "×" + symTriple[i] : "").append(i < 6 ? "  " : "");
        g.text(font, font.plainSubstrByWidth(sb.toString(), pw - 20), px + 10, py + ph - 26, DIM, false);
    }

    // ------------------------------------------------------------------ ブラックジャック

    private void drawCard(GuiGraphicsExtractor g, Card c, int x, int y, int w, int h, long t, int fromX, int fromY) {
        if (t < c.at) return;
        double k = Math.min(1, (t - c.at) / 260.0);
        int dx = (int) (fromX + (x - fromX) * easeOut(k)), dy = (int) (fromY + (y - fromY) * easeOut(k));
        boolean face = !c.hidden;
        int cw = w;
        if (c.flipAt > 0 && t >= c.flipAt) {
            double f = Math.min(1, (t - c.flipAt) / 360.0);
            cw = (int) Math.max(2, w * Math.abs(1 - 2 * f));
            face = f >= 0.5;
        } else if (c.flipAt > 0) face = false;
        int ox = dx + (w - cw) / 2;
        g.fill(ox - 1, dy - 1, ox + cw + 1, dy + h + 1, 0xFF0A0F0C);
        if (!face) {
            g.fill(ox, dy, ox + cw, dy + h, 0xFF8E2B2B);
            g.fill(ox + 3, dy + 3, ox + cw - 3, dy + h - 3, 0xFFB84545);
            return;
        }
        g.fill(ox, dy, ox + cw, dy + h, 0xFFF2F2EA);
        if (cw < w * 0.6) return;
        int v = c.v;
        int rank = v / 4 + 1, suit = v % 4;
        boolean red = suit == 1 || suit == 2;
        int col = red ? 0xFFC0302A : 0xFF202020;
        g.text(font, RANK[rank], ox + 3, dy + 3, col, false);
        center(g, SUIT[suit], ox + cw / 2, dy + h / 2 - 4, col);
    }

    private void drawBj(GuiGraphicsExtractor g, int px, int py, int pw, int ph, long t) {
        int cw = 34, ch = 48;
        g.fill(px + 8, py + 30, px + pw - 8, py + 30 + 150, FELT);
        g.text(font, "ディーラー" + (bjActive || pc.isEmpty() ? "" : "  " + bjDTotal), px + 16, py + 34, DIM, false);
        g.text(font, "あなた" + (pc.isEmpty() ? "" : "  " + bjPTotal), px + 16, py + 108, DIM, false);
        int deckX = px + pw - 52, deckY = py + 40;
        for (int i = 0; i < 4; i++) g.fill(deckX + i, deckY - i, deckX + cw + i, deckY + ch - i, i == 3 ? 0xFFB84545 : 0xFF6E2020);
        for (int i = 0; i < dc.size(); i++) drawCard(g, dc.get(i), px + 20 + i * (cw + 6), py + 48, cw, ch, t, deckX, deckY);
        for (int i = 0; i < pc.size(); i++) drawCard(g, pc.get(i), px + 20 + i * (cw + 6), py + 122, cw, ch, t, deckX, deckY);
        int y = py + 30 + 150 + 6;
        boolean idle = !bjActive && !anim;
        if (idle) {
            betBar(g, px + 16, y, pw - 32, true);
            btn(g, "配る", px + pw / 2 - 48, y + 34, 96, enabled && chips >= bet, GREEN, () -> ClientActions.send("casino.bj.deal", "arg", arg, "bet", bet));
        } else {
            boolean can = bjActive && !anim;
            int bw = 84, bx = px + pw / 2 - (bw * 3 + 16) / 2;
            btn(g, "ヒット", bx, y + 8, bw, can, GREEN, () -> ClientActions.send("casino.bj.hit", "arg", arg));
            btn(g, "スタンド", bx + bw + 8, y + 8, bw, can, GOLD, () -> ClientActions.send("casino.bj.stand", "arg", arg));
            long dbl = Json.l(Json.obj(vm, "bj"), "bet", bet);
            btn(g, "ダブル", bx + (bw + 8) * 2, y + 8, bw, can && bjCanDouble && chips >= dbl, 0xFFC58CFF, () -> ClientActions.send("casino.bj.double", "arg", arg));
            if (anim) center(g, "…", px + pw / 2, y + 30, DIM);
        }
        g.text(font, "21に近づけよう。ブラックジャックは2.5倍・勝ちは2倍(ディーラーは17で止まる)", px + 10, py + ph - 26, DIM, false);
    }

    // ------------------------------------------------------------------ ルーレット

    private int numColor(int n) { return n == 0 ? 0xFF2E8B57 : REDS.contains(n) ? 0xFFB82A22 : 0xFF202020; }

    private long betOf(String type, int n) { return rlBets.getOrDefault(type + ":" + n, 0L); }

    private long total() { long s = 0; for (long v : rlBets.values()) s += v; return s; }

    private void place(String type, int n) {
        if (busy() || !err.isEmpty()) return;
        String k = type + ":" + n;
        long add = bet;
        if (total() + add > maxBet) { msg = "1回転の賭けは、合計 " + maxBet + "枚までです"; msgOk = false; return; }
        if (total() + add > chips) { msg = "チップが足りません"; msgOk = false; return; }
        rlBets.put(k, rlBets.getOrDefault(k, 0L) + add);
        msg = "";
    }

    private void cellBtn(GuiGraphicsExtractor g, String label, int x, int y, int w, int h, int bg, String type, int n, boolean hot) {
        g.fill(x, y, x + w, y + h, hot ? GOLD : bg);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        center(g, label, x + w / 2, y + h / 2 - 4, 0xFFFFFFFF);
        long b = betOf(type, n);
        if (b > 0) {
            String bs = String.valueOf(b);
            int bw = font.width(bs) + 4;
            g.fill(x + w - bw, y, x + w, y + 9, 0xFFE3B64F);
            g.text(font, bs, x + w - bw + 2, y + 1, 0xFF201800, false);
        }
        if (!busy()) hits.add(new Hit(x, y, x + w, y + h, () -> place(type, n)));
    }

    private void drawRl(GuiGraphicsExtractor g, int px, int py, int pw, int ph, long t) {
        // 盤(数字の帯)
        int sx = px + 10, sw = pw - 20, sy = py + 30, sh = 26;
        g.fill(sx, sy, sx + sw, sy + sh, FELT);
        g.enableScissor(sx, sy, sx + sw, sy + sh);
        int cell = 26, n = WHEEL.length;
        double pos;
        int target = 0;
        for (int i = 0; i < n; i++) if (WHEEL[i] == rlNumber) target = i;
        if (rlRun && anim) {
            double k = (t - animStart) / 4200.0;
            double D = n * 3 + 0.0;
            pos = target - D * (1 - easeOut(k));
            if (t - animStart >= 4200) pos = target;
        } else pos = rlNumber >= 0 ? target : 0;
        int mid = sx + sw / 2;
        int base = (int) Math.floor(pos);
        double frac = pos - base;
        int half = sw / cell / 2 + 2;
        for (int r = -half; r <= half; r++) {
            int idx = Math.floorMod(base + r, n);
            int x = mid + (int) ((r - frac) * cell) - cell / 2;
            int num = WHEEL[idx];
            g.fill(x + 1, sy + 2, x + cell - 1, sy + sh - 2, numColor(num));
            center(g, String.valueOf(num), x + cell / 2, sy + 9, 0xFFFFFFFF);
        }
        g.disableScissor();
        g.fill(mid - 1, sy - 3, mid + 1, sy + sh + 3, GOLD);   // 針
        g.fill(mid - 4, sy - 5, mid + 4, sy - 3, GOLD);
        if (!anim && rlNumber >= 0) center(g, "出た目: " + rlNumber, px + pw / 2, sy + sh + 4, TEXT);
        // 賭ける場所
        int gx = px + 12, gy = py + 76;
        int cw = Math.max(16, Math.min(24, (pw - 24 - 30 - 24) / 12)), chh = 20;
        int zeroW = 22;
        boolean showWin = !anim && rlNumber >= 0;
        cellBtn(g, "0", gx, gy, zeroW, chh * 3, 0xFF2E8B57, "straight", 0, showWin && rlNumber == 0);
        for (int col = 0; col < 12; col++)
            for (int row = 0; row < 3; row++) {
                int num = col * 3 + (3 - row);
                cellBtn(g, String.valueOf(num), gx + zeroW + col * cw, gy + row * chh, cw, chh, numColor(num), "straight", num, showWin && rlNumber == num);
            }
        for (int row = 0; row < 3; row++) cellBtn(g, "2:1", gx + zeroW + 12 * cw, gy + row * chh, 28, chh, 0xFF2A4A3A, "column", 3 - row, false);
        int oy = gy + chh * 3 + 3, ow = cw * 4;
        for (int i = 0; i < 3; i++) cellBtn(g, (i + 1) + "段目12", gx + zeroW + i * ow, oy, ow, chh, 0xFF2A4A3A, "dozen", i + 1, false);
        String[][] ev = { { "1-18", "low" }, { "偶数", "even" }, { "赤", "red" }, { "黒", "black" }, { "奇数", "odd" }, { "19-36", "high" } };
        int ew = cw * 2;
        for (int i = 0; i < 6; i++) {
            int bg = ev[i][1].equals("red") ? 0xFFB82A22 : ev[i][1].equals("black") ? 0xFF202020 : 0xFF2A4A3A;
            cellBtn(g, ev[i][0], gx + zeroW + i * ew, oy + chh + 2, ew, chh, bg, ev[i][1], 0, false);
        }
        int by = oy + chh * 2 + 10;
        betBar(g, px + 16, by, pw - 32, false);
        long tot = total();
        center(g, "賭けの合計 " + tot + "枚 / 上限 " + maxBet + "枚", px + pw / 2, by + 32, tot > 0 ? GOLD : DIM);
        int bw = 92, bx = px + pw / 2 - bw - 6;
        btn(g, "クリア", bx - 52, by + 44, 48, !busy() && tot > 0, RED, () -> rlBets.clear());
        btn(g, anim ? "回転中…" : "回す!", bx + 12, by + 44, bw, !busy() && enabled && tot >= minBet && tot <= chips, GREEN, this::spin);
    }

    private void spin() {
        List<Object> bets = new ArrayList<>();
        for (Map.Entry<String, Long> e : rlBets.entrySet()) {
            int c = e.getKey().indexOf(':');
            bets.add(Json.map("type", e.getKey().substring(0, c), "n", Integer.parseInt(e.getKey().substring(c + 1)), "amount", e.getValue()));
        }
        ClientActions.send("casino.rl.spin", Json.map("arg", arg, "bets", bets));
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mx >= h.x1 && mx < h.x2 && my >= h.y1 && my < h.y2) {
                h.r.run();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }
}
