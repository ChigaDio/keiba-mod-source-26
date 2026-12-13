package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import com.keiba.core.Money;
import com.keiba.mc.client.RaceHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 席に座ってセールを見ている間の「入札ボタン」画面。
 * 画面全体を暗くせず、世界(ステージ)が見えたまま、上のパネルのボタンをクリックして入札できる。
 * 時間は止めない。Esc・「閉じる」で戻る。キーだけで入札したいときは、画面を開かずに B(最低額)/ N(+10%)。
 * UNVERIFIED: 26.4 の実機未確認(ViewScreen と同じ作法で書いている)。
 */
public final class SaleBidScreen extends Screen {
    private static final class Hit {
        final int x1, y1, x2, y2;
        final Runnable r;

        Hit(int x1, int y1, int x2, int y2, Runnable r) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.r = r;
        }
    }

    private final List<Hit> hits = new ArrayList<>();

    public SaleBidScreen() {
        super(Component.literal("keiba-sale"));
    }

    /** 入札する。pct=0 は次の最低額、pct>0 は現在額に○%上乗せ。 */
    public static void bid(int pct) {
        Map<String, Object> s = RaceHud.saleData();
        if (s == null)
            return;
        if (Json.b(s, "mine", false) || !"BID".equals(Json.str(s, "phase", "")))
            return;
        ClientActions.send("salehud.bid", "event", Json.str(s, "event", ""), "pct", pct);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (!RaceHud.saleVisible())
            onClose(); // 席を立った・セールが終わった
    }

    private void btn(GuiGraphicsExtractor g, String label, int x, int y, int w, boolean enabled, int color, Runnable r) {
        g.fill(x, y, x + w, y + 18, enabled ? 0xF01B3025 : 0xF03A4A41);
        g.fill(x, y, x + w, y + 2, enabled ? color : 0xFF2B4A39);
        int tw = font.width(label);
        g.text(font, label, x + (w - tw) / 2, y + 6, enabled ? 0xFFE8EFE9 : 0xFF93AA9A, false);
        if (enabled)
            hits.add(new Hit(x, y, x + w, y + 18, r));
    }

    public void extractRenderState(GuiGraphicsExtractor g) {
        hits.clear();
        Map<String, Object> s = RaceHud.saleData();
        int bw = Math.max(260, Math.min(420, width - 20)), x = (width - bw) / 2, y = 4;
        g.fill(x, y, x + bw, y + 96, 0xD0101C16);
        g.fill(x, y, x + bw, y + 2, 0xFFB58BE8);
        if (s == null) {
            g.text(font, "セール情報を待っています…", x + 8, y + 10, 0xFF93AA9A, false);
        } else {
            String phase = Json.str(s, "phase", "BID");
            long bid = Json.l(s, "bid", 0), min = Json.l(s, "minNext", 0);
            String head = "No." + Json.i(s, "no", 0) + "/" + Json.i(s, "total", 0) + "  " + Json.str(s, "name", "");
            g.text(font, font.plainSubstrByWidth(head, bw - 90), x + 8, y + 7, 0xFFE3B64F, false);
            long left = Json.l(s, "left", 0) / 1000;
            String tm = (phase.equals("PRESENT") ? "紹介 " : phase.equals("BID") ? "競り " : "結果 ") + (left / 60) + ":" + String.format("%02d", left % 60);
            g.text(font, tm, x + bw - 8 - font.width(tm), y + 7, 0xFFE8EFE9, false);
            g.text(font, font.plainSubstrByWidth(Json.str(s, "sub", ""), bw - 16), x + 8, y + 19, 0xFFA7B6AD, false);
            String price = bid > 0
                    ? "現在 " + Money.fmt(bid) + "(" + Json.str(s, "bidder", "") + (Json.b(s, "leading", false) ? "・あなた" : "") + ")"
                            + (Json.b(s, "reserveMet", false) ? "" : "  最低価格未到達")
                    : "開始 " + Money.fmt(Json.l(s, "start", 0));
            g.text(font, font.plainSubstrByWidth(price, bw - 16), x + 8, y + 31, Json.b(s, "leading", false) ? 0xFF4FBF7F : 0xFFE8EFE9, false);
            g.text(font, "所持金 " + Money.fmt(Json.l(s, "wallet", 0)), x + 8, y + 43, 0xFF9BE0B4, false);
            String toast = Json.str(s, "toast", "");
            if (!toast.isEmpty())
                g.text(font, font.plainSubstrByWidth(toast, bw - 16), x + 8, y + 55, 0xFFE3B64F, false);
            boolean can = phase.equals("BID") && !Json.b(s, "mine", false) && !Json.b(s, "leading", false);
            int bx = x + 8, by = y + 72;
            int w1 = 118, w2 = 56;
            btn(g, "入札 " + Money.fmt(min), bx, by, Math.max(w1, font.width("入札 " + Money.fmt(min)) + 14), can, 0xFF4FBF7F, () -> bid(0));
            bx += Math.max(w1, font.width("入札 " + Money.fmt(min)) + 14) + 4;
            int[] ups = { 5, 10, 25 };
            for (int p : ups) {
                final int pc = p;
                btn(g, "+" + p + "%", bx, by, w2, can && bid > 0, 0xFFE3B64F, () -> bid(pc));
                bx += w2 + 4;
            }
            btn(g, "閉じる", x + bw - 8 - 60, by, 60, true, 0xFFE0645C, this::onClose);
        }
        super.extractRenderState(g);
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
