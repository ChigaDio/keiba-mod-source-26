package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import com.keiba.core.Money;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * 全画面共通の汎用ビュー。サーバーが送る view model(JSON)を、ダークネイビー+金のテーマで描く。
 * 即時描画(immediate mode): 描画ごとにヒット領域を作り直し、クリックで ClientActions を送る。
 * ApricityUI が使えない/失敗したときの確実な経路であり、通常の操作はすべてここで行える。
 */
public final class ViewScreen extends Screen {
    // ---- テーマ ----
    static final int BG = 0xE60B1511, PANEL = 0xF0112219, PANEL2 = 0xF01B3025, LINE = 0xFF2B4A39, GOLD = 0xFFE3B64F,
            TEXT = 0xFFE8EFE9,
            DIM = 0xFF93AA9A, GREEN = 0xFF4FBF7F, RED = 0xFFE0645C, BLUE = 0xFF5AA9E6, HOVER = 0xFF254a36,
            DISABLED = 0xFF3A4A41;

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

    private final String id;
    private Map<String, Object> vm;
    private final List<Hit> hits = new ArrayList<>();
    private int scroll, contentH, bodyTop, bodyBottom, px, py, pw, ph;
    private EditBox input;
    /** 管理者タブレット: 入力欄の予測変換の対象にしているコマンド(カタログのid)。 */
    private String selCmd = "";
    private int sugSel;
    private final List<String> sugList = new ArrayList<>();
    private int sugX, sugY, sugW;
    private String toast = "";
    private boolean toastOk = true;
    private long toastUntil;

    // 画面ごとの選択状態
    private String betType = "WIN";
    private final List<Integer> picks = new ArrayList<>();
    private long amount = 100;
    private final Map<String, String> styleOf = new HashMap<>();
    private String selMare = "";

    public ViewScreen(String id, Map<String, Object> vm) {
        super(Component.literal("keiba"));
        this.id = id;
        update(vm);
    }

    public String screenId() {
        return id;
    }

