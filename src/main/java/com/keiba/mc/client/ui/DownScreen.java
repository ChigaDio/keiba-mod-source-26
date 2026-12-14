package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * 倒れたとき(ダウン)の専用画面。タブレットの枠は使わず、画面の縁が赤く脈打ち、真ん中に残り秒数とインジケーターが出る。
 * 時間は実時間で進む(サーバーが2秒ごとに残りを送り直し、その間は画面側で数える)。
 * 「閉じる」は無い。Esc も効かない(閉じられるとダメージを受けないまま動けるバグになるため)。閉じるのはサーバーが「終わり」を知らせたときだけ。
 * 操作は2つ: 獣医を呼ぶ / 諦める(うっかり防止で、押したあと3秒以内にもう一度押すと確定)。
 * UNVERIFIED: 26.4 の実機未確認(BankScreen / TrainScreen と同じ描画の作法で書いている)。
 */
public final class DownScreen extends Screen {
    private static final int RED = 0xFFE5484D, GREEN = 0xFF4CD6A0, TEXT = 0xFFF4EDEA, DIM = 0xFFB59A9A, ORANGE = 0xFFFFA84A;

    private static final class Hit {
        final int x1, y1, x2, y2; final Runnable r;
        Hit(int x1, int y1, int x2, int y2, Runnable r) { this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2; this.r = r; }
    }

    private final List<Hit> hits = new ArrayList<>();
    private Map<String, Object> vm = new HashMap<>();
    private long recvAt = now(), msgAt, giveArmedAt;
    private String msg = "";
    private boolean msgOk = true, allowClose;
    private long lastEv = -1;

    public DownScreen(Map<String, Object> vm) {
        super(Component.literal("keiba-down"));
        update(vm);
    }

    private static long now() { return System.currentTimeMillis(); }

    @Override
    public boolean isPauseScreen() { return false; }

    /** 閉じられるのは、サーバーが「終わり」を知らせたときだけ。 */
    @Override
    public void onClose() {
        if (!allowClose) return;
        UiManager.clearCurrent(null);
        super.onClose();
    }

    public void update(Map<String, Object> v) {
        if (!Json.b(v, "active", false)) { allowClose = true; onClose(); return; }
        vm = v;
        recvAt = now();
        String m = Json.str(v, "msg", "");
        long ev = Json.l(v, "evN", 0);
        if (!m.isEmpty() && ev != lastEv) { msg = m; msgOk = Json.b(v, "ok", true); msgAt = now(); }
        lastEv = ev;
    }

    private static int al(int c, int a) { return (Math.max(0, Math.min(255, a)) << 24) | (c & 0xFFFFFF); }

    private static int mix(int a, int b, float k) {
        k = Math.max(0, Math.min(1, k));
        int r = (int) (((a >> 16) & 255) * (1 - k) + ((b >> 16) & 255) * k), gg = (int) (((a >> 8) & 255) * (1 - k) + ((b >> 8) & 255) * k), bb = (int) ((a & 255) * (1 - k) + (b & 255) * k);
        return 0xFF000000 | (r << 16) | (gg << 8) | bb;
    }

    private void center(GuiGraphicsExtractor g, String s, int cx, int y, int c) { g.text(font, s, cx - font.width(s) / 2, y, c, false); }

    private void big(GuiGraphicsExtractor g, String s, int cx, int y, float k, int c) {
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        g.text(font, s, Math.round(cx / k - font.width(s) / 2f), Math.round(y / k), c, false);
        g.pose().popMatrix();
    }

    private void bigShadow(GuiGraphicsExtractor g, String s, int cx, int y, float k, int c) {
        big(g, s, cx + 2, y + 2, k, 0xAA000000);
        big(g, s, cx, y, k, c);
    }

    private void btn(GuiGraphicsExtractor g, String label, int x, int y, int w, int h, int color, boolean enabled, Runnable r) {
        int base = enabled ? color : 0xFF4A3A3C;
        g.fill(x, y + 2, x + w, y + h + 2, 0xAA000000);
        g.fill(x, y, x + w, y + h, mix(base, 0xFF000000, 0.45f));
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, mix(base, 0xFF000000, 0.2f));
        g.fill(x + 1, y + 1, x + w - 1, y + 3, al(0xFFFFFF, enabled ? 60 : 16));
        g.fill(x, y, x + 3, y + h, base);
        center(g, label, x + w / 2, y + (h - 8) / 2 + 1, enabled ? 0xFFFFFFFF : DIM);
        if (enabled) hits.add(new Hit(x, y, x + w, y + h, r));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        hits.clear();
        long t = now();
        long left = Math.max(0, Json.l(vm, "leftMs", 0) - (t - recvAt));   // 実時間で進む
        long total = Math.max(1000, Json.l(vm, "totalMs", 60000));
        double frac = Math.min(1.0, left / (double) total);
        boolean urgent = left <= 10_000;
        // ---- 背景: 暗幕+縁の赤い脈打ち(心臓の音のリズム。残りが少ないほど速い)
        g.fill(0, 0, width, height, 0x99080204);
        double beat = urgent ? 0.55 : 1.1;
        double ph = (t % (long) (beat * 1000)) / (beat * 1000.0);
        double pulse = Math.max(0, Math.sin(ph * Math.PI * 2)) * 0.6 + 0.4;
        int layers = 14;
        for (int i = 0; i < layers; i++) {
            int a = (int) ((90 + (urgent ? 70 : 0)) * pulse * (layers - i) / layers);
            int e = i * 6;
            g.fill(0, e, width, e + 6, al(0xB0121A, a));
            g.fill(0, height - e - 6, width, height - e, al(0xB0121A, a));
            g.fill(e, 0, e + 6, height, al(0xB0121A, a / 2));
            g.fill(width - e - 6, 0, width - e, height, al(0xB0121A, a / 2));
        }
        int cx = width / 2, cy = height / 2;
        // ---- 見出し
        bigShadow(g, "倒れています", cx, cy - 92, 2.4f, mix(RED, 0xFFFFFFFF, 0.25f));
        center(g, "動けません。助けが来るのを待つか、諦めてください", cx, cy - 62, DIM);
        // ---- 残り秒数(実時間)とインジケーター
        String sec = String.valueOf((left + 999) / 1000);
        int numColor = urgent ? mix(RED, 0xFFFFFFFF, (float) (0.35 * pulse)) : left <= 25_000 ? ORANGE : TEXT;
        float k = urgent ? 5.0f + (float) (0.5 * pulse) : 5.0f;
        bigShadow(g, sec, cx, cy - 44, k, numColor);
        center(g, String.format(Locale.ROOT, "あと %.1f 秒でふつうの死亡になります", left / 1000.0), cx, cy + 4, urgent ? RED : DIM);
        int bw = Math.min(width - 60, 280), bx = cx - bw / 2, by = cy + 20;
        g.fill(bx - 1, by - 1, bx + bw + 1, by + 9, 0xFF000000);
        g.fill(bx, by, bx + bw, by + 8, 0xFF2A1416);
        int fw = (int) Math.round(bw * frac);
        int bc = urgent ? RED : left <= 25_000 ? ORANGE : GREEN;
        g.fill(bx, by, bx + fw, by + 8, bc);
        g.fill(bx, by, bx + fw, by + 3, al(0xFFFFFF, 70));
        for (int i = 1; i < 4; i++) g.fill(bx + bw * i / 4, by, bx + bw * i / 4 + 1, by + 8, al(0x000000, 120));
        // ---- 獣医の状況
        String vet = Json.str(vm, "vet", "");
        boolean called = Json.b(vm, "called", false);
        long vets = Json.l(vm, "vetsOnline", 0);
        if (!vet.isEmpty()) center(g, "獣医の " + vet + " さんが向かっています", cx, cy + 38, GREEN);
        else if (called) center(g, "獣医に知らせました。受けてくれるのを待っています…", cx, cy + 38, ORANGE);
        else center(g, vets > 0 ? "いまオンラインの獣医: " + vets + "人" : "いま、オンラインの獣医はいません", cx, cy + 38, DIM);
        // ---- 操作(2つだけ)
        int w = 130, h = 22, gap = 14;
        int x1 = cx - w - gap / 2, x2 = cx + gap / 2, y = cy + 58;
        btn(g, called || !vet.isEmpty() ? "呼び出し中…" : "獣医を呼ぶ [R]", x1, y, w, h, GREEN, !called && vet.isEmpty(), this::call);
        boolean armed = t - giveArmedAt < 3000;
        btn(g, armed ? "本当に諦める?(もう一度)" : "諦める", x2, y, w, h, RED, true, this::giveUp);
        if (armed) g.fill(x2, y + h + 4, x2 + (int) (w * (1 - (t - giveArmedAt) / 3000.0)), y + h + 6, RED);
        center(g, "獣医が近くであなたを右クリックすると、起き上がれます", cx, y + h + 14, DIM);
        // ---- 知らせ
        if (!msg.isEmpty() && t - msgAt < 3500) center(g, msg, cx, cy + 118, msgOk ? GREEN : RED);
        super.extractRenderState(g);
    }

    private void call() { ClientActions.send("down.call"); }

    private void giveUp() {
        long t = now();
        if (t - giveArmedAt < 3000) { giveArmedAt = 0; ClientActions.send("down.giveup"); }
        else giveArmedAt = t;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int k = event.key();
        if (k == 256) return true;   // Esc: 閉じない
        if (k == 82 && !Json.b(vm, "called", false) && Json.str(vm, "vet", "").isEmpty()) { call(); return true; }   // R
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mx >= h.x1 && mx < h.x2 && my >= h.y1 && my < h.y2) { h.r.run(); return true; }
        }
        return true;
    }
}