    public void update(Map<String, Object> vm) {
        this.vm = vm;
        String t = Json.str(vm, "toast", "");
        if (!t.isEmpty()) {
            toast = t;
            toastOk = Json.b(vm, "ok", true);
            toastUntil = System.currentTimeMillis() + 4000;
        }
        if (id.equals("breeding"))
            selMare = Json.str(vm, "selected", selMare);
    }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 640);
        ph = height - 20;
        px = (width - pw) / 2;
        py = 10;
        input = new EditBox(font, px + 70, py + ph - 20, 140, 16, Component.literal("入力"));
        input.setMaxLength(id.equals("admin") ? 100 : 32);
        input.setVisible(needsInput());
        addRenderableWidget(input);
    }

    private void showToast(String t, boolean ok) {
        toast = t;
        toastOk = ok;
        toastUntil = System.currentTimeMillis() + 4000;
    }

    // ------------------------------------------------------------------ 管理者タブレットの入力予測(バニラのコマンドと同じ操作)

    private void selectCmd(String cid) {
        selCmd = cid;
        sugSel = 0;
        input.setFocused(true);
        setFocused(input);
    }

    private Map<String, Object> adminCmd(String cid) {
        for (Map<String, Object> grp : L(vm, "groups"))
            for (Map<String, Object> c : L(grp, "cmds"))
                if (cid.equals(Json.str(c, "id", "")))
                    return c;
        return null;
    }

    /** 入力欄の「いま打っている言葉」の位置(0始まり)。 */
    private int sugIndex() {
        String t = input.getValue();
        int n = 0;
        for (int i = 0; i < t.length(); i++)
            if (t.charAt(i) == ' ')
                n++;
        return n;
    }

    private String sugPrefix() {
        String t = input.getValue();
        return t.substring(t.lastIndexOf(' ') + 1);
    }

    /** いまの入力に合う候補を作り直す。出すものがなければ空。 */
    private void sugRefresh() {
        sugList.clear();
        if (!id.equals("admin") || !"cmd".equals(Json.str(vm, "tab", "cmd")) || selCmd.isEmpty())
            return;
        Map<String, Object> c = adminCmd(selCmd);
        if (c == null)
            return;
        List<Object> kinds = Json.list(c, "kinds");
        int idx = sugIndex();
        if (idx >= kinds.size())
            return;
        String kind = String.valueOf(kinds.get(idx));
        List<String> pool = new ArrayList<>();
        if (kind.startsWith("=")) {
            for (String o : kind.substring(1).split(","))
                pool.add(o);
        } else if (!kind.isEmpty()) {
            for (Object o : Json.list(M(vm, "pools"), kind))
                pool.add(String.valueOf(o));
        }
        String pre = sugPrefix().toLowerCase(Locale.ROOT);
        for (String o : pool)
            if (o.toLowerCase(Locale.ROOT).startsWith(pre) && !o.equalsIgnoreCase(pre))
                sugList.add(o);
        if (sugList.isEmpty() && !pre.isEmpty())
            for (String o : pool)
                if (o.toLowerCase(Locale.ROOT).contains(pre) && !o.equalsIgnoreCase(pre))
                    sugList.add(o);
        if (sugList.size() > 8)
            sugList.subList(8, sugList.size()).clear();
        if (sugSel >= sugList.size())
            sugSel = 0;
    }

    /** 候補を入力欄に反映する。次の言葉がありそうなら空白も足す。 */
    private void sugApply(String cand) {
        String t = input.getValue();
        String head = t.substring(0, t.lastIndexOf(' ') + 1);
        Map<String, Object> c = adminCmd(selCmd);
        boolean more = c != null && sugIndex() + 1 < Json.list(c, "kinds").size();
        input.setValue(head + cand + (more ? " " : ""));
        sugSel = 0;
    }

    private void sugRender(GuiGraphicsExtractor g) {
        sugRefresh();
        if (sugList.isEmpty())
            return;
        int w = 40;
        for (String o : sugList)
            w = Math.max(w, font.width(o) + 12);
        int h = sugList.size() * 12 + 4;
        sugW = w;
        sugX = Math.max(px + 4, Math.min(input.getX() + font.width(input.getValue().substring(0, input.getValue().lastIndexOf(' ') + 1)),
                px + pw - w - 4));
        sugY = input.getY() - h - 2;
        g.fill(sugX - 1, sugY - 1, sugX + w + 1, sugY + h + 1, GOLD);
        g.fill(sugX, sugY, sugX + w, sugY + h, 0xF0101A14);
        for (int i = 0; i < sugList.size(); i++) {
            int yy = sugY + 2 + i * 12;
            if (i == sugSel)
                g.fill(sugX, yy - 1, sugX + w, yy + 11, HOVER);
            txt(g, sugList.get(i), sugX + 6, yy + 1, i == sugSel ? GOLD : TEXT);
        }
        txt(g, "Tab/クリックで入れる ↑↓で選ぶ", sugX, sugY - 11, DIM);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (input != null && input.isFocused() && !sugList.isEmpty() && id.equals("admin")) {
            int k = event.key();
            if (k == 258 || k == 257 || k == 335) { // Tab / Enter / テンキーEnter
                sugApply(sugList.get(Math.max(0, Math.min(sugSel, sugList.size() - 1))));
                return true;
            }
            if (k == 264) { // ↓
                sugSel = (sugSel + 1) % sugList.size();
                return true;
            }
            if (k == 265) { // ↑
                sugSel = (sugSel + sugList.size() - 1) % sugList.size();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private boolean needsInput() {
        return id.equals("horse") || id.equals("studmarket") || id.equals("wallet") || id.equals("sales")
                || id.equals("sale") || id.equals("market") || id.equals("pfarm") || id.equals("admin");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (id.equals("tipster"))
            ClientActions.send("tip.close", "screen", "tipster"); // カメラを自分に戻す
        com.keiba.mc.client.ui.UiManager.clearCurrent(this);
        super.onClose();
    }

    private long nextRefresh;

    /** セール会場の画面は、競りの進み具合を見せるため約1秒ごとに最新にする。 */
    @Override
    public void tick() {
        super.tick();
        if (!id.equals("sale") && !id.equals("sales") && !id.equals("market") && !id.equals("pfarms")
                && !id.equals("pfarm"))
            return;
        long t = System.currentTimeMillis();
        if (t < nextRefresh)
            return;
        nextRefresh = t + (id.equals("sale") ? 1000 : 5000);
        ClientActions.send("refresh", Json.map("screen", id, "arg", saleArg));
    }

    private String saleArg = "";

    // ------------------------------------------------------------------ 部品

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> L(Map<String, Object> m, String k) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.list(m, k))
            if (o instanceof Map)
                out.add((Map<String, Object>) o);
        return out;
    }

    private static Map<String, Object> M(Map<String, Object> m, String k) {
        return Json.obj(m, k);
    }

    private void rect(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int c) {
        g.fill(x1 + 1, y1, x2 - 1, y2, c);
        g.fill(x1, y1 + 1, x2, y2 - 1, c);
    }

    private void txt(GuiGraphicsExtractor g, String s, int x, int y, int c) {
        g.text(font, s, x, y, c, false);
    }

    private void txtR(GuiGraphicsExtractor g, String s, int xr, int y, int c) {
        g.text(font, s, xr - font.width(s), y, c, false);
    }

    private int btn(GuiGraphicsExtractor g, String label, int x, int y, int mx, int my, boolean enabled, int color,
            Runnable r) {
        int w = font.width(label) + 14;
        boolean hov = enabled && mx >= x && mx < x + w && my >= y && my < y + 16 && my >= bodyTop && my < bodyBottom;
        rect(g, x, y, x + w, y + 16, !enabled ? DISABLED : hov ? HOVER : PANEL2);
        g.fill(x + 1, y, x + w - 1, y + 1, enabled ? color : LINE);
        txt(g, label, x + 7, y + 4, enabled ? TEXT : DIM);
        if (enabled)
            hits.add(new Hit(x, y, x + w, y + 16, r));
        return w + 4;
    }

    private void bar(GuiGraphicsExtractor g, int x, int y, int w, double ratio, int color) {
        g.fill(x, y, x + w, y + 6, 0xFF0C1712);
        g.fill(x, y, x + (int) (w * Math.max(0, Math.min(1, ratio))), y + 6, color);
    }

    static int gradeColor(String gr) {
        switch (gr) {
            case "S":
                return 0xFFC58CFF;
            case "A":
                return 0xFFFFD66B;
            case "B":
                return 0xFFFF9AA2;
            case "C":
                return 0xFF8BE6A9;
            case "D":
                return 0xFF7CC4FF;
            default:
                return 0xFFA0A8A4;
        }
    }

    private static String msL(long v) {
        long s = Math.max(0, v) / 1000;
        return s >= 3600 ? (s / 3600) + "時間" + (s % 3600 / 60) + "分" : (s / 60) + "分" + (s % 60) + "秒";
    }

    private static String ms(long v) {
        long s = Math.max(0, v) / 1000;
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    private void act(String action, Object... kv) {
        Map<String, Object> m = Json.map(kv);
        m.putIfAbsent("screen", id);
        ClientActions.send(action, m);
    }

    // ------------------------------------------------------------------ 描画

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mx = 0;
        int my = 0;
        if (id.equals("tipster")) { // カメラが勝負師にアップになっているので、画面の下だけを窓口のパネルにする
            pw = Math.min(width - 16, 600);
            ph = Math.min(height - 20, "tip".equals(Json.str(vm, "stage", "")) ? 262 : 168);
            px = (width - pw) / 2;
            py = height - ph - 10;
            g.fill(0, py - 14, width, height, 0x88000000);
        } else {
            g.fill(0, 0, width, height, 0xB0000000);
        }
        hits.clear();
        final boolean shopTheme = id.equals("blackshop"); // 闇の商店だけ、紫がかった別の配色にする
        final int frame = shopTheme ? BK_ACC : GOLD;
        rect(g, px - 1, py - 1, px + pw + 1, py + ph + 1, frame);
        rect(g, px, py, px + pw, py + ph, shopTheme ? 0xF0110A19 : BG);
        // ヘッダ
        g.fill(px, py, px + pw, py + 26, shopTheme ? 0xF01C1026 : PANEL);
        g.fill(px, py + 26, px + pw, py + 27, frame);
        txt(g, HtmlScreensTitle.of(id), px + 10, py + 9, shopTheme ? 0xFFE9D7FF : GOLD);
        txtR(g, Json.l(vm, "wallet", 0) + " G", px + pw - 60, py + 9, 0xFF9BE0B4);
        int cx = px + pw - 50;
        btn(g, "閉じる", cx, py + 5, mx, my, true, RED, this::onClose);
        // 本文
        bodyTop = py + 30;
        bodyBottom = py + ph - (needsInput() ? 26 : 22);
        g.enableScissor(px, bodyTop, px + pw, bodyBottom);
        int y = bodyTop + 4 - scroll;
        String err = Json.str(vm, "error", "");
        if (!err.isEmpty()) {
            txt(g, err, px + 10, y, RED);
            y += 14;
        }
        try {
            y = body(g, mx, my, y);
        } catch (RuntimeException e) {
            txt(g, "表示エラー: " + e, px + 10, y, RED);
            y += 14;
        }
        contentH = y + scroll - bodyTop;
        g.disableScissor();
        // フッタ
        g.fill(px, bodyBottom, px + pw, bodyBottom + 1, LINE);
        if (needsInput())
            txt(g, "入力:", px + 12, py + ph - 16, DIM);
        if (!toast.isEmpty() && System.currentTimeMillis() < toastUntil)
            txt(g, toast.length() > 60 ? toast.substring(0, 60) + "…" : toast, px + 220,
                    py + ph - (needsInput() ? 16 : 14), toastOk ? GREEN : RED);
        super.extractRenderState(g);
        sugList.clear();
        if (id.equals("admin"))
            sugRender(g);
        if (contentH > bodyBottom - bodyTop) {
            int th = bodyBottom - bodyTop, bh = Math.max(20, th * th / contentH);
            int by = bodyTop + (int) ((th - bh) * (scroll / (double) Math.max(1, contentH - th)));
            g.fill(px + pw - 4, by, px + pw - 2, by + bh, GOLD);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int max = Math.max(0, contentH - (bodyBottom - bodyTop));
        scroll = (int) Math.max(0, Math.min(max, scroll - dy * 18));
        return true;
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        int button = event.button();
        if (!sugList.isEmpty() && mx >= sugX && mx < sugX + sugW && my >= sugY && my < sugY + sugList.size() * 12 + 4) {
            int i = (int) ((my - sugY - 2) / 12);
            if (i >= 0 && i < sugList.size()) {
                sugApply(sugList.get(i));
                input.setFocused(true);
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick))
            return true;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            boolean inBody = h.y1 < 30 + py || (my >= bodyTop && my < bodyBottom);
            if (inBody && mx >= h.x1 && mx < h.x2 && my >= h.y1 && my < h.y2) {
                h.r.run();
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 各画面

    private int body(GuiGraphicsExtractor g, int mx, int my, int y) {
        switch (id) {
            case "tablet":
                return tablet(g, mx, my, y);
            case "admin":
                return admin(g, mx, my, y);
            case "teleport":
                return teleport(g, mx, my, y);
            case "tipster":
                return tipster(g, mx, my, y);
            case "terminal":
                return terminal(g, mx, my, y);
            case "stable":
                return stable(g, mx, my, y);
            case "horsecard":
                return horseCard(g, mx, my, y);
            case "horse":
                if ("foreign".equals(Json.str(vm, "view", "")))
                    return horseCard(g, mx, my, y); // 他の人の馬は、見立てだけの馬カードで見せる
                return horse(g, mx, my, y);
            case "training":
                return training(g, mx, my, y);
            case "breeding":
                return breeding(g, mx, my, y);
            case "studmarket":
                return studMarket(g, mx, my, y);
            case "race_entry":
                return raceEntry(g, mx, my, y);
            case "betting":
                return betting(g, mx, my, y);
            case "ticket":
                return ticket(g, mx, my, y);
            case "paddock":
                return paddock(g, mx, my, y);
            case "newspaper":
            case "paper":
                return newspaper(g, mx, my, y);
            case "wallet":
                return wallet(g, mx, my, y);
            case "livery":
                return livery(g, mx, my, y);
            case "results":
                return results(g, mx, my, y);
            case "farm":
                return farm(g, mx, my, y);
            case "ranch":
                return ranch(g, mx, my, y);
            case "ranking":
            case "leaderboard":
                return leaderboard(g, mx, my, y);
            case "sales":
                return sales(g, mx, my, y);
            case "sale":
                return sale(g, mx, my, y);
            case "market":
                return market(g, mx, my, y);
            case "pfarms":
                return pfarms(g, mx, my, y);
            case "pfarm":
                return pfarm(g, mx, my, y);
            case "black":
                return black(g, mx, my, y);
            case "blackshop":
                return blackShop(g, mx, my, y);
            default:
                txt(g, "未対応の画面です: " + id, px + 10, y, DIM);
                return y + 14;
        }
    }

    private int nav(GuiGraphicsExtractor g, int mx, int my, int y) {
        int x = px + 10;
        String[][] n = { { "tablet", "ホーム" }, { "terminal", "ターミナル" }, { "stable", "厩舎" }, { "race_entry", "出走登録" }, { "betting", "馬券" },
                { "studmarket", "種付け依頼" }, { "breeding", "配合" }, { "results", "成績" }, { "farm", "牧場施設" },
                { "ranch", "牧場(家・厩舎)" }, { "ranking", "殿堂・ランキング" }, { "sales", "セール" }, { "market", "売買サイト" }, { "teleport", "テレポート" },
                { "pfarms", "生産牧場" }, { "wallet", "ウォレット" }, { "livery", "勝負服" } };
        for (String[] s : n) {
            final String sc = s[0];
            x += btn(g, s[1], x, y, mx, my, !sc.equals(id) && !(sc.equals("sales") && id.equals("sale"))
                    && !(sc.equals("pfarms") && id.equals("pfarm")), GOLD, () -> ClientActions.open(sc, ""));
            if (x > px + pw - 70) {
                x = px + 10;
                y += 20;
            }
        }
        return y + 24;
    }

    /** テレポート: 行き先の一覧。押すとサーバーが移動させる。 */
    /** 勝負師の窓口: 話しかけるとカメラが勝負師にアップになり、この画面が下に出る。払うと「予想札」でおすすめ馬券を見せてくれる。 */
    private int tipster(GuiGraphicsExtractor g, int mx, int my, int y) {
        Map<String, Object> t = M(vm, "tipster");
        int col = 0xFF000000 | Json.i(t, "color", 0xC8A24A);
        final String tid = Json.str(t, "id", ""), inst = Json.str(vm, "inst", ""), venue = Json.str(vm, "venue", "");
        final String arg = tid + "|" + inst + "|" + venue;
        String stage = Json.str(vm, "stage", "");
        // 暖簾のような色の帯
        g.fill(px + 1, py + 27, px + pw - 1, py + 31, col);
        int stars = Json.i(t, "stars", 1);
        txt(g, Json.str(t, "name", ""), px + 12, y + 2, col);
        int nx = px + 12 + font.width(Json.str(t, "name", "")) + 8;
        txt(g, Json.str(t, "title", ""), nx, y + 2, DIM);
        String st = "★★★★★".substring(0, Math.max(0, Math.min(5, stars))) + "☆☆☆☆☆".substring(0, 5 - Math.max(0, Math.min(5, stars)));
        txtR(g, Json.str(t, "styleLabel", "") + "  " + st, px + pw - 12, y + 2, GOLD);
        y += 16;
        String msg = Json.str(vm, "message", "");
        if (!msg.isEmpty()) {
            g.fill(px + 12, y, px + 14, y + 22, col);
            y = Math.max(y + 22, wrapText(g, msg, px + 20, y + 1, pw - 40, TEXT)) + 2;
        }
        if (stage.equals("closed") || stage.equals("none")) {
            if (stage.equals("none"))
                y = raceButtons(g, mx, my, y, tid, venue);
            btn(g, "閉じる", px + 12, y + 2, mx, my, true, RED, this::onClose);
            return y + 22;
        }
        y = raceButtons(g, mx, my, y, tid, venue);
        if (stage.equals("pay")) {
            long fee = Json.l(t, "fee", 0), bal = Json.l(vm, "wallet", 0);
            rect(g, px + 8, y, px + pw - 8, y + 34, PANEL);
            txt(g, "料金  " + fmtG(fee) + "(このレースの予想)", px + 16, y + 5, GOLD);
            txt(g, "いまの残高  " + fmtG(bal) + (bal < fee ? "  足りません" : ""), px + 16, y + 19, bal < fee ? RED : DIM);
            int bx = px + pw - 16 - (font.width("払って聞く") + 14) - (font.width("やめる") + 14) - 8;
            bx += btn(g, "払って聞く", bx, y + 9, mx, my, bal >= fee, GREEN, () -> act("tip.buy", "arg", arg));
            btn(g, "やめる", bx, y + 9, mx, my, true, RED, this::onClose);
            y += 40;
            long judged = Json.l(vm, "judged", 0);
            txt(g, judged > 0 ? "これまでの実績  ◎が1着 " + Math.round(Json.d(vm, "winRate", 0) * 100) + "%  ◎が3着内 " + Math.round(Json.d(vm, "top3Rate", 0) * 100) + "%  (" + judged + "回)" : "これまでの実績  まだありません", px + 14, y, DIM);
            return y + 14;
        }
        // 予想札
        Map<String, Object> tip = M(vm, "tip");
        int top = y;
        rect(g, px + 8, y, px + pw - 8, y + 2 + 12 + Json.list(tip, "picks").size() * 20 + Json.list(tip, "bets").size() * 13 + 18, 0xFFEFE4CC);
        g.fill(px + 10, y + 2, px + pw - 10, y + 3, 0xFF8A6F4A);
        y += 6;
        for (Map<String, Object> p : L(tip, "picks")) {
            txt(g, Json.str(p, "mark", ""), px + 16, y + 1, 0xFFC8452B);
            txt(g, String.valueOf(Json.i(p, "number", 0)) + "番  " + Json.str(p, "name", "") + "(" + Json.i(p, "pop", 0) + "番人気)", px + 34, y + 1, 0xFF2A1F16);
            txt(g, Json.str(p, "reason", ""), px + 40, y + 11, 0xFF6B5A45);
            y += 20;
        }
        y += 2;
        for (Map<String, Object> b : L(tip, "bets")) {
            StringBuilder ps = new StringBuilder();
            for (Object o : Json.list(b, "picks"))
                ps.append(ps.length() == 0 ? "" : " - ").append(o instanceof Number n ? n.intValue() : 0);
            txt(g, "買い目  " + Json.str(b, "label", "") + "  " + ps + "   " + Json.str(b, "note", ""), px + 16, y, 0xFF8A2A17);
            y += 13;
        }
        y = Math.max(y, top) + 8;
        btn(g, "閉じる", px + 12, y, mx, my, true, RED, this::onClose);
        txt(g, "予想は出走表と勝率の予測をもとにしたものです。馬券は券売機で買います。", px + 70, y + 4, DIM);
        return y + 22;
    }

    private int raceButtons(GuiGraphicsExtractor g, int mx, int my, int y, String tid, String venue) {
        List<Map<String, Object>> rs = L(vm, "races");
        if (rs.size() <= 1)
            return y;
        int x = px + 12;
        for (Map<String, Object> r : rs) {
            final String rid = Json.str(r, "id", "");
            String lab = Json.str(r, "name", "") + "(" + msL(Json.l(r, "remainMs", 0)) + ")";
            boolean sel = Json.b(r, "sel", false);
            x += btn(g, (sel ? "▶ " : "") + lab, x, y, mx, my, !sel, GOLD, () -> act("refresh", "arg", tid + "|" + rid + "|" + venue));
        }
        return y + 22;
    }

    private static String fmtG(long v) {
        return String.format("%,d", v) + "G";
    }

    private int teleport(GuiGraphicsExtractor g, int mx, int my, int y) {
        if (!Json.b(vm, "enabled", true)) {
            txt(g, "テレポートは管理者が停止しています。", px + 12, y, DIM);
            return y + 16;
        }
        long wait = Json.l(vm, "waitMs", 0);
        txt(g, "行き先を選ぶと、一瞬で移動します。" + (wait > 0 ? "(次に使えるまで あと" + (wait / 1000 + 1) + "秒)" : ""), px + 12, y, wait > 0 ? GOLD : DIM);
        y += 18;
        for (Map<String, Object> grp : L(vm, "groups")) {
            rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
            txt(g, Json.str(grp, "title", ""), px + 14, y + 4, GOLD);
            y += 20;
            List<Map<String, Object>> items = L(grp, "items");
            if (items.isEmpty()) {
                txt(g, "(行き先がありません)", px + 16, y, DIM);
                y += 16;
            }
            for (Map<String, Object> it : items) {
                final String kind = Json.str(it, "kind", ""), id = Json.str(it, "id", "");
                txt(g, Json.str(it, "label", id), px + 16, y + 4, TEXT);
                int x = px + 16 + Math.max(110, font.width(Json.str(it, "label", id)) + 12);
                List<Map<String, Object>> sp = L(it, "spots");
                if (sp.isEmpty()) {
                    btn(g, "移動", x, y, mx, my, wait <= 0, GREEN, () -> act("tp.go", "kind", kind, "id", id, "spot", ""));
                } else {
                    for (Map<String, Object> s : sp) {
                        final String key = Json.str(s, "key", "");
                        x += btn(g, Json.str(s, "label", key), x, y, mx, my, wait <= 0, GREEN,
                                () -> act("tp.go", "kind", kind, "id", id, "spot", key)) + 4;
                        if (x > px + pw - 90) {
                            x = px + 16 + Math.max(110, font.width(Json.str(it, "label", id)) + 12);
                            y += 20;
                        }
                    }
                }
                y += 22;
            }
            y += 4;
        }
        return y;
    }

    /** タブレットのホーム: アイコンの並び。押すとその画面を開く(スクロール可)。 */
    private int tablet(GuiGraphicsExtractor g, int mx, int my, int y) {
        List<Map<String, Object>> apps = L(vm, "apps");
        int cols = pw >= 520 ? 4 : pw >= 380 ? 3 : 2, gap = 8, margin = 12;
        int tw = (pw - margin * 2 - gap * (cols - 1)) / cols, th = 62;
        int i = 0;
        for (Map<String, Object> a : apps) {
            int cx = px + margin + (i % cols) * (tw + gap), cy = y + 4 + (i / cols) * (th + gap);
            final String sc = Json.str(a, "screen", "");
            boolean hov = mx >= cx && mx < cx + tw && my >= cy && my < cy + th && my >= bodyTop && my < bodyBottom;
            rect(g, cx, cy, cx + tw, cy + th, hov ? HOVER : PANEL2);
            int col = 0xFF000000 | Json.i(a, "color", 0xE3B64F);
            rect(g, cx + 8, cy + 8, cx + 8 + 30, cy + 8 + 30, col); // アイコンの角丸の四角
            String ic = Json.str(a, "icon", "?");
            txt(g, ic, cx + 8 + 15 - font.width(ic) / 2, cy + 8 + 11, 0xFF0B1511);
            txt(g, Json.str(a, "label", sc), cx + 44, cy + 12, TEXT);
            String d = Json.str(a, "desc", "");
            while (font.width(d) > tw - 50 && d.length() > 1)
                d = d.substring(0, d.length() - 1);
            txt(g, d, cx + 44, cy + 26, DIM);
            g.fill(cx + 1, cy + th - 2, cx + tw - 1, cy + th - 1, col); // 下の色線
            hits.add(new Hit(cx, cy, cx + tw, cy + th, () -> ClientActions.open(sc, "")));
            i++;
        }
        int rows = (apps.size() + cols - 1) / cols;
        return y + 4 + rows * (th + gap) + 4;
    }


    // ------------------------------------------------------------------ 管理者タブレット
    /** 管理者タブレット(OP専用)。タブ: コマンド / 補填・補助 / 状態・掃除。 */
    private int admin(GuiGraphicsExtractor g, int mx, int my, int y) {
        final String tab = Json.str(vm, "tab", "cmd");
        final String target = Json.str(vm, "target", "");
        final String here = tab + (target.isEmpty() ? "" : "|" + target);
        int x = px + 10;
        for (Map<String, Object> t : L(vm, "tabs")) {
            final String key = Json.str(t, "key", "cmd");
            x += btn(g, Json.str(t, "label", key), x, y, mx, my, !key.equals(tab), GOLD,
                    () -> ClientActions.open("admin", key.equals("player") && !target.isEmpty() ? key + "|" + target : key));
        }
        y += 24;
        if (tab.equals("player"))
            return adminPlayer(g, mx, my, y, target);
        if (tab.equals("info"))
            return adminInfo(g, mx, my, y, here);
        txt(g, "ボタンを押すとそのコマンドを実行します。入力欄が要るものは、下の「入力」に書いてから押します。結果はチャット欄に出ます。", px + 12, y, DIM);
        y += 16;
        for (Map<String, Object> grp : L(vm, "groups")) {
            rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
            txt(g, Json.str(grp, "title", ""), px + 14, y + 4, GOLD);
            y += 20;
            for (Map<String, Object> c : L(grp, "cmds")) {
                final String cid = Json.str(c, "id", "");
                final String hint = Json.str(c, "hint", "");
                final boolean sel = cid.equals(selCmd);
                int w = btn(g, Json.str(c, "label", cid), px + 14, y, mx, my, true, sel ? GOLD : GREEN, () -> {
                    if (!hint.isEmpty() && input.getValue().trim().isEmpty()) {
                        selectCmd(cid); // 入力が要るのに空なら、実行せずに入力待ちにする
                        showToast("「" + hint + "」を入力して、もう一度押します(Tabで候補)", true);
                        return;
                    }
                    selectCmd(cid);
                    act("admin.cmd", "id", cid, "input", input.getValue(), "arg", here);
                });
                String d = Json.str(c, "cmd", "") + (hint.isEmpty() ? "" : "   ← " + hint);
                d = font.plainSubstrByWidth(d, px + pw - 20 - (px + 14 + w));
                txt(g, d, px + 14 + w + 4, y + 4, sel ? GOLD : hint.isEmpty() ? DIM : BLUE);
                if (!hint.isEmpty())
                    hits.add(new Hit(px + 14 + w + 4, y, px + pw - 14, y + 16, () -> selectCmd(cid)));
                y += 19;
            }
            y += 4;
        }
        return y;
    }

    private int adminPlayer(GuiGraphicsExtractor g, int mx, int my, int y, final String target) {
        txt(g, "対象のプレイヤー(オンラインのみ)を選びます。金額は下の入力欄に数字(G)で入れます。", px + 12, y, DIM);
        y += 16;
        int x = px + 10;
        for (Map<String, Object> p : L(vm, "players")) {
            final String n = Json.str(p, "name", "");
            int w = font.width(n) + 18;
            if (x + w > px + pw - 10) {
                x = px + 10;
                y += 20;
            }
            x += btn(g, n, x, y, mx, my, !n.equals(target), n.equals(target) ? GREEN : GOLD,
                    () -> ClientActions.open("admin", "player|" + n));
        }
        y += 26;
        final String here = "player|" + target;
        // ---- 裏パスポート(値段の変更と、付与=自分用・補填)
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, "裏パスポート", px + 14, y + 4, 0xFFC58CFF);
        txtR(g, "値段 " + Money.fmt(Json.l(vm, "passportPrice", 0)) + "   再発行 " + Money.fmt(Json.l(vm, "reissuePrice", 0)), px + pw - 14, y + 4, DIM);
        y += 20;
        x = px + 12;
        txt(g, "付与するランク", x, y + 4, DIM);
        x += font.width("付与するランク") + 8;
        for (int r = 1; r <= Math.max(1, Json.i(vm, "passportRanks", 5)); r++) {
            final int rr = r;
            x += bkChip(g, String.valueOf(r), x, y + 1, mx, my, pbRank == r, () -> pbRank = rr);
        }
        y += 22;
        x = px + 12;
        x += btn(g, "自分に付与", x, y, mx, my, true, 0xFFC58CFF,
                () -> act("admin.passport", "self", true, "rank", pbRank, "arg", here));
        if (!target.isEmpty())
            x += btn(g, target + " に付与(補填)", x, y, mx, my, true, 0xFFC58CFF,
                    () -> act("admin.passport", "target", target, "rank", pbRank, "arg", here));
        y += 22;
        x = px + 12;
        x += btn(g, "入力欄の金額を、パスポートの値段にする", x, y, mx, my, true, GOLD,
                () -> act("admin.passportPrice", "kind", "price", "input", input.getValue(), "arg", here));
        btn(g, "再発行料にする", x, y, mx, my, true, GOLD,
                () -> act("admin.passportPrice", "kind", "reissue", "input", input.getValue(), "arg", here));
        y += 22;
        txt(g, "付与はお金も話しかけも要りません。持っている人にはもう一度渡します(ランクは下がりません)。いない人はWebの闇市タブから。", px + 12, y, DIM);
        y += 18;
        if (target.isEmpty()) {
            txt(g, "プレイヤーを選ぶと、補填の操作が出ます。", px + 12, y, DIM);
            return y + 16;
        }
        txt(g, target + "  所持金 " + Money.fmt(Json.l(vm, "targetWallet", 0)), px + 12, y, TEXT);
        y += 20;
        x = px + 12;
        x += btn(g, "所持金を付与", x, y, mx, my, true, GREEN,
                () -> act("admin.give", "target", target, "input", input.getValue(), "arg", here));
        x += btn(g, "所持金を減額", x, y, mx, my, true, RED,
                () -> act("admin.take", "target", target, "input", input.getValue(), "arg", here));
        x += btn(g, "タブレットを渡す", x, y, mx, my, true, BLUE, () -> act("admin.tablet", "target", target, "arg", here));
        btn(g, "管理者タブレットを渡す", x, y, mx, my, true, BLUE, () -> act("admin.admintablet", "target", target, "arg", here));
        y += 26;
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, "持ち馬(疲労・怪我・健康の回復)", px + 14, y + 4, GOLD);
        y += 20;
        List<Map<String, Object>> hs = L(vm, "horses");
        if (hs.isEmpty()) {
            txt(g, "持ち馬はいません", px + 14, y, DIM);
            y += 16;
        }
        for (Map<String, Object> h : hs) {
            final String hid = Json.str(h, "id", "");
            txt(g, Json.str(h, "name", hid), px + 14, y + 4, TEXT);
            txt(g, "疲労 " + Json.i(h, "fatigue", 0) + "  健康 " + Json.i(h, "health", 100)
                    + (Json.b(h, "injured", false) ? "  怪我" : ""), px + 200, y + 4, Json.b(h, "injured", false) ? RED : DIM);
            btn(g, "回復", px + pw - 60, y, mx, my, true, GREEN,
                    () -> act("admin.heal", "target", target, "horse", hid, "arg", here));
            y += 20;
        }
        return y + 4;
    }

    /** RaceInstance.State の並び順(REGISTRATION=0 … RACING=6)。 */
    private static int stateOrd(String s) {
        String[] o = { "REGISTRATION", "PREP", "TRANSFER", "STABLE", "PADDOCK", "GATE", "RACING", "RESULT", "RETURN", "DONE" };
        for (int i = 0; i < o.length; i++)
            if (o[i].equals(s))
                return i;
        return 9;
    }

    private void skipTo(String inst, String to, String here) {
        act("admin.skipTo", "instance", inst, "to", to, "arg", here);
    }

    private int adminInfo(GuiGraphicsExtractor g, int mx, int my, int y, final String here) {
        for (Map<String, Object> l : L(vm, "lines")) {
            txt(g, Json.str(l, "k", ""), px + 14, y, DIM);
            txt(g, Json.str(l, "v", ""), px + 140, y, TEXT);
            y += 14;
        }
        y += 6;
        int x = px + 12;
        x += btn(g, "最新にする", x, y, mx, my, true, GOLD, () -> ClientActions.open("admin", "info"));
        btn(g, "残骸を掃除(馬・厩務員・騎手・リード)", x, y, mx, my, true, RED, () -> act("admin.sweep", "arg", here));
        y += 26;
        // ---- 開催(今すぐ受付を開く)
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, "レースを開催する(出走登録を今すぐ開く)", px + 14, y + 4, GOLD);
        y += 20;
        int vx = px + 14;
        List<Map<String, Object>> vns = L(vm, "venues");
        if (vns.isEmpty())
            txt(g, "有効な競馬場がありません", px + 14, y, DIM);
        for (Map<String, Object> v : vns) {
            final String vid = Json.str(v, "id", "");
            String nx = Json.str(v, "next", "");
            String lb = Json.str(v, "name", vid) + (nx.isEmpty() ? "" : ": " + nx);
            int w = font.width(lb) + 18;
            if (vx + w > px + pw - 12) { vx = px + 14; y += 20; }
            vx += btn(g, lb, vx, y, mx, my, !nx.isEmpty(), GREEN, () -> act("admin.raceOpen", "venue", vid, "arg", here));
        }
        y += 22;
        for (Map<String, Object> sl : L(vm, "slots")) {
            final String sid = Json.str(sl, "id", "");
            long nm = Json.l(sl, "nextMs", -1);
            txt(g, font.plainSubstrByWidth(Json.str(sl, "name", sid) + "(" + Json.str(sl, "venue", "") + "・" + Json.str(sl, "race", "") + ")", pw - 190),
                    px + 14, y + 4, TEXT);
            int bx2 = px + pw - 170;
            bx2 += btn(g, "10分後を締切に開く", bx2, y, mx, my, true, GREEN, () -> act("admin.slotOpen", "slot", sid, "minutes", 10, "arg", here));
            y += 20;
        }
        y += 6;
        // ---- 進行中のレース: 段階ごとのスキップ
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, "進行中のレース(押した段階まで飛ばします)", px + 14, y + 4, GOLD);
        y += 20;
        List<Map<String, Object>> rs = L(vm, "races");
        if (rs.isEmpty()) {
            txt(g, "いまは進行中のレースがありません", px + 14, y, DIM);
            y += 16;
        }
        String[][] stages = { { "PREP", "受付を締め切る" }, { "TRANSFER", "輸送へ" }, { "STABLE", "厩舎入りへ" }, { "PADDOCK", "パドックへ" },
                { "GATE", "ゲート入りへ" }, { "RACING", "発走へ" }, { "RESULT", "結果発表へ" }, { "RETURN", "牧場へ帰還へ" }, { "DONE", "終了させる" } };
        for (Map<String, Object> r : rs) {
            final String inst = Json.str(r, "instance", "");
            txt(g, font.plainSubstrByWidth(Json.str(r, "venue", "") + "  " + Json.str(r, "race", ""), pw - 40), px + 14,
                    y + 2, TEXT);
            txt(g, Json.str(r, "state", "") + "  残り " + ms(Json.l(r, "remainingMs", 0)), px + 14, y + 15, DIM);
            y += 28;
            int bx = px + 14;
            int so = stateOrd(Json.str(r, "stateKey", ""));
            bx += btn(g, "次の段階へ", bx, y, mx, my, true, GOLD, () -> act("admin.raceNext", "instance", inst, "arg", here));
            for (String[] st : stages) {
                int ord = stateOrd(st[0]);
                if (ord <= so)
                    continue;
                int w = font.width(st[1]) + 18;
                if (bx + w > px + pw - 12) { bx = px + 14; y += 20; }
                final String to = st[0];
                bx += btn(g, st[1], bx, y, mx, my, true, RED, () -> skipTo(inst, to, here));
            }
            y += 26;
        }
        // ---- セール
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, "セール(開催・進行)", px + 14, y + 4, GOLD);
        y += 20;
        List<Map<String, Object>> hs = L(vm, "halls");
        if (hs.isEmpty()) {
            txt(g, "セール会場がありません", px + 14, y, DIM);
            y += 16;
        }
        for (Map<String, Object> h : hs) {
            final String hid = Json.str(h, "id", "");
            final String ev = Json.str(h, "event", "");
            String sk = Json.str(h, "stateKey", "");
            String head = Json.str(h, "name", hid) + (ev.isEmpty() ? "  (開催なし)" : "  " + Json.str(h, "state", "") + "  " + Json.i(h, "lots", 0) + "頭"
                    + (sk.equals("AUCTION") ? "  " + Json.i(h, "cur", 0) + "頭目 " + Json.str(h, "horse", "") + " " + Json.str(h, "phase", "") : "")
                    + "  残り " + ms(Json.l(h, "remainingMs", 0)));
            txt(g, font.plainSubstrByWidth(head, pw - 40), px + 14, y + 2, TEXT);
            y += 16;
            int bx = px + 14;
            if (ev.isEmpty()) {
                bx += btn(g, "いますぐ開く(最短)", bx, y, mx, my, Json.b(h, "enabled", true), GREEN, () -> act("admin.saleOpen", "hall", hid, "minutes", 0, "arg", here));
                bx += btn(g, "10分後に開く", bx, y, mx, my, Json.b(h, "enabled", true), GREEN, () -> act("admin.saleOpen", "hall", hid, "minutes", 10, "arg", here));
            } else {
                if (sk.equals("LISTING"))
                    bx += btn(g, "出品を締め切る", bx, y, mx, my, true, RED, () -> act("admin.saleSkip", "event", ev, "step", "receiving", "arg", here));
                if (sk.equals("LISTING") || sk.equals("RECEIVING"))
                    bx += btn(g, "競りを始める", bx, y, mx, my, true, RED, () -> act("admin.saleSkip", "event", ev, "step", "auction", "arg", here));
                if (sk.equals("AUCTION")) {
                    bx += btn(g, "この馬を進める/決着", bx, y, mx, my, true, GOLD, () -> act("admin.saleSkip", "event", ev, "step", "lot", "arg", here));
                    bx += btn(g, "残りを飛ばして終了", bx, y, mx, my, true, RED, () -> act("admin.saleSkip", "event", ev, "step", "finish", "arg", here));
                }
                bx += btn(g, "中止", bx, y, mx, my, true, RED, () -> act("admin.saleCancel", "event", ev, "arg", here));
            }
            y += 24;
        }
        return y + 4;
    }

    private int terminal(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        for (Map<String, Object> v : L(vm, "venues")) {
            rect(g, px + 8, y, px + pw - 8, y + 18, PANEL);
            txt(g, Json.str(v, "name", "") + "  [" + ("CENTRAL".equals(Json.str(v, "type", "")) ? "中央"
                    : "LOCAL".equals(Json.str(v, "type", "")) ? "地方" : "海外") + "]", px + 14, y + 5, GOLD);
            y += 22;
            for (Map<String, Object> r : L(v, "active")) {
                final String inst = Json.str(r, "instance", "");
                txt(g, font.plainSubstrByWidth(Json.str(r, "race", ""), 176), px + 18, y + 4, TEXT);
                txt(g, Json.str(r, "stateLabel", "") + " " + ms(Json.l(r, "remainingMs", 0)), px + 200, y + 4, DIM);
                int x = px + 320;
                if (Json.b(r, "bet", false))
                    x += btn(g, "馬券", x, y, mx, my, true, GREEN, () -> ClientActions.open("betting", inst));
                x += btn(g, "新聞", x, y, mx, my, true, BLUE, () -> ClientActions.open("newspaper", inst));
                if (Json.b(r, "watch", false)) {
                    x += btn(g, "観戦", x, y, mx, my, true, GOLD,
                            () -> act("watch", "instance", inst, "mode", 1, "number", 0));
                    x += btn(g, "俯瞰", x, y, mx, my, true, GOLD,
                            () -> act("watch", "instance", inst, "mode", 3, "number", 0));
                    x += btn(g, "実況", x, y, mx, my, true, GOLD,
                            () -> act("watch", "instance", inst, "mode", 7, "number", 0));
                }
                y += 20;
            }
            y += 4;
        }
        return y;
    }

    private int stable(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        int x = px + 10;
        x += btn(g, "幼駒を迎える(牝) " + Money.fmt(Json.l(vm, "starterPrice", 0)), x, y, mx, my, true, GREEN,
                () -> act("starter", "sex", "FILLY"));
        btn(g, "幼駒を迎える(牡)", x, y, mx, my, true, GREEN, () -> act("starter", "sex", "COLT"));
        y += 24;
        for (Map<String, Object> h : L(vm, "horses")) {
            final String hid = Json.str(h, "id", "");
            boolean hov = mx >= px + 8 && mx < px + pw - 8 && my >= y && my < y + 30;
            rect(g, px + 8, y, px + pw - 8, y + 30, hov ? HOVER : PANEL);
            g.fill(px + 12, y + 5, px + 24, y + 25, 0xFF000000 | Json.i(h, "bodyColor", 0x8B5A2B));
            txt(g, Json.str(h, "name", "") + "  " + Json.str(h, "sex", "") + Json.d(h, "age", 0) + "歳", px + 30, y + 5,
                    TEXT);
            txt(g, Json.str(h, "coat", "") + " / " + Json.str(h, "style", "")
                    + (Json.b(h, "retired", false) ? " / 引退" : "") + (Json.b(h, "pregnant", false) ? " / 妊娠中" : ""),
                    px + 30, y + 17, DIM);
            txtR(g, Json.i(h, "wins", 0) + "勝/" + Json.i(h, "runs", 0) + "戦  " + Money.fmt(Json.l(h, "earnings", 0)),
                    px + pw - 14, y + 5, GOLD);
            txtR(g, "総合 " + Json.i(h, "total", 0), px + pw - 14, y + 17, DIM);
            hits.add(new Hit(px + 8, y, px + pw - 8, y + 30, () -> ClientActions.open("horse", hid)));
            y += 34;
        }
        if (L(vm, "horses").isEmpty()) {
            txt(g, "まだ馬がいません。上のボタンで幼駒を迎えましょう。", px + 14, y, DIM);
            y += 14;
        }
        return y;
    }

    private int stats(GuiGraphicsExtractor g, int y) {
        for (Map<String, Object> s : L(vm, "stats")) {
            String gr = Json.str(s, "grade", "G");
            txt(g, Json.str(s, "name", ""), px + 14, y, TEXT);
            txt(g, gr, px + 80, y, gradeColor(gr));
            bar(g, px + 96, y + 1, 150, Json.i(s, "value", 0) / 1200.0, gradeColor(gr));
            g.fill(px + 96 + (int) (150 * Json.i(s, "potential", 0) / 1200.0), y,
                    px + 97 + (int) (150 * Json.i(s, "potential", 0) / 1200.0), y + 6, 0xFFFFFFFF);
            txt(g, Json.i(s, "value", 0) + " / " + Json.i(s, "potential", 0), px + 254, y, DIM);
            y += 12;
        }
        return y;
    }


    // ------------------------------------------------------------------ 馬カード(馬を右クリックしたとき)
    private static final int HC_ACC = 0xFF5AD1B4;
    private int hcTab;
    private String hcFor = "";

    private static int hcRoleColor(String role) {
        switch (role) {
            case "競走馬":
                return 0xFF4FBF7F;
            case "種牡馬":
                return 0xFF5AA9E6;
            case "繁殖牝馬":
                return 0xFFFF9AA2;
            case "幼駒":
                return 0xFFFFD66B;
            default:
                return 0xFF9AA5A0;
        }
    }

    private int hcTabChip(GuiGraphicsExtractor g, String label, int x, int y, int mx, int my, boolean on, Runnable r) {
        int w = font.width(label) + 22;
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + 18 && my >= bodyTop && my < bodyBottom;
        rect(g, x, y, x + w, y + 18, on ? 0xFF1F4A3C : hov ? 0xFF1A3A2E : 0xFF12261E);
        if (on)
            g.fill(x + 1, y + 16, x + w - 1, y + 18, HC_ACC);
        txt(g, label, x + 11, y + 5, on ? 0xFFEFFFF9 : DIM);
        hits.add(new Hit(x, y, x + w, y + 18, r));
        return w + 4;
    }

    /** ラベル + 細いメーター + 数値(調子・疲労など)。 */
    private void hcMeter(GuiGraphicsExtractor g, int x, int y, int w, String label, String value, double ratio, int color) {
        txt(g, label, x, y, DIM);
        txtR(g, value, x + w, y, TEXT);
        g.fill(x, y + 11, x + w, y + 14, 0xFF0C1712);
        g.fill(x, y + 11, x + (int) (w * Math.max(0, Math.min(1, ratio))), y + 14, color);
    }

    private int hcPanelTitle(GuiGraphicsExtractor g, String t, int y, int color) {
        g.fill(px + 12, y + 1, px + 15, y + 11, color);
        txt(g, t, px + 20, y + 2, color);
        return y + 16;
    }

    private int horseCard(GuiGraphicsExtractor g, int mx, int my, int y) {
        final String hid = Json.str(vm, "id", "");
        if (!hid.equals(hcFor)) {
            hcFor = hid;
            hcTab = 0;
        }
        final boolean mine = Json.b(vm, "mine", false);
        final String role = Json.str(vm, "role", "");
        final int rc = hcRoleColor(role);
        final int L = px + 10, R = px + pw - 10, W = R - L;
        // ---- ヒーロー帯(毛色・名前・立場・評価)
        int hh = 64;
        rect(g, L, y, R, y + hh, 0xF00F1E17);
        g.fill(L, y + 1, L + 3, y + hh - 1, rc);
        int body = 0xFF000000 | Json.i(vm, "bodyColor", 0x8B5A2B);
        rect(g, L + 10, y + 8, L + 58, y + 56, 0xFF0A120E);
        g.fill(L + 13, y + 11, L + 55, y + 53, body);
        g.fill(L + 13, y + 11, L + 55, y + 15, 0x33FFFFFF);
        g.fill(L + 13, y + 49, L + 55, y + 53, 0x44000000);
        String coat = Json.str(vm, "coat", "");
        txt(g, coat, L + 34 - font.width(coat) / 2, y + 28, ((body >> 16 & 255) + (body >> 8 & 255) + (body & 255)) / 3 > 140 ? 0xFF1B1B1B : 0xFFF4F4F4);
        String nm = Json.str(vm, "name", "");
        txt(g, nm, L + 68, y + 8, GOLD);
        int nx = L + 68 + font.width(nm) + 8;
        String nick = Json.str(vm, "nickname", "");
        if (!nick.isEmpty()) {
            txt(g, "〔" + nick + "〕", nx, y + 8, 0xFFE9D7FF);
        }
        int rw = font.width(role) + 12;
        rect(g, L + 68, y + 22, L + 68 + rw, y + 34, (rc & 0x00FFFFFF) | 0xFF000000);
        g.fill(L + 69, y + 23, L + 67 + rw, y + 33, 0xFF14231B);
        txt(g, role, L + 74, y + 25, rc);
        txt(g, Json.str(vm, "sex", "") + "  " + Json.d(vm, "age", 0) + "歳"
                + (mine && Json.d(vm, "lifespan", 0) > 0 ? "(寿命 " + Json.d(vm, "lifespan", 0) + "歳)" : ""), L + 68 + rw + 8, y + 25, SUB_TEXT);
        txt(g, (mine ? "あなたの馬" : "馬主 " + Json.str(vm, "owner", "")) + "   " + Json.i(vm, "wins", 0) + "勝/" + Json.i(vm, "runs", 0)
                + "戦" + (Json.i(vm, "g1Wins", 0) > 0 ? "  G1 " + Json.i(vm, "g1Wins", 0) + "勝" : "")
                + (Json.b(vm, "hallOfFame", false) ? "  §6★殿堂入り" : ""), L + 68, y + 40, DIM);
        String st1 = (Json.b(vm, "injured", false) ? "§c怪我療養中 " : "") + (Json.b(vm, "pregnant", false) ? "§d受胎中 " : "")
                + (Json.b(vm, "forSale", false) ? "§e売り出し中 " : "") + (Json.b(vm, "studAvailable", false) ? "§b種付け公開中" : "");
        if (!st1.isEmpty())
            txt(g, st1, L + 68, y + 51, TEXT);
        if (mine) {
            Map<String, Object> ev = M(vm, "eval");
            String gr = Json.str(ev, "grade", "G");
            int gx = R - 70;
            rect(g, gx, y + 6, gx + 62, y + hh - 6, 0xFF0A120E);
            g.fill(gx + 1, y + 7, gx + 61, y + 8, gradeColor(gr));
            txt(g, "総合評価", gx + 31 - font.width("総合評価") / 2, y + 11, DIM);
            // 大きく見せるため、評価の文字を少しずらして重ね書きする(拡大描画のAPIに頼らない)
            int gcol = gradeColor(gr);
            for (int dx = 0; dx <= 1; dx++)
                for (int dy = 0; dy <= 1; dy++)
                    txt(g, gr, gx + 31 - font.width(gr) / 2 - 1 + dx, y + 25 + dy, gcol);
            g.fill(gx + 14, y + 36, gx + 48, y + 37, 0xFF2B4A39);
            txt(g, "平均 " + Json.i(ev, "avg", 0), gx + 31 - font.width("平均 " + Json.i(ev, "avg", 0)) / 2, y + 41, TEXT);
        }
        y += hh + 6;

        if (!mine)
            return horseCardForeign(g, mx, my, y, L, R);

        // ---- タブ
        int tx = L;
        tx += hcTabChip(g, "能力と評価", tx, y, mx, my, hcTab == 0, () -> hcTab = 0);
        tx += hcTabChip(g, "エサ・アイテムを与える", tx, y, mx, my, hcTab == 1, () -> hcTab = 1);
        tx += hcTabChip(g, "血統・戦績", tx, y, mx, my, hcTab == 2, () -> hcTab = 2);
        y += 24;
        if (hcTab == 1)
            return horseCardGive(g, mx, my, y, L, R, hid);
        if (hcTab == 2)
            return horseCardRecord(g, mx, my, y, L, R, hid);

        // ---- 能力
        y = hcPanelTitle(g, "能力  (白い印 = 伸びる上限)", y, HC_ACC);
        for (Map<String, Object> s : L(vm, "stats")) {
            String gr = Json.str(s, "grade", "G");
            int v = Json.i(s, "value", 0), pot = Json.i(s, "potential", 0);
            rect(g, L, y, R, y + 17, 0xF00F1E17);
            txt(g, Json.str(s, "name", ""), L + 8, y + 5, TEXT);
            txt(g, gr, L + 64, y + 5, gradeColor(gr));
            int bw = W - 190;
            g.fill(L + 84, y + 6, L + 84 + bw, y + 11, 0xFF0C1712);
            g.fill(L + 84, y + 6, L + 84 + (int) (bw * Math.min(1.0, v / 1200.0)), y + 11, gradeColor(gr));
            int tick = L + 84 + (int) (bw * Math.min(1.0, pot / 1200.0));
            g.fill(tick, y + 3, tick + 2, y + 14, 0xFFFFFFFF);
            txtR(g, v + " / " + pot, R - 8, y + 5, SUB_TEXT);
            y += 19;
        }
        y += 4;
        // ---- 評価
        Map<String, Object> ev = M(vm, "eval");
        y = hcPanelTitle(g, "評価", y, GOLD);
        rect(g, L, y, R, y + 56, 0xF00F1E17);
        int ty = wrapText(g, Json.str(ev, "summary", ""), L + 10, y + 6, W - 20, TEXT);
        txt(g, "伸びしろ", L + 10, ty + 4, DIM);
        txt(g, Json.str(ev, "roomLabel", ""), L + 60, ty + 4, GREEN);
        txt(g, "目安の価値", L + 10, ty + 16, DIM);
        txt(g, gold(Json.l(ev, "fair", 0)), L + 60, ty + 16, GOLD);
        y = Math.max(y + 56, ty + 30) + 8;
        // ---- 調子
        y = hcPanelTitle(g, "いまの状態", y, HC_ACC);
        int cw = (W - 30) / 4;
        int mood = Json.i(vm, "mood", 0);
        hcMeter(g, L + 4, y, cw, "調子", moodLabel(mood), (mood + 2) / 4.0, mood >= 1 ? GREEN : mood == 0 ? 0xFFE0C24F : RED);
        hcMeter(g, L + 4 + (cw + 10), y, cw, "疲労", String.valueOf(Json.i(vm, "fatigue", 0)), Json.i(vm, "fatigue", 0) / 100.0,
                Json.i(vm, "fatigue", 0) >= 60 ? RED : 0xFFE0C24F);
        hcMeter(g, L + 4 + (cw + 10) * 2, y, cw, "健康", String.valueOf(Json.i(vm, "health", 0)), Json.i(vm, "health", 0) / 100.0, GREEN);
        hcMeter(g, L + 4 + (cw + 10) * 3, y, cw, "満腹", String.valueOf(Json.i(vm, "fullness", 0)), Json.i(vm, "fullness", 0) / 100.0, BLUE);
        y += 22;
        txt(g, "気性 " + Json.str(vm, "temper", "") + "   成長型 " + Json.str(vm, "growth", ""), L + 4, y, SUB_TEXT);
        String buff = Json.str(vm, "buff", "");
        if (!buff.isEmpty())
            txtR(g, "訓練強化中 " + buff, R - 4, y, GREEN);
        y += 16;
        // かかっている効果
        List<Map<String, Object>> fx = L(vm, "fx");
        if (!fx.isEmpty()) {
            y = hcPanelTitle(g, "かかっている効果", y, 0xFFB07BFF);
            for (Map<String, Object> f : fx) {
                boolean bad = Json.b(f, "hostile", false);
                String t = (bad ? "妨害 " : "") + Json.str(f, "label", "") + "  " + Json.str(f, "effect", "")
                        + (Json.str(f, "left", "").isEmpty() ? "" : "  (" + Json.str(f, "left", "") + ")");
                rect(g, L, y, R, y + 14, bad ? 0xF02A1218 : 0xF01A1228);
                txt(g, t, L + 8, y + 3, bad ? 0xFFFF9AA2 : 0xFFE9D7FF);
                y += 16;
            }
            y += 4;
        }
        // ---- 適性
        y = hcPanelTitle(g, "適性", y, HC_ACC);
        Map<String, Object> a = M(vm, "apt");
        String[][] keys = { { "turf", "芝" }, { "dirt", "ダート" }, { "sprint", "短距離" }, { "mile", "マイル" }, { "middle", "中距離" },
                { "long", "長距離" }, { "nige", "逃げ" }, { "senko", "先行" }, { "sashi", "差し" }, { "oikomi", "追込" } };
        int ax = L + 4, ay = y;
        for (int i = 0; i < keys.length; i++) {
            if (i == 2 || i == 6) {
                ay += 16;
                ax = L + 4;
            }
            String gr = Json.str(a, keys[i][0], "G");
            txt(g, keys[i][1], ax, ay, DIM);
            int lw = font.width(keys[i][1]) + 4;
            txt(g, gr, ax + lw, ay, gradeColor(gr));
            ax += lw + 30;
        }
        y = ay + 20;
        // ---- スキル
        y = hcPanelTitle(g, "スキル", y, GOLD);
        List<Map<String, Object>> sk = L(vm, "skills");
        if (sk.isEmpty()) {
            txt(g, "まだ覚えていません", L + 8, y, DIM);
            y += 14;
        }
        for (Map<String, Object> s : sk) {
            boolean uq = "UNIQUE".equals(Json.str(s, "rarity", ""));
            txt(g, Json.str(s, "name", ""), L + 8, y, uq ? GOLD : TEXT);
            y = wrapText(g, Json.str(s, "desc", ""), L + 100, y, W - 108, SUB_TEXT) + 3;
        }
        y += 6;
        return horseCardButtons(g, mx, my, y, L, hid);
    }

    /** 能力・血統・与えるの各タブの下に並ぶ、ふだんの操作ボタン。 */
    private int horseCardButtons(GuiGraphicsExtractor g, int mx, int my, int y, int L, String hid) {
        int bx = L;
        bx += btn(g, "調教する", bx, y, mx, my, true, GREEN, () -> ClientActions.open("training", hid));
        bx += btn(g, "騎乗", bx, y, mx, my, true, BLUE, () -> act("ride", "horse", hid));
        bx += btn(g, "スキル・改名・引退など", bx, y, mx, my, true, GOLD, () -> ClientActions.open("horse", hid));
        return y + 24;
    }

    private int horseCardGive(GuiGraphicsExtractor g, int mx, int my, int y, int L, int R, String hid) {
        final int W = R - L;
        // ---- エサ
        y = hcPanelTitle(g, "エサを与える", y, GREEN);
        String blocked = Json.str(vm, "feedBlocked", "");
        long fcd = Json.l(vm, "feedCooldownMs", 0);
        if (!blocked.isEmpty())
            txt(g, blocked + (fcd > 0 ? "(あと " + msL(fcd) + ")" : ""), L + 6, y, 0xFFFFB86B);
        else
            txt(g, "満腹 " + Json.i(vm, "fullness", 0) + " / 100   疲労 " + Json.i(vm, "fatigue", 0) + "   健康 " + Json.i(vm, "health", 0), L + 6, y, SUB_TEXT);
        y += 14;
        List<Map<String, Object>> feeds = L(vm, "feeds");
        if (feeds.isEmpty()) {
            rect(g, L, y, R, y + 26, 0xF00F1E17);
            txt(g, "エサを持っていません。ショップや牧場のお店で買えます。", L + 10, y + 9, DIM);
            y += 32;
        }
        for (Map<String, Object> f : feeds) {
            final String item = Json.str(f, "item", "");
            boolean prem = Json.b(f, "premium", false);
            int ch = 30;
            rect(g, L, y, R, y + ch, 0xF00F1E17);
            g.fill(L + 1, y + 1, L + 4, y + ch - 1, prem ? 0xFFFFC857 : GREEN);
            txt(g, Json.str(f, "label", item), L + 12, y + 5, prem ? 0xFFFFE08A : TEXT);
            txt(g, "×" + Json.i(f, "have", 0), L + 12 + font.width(Json.str(f, "label", item)) + 6, y + 5, DIM);
            String tx = Json.str(f, "text", "");
            if (font.width(tx) > W - 130)
                tx = font.plainSubstrByWidth(tx, W - 134) + "…";
            txt(g, tx, L + 12, y + 17, SUB_TEXT);
            String lb = "与える";
            int bw = font.width(lb) + 18;
            btn(g, lb, R - bw - 4, y + 7, mx, my, blocked.isEmpty(), GREEN,
                    () -> act("feed", "horse", hid, "item", item, "screen", "horsecard"));
            y += ch + 4;
        }
        y += 6;
        // ---- 闇市のアイテム
        List<Map<String, Object>> items = L(vm, "items");
        if (!Json.b(vm, "passport", false)) {
            return horseCardButtons(g, mx, my, y + 4, L, hid);
        }
        y = hcPanelTitle(g, "特殊アイテムを使う  (持ち物から)", y, 0xFFB07BFF);
        if (items.isEmpty()) {
            rect(g, L, y, R, y + 26, 0xF01A1228);
            txt(g, "使えるアイテムを持っていません。地下のお店で買えます。", L + 10, y + 9, DIM);
            y += 32;
        }
        for (Map<String, Object> it : items) {
            final String iid = Json.str(it, "id", "");
            boolean can = Json.b(it, "can", false);
            int top = y;
            bkIcon(g, it, L + 8, y + 6);
            txt(g, Json.str(it, "name", iid) + "  ×" + Json.i(it, "count", 0), L + 42, y + 6, can ? 0xFFF1E6FF : DIM);
            txtR(g, Json.str(it, "kindLabel", ""), R - 8, y + 6, 0xFFB9A4D6);
            int ey = bkLines(g, it, L + 42, y + 19, W - 150);
            String why = Json.str(it, "why", "");
            String lb = "与える";
            int bw = font.width(lb) + 18;
            btn(g, lb, R - bw - 4, Math.max(y + 22, top + 22), mx, my, can, 0xFFB07BFF,
                    () -> act("horse.give", "horse", hid, "item", iid, "screen", "horsecard"));
            if (!can && !why.isEmpty())
                ey = wrapText(g, why, L + 42, ey + 2, W - 150, 0xFFFFB86B);
            int bottom = Math.max(ey + 6, y + 40);
            // 背景は先に描けないので、枠線だけ後から引く
            g.fill(L, top, L + 2, bottom, can ? 0xFFB07BFF : 0xFF4A4256);
            y = bottom + 6;
        }
        y += 6;
        return horseCardButtons(g, mx, my, y, L, hid);
    }

    private int horseCardRecord(GuiGraphicsExtractor g, int mx, int my, int y, int L, int R, String hid) {
        y = hcPanelTitle(g, "戦績", y, GOLD);
        rect(g, L, y, R, y + 28, 0xF00F1E17);
        txt(g, Json.i(vm, "wins", 0) + "勝 / " + Json.i(vm, "runs", 0) + "戦   G1 " + Json.i(vm, "g1Wins", 0) + "勝", L + 10, y + 5, TEXT);
        txt(g, "獲得賞金 " + Money.fmt(Json.l(vm, "earnings", 0)), L + 10, y + 16, GOLD);
        y += 34;
        List<Object> titles = Json.list(vm, "titles");
        if (!titles.isEmpty()) {
            y = hcPanelTitle(g, "称号", y, GOLD);
            for (Object t : titles) {
                txt(g, "・" + t, L + 8, y, TEXT);
                y += 12;
            }
            y += 4;
        }
        y = hcPanelTitle(g, "血統", y, HC_ACC);
        txt(g, "父  " + (Json.str(vm, "sire", "").isEmpty() ? "-" : Json.str(vm, "sire", "")), L + 8, y, TEXT);
        txt(g, "母  " + (Json.str(vm, "dam", "").isEmpty() ? "-" : Json.str(vm, "dam", "")), L + 8 + (R - L) / 2, y, TEXT);
        y += 14;
        if (!Json.str(vm, "lineage", "").isEmpty()) {
            txt(g, "系統  " + Json.str(vm, "lineage", ""), L + 8, y, SUB_TEXT);
            y += 14;
        }
        y += 8;
        return horseCardButtons(g, mx, my, y, L, hid);
    }

    /** 他の人・CPUの馬: 能力の数字は出さず、自分の牧場レベルに応じた見立てコメントだけを見せる。 */
    private int horseCardForeign(GuiGraphicsExtractor g, int mx, int my, int y, int L, int R) {
        final int W = R - L;
        int level = Json.i(vm, "level", 0);
        y = hcPanelTitle(g, "あなたの見立て", y, HC_ACC);
        rect(g, L, y, R, y + 30, 0xF00F1E17);
        txt(g, "あなたの牧場レベル", L + 10, y + 6, DIM);
        for (int i = 1; i <= 5; i++)
            g.fill(L + 110 + (i - 1) * 16, y + 6, L + 110 + (i - 1) * 16 + 13, y + 14, i <= level ? HC_ACC : 0xFF2B3A33);
        txt(g, "Lv " + level, L + 200, y + 6, TEXT);
        txtR(g, "見立てが当たる目安 " + Json.i(vm, "accuracy", 0) + "%", R - 10, y + 6, level > 0 ? GREEN : DIM);
        txt(g, "他の人の馬の能力は見えません。牧場の目利きで、ようすを推し量ります。", L + 10, y + 18, SUB_TEXT);
        y += 36;
        for (Object o : Json.list(vm, "comments")) {
            String c = String.valueOf(o);
            int k = c.indexOf(':');
            int h0 = y;
            if (k > 0 && k < 9) {
                rect(g, L, y, R, y + 30, 0xF00F1E17);
                g.fill(L + 1, y + 1, L + 4, y + 29, HC_ACC);
                txt(g, c.substring(0, k), L + 12, y + 5, HC_ACC);
                int ey = wrapText(g, c.substring(k + 1).trim(), L + 12, y + 17, W - 24, TEXT);
                int bottom = Math.max(y + 30, ey + 4);
                if (bottom > y + 30) {
                    rect(g, L, y + 30, R, bottom, 0xF00F1E17);
                    g.fill(L + 1, y + 29, L + 4, bottom - 1, HC_ACC);
                }
                y = bottom + 4;
            } else {
                y = wrapText(g, c, L + 6, y + 2, W - 12, DIM) + 6;
            }
        }
        y += 4;
        y = hcPanelTitle(g, "わかっていること", y, GOLD);
        txt(g, "馬主  " + Json.str(vm, "owner", ""), L + 8, y, TEXT);
        txt(g, Json.i(vm, "wins", 0) + "勝 / " + Json.i(vm, "runs", 0) + "戦" + (Json.i(vm, "g1Wins", 0) > 0 ? "   G1 " + Json.i(vm, "g1Wins", 0) + "勝" : ""), L + 8 + W / 2, y, TEXT);
        y += 14;
        txt(g, "父  " + (Json.str(vm, "sire", "").isEmpty() ? "-" : Json.str(vm, "sire", "")), L + 8, y, SUB_TEXT);
        txt(g, "母  " + (Json.str(vm, "dam", "").isEmpty() ? "-" : Json.str(vm, "dam", "")), L + 8 + W / 2, y, SUB_TEXT);
        y += 14;
        txt(g, "毛色  " + Json.str(vm, "coatDesc", ""), L + 8, y, SUB_TEXT);
        y += 16;
        txt(g, "エサやアイテムは、自分の馬にだけ与えられます。", L + 8, y, DIM);
        return y + 20;
    }

    private int horse(GuiGraphicsExtractor g, int mx, int my, int y) {
        final String hid = Json.str(vm, "id", "");
        boolean mine = Json.b(vm, "mine", false);
        txt(g, Json.str(vm, "name", "")
                + (Json.str(vm, "nickname", "").isEmpty() ? "" : " 〔" + Json.str(vm, "nickname", "") + "〕"), px + 12, y,
                GOLD);
        txt(g, Json.str(vm, "sex", "") + " " + Json.d(vm, "age", 0) + "歳/寿命" + Json.d(vm, "lifespan", 0) + "歳 ("
                + Json.str(vm, "stage", "") + ")  馬主 " + Json.str(vm, "owner", ""), px + 12, y + 12, DIM);
        txt(g, Json.str(vm, "coatDesc", "") + "  気性:" + Json.str(vm, "temperLabel", "") + "  成長型:"
                + Json.str(vm, "growthLabel", "")
                + (Json.i(vm, "g1Wins", 0) > 0 ? "  G1 " + Json.i(vm, "g1Wins", 0) + "勝" : "")
                + (Json.b(vm, "hallOfFame", false) ? "  §6★殿堂入り" : ""), px + 12, y + 24, DIM);
        txtR(g, Json.i(vm, "wins", 0) + "勝/" + Json.i(vm, "runs", 0) + "戦 賞金" + Money.fmt(Json.l(vm, "earnings", 0))
                + "  SP " + Json.i(vm, "sp", 0), px + pw - 14, y, TEXT);
        y += 40;
        y = stats(g, y);
        Map<String, Object> a = M(vm, "apt");
        String[][] keys = { { "turf", "芝" }, { "dirt", "ダ" }, { "sprint", "短" }, { "mile", "マ" }, { "middle", "中" },
                { "long", "長" }, { "nige", "逃" }, { "senko", "先" }, { "sashi", "差" }, { "oikomi", "追" } };
        int x = px + 14;
        y += 4;
        for (String[] k : keys) {
            String gr = Json.str(a, k[0], "G");
            txt(g, k[1], x, y, DIM);
            txt(g, gr, x + 12, y, gradeColor(gr));
            x += 40;
        }
        y += 16;
        txt(g, "調子 " + moodLabel(Json.i(vm, "mood", 0)) + "  疲労 " + Json.i(vm, "fatigue", 0) + "  健康 "
                + Json.i(vm, "health", 0) + "  満腹 " + Json.i(vm, "fullness", 0)
                + (Json.b(vm, "injured", false) ? "  §c怪我療養中" : ""), px + 14, y, TEXT);
        y += 16;
        if (!Json.str(vm, "sire", "").isEmpty() || !Json.str(vm, "dam", "").isEmpty()) {
            txt(g, "父 " + Json.str(vm, "sire", "") + " / 母 " + Json.str(vm, "dam", ""), px + 14, y, DIM);
            y += 12;
        }
        if (!Json.str(vm, "bloodNote", "").isEmpty()) {
            txt(g, "血統: " + Json.str(vm, "bloodNote", ""), px + 14, y, GOLD);
            y += 12;
        }
        if (Json.d(vm, "frailty", 0) != 0) {
            txt(g, "体質 " + (Json.d(vm, "frailty", 0) > 0 ? "§c故障しやすい(+" : "§a頑丈(") + Json.d(vm, "frailty", 0) + ")",
                    px + 14, y, DIM);
            y += 12;
        }
        // 血統表(3代)
        List<Object> ped = Json.list(vm, "pedigree");
        if (!ped.isEmpty()) {
            txt(g, "血統", px + 14, y, GOLD);
            y += 12;
            int[][] rows = { { 0, 1 }, { 2, 3 }, { 4, 5 }, { 6, 7 } };
            String[] lab = { "父", "父父", "父母", "母", "母父", "母母" };
            int[] idx = { 0, 2, 3, 1, 4, 5 };
            // Sosa: 1=父(index0) 2=母(index1) 3=父父 4=父母 5=母父 6=母母 → ped[i] は番号 i+1
            for (int r = 0; r < 6; r++) {
                int i = idx[r];
                String n = i < ped.size() ? String.valueOf(ped.get(i)) : "";
                txt(g, lab[r] + ": " + (n.isEmpty() ? "-" : n), px + 14 + (r % 2) * 200, y + (r / 2) * 11,
                        r < 2 || r == 3 ? TEXT : DIM);
            }
            y += 38;
        }
        List<Map<String, Object>> sk = L(vm, "skills");
        txt(g, "スキル", px + 14, y, GOLD);
        y += 12;
        if (sk.isEmpty()) {
            txt(g, "なし", px + 20, y, DIM);
            y += 12;
        }
        for (Map<String, Object> s : sk) {
            txt(g, "・" + Json.str(s, "name", "") + "  " + Json.str(s, "desc", ""), px + 20, y,
                    "UNIQUE".equals(Json.str(s, "rarity", "")) ? GOLD : TEXT);
            y += 11;
        }
        List<Map<String, Object>> fac = L(vm, "factors");
        if (!fac.isEmpty()) {
            StringBuilder sb = new StringBuilder("因子(青=能力 赤=適性 緑=スキル 白=勝利実績): ");
            for (Map<String, Object> f : fac)
                sb.append(Json.str(f, "label", "")).append("★").append(Json.i(f, "stars", 1)).append(" ");
            txt(g, sb.toString(), px + 14, y + 2, DIM);
            y += 14;
        }
        if (mine) {
            y += 6;
            int bx = px + 14;
            bx += btn(g, "調教・エサ", bx, y, mx, my, true, GREEN, () -> ClientActions.open("training", hid));
            bx += btn(g, "騎乗", bx, y, mx, my, true, BLUE, () -> act("ride", "horse", hid));
            bx += btn(g, "獣医 " + Money.fmt(Json.l(vm, "vetFee", 0)), bx, y, mx, my,
                    Json.str(vm, "vetBlocked", "").isEmpty(), GREEN, () -> act("vet", "horse", hid, "screen", "horse"));
            bx += btn(g, "改名(入力欄)", bx, y, mx, my, true, GOLD,
                    () -> act("rename", "horse", hid, "name", input.getValue()));
            if (Json.b(vm, "canDebut", false))
                bx += btn(g, "競走馬にする", bx, y, mx, my, true, BLUE, () -> act("debut", "horse", hid, "screen", "horse"));
            if (!Json.b(vm, "retired", false))
                bx += btn(g, "引退させる", bx, y, mx, my, true, RED, () -> act("retire", "horse", hid));
            else if ("牝".equals(Json.str(vm, "sex", "")) || "FILLY".equals(Json.str(vm, "sex", "")))
                bx += btn(g, "配合へ", bx, y, mx, my, true, GOLD, () -> ClientActions.open("breeding", hid));
            y += 22;
            txt(g, "習得できるスキル(クリックで習得)", px + 14, y, GOLD);
            y += 12;
            int shown = 0;
            for (Map<String, Object> s : L(vm, "learnable")) {
                final String sid = Json.str(s, "id", "");
                boolean can = Json.i(vm, "sp", 0) >= Json.i(s, "cost", 0);
                boolean hov = mx >= px + 14 && mx < px + pw - 14 && my >= y && my < y + 11 && my >= bodyTop
                        && my < bodyBottom;
                txt(g, (Json.b(s, "hint", false) ? "★" : "・") + Json.str(s, "name", "") + " [" + Json.i(s, "cost", 0)
                        + "SP] " + Json.str(s, "desc", ""), px + 18, y, can ? (hov ? GOLD : TEXT) : DIM);
                if (can)
                    hits.add(new Hit(px + 14, y, px + pw - 14, y + 11,
                            () -> act("skill.learn", "horse", hid, "skill", sid)));
                y += 11;
                if (++shown >= 40)
                    break;
            }
        }
        return y + 6;
    }

    static String moodLabel(int m) {
        return m >= 2 ? "絶好調" : m == 1 ? "好調" : m == 0 ? "普通" : m == -1 ? "不調" : "絶不調";
    }

    private int training(GuiGraphicsExtractor g, int mx, int my, int y) {
        final String hid = Json.str(vm, "id", "");
        txt(g, Json.str(vm, "name", "") + "  疲労 " + Json.i(vm, "fatigue", 0) + "  満腹 " + Json.i(vm, "fullness", 0)
                + "  調子 " + moodLabel(Json.i(vm, "mood", 0)), px + 12, y, GOLD);
        String buff = Json.str(vm, "buff", "");
        if (!buff.isEmpty())
            txtR(g, "強化中: " + buff, px + pw - 14, y, GREEN);
        y += 16;
        y = stats(g, y);
        y += 6;
        int x = px + 12;
        for (Map<String, Object> k : L(vm, "kinds")) {
            final String kid = Json.str(k, "id", "");
            String why = Json.str(k, "blocked", "");
            x += btn(g, Json.str(k, "label", "") + " Lv" + Json.d(k, "level", 1) + "(上限" + Json.i(k, "cap", 0) + "%)",
                    x, y, mx, my, why.isEmpty(), GREEN, () -> act("train", "horse", hid, "kind", kid));
            if (x > px + pw - 100) {
                x = px + 12;
                y += 20;
            }
        }
        y += 22;
        txt(g, "気性:" + Json.str(vm, "temperLabel", "") + "  成長型:" + Json.str(vm, "growthLabel", "")
                + "  上限は牧場施設(牧場施設画面で強化)で決まります", px + 12, y, DIM);
        y += 12;
        btn(g, "獣医に診せる " + Money.fmt(Json.l(vm, "vetFee", 0)), px + 12, y, mx, my,
                Json.str(vm, "vetBlocked", "").isEmpty(), BLUE, () -> act("vet", "horse", hid));
        if (!Json.str(vm, "vetBlocked", "").isEmpty())
            txt(g, Json.str(vm, "vetBlocked", ""), px + 140, y + 6, DIM);
        y += 22;
        long cd = Json.l(vm, "cooldownMs", 0);
        long rcd = Json.l(vm, "restCooldownMs", 0), fcd = Json.l(vm, "feedCooldownMs", 0);
        if (cd > 0) {
            txt(g, "次の訓練まで " + msL(cd), px + 12, y, DIM);
            y += 12;
        }
        if (rcd > 0) {
            txt(g, "次の放牧まで " + msL(rcd), px + 12, y, DIM);
            y += 12;
        }
        if (fcd > 0) {
            txt(g, "次のエサまで " + msL(fcd), px + 12, y, DIM);
            y += 12;
        }
        txt(g, "エサ(手持ちから与える)", px + 12, y + 2, GOLD);
        y += 16;
        for (Map<String, Object> f : L(vm, "feeds")) {
            final String item = Json.str(f, "item", "");
            int have = Json.i(f, "have", 0);
            txt(g, Json.str(f, "label", "") + " ×" + have, px + 18, y + 4, have > 0 ? TEXT : DIM);
            txt(g, "疲労-" + Json.i(f, "fatigue", 0)
                    + (Json.i(f, "buffKind", -1) >= 0 ? "  強化×" + Json.d(f, "buffMul", 1) : ""), px + 170, y + 4, DIM);
            btn(g, "与える", px + pw - 70, y, mx, my, have > 0, GREEN, () -> act("feed", "horse", hid, "item", item));
            y += 20;
        }
        return y + 4;
    }

    private int breeding(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        txt(g, "繁殖牝馬を選ぶ(引退した牝馬)", px + 12, y, GOLD);
        y += 14;
        int x = px + 12;
        for (Map<String, Object> m : L(vm, "mares")) {
            final String mid = Json.str(m, "id", "");
            boolean sel = mid.equals(Json.str(vm, "selected", ""));
            x += btn(g, Json.str(m, "name", ""), x, y, mx, my, !sel, sel ? GREEN : GOLD,
                    () -> ClientActions.open("breeding", mid));
            if (x > px + pw - 100) {
                x = px + 12;
                y += 20;
            }
        }
        if (L(vm, "mares").isEmpty()) {
            txt(g, "引退した牝馬がいません。牝馬を引退させると配合できます。", px + 12, y, DIM);
            y += 14;
        }
        y += 22;
        final String mare = Json.str(vm, "selected", "");
        txt(g, "種牡馬(ブック・他のプレイヤーの種牡馬・自分の馬)", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> s : L(vm, "sires")) {
            final String sid = Json.str(s, "id", "");
            final boolean tpl = Json.b(s, "template", false);
            rect(g, px + 8, y, px + pw - 8, y + 36, PANEL);
            txt(g, Json.str(s, "name", "") + "  〈" + Json.str(s, "lineage", "") + "〉  " + Json.str(s, "owner", ""),
                    px + 14, y + 4, TEXT);
            Map<String, Object> pot = M(s, "potential");
            txt(g, "素質 速" + Json.i(pot, "speed", 0) + " 持" + Json.i(pot, "stamina", 0) + " 力" + Json.i(pot, "power", 0)
                    + " 賢" + Json.i(pot, "wit", 0) + " 柔" + Json.i(pot, "flex", 0)
                    + "  評価" + Json.l(s, "rating", 0), px + 14, y + 15, DIM);
            if (s.containsKey("inbreed"))
                txt(g, "近親 " + Json.d(s, "inbreed", 0) + "%  受胎 " + Json.i(s, "conception", 0) + "%  "
                        + Json.str(s, "pairSummary", ""), px + 14, y + 25,
                        Json.d(s, "inbreed", 0) > 12.5 ? RED : GREEN);
            String blocked = Json.str(s, "blocked", "");
            txtR(g, Json.l(s, "fee", 0) + "G", px + pw - 80, y + 4, GOLD);
            btn(g, "種付け", px + pw - 70, y + 16, mx, my, !mare.isEmpty() && blocked.isEmpty(), GREEN,
                    () -> act("breed", "mare", mare, "sire", sid, "template", tpl));
            if (!blocked.isEmpty())
                txt(g, blocked, px + 220, y + 15, RED);
            y += 40;
        }
        return y;
    }

    private int studMarket(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        txt(g, "公開中の種牡馬", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> s : L(vm, "public")) {
            rect(g, px + 8, y, px + pw - 8, y + 24, PANEL);
            txt(g, Json.str(s, "name", "") + "  〈" + Json.str(s, "lineage", "") + "〉 馬主 " + Json.str(s, "owner", ""),
                    px + 14, y + 4, TEXT);
            txtR(g, Json.l(s, "fee", 0) + "G  産駒" + Json.i(s, "offspringWins", 0) + "勝 評価" + Json.l(s, "rating", 0),
                    px + pw - 14, y + 4, GOLD);
            txt(g, "素質合計 " + (Json.i(M(s, "potential"), "speed", 0) + Json.i(M(s, "potential"), "stamina", 0)
                    + Json.i(M(s, "potential"), "power", 0) + Json.i(M(s, "potential"), "wit", 0)
                    + Json.i(M(s, "potential"), "flex", 0)), px + 14, y + 14, DIM);
            y += 28;
        }
        if (L(vm, "public").isEmpty()) {
            txt(g, "公開中の種牡馬はまだいません。", px + 14, y, DIM);
            y += 14;
        }
        y += 6;
        txt(g, "あなたの引退牡馬を種牡馬にする(種付け料は入力欄)", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> m : L(vm, "mine")) {
            Map<String, Object> h = M(m, "horse");
            final String hid = Json.str(h, "id", "");
            boolean on = Json.b(h, "studAvailable", false);
            txt(g, Json.str(h, "name", "") + (on ? "  公開中 " + Money.fmt(Json.l(h, "studFee", 0)) : ""), px + 14, y + 4,
                    TEXT);
            txt(g, "目安 " + Money.fmt(Json.l(m, "suggested", 0)), px + 200, y + 4, DIM);
            int x = px + 290;
            x += btn(g, "公開", x, y, mx, my, true, GREEN, () -> {
                long fee = parse(input.getValue(), Json.l(m, "suggested", 0));
                act("stud.register", "horse", hid, "fee", fee, "available", true);
            });
            btn(g, "非公開", x, y, mx, my, on, RED,
                    () -> act("stud.register", "horse", hid, "fee", 0, "available", false));
            y += 20;
        }
        return y;
    }

    private static long parse(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (RuntimeException e) {
            return def;
        }
    }

    private int raceEntry(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        List<Map<String, Object>> races = L(vm, "races");
        if (races.isEmpty()) {
            txt(g, "現在、登録受付中のレースはありません。", px + 14, y, DIM);
            return y + 14;
        }
        for (Map<String, Object> r : races) {
            final String inst = Json.str(r, "instance", "");
            rect(g, px + 8, y, px + pw - 8, y + 30, PANEL2);
            txt(g, "[" + Json.str(r, "grade", "") + "] " + Json.str(r, "race", ""), px + 14, y + 4, GOLD);
            txt(g, Json.str(r, "venue", "") + "  " + Json.str(r, "surface", "") + Json.i(r, "distance", 0) + "m  "
                    + Json.str(r, "age", "") + "  賞金" + Money.fmt(Json.l(r, "prize", 0)) + "  登録料"
                    + Money.fmt(Json.l(r, "fee", 0)), px + 14, y + 16, DIM);
            txtR(g, "受付 " + ms(Json.l(r, "remainingMs", 0)) + "  " + Json.i(r, "entries", 0) + "/"
                    + Json.i(r, "max", 0), px + pw - 14, y + 4, GREEN);
            if (!Json.str(r, "glory", "").isEmpty())
                txtR(g, "栄光: " + Json.str(r, "glory", ""), px + pw - 14, y + 16, GOLD);
            y += 34;
            for (Map<String, Object> h : L(r, "horses")) {
                final String hid = Json.str(h, "id", "");
                txt(g, Json.str(h, "name", ""), px + 18, y + 4, TEXT);
                txt(g, "芝ダ" + Json.str(h, "surfaceApt", "") + " 距離" + Json.str(h, "distApt", ""), px + 120, y + 4, DIM);
                if (Json.b(h, "entered", false)) {
                    btn(g, "取消", px + pw - 60, y, mx, my, true, RED,
                            () -> act("cancel", "instance", inst, "horse", hid));
                    txt(g, "登録済み(" + styleLabel(styleOf.getOrDefault(hid, "")) + ")", px + 250, y + 4, GREEN);
                } else if (Json.b(h, "ok", false)) {
                    String cur = styleOf.getOrDefault(hid, Json.str(h, "best", "SENKO"));
                    int x = px + 200;
                    for (Map<String, Object> s : L(h, "styles")) {
                        final String st = Json.str(s, "style", "");
                        boolean sel = st.equals(cur);
                        x += btn(g, Json.str(s, "label", "") + Json.str(s, "apt", ""), x, y, mx, my, !sel,
                                sel ? GREEN : GOLD, () -> styleOf.put(hid, st));
                    }
                    final String chosen = cur;
                    btn(g, "登録", px + pw - 56, y, mx, my, true, GREEN, () -> {
                        styleOf.put(hid, chosen);
                        act("enter", "instance", inst, "horse", hid, "style", chosen);
                    });
                } else
                    txt(g, Json.str(h, "reason", ""), px + 200, y + 4, RED);
                y += 20;
            }
            y += 4;
        }
        return y;
    }

    private static String styleLabel(String s) {
        switch (s) {
            case "NIGE":
                return "逃げ";
            case "SENKO":
                return "先行";
            case "SASHI":
                return "差し";
            case "OIKOMI":
                return "追込";
            default:
                return "-";
        }
    }

    // ------------------------------------------------------------------
    // 馬券の券面(競馬場の馬券と同じ並び)

    /** 拡大して文字を描く(馬券の大きな文字用)。 */
    private void big(GuiGraphicsExtractor g, String s, int x, int y, float sc, int c) {
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        g.text(font, s, Math.round(x / sc), Math.round(y / sc), c, false);
        g.pose().popMatrix();
    }

    private int bigW(String s, float sc) {
        return Math.round(font.width(s) * sc);
    }

    private int ticket(GuiGraphicsExtractor g, int mx, int my, int y) {
        Map<String, Object> f = Json.obj(vm, "face");
        if (f == null || f.isEmpty()) {
            txt(g, "この馬券の記録が見つかりません。", px + 14, y, DIM);
            return y + 16;
        }
        final int INK = 0xFF1C1A17;
        int paper = 0xFF000000 | Integer.parseInt(Json.str(f, "color", "#f6e6b8").substring(1), 16);
        int tw = Math.min(pw - 30, 440), th = tw * 11 / 20;
        int x0 = px + (pw - tw) / 2, y0 = y + 6;
        g.fill(x0 + 2, y0 + 3, x0 + tw + 2, y0 + th + 3, 0x55000000); // 影
        rect(g, x0, y0, x0 + tw, y0 + th, paper);
        for (int i = 0; i < th; i += 7)
            g.fill(x0 - 1, y0 + i + 1, x0 + 2, y0 + i + 4, BG); // 左端のミシン目
        int lx = x0 + 10, colTypeX = x0 + tw - 150, rx = x0 + tw - 10;
        String date = Json.str(f, "date", "").replaceFirst("^\\d+年", "");
        txt(g, date, lx, y0 + 8, INK);
        String venue = Json.str(f, "venueShort", "");
        big(g, venue, lx, y0 + 20, 2f, INK);
        big(g, Json.i(f, "raceNo", 1) + "R", lx + bigW(venue, 2f) + 8, y0 + 20, 2f, INK);
        txt(g, "第" + Json.i(f, "kai", 1) + "回 " + Json.i(f, "nichi", 1) + "日目", lx, y0 + 40, 0xFF4A4640);
        // 2次元コード
        List<Object> rows = Json.list(f, "qr");
        int qy = y0 + 54, qs = Math.min(66, th - 54 - 30);
        if (!rows.isEmpty()) {
            int n = rows.size(), cell = Math.max(1, qs / (n + 4)), qpx = cell * (n + 4);
            g.fill(lx, qy, lx + qpx, qy + qpx, 0xFFFFFFFF);
            for (int r = 0; r < n; r++) {
                String row = String.valueOf(rows.get(r));
                for (int c = 0; c < n;) {
                    if (row.charAt(c) == '1') {
                        int e = c;
                        while (e < n && row.charAt(e) == '1')
                            e++;
                        g.fill(lx + (c + 2) * cell, qy + (r + 2) * cell, lx + (e + 2) * cell, qy + (r + 3) * cell,
                                0xFF111111);
                        c = e;
                    } else
                        c++;
                }
            }
            qs = qpx;
        }
        int nx = lx + qs + 8, nw = colTypeX - nx - 6;
        String rn = font.plainSubstrByWidth(Json.str(f, "raceName", ""), nw);
        txt(g, rn, nx, qy + 4, INK);
        String sub = Json.str(f, "grade", "") + " " + Json.str(f, "surface", "")
                + (Json.i(f, "distance", 0) > 0 ? Json.i(f, "distance", 0) + "m" : "");
        txt(g, font.plainSubstrByWidth(sub, nw), nx, qy + 16, 0xFF4A4640);
        txt(g, font.plainSubstrByWidth(Json.str(f, "seller", ""), colTypeX - lx - 6), lx, y0 + th - 34, 0xFF4A4640);
        txt(g, font.plainSubstrByWidth(Json.str(f, "date", "") + " " + Json.str(f, "time", "") + " 発売",
                colTypeX - lx - 6), lx, y0 + th - 23, 0xFF4A4640);
        // 中央: 券種(縦書き)
        g.fill(colTypeX - 4, y0 + 8, colTypeX - 3, y0 + th - 20, 0x66000000);
        g.fill(colTypeX + 26, y0 + 8, colTypeX + 27, y0 + th - 20, 0x66000000);
        String tl = Json.str(f, "typeLabel", "");
        int ty = y0 + 10 + Math.max(0, (th - 40 - tl.length() * 20) / 2);
        for (int i = 0; i < tl.length(); i++)
            big(g, String.valueOf(tl.charAt(i)), colTypeX + 3, ty + i * 20, 2f, INK);
        // 右: 買い目・馬名・金額
        String combo = Json.str(f, "combo", "");
        float cs = combo.length() > 7 ? 1.4f : combo.length() > 5 ? 1.8f : 2.4f;
        big(g, combo, rx - bigW(combo, cs), y0 + 14, cs, INK);
        int hy = y0 + 14 + Math.round(9 * cs) + 6;
        String horse = Json.str(f, "horse", "");
        if (!horse.isEmpty()) {
            String h = font.plainSubstrByWidth(horse, rx - (colTypeX + 34));
            txt(g, h, rx - font.width(h), hy, INK);
            hy += 11;
        } else
            for (Object o : Json.list(f, "picks")) {
                Map<String, Object> pk = Json.obj0(o);
                String nm = Json.str(pk, "name", "");
                if (nm.isEmpty())
                    continue;
                String line = font.plainSubstrByWidth(String.format("%02d %s", Json.i(pk, "no", 0), nm),
                        rx - (colTypeX + 34));
                txt(g, line, rx - font.width(line), hy, INK);
                hy += 11;
            }
        String amt = String.format("%,d", Json.l(f, "amount", 0)) + "G";
        big(g, amt, rx - bigW(amt, 2f), y0 + th - 46, 2f, INK);
        // 下: 通し番号
        g.fill(lx, y0 + th - 13, x0 + tw - 10, y0 + th - 12, 0x66000000);
        txt(g, "No." + Json.str(f, "serial", ""), lx, y0 + th - 9, 0xFF4A4640);
        txtR(g, Json.str(f, "player", ""), x0 + tw - 10, y0 + th - 9, 0xFF4A4640);
        y = y0 + th + 12;
        // 結果
        String st = Json.str(f, "status", "PENDING");
        String msg = st.equals("HIT") ? "的中! 払戻 " + String.format("%,d", Json.l(f, "payout", 0)) + "G(口座に入金済み)"
                : st.equals("MISS") ? "はずれ" : "結果待ち(結果が出ると払戻は自動で口座に入ります)";
        int col = st.equals("HIT") ? GREEN : st.equals("MISS") ? DIM : GOLD;
        txt(g, msg, px + (pw - font.width(msg)) / 2, y, col);
        return y + 22;
    }

    private int betting(GuiGraphicsExtractor g, int mx, int my, int y) {
        if (!Json.b(vm, "open", false)) {
            txt(g, Json.str(vm, "message", "このレースの馬券は発売していません。"), px + 14, y, DIM);
            return nav(g, mx, my, y + 16);
        }
        final String inst = Json.str(vm, "instance", "");
        txt(g, "[" + Json.str(vm, "grade", "") + "] " + Json.str(vm, "race", ""), px + 12, y, GOLD);
        txtR(g, Json.str(vm, "state", "") + " 残り " + ms(Json.l(vm, "remainingMs", 0)), px + pw - 14, y, GREEN);
        txt(g, Json.str(vm, "venue", "") + "  " + Json.str(vm, "conditions", ""), px + 12, y + 12, DIM);
        txt(g, Json.str(vm, "headline", ""), px + 12, y + 24, TEXT);
        txt(g, "展開予想: " + Json.str(vm, "pace", ""), px + 12, y + 36, DIM);
        y += 52;
        // オッズ表
        g.fill(px + 8, y, px + pw - 8, y + 12, PANEL);
        txt(g, "馬", px + 12, y + 2, DIM);
        txt(g, "名前", px + 44, y + 2, DIM);
        txt(g, "騎手", px + 190, y + 2, DIM);
        txt(g, "脚質", px + 260, y + 2, DIM);
        txt(g, "印", px + 300, y + 2, DIM);
        txtR(g, "単勝", px + 380, y + 2, DIM);
        txtR(g, "複勝", px + 430, y + 2, DIM);
        txtR(g, "人気", px + 470, y + 2, DIM);
        y += 14;
        final int need = betNeed();
        for (Map<String, Object> e : L(vm, "entrants")) {
            final int no = Json.i(e, "number", 0);
            boolean sel = picks.contains(no);
            boolean hov = mx >= px + 8 && mx < px + pw - 8 && my >= y && my < y + 13 && my >= bodyTop
                    && my < bodyBottom;
            if (sel)
                g.fill(px + 8, y, px + pw - 8, y + 13, 0xFF2D5A3C);
            else if (hov)
                g.fill(px + 8, y, px + pw - 8, y + 13, HOVER);
            g.fill(px + 11, y + 1, px + 31, y + 12, 0xFF000000 | Json.i(e, "silks", 0xFFFFFF));
            txt(g, String.valueOf(no), px + 17, y + 3,
                    0xFF000000 | ((Json.i(e, "silks", 0xFFFFFF) & 0xFF) + ((Json.i(e, "silks", 0xFFFFFF) >> 8) & 0xFF)
                            + ((Json.i(e, "silks", 0xFFFFFF) >> 16) & 0xFF) > 380 ? 0x000000 : 0xFFFFFF));
            txt(g, Json.str(e, "name", ""), px + 44, y + 3, Json.b(e, "player", false) ? GOLD : TEXT);
            txt(g, Json.str(e, "jockey", ""), px + 190, y + 3, DIM);
            txt(g, Json.str(e, "style", ""), px + 260, y + 3, DIM);
            txt(g, Json.str(e, "mark", ""), px + 303, y + 3, GOLD);
            double wo = Json.d(e, "winOdds", 0), po = Json.d(e, "placeOdds", 0);
            txtR(g, wo > 0 ? String.format("%.1f", wo) : "-", px + 380, y + 3, wo > 0 && wo < 5 ? RED : TEXT);
            txtR(g, po > 0 ? String.format("%.1f", po) : "-", px + 430, y + 3, DIM);
            txtR(g, Json.i(e, "pop", 0) + "", px + 470, y + 3, DIM);
            hits.add(new Hit(px + 8, y, px + pw - 8, y + 13, () -> togglePick(no, need)));
            y += 14;
        }
        y += 8;
        // 券種
        int x = px + 12;
        for (Map<String, Object> t : L(vm, "betTypes")) {
            final String ty = Json.str(t, "type", "");
            x += btn(g, Json.str(t, "label", ""), x, y, mx, my, !ty.equals(betType), GOLD, () -> {
                betType = ty;
                picks.clear();
            });
        }
        y += 22;
        StringBuilder pk = new StringBuilder();
        boolean ordered = betType.equals("EXACTA") || betType.equals("TRIFECTA");
        for (int i = 0; i < picks.size(); i++) {
            if (i > 0)
                pk.append(ordered ? " → " : " - ");
            pk.append(picks.get(i));
        }
        txt(g, "買い目: " + (picks.isEmpty() ? "(馬番をクリック)" : pk.toString()) + "   必要頭数 " + need, px + 12, y, TEXT);
        y += 14;
        x = px + 12;
        x += btn(g, "-100", x, y, mx, my, amount > 100, GOLD, () -> amount = Math.max(100, amount - 100));
        txt(g, amount + " G", x + 4, y + 4, GOLD);
        x += 70;
        x += btn(g, "+100", x, y, mx, my, true, GOLD, () -> amount += 100);
        x += btn(g, "+1000", x, y, mx, my, true, GOLD, () -> amount += 1000);
        x += btn(g, "オッズ確認", x, y, mx, my, picks.size() == need, BLUE,
                () -> act("quote", "instance", inst, "type", betType, "picks", new ArrayList<Object>(picks)));
        btn(g, "購入する", x, y, mx, my, picks.size() == need, GREEN, () -> {
            act("buy", "instance", inst, "type", betType, "picks", new ArrayList<Object>(picks), "amount", amount);
            picks.clear();
        });
        y += 24;
        List<Map<String, Object>> ts = L(vm, "tickets");
        if (!ts.isEmpty()) {
            txt(g, "購入済みの馬券", px + 12, y, GOLD);
            y += 12;
            for (Map<String, Object> t : ts) {
                txt(g, Json.str(t, "label", "") + "  " + Money.fmt(Json.l(t, "amount", 0))
                        + (Json.b(t, "settled", false) ? "  → 払戻 " + Money.fmt(Json.l(t, "payout", 0)) : ""), px + 18,
                        y, Json.l(t, "payout", 0) > 0 ? GREEN : TEXT);
                y += 11;
            }
        }
        return y + 6;
    }

    private int betNeed() {
        switch (betType) {
            case "WIN":
            case "PLACE":
                return 1;
            case "TRIO":
            case "TRIFECTA":
                return 3;
            default:
                return 2;
        }
    }

    private void togglePick(int no, int need) {
        if (picks.contains(no)) {
            picks.remove((Integer) no);
            return;
        }
        if (picks.size() >= need)
            picks.remove(picks.size() - 1);
        picks.add(no);
        if (!(betType.equals("EXACTA") || betType.equals("TRIFECTA")))
            Collections.sort(picks);
    }

    private int paddock(GuiGraphicsExtractor g, int mx, int my, int y) {
        if (!Json.b(vm, "open", true) && L(vm, "paddock").isEmpty()) {
            txt(g, Json.str(vm, "message", "パドックの情報がありません"), px + 14, y, DIM);
            return nav(g, mx, my, y + 16);
        }
        txt(g, Json.str(vm, "race", "") + "  パドック", px + 12, y, GOLD);
        y += 16;
        for (Map<String, Object> p : L(vm, "paddock")) {
            rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
            txt(g, Json.i(p, "number", 0) + "  " + Json.str(p, "name", ""), px + 14, y + 4, TEXT);
            int c = Json.i(p, "condition", 0);
            txt(g, Json.str(p, "look", ""), px + 200, y + 4, c > 0 ? GREEN : c < 0 ? RED : DIM);
            y += 18;
        }
        return y + 4;
    }

    private int newspaper(GuiGraphicsExtractor g, int mx, int my, int y) {
        if (!Json.b(vm, "open", false)) {
            txt(g, Json.str(vm, "message", "新聞は出走表確定後に発行されます。"), px + 14, y, DIM);
            return y + 14;
        }
        final int INK = 0xFF1C1A17, SUB = 0xFF4A4640, PAPER = 0xFFEFE9D8, RED = 0xFFB3261E;
        int x0 = px + 8, x1 = px + pw - 8;
        // 題字(黒地に白)
        g.fill(x0, y, x1, y + 22, 0xFF161513);
        big(g, "競馬新聞", x0 + 8, y + 4, 1.6f, 0xFFFFFFFF);
        String when = Json.str(vm, "date", "") + " " + Json.str(vm, "time", "") + " 発行";
        txtR(g, when, x1 - 8, y + 7, 0xFFD9D4C4);
        y += 22;
        int hdrTop = y;
        // 本文ここから紙の色
        int rows = L(vm, "entries").size();
        int bodyH = 62 + rows * 25 + 30;
        g.fill(x0, y, x1, y + bodyH, PAPER);
        String where = Json.str(vm, "venueShort", Json.str(vm, "venue", "")) + "  " + Json.i(vm, "raceNo", 11) + "R   第"
                + Json.i(vm, "kai", 1) + "回" + Json.i(vm, "nichi", 1) + "日";
        txt(g, where, x0 + 8, y + 6, RED);
        String rn = Json.str(vm, "raceName", "") + "  " + Json.str(vm, "grade", "");
        big(g, font.plainSubstrByWidth(rn, (int) ((x1 - x0 - 16) / 1.4f)), x0 + 8, y + 17, 1.4f, INK);
        txt(g, font.plainSubstrByWidth(Json.str(vm, "conditions", ""), x1 - x0 - 16), x0 + 8, y + 31, SUB);
        txt(g, font.plainSubstrByWidth("◆ " + Json.str(vm, "headline", ""), x1 - x0 - 16), x0 + 8, y + 42, INK);
        txt(g, font.plainSubstrByWidth("展開: " + Json.str(vm, "pace", ""), x1 - x0 - 16), x0 + 8, y + 53, SUB);
        y += 64;
        txt(g, font.plainSubstrByWidth("馬場: " + Json.str(vm, "trackNote", ""), x1 - x0 - 16), x0 + 8, y - 1, SUB);
        y += 11;
        // 見出し行
        g.fill(x0 + 4, y, x1 - 4, y + 11, 0xFF2B2A27);
        txt(g, "番", x0 + 10, y + 2, 0xFFFFFFFF);
        txt(g, "印", x0 + 30, y + 2, 0xFFFFFFFF);
        txt(g, "馬名 性齢 騎手 脚質", x0 + 46, y + 2, 0xFFFFFFFF);
        txtR(g, "単勝オッズ  人気", x1 - 12, y + 2, 0xFFFFFFFF);
        y += 14;
        for (Map<String, Object> e : L(vm, "entries")) {
            int cloth = 0xFF000000 | (Json.i(e, "cloth", 0xFFFFFF) & 0xFFFFFF);
            int r = (cloth >> 16) & 0xFF, gg = (cloth >> 8) & 0xFF, bb = cloth & 0xFF;
            int numCol = (0.299 * r + 0.587 * gg + 0.114 * bb) > 150 ? 0xFF111111 : 0xFFFFFFFF;
            g.fill(x0 + 8, y, x0 + 24, y + 11, cloth);
            String no = String.valueOf(Json.i(e, "number", 0));
            txt(g, no, x0 + 16 - font.width(no) / 2, y + 2, numCol);
            txt(g, Json.str(e, "mark", ""), x0 + 31, y + 2, RED);
            txt(g, font.plainSubstrByWidth(Json.str(e, "name", "") + "  " + Json.str(e, "sexAge", "") + "  "
                    + Json.str(e, "jockey", "") + "  " + Json.str(e, "style", ""), x1 - x0 - 190), x0 + 46, y + 2, INK);
            double od = Json.d(e, "winOdds", 0);
            int pop = Json.i(e, "pop", 0);
            String os = od <= 0 ? "-" : od >= 100 ? String.format("%.0f", od) : String.format("%.1f", od);
            txtR(g, os, x1 - 50, y + 2, pop == 1 ? RED : INK);
            txtR(g, pop + "人気", x1 - 12, y + 2, SUB);
            txt(g, font.plainSubstrByWidth(Json.str(e, "comment", ""), x1 - x0 - 70), x0 + 46, y + 12, SUB);
            g.fill(x0 + 6, y + 23, x1 - 6, y + 24, 0x22000000);
            y += 25;
        }
        y += 4;
        txt(g, font.plainSubstrByWidth(Json.str(vm, "oddsNote", ""), x1 - x0 - 16), x0 + 8, y, SUB);
        return Math.max(y, hdrTop + bodyH) + 18;
    }

    private int wallet(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        txt(g, "所持金 " + Json.l(vm, "wallet", 0) + " G    レート: エメラルド1個 = " + Json.i(vm, "rate", 100) + " G", px + 12, y,
                TEXT);
        y += 20;
        txt(g, "個数は下の入力欄(空なら下のボタンの数)", px + 12, y, DIM);
        y += 14;
        int[] counts = { 1, 8, 64 };
        int x = px + 12;
        for (int c : counts) {
            final int cc = c;
            x += btn(g, "エメラルド" + c + "個 → G", x, y, mx, my, true, GREEN,
                    () -> act("exchange", "toG", true, "count", (int) parse(input.getValue(), cc)));
        }
        y += 22;
        x = px + 12;
        for (int c : counts) {
            final int cc = c;
            x += btn(g, "G → エメラルド" + c + "個", x, y, mx, my, true, GOLD,
                    () -> act("exchange", "toG", false, "count", (int) parse(input.getValue(), cc)));
        }
        return y + 22;
    }

    // ------------------------------------------------------------------ 勝負服・メンコ
    private Object lvVm;
    private com.keiba.core.Livery.Silks lvS;
    private com.keiba.core.Livery.Menko lvM;
    private int lvHorse;

    private void drawArt(GuiGraphicsExtractor g, int[] art, int x, int y, int scale) {
        g.fill(x - 2, y - 2, x + com.keiba.core.LiveryArt.W * scale + 2, y + com.keiba.core.LiveryArt.H * scale + 2,
                0xFFE8EFE9);
        for (int j = 0; j < com.keiba.core.LiveryArt.H; j++)
            for (int i = 0; i < com.keiba.core.LiveryArt.W; i++) {
                int c = art[j * com.keiba.core.LiveryArt.W + i];
                if (c != 0)
                    g.fill(x + i * scale, y + j * scale, x + (i + 1) * scale, y + (j + 1) * scale, c);
            }
    }

    /** 色見本の1行(クリックで色を決める)。戻り値は次の y。 */
    private int swatchRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, String label, int cur,
            java.util.function.IntConsumer set) {
        txt(g, label, x, y + 1, DIM);
        int sx = x + 62;
        for (int c : com.keiba.core.Livery.PALETTE) {
            final int cc = c;
            boolean on = (cur & 0xFFFFFF) == c;
            g.fill(sx - 1, y - 1, sx + 10, y + 10, on ? 0xFFFFFFFF : LINE);
            g.fill(sx, y, sx + 9, y + 9, 0xFF000000 | c);
            hits.add(new Hit(sx, y, sx + 10, y + 10, () -> {
                set.accept(cc);
            }));
            sx += 11;
        }
        return y + 14;
    }

    /** 柄を前後に切り替える行。 */
    private <E extends Enum<E>> int cycleRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, String label,
            E[] all, E cur,
            java.util.function.Consumer<E> set, java.util.function.Function<E, String> name) {
        txt(g, label, x, y + 4, DIM);
        int bx = x + 62;
        bx += btn(g, "<", bx, y, mx, my, true, GOLD,
                () -> set.accept(all[(cur.ordinal() + all.length - 1) % all.length]));
        String nm = name.apply(cur);
        txt(g, nm, bx + 2, y + 4, TEXT);
        bx += Math.max(70, font.width(nm) + 8);
        btn(g, ">", bx, y, mx, my, true, GOLD, () -> set.accept(all[(cur.ordinal() + 1) % all.length]));
        return y + 20;
    }

    private int livery(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        if (lvVm != vm) {
            lvVm = vm;
            lvS = com.keiba.core.Livery.Silks.fromMap(M(vm, "silks"));
            List<Map<String, Object>> hs = L(vm, "horses");
            lvHorse = Math.max(0, Math.min(lvHorse, hs.size() - 1));
            lvM = hs.isEmpty() ? new com.keiba.core.Livery.Menko()
                    : com.keiba.core.Livery.Menko.fromMap(M(hs.get(lvHorse), "menko"));
        }
        txt(g, "勝負服は馬主(あなた)ごと、メンコは馬ごと。保存すると次のレースから反映されます。", px + 12, y, DIM);
        y += 16;
        txt(g, "勝負服" + (Json.b(vm, "registered", false) ? "" : "(いまは名前から決まる自動の柄)"), px + 12, y, GOLD);
        y += 14;
        int top = y;
        drawArt(g, com.keiba.core.LiveryArt.jockey(lvS), px + 14, y, 2);
        int cx = px + 124;
        y = cycleRow(g, mx, my, cx, y, "胴の柄", com.keiba.core.Livery.Pattern.values(), lvS.pattern, v -> lvS.pattern = v,
                v -> v.label);
        y = swatchRow(g, mx, my, cx, y, "胴 地", lvS.body, c -> lvS.body = c);
        y = swatchRow(g, mx, my, cx, y, "胴 柄", lvS.pattern2, c -> lvS.pattern2 = c);
        y = cycleRow(g, mx, my, cx, y, "袖の柄", com.keiba.core.Livery.SleevePattern.values(), lvS.sleevePattern,
                v -> lvS.sleevePattern = v, v -> v.label);
        y = swatchRow(g, mx, my, cx, y, "袖 地", lvS.sleeve, c -> lvS.sleeve = c);
        y = swatchRow(g, mx, my, cx, y, "袖 柄", lvS.sleeve2, c -> lvS.sleeve2 = c);
        y = cycleRow(g, mx, my, cx, y, "帽子の柄", com.keiba.core.Livery.CapPattern.values(), lvS.capPattern,
                v -> lvS.capPattern = v, v -> v.label);
        y = swatchRow(g, mx, my, cx, y, "帽子 地", lvS.cap, c -> lvS.cap = c);
        y = swatchRow(g, mx, my, cx, y, "帽子 柄", lvS.cap2, c -> lvS.cap2 = c);
        y = Math.max(y, top + com.keiba.core.LiveryArt.H * 2 + 6);
        int x = px + 14;
        x += btn(g, "勝負服を保存", x, y, mx, my, true, GREEN, () -> act("livery.silks", "silks", lvS.toMap()));
        btn(g, "初期の柄に戻す", x, y, mx, my, true, RED, () -> act("livery.reset"));
        y += 28;

        txt(g, "メンコ(馬ごと)", px + 12, y, GOLD);
        y += 14;
        List<Map<String, Object>> hs = L(vm, "horses");
        if (hs.isEmpty()) {
            txt(g, "馬がいません。馬を迎えると決められます。", px + 14, y, DIM);
            y += 18;
        } else {
            Map<String, Object> cur = hs.get(Math.min(lvHorse, hs.size() - 1));
            x = px + 14;
            x += btn(g, "<", x, y, mx, my, hs.size() > 1, GOLD, () -> {
                lvHorse = (lvHorse + hs.size() - 1) % hs.size();
                lvVm = null;
            });
            txt(g, Json.str(cur, "name", ""), x + 2, y + 4, TEXT);
            x += Math.max(110, font.width(Json.str(cur, "name", "")) + 10);
            btn(g, ">", x, y, mx, my, hs.size() > 1, GOLD, () -> {
                lvHorse = (lvHorse + 1) % hs.size();
                lvVm = null;
            });
            y += 22;
            int top2 = y;
            drawArt(g, com.keiba.core.LiveryArt.menko(lvM, Json.i(cur, "coat", 0x7A4A2B)), px + 14, y, 2);
            y = cycleRow(g, mx, my, cx, y, "メンコ", com.keiba.core.Livery.MenkoPattern.values(), lvM.pattern,
                    v -> lvM.pattern = v, v -> v.label);
            y = swatchRow(g, mx, my, cx, y, "地の色", lvM.color, c -> lvM.color = c);
            y = swatchRow(g, mx, my, cx, y, "柄の色", lvM.accent, c -> lvM.accent = c);
            final String hid = Json.str(cur, "id", "");
            y += 4;
            btn(g, "メンコを保存", cx, y, mx, my, true, GREEN, () -> act("livery.menko", "horse", hid, "menko", lvM.toMap()));
            y = Math.max(y + 22, top2 + com.keiba.core.LiveryArt.H * 2 + 6);
        }
        txt(g, "ゼッケン(鞍の布)は枠番で色が決まります", px + 12, y, GOLD);
        y += 14;
        x = px + 14;
        for (Map<String, Object> c : L(vm, "cloth")) {
            g.fill(x, y, x + 38, y + 20, 0xFF000000 | Json.i(c, "color", 0xFFFFFF));
            g.fill(x, y, x + 38, y + 1, LINE);
            g.fill(x, y + 19, x + 38, y + 20, LINE);
            g.fill(x, y, x + 1, y + 20, LINE);
            g.fill(x + 37, y, x + 38, y + 20, LINE);
            g.text(font, String.valueOf(Json.i(c, "gate", 0)), x + 16, y + 6, 0xFF000000 | Json.i(c, "text", 0),
                    false);
            x += 44;
        }
        return y + 30;
    }

    private int results(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        txt(g, "最近のレース結果", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> r : L(vm, "recent")) {
            StringBuilder sb = new StringBuilder();
            for (Map<String, Object> t : L(r, "top"))
                sb.append(Json.i(t, "rank", 0)).append("着 ").append(Json.i(t, "number", 0)).append(" ")
                        .append(Json.str(t, "name", "")).append("   ");
            txt(g, "[" + Json.str(r, "grade", "") + "] " + Json.str(r, "race", ""), px + 14, y, TEXT);
            txt(g, sb.toString(), px + 14, y + 11, DIM);
            y += 26;
        }
        y += 4;
        txt(g, "獲得賞金ランキング", px + 12, y, GOLD);
        y += 14;
        int i = 1;
        for (Map<String, Object> h : L(vm, "ranking")) {
            txt(g, i++ + ". " + Json.str(h, "name", "") + "  (" + Json.str(h, "owner", "") + ")", px + 14, y, TEXT);
            txtR(g, Json.i(h, "wins", 0) + "勝/" + Json.i(h, "runs", 0) + "戦  " + Money.fmt(Json.l(h, "earnings", 0)),
                    px + pw - 14, y, GOLD);
            y += 12;
        }
        return y;
    }

    private int farm(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        txt(g, "牧場施設 — レベルが高いほど訓練の効き・能力の上限が上がり、怪我もしにくくなります", px + 12, y, GOLD);
        y += 16;
        for (Map<String, Object> f : L(vm, "facilities")) {
            final String fid = Json.str(f, "id", "");
            rect(g, px + 8, y, px + pw - 8, y + 30, PANEL);
            txt(g, Json.str(f, "label", "") + "  Lv" + Json.i(f, "level", 1) + "/" + Json.i(f, "max", 5) + "  訓練上限 "
                    + Math.round(Json.d(f, "cap", 0) * 100) + "%", px + 14, y + 4, TEXT);
            txt(g, Json.str(f, "note", ""), px + 14, y + 16, DIM);
            long cost = Json.l(f, "cost", -1);
            if (cost < 0)
                txtR(g, "最高レベル", px + pw - 14, y + 10, GOLD);
            else
                btn(g, "強化 " + Money.fmt(cost), px + pw - 100, y + 6, mx, my, Json.b(f, "affordable", false), GREEN,
                        () -> act("farm.upgrade", "facility", fid));
            y += 34;
        }
        return y;
    }

    /** 牧場(家・厩舎・放牧場)。建てる・改築・引っ越し・牧場へ行く。 */
    private int ranch(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        boolean has = Json.b(vm, "has", false);
        if (!has) {
            txt(g, "牧場を自動で建てます(家・厩舎・放牧場つき。ひとり1つまで)", px + 12, y, GOLD);
            y += 16;
            int x = px + 12;
            x += btn(g, "自動で場所を決めて建てる", x, y, mx, my, true, GREEN, () -> act("ranch.build"));
            btn(g, "いま向いている先に建てる", x, y, mx, my, true, GOLD, () -> act("ranch.build", "here", true));
            y += 26;
        } else {
            for (Object o : Json.list(vm, "lines")) {
                txt(g, String.valueOf(o), px + 12, y, TEXT);
                y += 12;
            }
            y += 6;
            boolean pending = Json.b(vm, "pending", false);
            if (pending) {
                txt(g, "工事中です。まもなく完成します。", px + 12, y, GOLD);
                y += 18;
            } else {
                int x = px + 12;
                x += btn(g, "牧場へ行く", x, y, mx, my, true, GREEN, () -> act("ranch.home"));
                long up = Json.l(vm, "upgradeCost", -1);
                x += btn(g, up < 0 ? "最高レベル" : "改築 " + Money.fmt(up), x, y, mx, my, Json.b(vm, "canUpgrade", false),
                        GOLD, () -> act("ranch.upgrade"));
                x += btn(g, "引っ越し(自動)", x, y, mx, my, Json.b(vm, "canMove", false), GOLD, () -> act("ranch.move"));
                btn(g, "引っ越し(向いている先)", x, y, mx, my, Json.b(vm, "canMove", false), GOLD,
                        () -> act("ranch.move", "here", true));
                y += 24;
            }
        }
        txt(g, "レベルごとの牧場", px + 12, y, GOLD);
        y += 14;
        int cur = Json.i(vm, "level", 0);
        for (Map<String, Object> lv : L(vm, "levels")) {
            int n = Json.i(lv, "level", 1);
            rect(g, px + 8, y, px + pw - 8, y + 30, n == cur ? PANEL2 : PANEL);
            txt(g, "Lv" + n + " " + Json.str(lv, "name", "") + "  馬房 " + Json.i(lv, "stalls", 0) + "  放牧場 "
                    + Json.i(lv, "paddocks", 0) + (n == cur ? "  ← いま" : ""), px + 14, y + 4, n == cur ? GOLD : TEXT);
            StringBuilder sb = new StringBuilder();
            int k = 0;
            for (Object f : Json.list(lv, "features")) {
                if (k++ >= 3)
                    break;
                if (sb.length() > 0)
                    sb.append(" / ");
                sb.append(f);
            }
            txt(g, sb.toString(), px + 14, y + 16, DIM);
            txtR(g, Json.l(lv, "cost", 0) > 0 ? Json.l(lv, "cost", 0) + "G" : "無料", px + pw - 14, y + 4, DIM);
            y += 34;
        }
        return y;
    }

    private int rankSection(GuiGraphicsExtractor g, int y, String title, String key, boolean owners) {
        txt(g, title, px + 12, y, GOLD);
        y += 13;
        int i = 1;
        for (Map<String, Object> h : L(vm, key)) {
            if (owners) {
                txt(g, i++ + ". " + Json.str(h, "owner", ""), px + 14, y, TEXT);
                txtR(g, "G1 " + Json.i(h, "g1Wins", 0) + "勝  " + Json.i(h, "wins", 0) + "勝  "
                        + Money.fmt(Json.l(h, "earnings", 0)), px + pw - 14, y, GOLD);
            } else {
                txt(g, i++ + ". " + Json.str(h, "name", "") + "  (" + Json.str(h, "owner", "") + ")"
                        + (Json.b(h, "hallOfFame", false) ? " ★" : ""), px + 14, y, TEXT);
                txtR(g, "産駒G1 " + Json.i(h, "offspringG1", 0) + " 産駒" + Json.i(h, "offspringWins", 0) + "勝  G1 "
                        + Json.i(h, "g1Wins", 0) + "勝  " + Money.fmt(Json.l(h, "earnings", 0)), px + pw - 14, y, GOLD);
            }
            y += 12;
        }
        return y + 6;
    }

    private int leaderboard(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        y = rankSection(g, y, "殿堂(顕彰馬)", "hallOfFame", false);
        y = rankSection(g, y, "リーディングサイアー(種牡馬)", "sires", false);
        y = rankSection(g, y, "リーディングブルードメア(繁殖牝馬)", "broodmares", false);
        y = rankSection(g, y, "獲得賞金ランキング(馬)", "horses", false);
        y = rankSection(g, y, "リーディングオーナー", "owners", true);
        return y;
    }


    // ------------------------------------------------------------------ 闇市(裏パスポート・特殊アイテム)
    private String bkHorse = "", bkTarget = "";
    private int pbRank = 1;

    private void bkIcon(GuiGraphicsExtractor g, Map<String, Object> it, int x, int y) {
        int c = 0xFF000000 | Json.i(it, "color", 0x9E9E9E);
        rect(g, x, y, x + 26, y + 26, 0xFF14101A);
        g.fill(x + 3, y + 3, x + 23, y + 23, c);
        String gl = Json.str(it, "glyph", "?");
        txt(g, gl, x + 13 - font.width(gl) / 2, y + 9, 0xFF0B0B0B);
    }

    // ------------------------------------------------------------------ 闇の商店(NPCに話しかけたときの購入画面)
    private static final int BK_ACC = 0xFFB07BFF;
    private String bkCat = "", bkSel = "";
    private int bkQty = 1;

    private static int bkRankColor(int r) {
        return r <= 1 ? 0xFF9AA5A0 : r == 2 ? 0xFF5DBB82 : r == 3 ? 0xFF5AA9E6 : r == 4 ? 0xFFB07BFF : 0xFFFFC857;
    }

    /** 小さな選択ボタン(カテゴリなど)。選ばれているものは色つき。 */
    private int bkChip(GuiGraphicsExtractor g, String label, int x, int y, int mx, int my, boolean on, Runnable r) {
        int w = font.width(label) + 14;
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + 14 && my >= bodyTop && my < bodyBottom;
        rect(g, x, y, x + w, y + 14, on ? 0xFF3A2160 : hov ? 0xFF2A1A44 : 0xFF1B1228);
        if (on)
            g.fill(x + 1, y + 13, x + w - 1, y + 14, BK_ACC);
        txt(g, label, x + 7, y + 3, on ? 0xFFF1E6FF : DIM);
        hits.add(new Hit(x, y, x + w, y + 14, r));
        return w + 4;
    }

    /** 説明の「効果: ……」の行を、ラベルと本文に分けて、折り返して描く。 */
    private int bkLines(GuiGraphicsExtractor g, Map<String, Object> it, int x, int y, int w) {
        List<Object> ls = Json.list(it, "lines");
        if (ls.isEmpty())
            return wrapText(g, Json.str(it, "text", ""), x, y, w, SUB_TEXT);
        for (Object o : ls) {
            String l = String.valueOf(o);
            int k = l.indexOf(':');
            if (k > 0 && k < 8) {
                String lab = l.substring(0, k);
                boolean warn = lab.equals("注意");
                txt(g, lab, x, y, warn ? 0xFFE6A23C : DIM);
                y = wrapText(g, l.substring(k + 1).trim(), x + 44, y, w - 44, warn ? 0xFFEBC27A : TEXT) + 2;
            } else
                y = wrapText(g, l, x, y, w, TEXT) + 2;
        }
        return y;
    }

    private int blackShop(GuiGraphicsExtractor g, int mx, int my, int y) {
        final String mode = Json.str(vm, "mode", "");
        if (!Json.b(vm, "ever", false) || mode.isEmpty()) {
            txt(g, "……お前に売るものは、ない。", px + 12, y, DIM);
            return y + 16;
        }
        final int rank = Json.i(vm, "rank", 1), maxRank = Json.i(vm, "maxRank", 5);
        final long wallet = Json.l(vm, "wallet", 0);
        // ---- 商人のひとこと
        String quote = mode.equals("course") ? "……強いエサなら、ここにある。表の店には並ばない代物だ。値は張るがな。"
                : "……珍しい品が入っている。毛色も、性別も、年も、思いのままだ。";
        rect(g, px + 8, y, px + pw - 8, y + 36, 0xF01A0F24);
        g.fill(px + 8, y + 1, px + 11, y + 35, BK_ACC);
        txt(g, mode.equals("course") ? "闇の商人 ・ 強いエサ" : "闇の商人 ・ 特殊アイテム", px + 18, y + 5, BK_ACC);
        wrapText(g, quote, px + 18, y + 18, pw - 150, 0xFFD9CCE8);
        for (int i = 1; i <= maxRank; i++)
            g.fill(px + pw - 14 - (maxRank - i + 1) * 12, y + 8, px + pw - 14 - (maxRank - i) * 12 - 3, y + 14, i <= rank ? bkRankColor(i) : 0xFF3A3144);
        txtR(g, "パスポート ランク " + rank, px + pw - 14, y + 20, 0xFFE9D7FF);
        y += 42;
        // ---- 品物(カテゴリで絞り込み)
        List<Map<String, Object>> all = L(vm, "shop");
        List<String> cats = new ArrayList<>();
        for (Map<String, Object> it : all) {
            String k = Json.str(it, "kindLabel", "");
            if (!cats.contains(k))
                cats.add(k);
        }
        if (!bkCat.isEmpty() && !cats.contains(bkCat))
            bkCat = "";
        if (cats.size() > 1) {
            int cx = px + 10;
            cx += bkChip(g, "すべて", cx, y, mx, my, bkCat.isEmpty(), () -> bkCat = "");
            for (String c : cats) {
                if (cx + font.width(c) + 18 > px + pw - 10) {
                    cx = px + 10;
                    y += 17;
                }
                final String cc = c;
                cx += bkChip(g, c, cx, y, mx, my, bkCat.equals(c), () -> {
                    bkCat = cc;
                    bkQty = 1;
                });
            }
            y += 20;
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> it : all)
            if (bkCat.isEmpty() || bkCat.equals(Json.str(it, "kindLabel", "")))
                items.add(it);
        if (items.isEmpty()) {
            txt(g, "いまは、品切れだ。", px + 14, y + 4, DIM);
            return y + 24;
        }
        Map<String, Object> sel = null;
        for (Map<String, Object> it : items)
            if (Json.str(it, "id", "").equals(bkSel))
                sel = it;
        if (sel == null) {
            sel = items.get(0);
            bkSel = Json.str(sel, "id", "");
        }
        final boolean wide = pw >= 430;
        final int listW = wide ? (pw - 24) * 54 / 100 : pw - 16;
        final int lx = px + 8;
        final int dx = lx + listW + 8, dw = px + pw - 8 - dx;
        // ---- 左: 品物のカード
        for (Map<String, Object> it : items) {
            final String id2 = Json.str(it, "id", "");
            boolean locked = Json.b(it, "locked", false), on = id2.equals(bkSel);
            int r = Json.i(it, "rank", 1);
            boolean hov = mx >= lx && mx < lx + listW && my >= y && my < y + 38 && my >= bodyTop && my < bodyBottom;
            rect(g, lx, y, lx + listW, y + 38, on ? 0xF0291742 : hov ? 0xF0211433 : 0xF0171020);
            g.fill(lx, y + 1, lx + 3, y + 37, locked ? 0xFF4A4054 : bkRankColor(r));
            if (on) {
                g.fill(lx + 3, y, lx + listW, y + 1, BK_ACC);
                g.fill(lx + 3, y + 37, lx + listW, y + 38, BK_ACC);
            }
            bkIcon(g, it, lx + 9, y + 6);
            int tx = lx + 42;
            String price = gold(Json.l(it, "price", 0));
            int pwid = font.width(price);
            String nm = Json.str(it, "name", id2);
            txt(g, font.plainSubstrByWidth(nm, listW - 52 - pwid - 8), tx, y + 6, locked ? DIM : TEXT);
            txtR(g, price, lx + listW - 8, y + 6, locked ? DIM : GOLD);
            String eff = "";
            for (Object o : Json.list(it, "lines")) {
                String l = String.valueOf(o);
                if (l.startsWith("効果")) {
                    eff = l.substring(l.indexOf(':') + 1).trim();
                    break;
                }
            }
            String sub = locked ? "ランク" + r + "から" : eff;
            txt(g, font.plainSubstrByWidth(sub, listW - 52 - 40), tx, y + 21, locked ? 0xFF8A7A9A : SUB_TEXT);
            int have = Json.i(it, "have", 0);
            if (have > 0)
                txtR(g, "×" + have, lx + listW - 8, y + 21, GREEN);
            hits.add(new Hit(lx, y, lx + listW, y + 38, () -> {
                bkSel = id2;
                bkQty = 1;
            }));
            y += 42;
        }
        int bottom = y + 4;
        // ---- 右: 選んだ品物の詳しい説明と購入(左の一覧を動かしても、ここは動かない)
        final Map<String, Object> cur = sel;
        int ry = wide ? bodyTop + 4 : y + 4;
        int rx = wide ? dx : lx, rw = wide ? dw : listW;
        boolean locked = Json.b(cur, "locked", false);
        int r = Json.i(cur, "rank", 1);
        long unit = Json.l(cur, "price", 0);
        final int qty = Math.max(1, Math.min(64, bkQty));
        long total = unit * qty;
        int dh = wide ? Math.max(120, bodyBottom - bodyTop - 8) : 0;
        // 背景(高さは中身の描画後に決まるので、先に仮の枠を描いて、あとで同じ色で縁取る)
        int estH = wide ? dh : 300;
        rect(g, rx, ry, rx + rw, ry + estH, 0xF01A1026);
        g.fill(rx, ry, rx + rw, ry + 2, bkRankColor(r));
        ry += 8;
        bkIcon(g, cur, rx + 8, ry);
        txt(g, font.plainSubstrByWidth(Json.str(cur, "name", ""), rw - 52), rx + 40, ry + 1, 0xFFF1E6FF);
        txt(g, Json.str(cur, "kindLabel", "") + " ・ ランク" + r + (Json.i(cur, "have", 0) > 0 ? " ・ 持っている ×" + Json.i(cur, "have", 0) : ""), rx + 40, ry + 14, DIM);
        ry += 34;
        g.fill(rx + 8, ry, rx + rw - 8, ry + 1, 0xFF3A2A55);
        ry += 6;
        ry = bkLines(g, cur, rx + 10, ry, rw - 20) + 4;
        g.fill(rx + 8, ry, rx + rw - 8, ry + 1, 0xFF3A2A55);
        ry += 8;
        if (locked) {
            ry = wrapText(g, "この品物は、ランク" + r + "のパスポートから買える。", rx + 10, ry, rw - 20, 0xFFE6A23C) + 2;
            if (rank + 1 == r)
                btn(g, "ランク" + r + "に解放(" + gold(Json.l(vm, "nextCost", 0)) + ")", rx + 10, ry, mx, my, true, RED, () -> act("black.rank", "arg", mode));
            else
                wrapText(g, "ランクは1つずつ解放する。タブレットの悪魔のアイコンからも解放できる。", rx + 10, ry, rw - 20, DIM);
        } else {
            // 数量
            txt(g, "個数", rx + 10, ry + 4, DIM);
            int qx = rx + 44;
            qx += btn(g, "-", qx, ry, mx, my, qty > 1, BK_ACC, () -> bkQty = Math.max(1, qty - 1));
            String qs = String.valueOf(qty);
            txt(g, qs, qx + 4, ry + 4, 0xFFF1E6FF);
            qx += font.width(qs) + 12;
            qx += btn(g, "+", qx, ry, mx, my, qty < 64, BK_ACC, () -> bkQty = Math.min(64, qty + 1));
            for (int n : new int[] { 5, 10 }) {
                final int nn = n;
                qx += btn(g, "×" + n, qx, ry, mx, my, true, BK_ACC, () -> bkQty = nn);
            }
            ry += 22;
            txt(g, "合計", rx + 10, ry, DIM);
            txtR(g, gold(total), rx + rw - 10, ry, GOLD);
            ry += 12;
            boolean can = wallet >= total;
            txt(g, "買ったあとの所持金", rx + 10, ry, DIM);
            txtR(g, gold(wallet - total), rx + rw - 10, ry, can ? 0xFF9BE0B4 : RED);
            ry += 16;
            btn(g, can ? "買う  " + gold(total) : "所持金が足りない", rx + 10, ry, mx, my, can, GREEN,
                    () -> act("black.buy", "arg", mode, "item", Json.str(cur, "id", ""), "n", qty));
            ry += 20;
        }
        // 狭い画面では、説明と購入が一覧の下に続く。広い画面では右に固定される
        return wide ? bottom : Math.max(bottom, ry + 8);
    }

    private int black(GuiGraphicsExtractor g, int mx, int my, int y) {
        if (!Json.b(vm, "ever", false)) {
            txt(g, "ここには、まだ何もない。", px + 12, y, DIM);
            return y + 16;
        }
        final String mode = Json.str(vm, "mode", "");
        final int rank = Json.i(vm, "rank", 1), maxRank = Json.i(vm, "maxRank", 5);
        txt(g, "裏パスポート  ランク " + rank + " / " + maxRank + "    所持金 " + gold(Json.l(vm, "wallet", 0)), px + 12, y, GOLD);
        if (rank < maxRank)
            btn(g, "ランク" + (rank + 1) + "に解放(" + gold(Json.l(vm, "nextCost", 0)) + ")", px + pw - 12 - font.width("ランク" + (rank + 1) + "に解放(" + gold(Json.l(vm, "nextCost", 0)) + ")") - 14, y - 4, mx, my, true, RED,
                    () -> act("black.rank", "arg", mode));
        y += 18;
        // ランクごとの解放表
        for (Map<String, Object> rk : L(vm, "ranks")) {
            int r = Json.i(rk, "rank", 0);
            boolean on = Json.b(rk, "reached", false);
            String names = String.join("、", Json.list(rk, "items").stream().map(String::valueOf).limit(6).toList());
            txt(g, "ランク" + r + (r > 1 ? "(" + gold(Json.l(rk, "cost", 0)) + ")" : "") + "  " + (on ? "解放ずみ" : "まだ"), px + 14, y, on ? GREEN : DIM);
            y += 11;
            y = wrapText(g, names + (Json.list(rk, "items").size() > 6 ? " ほか" : ""), px + 26, y, pw - 50, on ? TEXT : DIM) + 2;
        }
        y += 4;
        txt(g, "アイテムを買うには、地下の商人に話しかけてください。", px + 14, y, DIM);
        y += 16;
        // ---- 持ち物と、使う馬・狙う馬の選択
        List<Map<String, Object>> horses = L(vm, "horses"), targets = L(vm, "targets");
        if (bkHorse.isEmpty() && !horses.isEmpty())
            bkHorse = Json.str(horses.get(0), "id", "");
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, Json.b(vm, "useViaUi", true) ? "使う馬(自分の馬)" : "いまは、ここからは使えません(馬を右クリックして出る画面から使えます)", px + 14, y + 4, Json.b(vm, "useViaUi", true) ? GOLD : 0xFFFF9A9A);
        y += 20;
        int x = px + 12;
        for (Map<String, Object> h : horses) {
            final String hid = Json.str(h, "id", "");
            String lb = Json.str(h, "name", hid) + (Json.b(h, "locked", false) ? "(出走確定)" : "");
            int w = font.width(lb) + 14;
            if (x + w > px + pw - 12) {
                x = px + 12;
                y += 20;
            }
            x += btn(g, lb, x, y, mx, my, !hid.equals(bkHorse), GOLD, () -> bkHorse = hid);
        }
        y += 22;
        if (!targets.isEmpty()) {
            if (bkTarget.isEmpty())
                bkTarget = Json.str(targets.get(0), "horseId", "");
            txt(g, "妨害で狙う馬(出走受付中の他の人の馬)", px + 14, y, 0xFFC58CFF);
            y += 14;
            x = px + 12;
            for (Map<String, Object> t : targets) {
                final String tid = Json.str(t, "horseId", "");
                String lb = Json.str(t, "name", tid) + "(" + Json.str(t, "owner", "") + ")" + (Json.b(t, "ward", false) ? " 護符" : "");
                int w = font.width(lb) + 14;
                if (x + w > px + pw - 12) {
                    x = px + 12;
                    y += 20;
                }
                x += btn(g, lb, x, y, mx, my, !tid.equals(bkTarget), 0xFFC58CFF, () -> bkTarget = tid);
            }
            y += 22;
        }
        rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
        txt(g, "持ち物", px + 14, y + 4, GOLD);
        y += 20;
        List<Map<String, Object>> bag = L(vm, "bag");
        if (bag.isEmpty()) {
            txt(g, "持っているアイテムはありません。地下のお店で買えます。", px + 14, y, DIM);
            y += 16;
        }
        for (Map<String, Object> it : bag) {
            final String id = Json.str(it, "id", "");
            final boolean hostile = Json.b(it, "hostile", false);
            bkIcon(g, it, px + 12, y);
            txt(g, Json.str(it, "name", id) + " ×" + Json.i(it, "count", 0) + "  〈" + Json.str(it, "kindLabel", "") + "〉", px + 44, y, hostile ? 0xFFC58CFF : TEXT);
            int bx = px + pw - 12;
            String l1 = hostile ? "妨害する" : "使う", l2 = "取り出す";
            int w1 = font.width(l1) + 14, w2 = font.width(l2) + 14;
            bx -= w1 + 4;
            btn(g, l1, bx, y - 2, mx, my, Json.b(vm, "useViaUi", true) && (hostile ? !bkTarget.isEmpty() : !bkHorse.isEmpty()), hostile ? 0xFFC58CFF : GREEN,
                    () -> act(hostile ? "black.sab" : "black.use", "arg", mode, "item", id, hostile ? "target" : "horse", hostile ? bkTarget : bkHorse));
            bx -= w2 + 4;
            btn(g, l2, bx, y - 2, mx, my, true, GOLD, () -> act("black.out", "arg", mode, "item", id, "n", 1));
            y = wrapText(g, Json.str(it, "text", ""), px + 44, y + 12, pw - 60, SUB_TEXT) + 6;
        }
        btn(g, "手に持っている実物を、持ち物にしまう", px + 12, y, mx, my, true, GOLD, () -> act("black.in", "arg", mode));
        y += 22;
        btn(g, "パスポートを再発行(" + gold(Json.l(vm, "reissue", 0)) + ")", px + 12, y, mx, my, true, RED, () -> act("black.reissue", "arg", mode));
        y += 22;
        // ---- 馬にかかっている効果
        boolean head = false;
        for (Map<String, Object> h : horses) {
            List<Map<String, Object>> fx = L(h, "fx");
            if (fx.isEmpty())
                continue;
            if (!head) {
                rect(g, px + 8, y, px + pw - 8, y + 16, PANEL);
                txt(g, "馬にかかっている効果", px + 14, y + 4, GOLD);
                y += 20;
                head = true;
            }
            txt(g, Json.str(h, "name", ""), px + 14, y, TEXT);
            y += 12;
            for (Map<String, Object> f : fx) {
                String line = (Json.b(f, "hostile", false) ? "妨害: " : "") + Json.str(f, "label", "") + "  " + Json.str(f, "effect", "")
                        + (Json.str(f, "left", "").isEmpty() ? "" : "(" + Json.str(f, "left", "") + ")");
                y = wrapText(g, line, px + 24, y, pw - 44, Json.b(f, "hostile", false) ? 0xFFC58CFF : GREEN) + 2;
            }
        }
        return y + 8;
    }

    private static final int SUB_TEXT = 0xFFB9C7BE;

    // ------------------------------------------------------------------ セール・売買

    private static String gold(long v) {
        return String.format("%,d", v) + " G";
    }

    private static int levelColor(int lv) {
        return lv <= -2 ? 0xFF7CC4FF : lv == -1 ? 0xFF8BE6A9 : lv == 0 ? 0xFFFFFFFF : lv == 1 ? 0xFFFFD66B : 0xFFFF7F7F;
    }

    private int wrapText(GuiGraphicsExtractor g, String s, int x, int y, int maxW, int color) {
        for (net.minecraft.util.FormattedCharSequence line : font.split(net.minecraft.network.chat.Component.literal(s),
                maxW)) {
            g.text(font, line, x, y, color, false);
            y += 10;
        }
        return y;
    }

    private int sales(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        long now = Json.l(vm, "now", System.currentTimeMillis());
        txt(g, "牧場レベル " + Json.i(vm, "level", 1) + "   手数料(売り手) " + Json.l(vm, "commission", 0)
                + "%   最低価格は下の入力欄に入れて「出品」", px + 12, y, DIM);
        y += 16;
        txt(g, "開催中・受付中のセール", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> e : L(vm, "items")) {
            final String eid = Json.str(e, "id", "");
            String st = Json.str(e, "state", "");
            rect(g, px + 8, y, px + pw - 8, y + 34, PANEL);
            txt(g, Json.str(e, "venueName", "") + "   " + Json.str(e, "stateLabel", ""), px + 14, y + 4, TEXT);
            String when = st.equals("LISTING") ? "受付中・開始まで " + msL(Json.l(e, "startMs", 0) - now)
                    : st.equals("RECEIVING") ? "馬の受け取り中・開始まで " + msL(Json.l(e, "startMs", 0) - now)
                            : "競り " + (Json.i(e, "cur", 0) + 1) + "/" + Json.i(e, "lotCount", 0) + " 頭目 "
                                    + Json.str(e, "currentHorse", "");
            txt(g, when + "   出品 " + Json.i(e, "lotCount", 0) + "頭(うちあなた " + Json.i(e, "myLots", 0) + ")", px + 14,
                    y + 16, DIM);
            txt(g, Json.str(e, "condition", ""), px + 14, y + 25, DIM);
            btn(g, st.equals("LISTING") ? "出品・見る" : "会場を見る", px + pw - 96, y + 9, mx, my, true, GOLD, () -> {
                saleArg = eid;
                ClientActions.open("sale", eid);
            });
            y += 38;
        }
        if (L(vm, "items").isEmpty()) {
            txt(g, "いま受付中のセールはありません。", px + 14, y, DIM);
            y += 14;
        }
        y += 6;
        txt(g, "セール会場の予定", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> v : L(vm, "venues")) {
            txt(g, Json.str(v, "name", "") + "   " + Json.str(v, "schedule", ""), px + 14, y, TEXT);
            y += 11;
            txt(g, Json.str(v, "condition", "") + "   次回 " + msL(Json.l(v, "nextStartMs", 0) - now) + "後", px + 14, y,
                    DIM);
            y += 14;
        }
        return y;
    }

    private int sale(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        long now = Json.l(vm, "now", System.currentTimeMillis());
        final String eid = Json.str(vm, "id", saleArg);
        saleArg = eid;
        String st = Json.str(vm, "state", "");
        txt(g, Json.str(vm, "venueName", "") + "   " + Json.str(vm, "stateLabel", "") + "   牧場Lv"
                + Json.i(vm, "level", 1) + "   残高 " + gold(Json.l(vm, "balance", 0)), px + 12, y, TEXT);
        y += 12;
        if (st.equals("LISTING"))
            txt(g, "受付中。開始まで " + msL(Json.l(vm, "startMs", 0) - now) + "   条件: " + Json.str(vm, "condition", ""),
                    px + 12, y, DIM);
        else if (st.equals("RECEIVING"))
            txt(g, "馬を会場へ受け取り中。開始まで " + msL(Json.l(vm, "startMs", 0) - now), px + 12, y, DIM);
        else if (st.equals("AUCTION"))
            txt(g, Json.str(vm, "phaseLabel", "") + "  残り " + ms(Json.l(vm, "phaseEndMs", 0) - now), px + 12, y, GOLD);
        else if (st.equals("CANCELLED"))
            txt(g, "中止: " + Json.str(vm, "cancelReason", ""), px + 12, y, RED);
        else
            txt(g, "終了。落札 " + Json.i(vm, "soldCount", 0) + "頭 合計 " + gold(Json.l(vm, "soldTotal", 0)), px + 12, y, DIM);
        y += 14;
        boolean seated = Json.b(vm, "canBid", false);
        if (st.equals("AUCTION")) {
            txt(g, seated ? "観覧席に座っています。入札できます。" : "会場の観覧席に座ると入札できます(Webのマイページなら席に座らなくても入札できます)。", px + 12, y,
                    seated ? GREEN : DIM);
            y += 14;
        }
        y += 2;
        for (Map<String, Object> l : L(vm, "lots")) {
            final String hid = Json.str(l, "horseId", "");
            boolean cur = Json.i(vm, "cur", -1) == Json.i(l, "no", -2) - 1 && st.equals("AUCTION");
            boolean mine = Json.b(l, "mine", false);
            Map<String, Object> h = M(l, "horse");
            int top = y;
            int boxH = cur ? 74 : 52;
            rect(g, px + 8, y, px + pw - 8, y + boxH, cur ? 0xFF2A3A22 : PANEL);
            txt(g, "No." + Json.i(l, "no", 0) + "  " + Json.str(l, "name", "") + (mine ? "  (あなたの馬)" : "") + "  〈"
                    + Json.str(l, "catLabel", "") + "〉 " + Json.str(h, "sexLabel", "") + Json.d(h, "age", 0) + "歳",
                    px + 14, y + 4, mine ? GOLD : TEXT);
            txtR(g, Json.str(l, "statusLabel", ""), px + pw - 14, y + 4, DIM);
            String bidLine = Json.l(l, "bid", 0) > 0
                    ? "現在 " + gold(Json.l(l, "bid", 0)) + "(" + Json.str(l, "bidder", "")
                            + (Json.b(l, "leading", false) ? "・あなた" : "") + ")  入札" + Json.i(l, "bids", 0) + "回"
                    : "開始 " + gold(Json.l(l, "startPrice", 0));
            txt(g, bidLine
                    + (Json.l(l, "bid", 0) > 0 ? (Json.b(l, "reserveMet", false) ? "  最低価格クリア" : "  最低価格に未到達") : ""),
                    px + 14, y + 16, GREEN);
            Map<String, Object> sire = M(h, "sire"), dam = M(h, "dam");
            txt(g, "父 " + Json.str(sire, "name", "不明") + "(" + Json.i(sire, "wins", 0) + "勝)  母 "
                    + Json.str(dam, "name", "不明") + "(" + Json.i(dam, "wins", 0) + "勝)  血統 "
                    + Json.str(h, "lineage", ""), px + 14, y + 27, DIM);
            List<Map<String, Object>> sibs = L(h, "siblings");
            int act = 0, wins = 0;
            for (Map<String, Object> sb : sibs) {
                if (Json.b(sb, "active", false))
                    act++;
                wins += Json.i(sb, "wins", 0);
            }
            txt(g, "兄弟姉妹 " + sibs.size() + "頭(現役" + act + "頭・計" + wins + "勝)", px + 14, y + 38, DIM);
            Object cm = h.get("comments");
            if (cm instanceof List && !((List<?>) cm).isEmpty()) {
                String ctext = String.valueOf(((List<?>) cm).get(0));
                if (cur) {
                    int yy = wrapText(g, "鑑定: " + ctext, px + 14, y + 49, pw - 150, 0xFFE8D9A0);
                } else
                    txt(g, "鑑定: " + (ctext.length() > 56 ? ctext.substring(0, 56) + "…" : ctext), px + 14, y + 49,
                            0xFFE8D9A0);
            }
            int bx = px + pw - 112;
            if (cur && !mine) {
                final long next = Json.l(l, "minNext", 0);
                btn(g, "入札 " + gold(next), bx - 40, y + 30, mx, my, seated, GREEN,
                        () -> act("sale.bid", "event", eid, "arg", eid, "amount", next));
            }
            if (mine && st.equals("LISTING")) {
                Map<String, Object> adv = M(l, "advice");
                if (!adv.isEmpty())
                    txt(g, "最低 " + gold(Json.l(l, "reserve", 0)) + " / " + Json.str(adv, "comment", ""), px + 14,
                            y + 49, levelColor(Json.i(adv, "level", 0)));
                int xx = px + pw - 160;
                xx += btn(g, "最低価格を変更", xx, y + 4, mx, my, true, GOLD, () -> act("sale.reprice", "event", eid, "arg",
                        eid, "horse", hid, "reserve", parse(input.getValue(), 0)));
                btn(g, "取り下げ", xx, y + 4, mx, my, true, RED,
                        () -> act("sale.withdraw", "event", eid, "arg", eid, "horse", hid));
            }
            y = top + boxH + 4;
        }
        if (L(vm, "lots").isEmpty()) {
            txt(g, "まだ出品された馬はいません。", px + 14, y, DIM);
            y += 14;
        }
        return y + 6;
    }

    private int market(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        long now = Json.l(vm, "now", System.currentTimeMillis());
        Map<String, Object> stt = M(vm, "stats");
        txt(g, "牧場レベル " + Json.i(vm, "level", 1) + "   残高 " + gold(Json.l(vm, "balance", 0)) + "   手数料 "
                + Json.l(vm, "commissionPct", 0) + "%", px + 12, y, TEXT);
        y += 14;
        txt(g, "売りに出されている馬(能力は牧場レベルに応じた鑑定コメントだけ分かります)", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> m : L(vm, "open")) {
            final String lid = Json.str(m, "id", "");
            Map<String, Object> h = M(m, "horse");
            rect(g, px + 8, y, px + pw - 8, y + 50, PANEL);
            txt(g, Json.str(m, "name", "") + "  〈" + Json.str(m, "catLabel", "") + "〉 " + Json.str(h, "sexLabel", "")
                    + Json.d(h, "age", 0) + "歳  出品者 " + Json.str(m, "seller", "")
                    + (Json.b(m, "forMe", false) ? "  (あなた限定)" : ""), px + 14, y + 4, TEXT);
            txtR(g, gold(Json.l(m, "price", 0)), px + pw - 14, y + 4, GOLD);
            Map<String, Object> sire = M(h, "sire"), dam = M(h, "dam");
            txt(g, "父 " + Json.str(sire, "name", "不明") + "(" + Json.i(sire, "wins", 0) + "勝)  母 "
                    + Json.str(dam, "name", "不明") + "(" + Json.i(dam, "wins", 0) + "勝)  血統 "
                    + Json.str(h, "lineage", ""), px + 14, y + 16, DIM);
            Object cm = h.get("comments");
            if (cm instanceof List && !((List<?>) cm).isEmpty()) {
                String ct = String.valueOf(((List<?>) cm).get(0));
                txt(g, "鑑定: " + (ct.length() > 56 ? ct.substring(0, 56) + "…" : ct), px + 14, y + 27, 0xFFE8D9A0);
            }
            Object pl = m.get("priceLevel");
            if (pl instanceof Number) {
                int lv = ((Number) pl).intValue();
                txt(g, lv <= -2 ? "かなり安い" : lv == -1 ? "お買い得" : lv == 0 ? "相場どおり" : lv == 1 ? "やや高め" : "高い", px + 14,
                        y + 38, levelColor(lv));
            }
            btn(g, "購入", px + pw - 60, y + 24, mx, my, true, GREEN, () -> act("market.buy", "id", lid));
            y += 54;
        }
        if (L(vm, "open").isEmpty()) {
            txt(g, "いま売りに出されている馬はありません。", px + 14, y, DIM);
            y += 14;
        }
        y += 6;
        txt(g, "あなたの出品", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> m : L(vm, "mine")) {
            final String lid = Json.str(m, "id", "");
            rect(g, px + 8, y, px + pw - 8, y + 38, PANEL);
            txt(g, Json.str(m, "name", "") + "  " + gold(Json.l(m, "price", 0)) + "  残り "
                    + msL(Json.l(m, "expiresMs", 0) - now), px + 14, y + 4, TEXT);
            Map<String, Object> adv = M(m, "advice");
            if (!adv.isEmpty())
                txt(g, Json.str(adv, "comment", ""), px + 14, y + 16, levelColor(Json.i(adv, "level", 0)));
            int xx = px + pw - 150;
            xx += btn(g, "価格変更", xx, y + 4, mx, my, true, GOLD,
                    () -> act("market.reprice", "id", lid, "price", parse(input.getValue(), 0)));
            btn(g, "取り下げ", xx, y + 4, mx, my, true, RED, () -> act("market.cancel", "id", lid));
            y += 42;
        }
        if (L(vm, "mine").isEmpty()) {
            txt(g, "出品中の馬はありません。", px + 14, y, DIM);
            y += 14;
        }
        y += 6;
        txt(g, "馬を出品する(価格は下の入力欄 / 空なら相場)", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> m : L(vm, "myHorses")) {
            final String hid = Json.str(m, "horseId", "");
            final long fair = Json.l(m, "fair", 0);
            boolean busy = Json.b(m, "busy", false);
            txt(g, Json.str(m, "name", "") + "  〈" + Json.str(m, "catLabel", "") + "〉  相場 " + gold(fair)
                    + (busy ? "  (出走登録・移動中)" : ""), px + 14, y + 4, busy ? DIM : TEXT);
            btn(g, "出品", px + pw - 60, y, mx, my, !busy, GREEN,
                    () -> act("market.list", "horse", hid, "price", parse(input.getValue(), fair), "hours", 0));
            y += 20;
        }
        if (L(vm, "myHorses").isEmpty()) {
            txt(g, "出品できる馬がいません。", px + 14, y, DIM);
            y += 14;
        }
        y += 6;
        txt(g, "最近の取引", px + 12, y, GOLD);
        y += 14;
        for (Map<String, Object> m : L(vm, "history")) {
            txt(g, Json.str(m, "name", "") + "  " + gold(Json.l(m, "soldPrice", 0)) + "  " + Json.str(m, "seller", "")
                    + " → " + Json.str(m, "buyer", ""), px + 14, y, DIM);
            y += 11;
        }
        return y + 6;
    }

    // ------------------------------------------------------------------ 生産牧場

    private int pfarms(GuiGraphicsExtractor g, int mx, int my, int y) {
        saleArg = "";
        y = nav(g, mx, my, y);
        txt(g, "牧場レベル " + Json.i(vm, "level", 1) + "   残高 " + gold(Json.l(vm, "balance", 0)) + "   頼み込み 今日はあと "
                + Json.i(vm, "negoLeft", 0) + "/" + Json.i(vm, "negoPerDay", 3) + "回", px + 12, y, TEXT);
        y += 14;
        txt(g, "生産牧場は馬を育ててセール・売買サイトに出します。仲良くなると種付け料が安くなり、売りに出ていない馬も譲ってもらえます。", px + 12, y, DIM);
        y += 14;
        for (Map<String, Object> m : L(vm, "items")) {
            final String fid = Json.str(m, "id", "");
            Map<String, Object> c = M(m, "counts");
            rect(g, px + 8, y, px + pw - 8, y + 62, PANEL);
            txt(g, Json.str(m, "ranchName", Json.str(m, "name", "")) + "  牧場主 " + Json.str(m, "name", "") + "  ("
                    + Json.str(m, "wealthLabel", "") + ")", px + 14, y + 4, TEXT);
            txtR(g, "幼駒" + Json.i(c, "FOAL", 0) + " 競走馬" + Json.i(c, "RACER", 0) + " 牡馬" + Json.i(c, "STALLION", 0)
                    + " 繁殖牝馬" + Json.i(c, "MARE", 0), px + pw - 14, y + 4, DIM);
            StringBuilder lk = new StringBuilder();
            for (Object o : Json.list(m, "likes")) {
                if (lk.length() > 0)
                    lk.append(" / ");
                lk.append(o);
            }
            String ls = lk.length() == 0 ? "好みは特になし" : lk.toString();
            txt(g, "好み: " + (ls.length() > 62 ? ls.substring(0, 62) + "…" : ls), px + 14, y + 16, 0xFFE8D9A0);
            txt(g, "友好度 " + Json.str(m, "levelLabel", "") + "(" + Json.d(m, "points", 0) + ")"
                    + (Json.i(m, "discountPct", 0) > 0 ? "  種付け料 " + Json.i(m, "discountPct", 0) + "%引き" : ""), px + 14,
                    y + 28, GREEN);
            txt(g, Json.i(m, "total", 0) + "/" + Json.i(m, "cap", 100) + "頭", px + 14, y + 40, DIM);
            btn(g, "馬を見る・頼み込む", px + pw - 130, y + 36, mx, my, true, GOLD, () -> ClientActions.open("pfarm", fid));
            y += 66;
        }
        if (L(vm, "items").isEmpty()) {
            txt(g, "生産牧場はまだありません。", px + 14, y, DIM);
            y += 14;
        }
        return y + 6;
    }

    private int pfarm(GuiGraphicsExtractor g, int mx, int my, int y) {
        y = nav(g, mx, my, y);
        final String fid = Json.str(vm, "id", "");
        saleArg = fid;
        btn(g, "← 牧場一覧", px + 10, y, mx, my, true, GOLD, () -> ClientActions.open("pfarms", ""));
        txt(g, Json.str(vm, "ranchName", "") + "  牧場主 " + Json.str(vm, "name", "") + "  ("
                + Json.str(vm, "wealthLabel", "") + " / " + Json.str(vm, "eyeLabel", "") + ")", px + 100, y + 4, TEXT);
        y += 20;
        txt(g, "友好度 " + Json.str(vm, "levelLabel", "") + "(" + Json.d(vm, "points", 0)
                + (Json.d(vm, "nextAt", 0) > 0 ? " / " + Json.d(vm, "nextAt", 0) : "") + ")   残高 "
                + gold(Json.l(vm, "balance", 0)) + "   頼み込み あと " + Json.i(vm, "negoLeft", 0) + "/"
                + Json.i(vm, "negoPerDay", 3) + "回", px + 12, y, GREEN);
        y += 12;
        txt(g, "金額は下の入力欄(空なら相場)。あなたの牧場レベル " + Json.i(vm, "playerLevel", 0) + " に応じた鑑定コメントだけが分かります。", px + 12, y, DIM);
        y += 14;
        for (Map<String, Object> m : L(vm, "horses")) {
            final String hid = Json.str(m, "id", "");
            final long fair = Json.l(m, "fair", 0), quote = Json.l(m, "quote", 0);
            boolean can = Json.b(m, "canAsk", false);
            rect(g, px + 8, y, px + pw - 8, y + 52, PANEL);
            txt(g, Json.str(m, "name", "") + "  〈" + Json.str(m, "catLabel", "") + "〉 " + Json.str(m, "sexLabel", "")
                    + Json.d(m, "age", 0) + "歳  相場 " + gold(fair), px + 14, y + 4, TEXT);
            Map<String, Object> sire = M(m, "sire"), dam = M(m, "dam");
            txt(g, "父 " + Json.str(sire, "name", "不明") + "  母 " + Json.str(dam, "name", "不明") + "  血統 "
                    + Json.str(m, "lineage", ""), px + 14, y + 16, DIM);
            Object cm = m.get("comments");
            if (cm instanceof List && !((List<?>) cm).isEmpty()) {
                String ct = String.valueOf(((List<?>) cm).get(0));
                txt(g, "鑑定: " + (ct.length() > 56 ? ct.substring(0, 56) + "…" : ct), px + 14, y + 27, 0xFFE8D9A0);
            }
            if (m.containsKey("studFee"))
                txt(g, "種付け料 " + gold(Json.l(m, "studFee", 0))
                        + (Json.l(m, "studFee", 0) < Json.l(m, "studFeeBase", 0)
                                ? "(通常 " + gold(Json.l(m, "studFeeBase", 0)) + ")"
                                : "")
                        + (Json.str(m, "studNote", "").isEmpty() ? "" : "  " + Json.str(m, "studNote", "")), px + 14,
                        y + 38, GREEN);
            else if (!can && quote <= 0)
                txt(g, Json.str(m, "status", "").equals("交渉できる") ? "友好度「" + Json.str(m, "needLabel", "") + "」以上で頼めます"
                        : Json.str(m, "status", ""), px + 14, y + 38, DIM);
            if (quote > 0)
                btn(g, "提示の" + gold(quote) + "で買う", px + pw - 130, y + 30, mx, my, true, GREEN,
                        () -> act("pfarm.negotiate", "arg", fid, "farm", fid, "horse", hid, "offer", quote));
            else if (can)
                btn(g, "頼み込む", px + pw - 70, y + 30, mx, my, true, GREEN, () -> act("pfarm.negotiate", "arg", fid,
                        "farm", fid, "horse", hid, "offer", parse(input.getValue(), fair)));
            y += 56;
        }
        if (L(vm, "horses").isEmpty()) {
            txt(g, "いま見せられる馬はいません。", px + 14, y, DIM);
            y += 14;
        }
        return y + 6;
    }

    /** 画面タイトル(HtmlScreens と共有)。 */
    private static final class HtmlScreensTitle {
        static String of(String s) {
            return HtmlScreens.title(s);
        }
    }
}
