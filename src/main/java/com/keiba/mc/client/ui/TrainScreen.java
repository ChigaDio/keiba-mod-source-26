package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * ジョブ訓練場の専用画面。種目ごとに「遊び方(動くデモつき)→ プレイ → 結果(成績のハンコ・能力値のゲージ)」を絵で見せる。
 *  ・ゲート反応 : 4つのランプが順に点き、全部消えた瞬間(GO!)の反応時間を測る(測るのはこの画面。サーバーは経過時間と矛盾する報告を弾く)
 *  ・リズム騎乗 : 4色のパッドが光る順番を見て覚え、同じ順に押す(キー1〜4でも可)
 *  ・追い比べ   : 連打で馬を進める。ライバル2頭と並んで走る
 *  ・調教メニュー/馬体チェック/飼葉ブレンド/成長の見極め/ケア手順: それぞれ専用の絵と操作(文字だけの画面はない)
 * 結果の計算(正解・成績・能力値の伸び)は全部サーバー。ここは「見せ方」と「操作」だけ。
 * 坂路ダッシュ・ポスト巡りは世界で走るので、ここは遊び方の画面だけ(走っている間は RaceHud が画面上部に出す)。
 * UNVERIFIED: 26.4 の実機未確認(CasinoScreen と同じ描画の作法で書いている)。
 */
public final class TrainScreen extends Screen {
    private static final int PW = 380, PH = 236;
    private static final int BG = 0xF2101114, PANEL = 0xFF181A1F, PANEL2 = 0xFF22252C, LINE = 0xFF3A3F49, YEL = 0xFFFFC928, YEL2 = 0xFF8A6A0A,
            TEXT = 0xFFF2F3F5, DIM = 0xFF9097A3, RED = 0xFFE5484D, GREEN = 0xFF3FCF8E, BLUE = 0xFF4C9BFF, ORANGE = 0xFFFF9F2E, PURPLE = 0xFFB57CFF;
    private static final int[] PAD = {0xFFE5484D, 0xFF4C9BFF, 0xFFFFD21F, 0xFF3FCF8E};
    private static final String[] PADN = {"赤", "青", "黄", "緑"};
    private static final int[] GC = {0xFF8A94A0, 0xFF3FCF8E, 0xFF4C9BFF, 0xFFFF9F2E, 0xFFFFD84A};
    private static final String[] GL = {"D", "C", "B", "A", "S"};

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
    private String page = "intro", game = "";
    private long pageAt = now(), lastFrame = now();
    private float sc = 1f;
    private int ox, oy;
    private boolean closing;

    // 演出(直前の操作の結果)
    private long lastEvN = -1, fbAt;
    private String fbText = "";
    private int fbColor = YEL, fbPick = -1, fbAnswer = -1;
    // ゲート反応
    private int gTry, gTries, gState;
    private long[] gDelay = new long[0], gMs = new long[0];
    private long gT0, gGoAt, gShowAt;
    private boolean gSent, gTimedOut;
    // 追い比べ
    private int mState, mCount, mSec;
    private double mGoal = 55;
    private long mT0, mRun0, mPulseAt;
    private boolean mSent;
    // リズム
    private long rhShowAt, rhPressAt, rhMissAt;
    private int rhPress = -1, rhSig = -1;
    private boolean rhSent;
    // 問題系
    private long pickAt;
    // 1問の制限時間
    private long qT0 = now();
    private boolean qTimeoutSent;
    private final long[] keyAt = new long[512];

    public TrainScreen(Map<String, Object> vm) {
        super(Component.literal("keiba-train"));
        update(vm);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (!closing) { closing = true; ClientActions.send(page.equals("play") ? "train.abort" : "train.close", "game", game); }   // プレイ中に閉じたら中断(成績なし)
        UiManager.clearCurrent(null);
        super.onClose();
    }

    private static long now() { return System.currentTimeMillis(); }

    // ------------------------------------------------------------------ サーバーからの更新

    public void update(Map<String, Object> v) {
        String np = Json.str(v, "page", "intro"), ng = Json.str(v, "game", game);
        boolean fresh = !np.equals(page) || !ng.equals(game);
        vm = v; page = np; game = ng;
        if (np.equals("go")) { onClose(); return; }
        if (np.equals("closed")) { closing = true; onClose(); return; }   // サーバーが強制終了した(ダウンなど)
        if (fresh) {
            pageAt = now(); parts.clear(); lastEvN = -1; fbText = ""; qT0 = now(); qTimeoutSent = false;
            if (np.equals("play")) initPlay();
            if (np.equals("result")) burstResult();
        }
        if (np.equals("play")) afterPlayUpdate(fresh);
    }

    private Map<String, Object> data() { return Json.obj(vm, "data"); }

    private void initPlay() {
        switch (game) {
            case "GATE": {
                gTries = Math.max(1, Math.min(10, (int) Json.l(vm, "tries", 3)));
                List<Object> ds = Json.list(vm, "delays");
                gDelay = new long[gTries]; gMs = new long[gTries];
                for (int i = 0; i < gTries && i < ds.size(); i++) gDelay[i] = ((Number) ds.get(i)).longValue();
                gTry = 0; gSent = false; gateBegin();
                break;
            }
            case "MASH":
                mSec = (int) Json.l(vm, "sec", 10); mGoal = Math.max(1, Json.d(vm, "goal", 55));
                mState = 0; mCount = 0; mT0 = now() + 400; mSent = false;
                break;
            case "RHYTHM": rhSig = -1; rhSent = false; break;
            default: break;
        }
    }

    /** 問題系・リズムは、操作のたびに新しい画面データが届く。結果の演出(ハンコ・メッセージ)を始める。 */
    private void afterPlayUpdate(boolean fresh) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        long evN = Json.l(d, "evN", 0);
        String ev = Json.str(d, "ev", "");
        if (evN != lastEvN) {
            boolean first = lastEvN < 0;
            lastEvN = evN; qT0 = now(); qTimeoutSent = false;
            if (!first && !ev.isEmpty()) {
                fbAt = now(); fbPick = (int) Json.l(d, "pick", -1); fbAnswer = (int) Json.l(d, "answer", -1);
                switch (ev) {
                    case "ok": fbText = "正解!"; fbColor = GREEN; burst(PW / 2, 60, 14, GREEN, 70); break;
                    case "ng": fbText = game.equals("CARE") ? "ちがう手順!" : "おしい…"; fbColor = RED; break;
                    case "near": fbText = "おしい!"; fbColor = ORANGE; break;
                    case "miss": fbText = "ミス…"; fbColor = RED; rhMissAt = now(); break;
                    case "round": fbText = "ROUND CLEAR!"; fbColor = YEL; burst(PW / 2, 70, 26, YEL, 90); break;
                    case "scene": fbText = "手当て完了!"; fbColor = YEL; burst(PW / 2, 70, 22, YEL, 80); break;
                    case "pad": rhPressAt = now(); rhPress = fbPick; break;
                    case "time": fbText = "時間切れ!"; fbColor = RED; break;
                    case "go": break;
                    default: break;
                }
                if (ev.equals("ok") && game.equals("BLEND")) fbText = "ぴったり!";
            }
        }
        if (game.equals("RHYTHM")) {
            String ph = Json.str(d, "phase", "");
            int sig = (int) (Json.l(d, "round", 0) * 100 + Json.l(d, "len", 0));
            if (ph.equals("show") && sig != rhSig) { rhSig = sig; rhShowAt = now() + 900; rhSent = false; }
            if (!ph.equals("show")) rhSig = -1;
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

    private void ring(GuiGraphicsExtractor g, int cx, int cy, int r, int th, int c) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.sqrt(Math.max(0, r * r - dy * dy));
            int ri = r - th, in = Math.abs(dy) < ri ? (int) Math.sqrt(Math.max(0, ri * ri - dy * dy)) : -1;
            if (in < 0) rect(g, cx - dx, cy + dy, dx * 2 + 1, 1, c);
            else { rect(g, cx - dx, cy + dy, dx - in, 1, c); rect(g, cx + in + 1, cy + dy, dx - in, 1, c); }
        }
    }

    private void glow(GuiGraphicsExtractor g, int cx, int cy, int r, int rgb, int alpha) {
        for (int i = 4; i >= 1; i--) disc(g, cx, cy, r + i * 3, al(rgb, alpha * (5 - i) / 14));
    }

    private void line(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int c, int th) {
        int n = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 0; i <= n; i++) rect(g, x1 + (n == 0 ? 0 : (x2 - x1) * i / n), y1 + (n == 0 ? 0 : (y2 - y1) * i / n), th, th, c);
    }

    private void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, double frac, int c) {
        box(g, x, y, w, h, 0xFF0C0D10, LINE);
        int fw = (int) Math.round((w - 2) * Math.max(0, Math.min(1, frac)));
        if (fw > 0) { rect(g, x + 1, y + 1, fw, h - 2, c); rect(g, x + 1, y + 1, fw, Math.max(1, (h - 2) / 3), al(0xFFFFFF, 60)); }
    }

    private void btn(GuiGraphicsExtractor g, String label, int x, int y, int w, int h, int color, boolean enabled, Runnable r) {
        int base = enabled ? color : 0xFF3A3F49;
        rect(g, x, y + 2, w, h, 0xFF08090B);
        rect(g, x, y, w, h, enabled ? mix(base, 0xFF000000, 0.35f) : 0xFF2A2D34);
        rect(g, x + 1, y + 1, w - 2, h - 2, enabled ? mix(base, 0xFF000000, 0.15f) : 0xFF30343B);
        rect(g, x + 1, y + 1, w - 2, 2, enabled ? al(0xFFFFFF, 70) : al(0xFFFFFF, 20));
        rect(g, x, y, 3, h, enabled ? base : 0xFF4A505B);
        center(g, label, x + w / 2, y + (h - 8) / 2 + 1, enabled ? 0xFFFFFFFF : DIM);
        if (enabled) hits.add(new Hit(x, y, x + w, y + h, r));
    }

    /** クリックできる領域だけ登録する(見た目は呼び出し側が描く)。 */
    private void area(int x, int y, int w, int h, Runnable r) { hits.add(new Hit(x, y, x + w, y + h, r)); }

    private List<String> wrap(String s, int w) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (font.width(cur.toString() + ch) > w) { out.add(cur.toString()); cur.setLength(0); }
            cur.append(ch);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private String fit(String s, int w) { return font.width(s) <= w ? s : font.plainSubstrByWidth(s, w - 6) + "…"; }

    private void burst(int x, int y, int n, int rgb, float speed) {
        long t = now();
        for (int i = 0; i < n; i++) {
            P p = new P();
            double a = rnd.nextDouble() * Math.PI * 2, s = speed * (0.35 + rnd.nextDouble() * 0.9);
            p.x = x; p.y = y; p.vx = (float) (Math.cos(a) * s); p.vy = (float) (Math.sin(a) * s - 25); p.born = t; p.life = 700 + rnd.nextInt(600);
            p.color = rnd.nextInt(4) == 0 ? 0xFFFFFF : rgb; p.size = 1 + rnd.nextInt(2);
            parts.add(p);
        }
    }

    private void drawParts(GuiGraphicsExtractor g, float dt) {
        long t = now();
        for (Iterator<P> it = parts.iterator(); it.hasNext(); ) {
            P p = it.next();
            long age = t - p.born;
            if (age > p.life) { it.remove(); continue; }
            p.vy += 140f * dt; p.x += p.vx * dt; p.y += p.vy * dt;
            rect(g, Math.round(p.x), Math.round(p.y), p.size, p.size, al(p.color, 255 - (int) (255L * age / p.life)));
        }
    }

    private static float easeBack(float x) { float c1 = 1.70158f, c3 = c1 + 1; return 1 + c3 * (float) Math.pow(x - 1, 3) + c1 * (float) Math.pow(x - 1, 2); }

    private static String iconOf(String g) {
        switch (g) {
            case "GATE": return "sk_start"; case "SPRINT": return "sk_speed"; case "RHYTHM": return "sk_calm"; case "MASH": return "sk_accel"; case "POSTS": return "sk_lane";
            case "MENU": return "list"; case "EYE": return "search"; case "BLEND": return "bag"; case "GROWTH": return "dna"; default: return "heart";
        }
    }

    private static String[] stepsOf(String g) {
        switch (g) {
            case "GATE": return new String[]{"赤いランプが1つずつ点いていきます", "ランプが全部消えて「GO!」が出た瞬間に、クリック(またはスペース)", "早く押すとフライング。回数ぶんの平均タイムで成績が決まります"};
            case "SPRINT": return new String[]{"スタートを押すと、レーンにランダムな障害物(壁)が出ます", "ダッシュで走って、壁はジャンプで飛び越えます", "ゴールの台を右クリックでタイム確定。ぶつかるほど遅くなります"};
            case "RHYTHM": return new String[]{"4色のパッドが光る順番を見て覚えます", "光り終わったら、同じ順番でクリック(キー1〜4でもOK)", "ラウンドが進むほど長くなります。まちがえるとそこで終わり"};
            case "MASH": return new String[]{"3・2・1・GO! の合図を待ちます", "時間いっぱい、クリックかスペースを連打して馬を進めます", "目標の回数に近いほど高い成績。ライバル2頭と競走です"};
            case "POSTS": return new String[]{"スタートを押すと、2番ポストが光ります", "光っているポストを、順番に右クリックして回ります", "無駄のない道で速く回るほど高い成績。最後のポストでタイム確定"};
            case "MENU": return new String[]{"馬の疲労・やる気・5つの能力のグラフを見ます", "疲労が65以上なら「放牧」、そうでなければ、いちばん低い能力の訓練を選びます", "出題ぶんの正解の割合で成績が決まります"};
            case "EYE": return new String[]{"5頭の馬のチェック表を見比べます", "悪いところ(赤い×)が2つ以上ある馬を、1頭選びます", "当てはまるのはちょうど1頭です"};
            case "BLEND": return new String[]{"棒グラフの金色の目印が、目標の栄養です", "材料の ＋ − ボタンで個数を変えて、棒を目印に合わせます", "ぴったりで満点。ずれるほど減点。「この配合で出す」で確定"};
            case "GROWTH": return new String[]{"馬のようすの手がかり2つを読みます", "成長のタイプ(早熟〜晩成)のカードから、1つ選びます", "カードの曲線は、そのタイプの伸び方です"};
            default: return new String[]{"場面に合った手当てのカードが並びます", "正しい順番に、1枚ずつ選びます", "まちがえるとハートが減って、点数が下がります"};
        }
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
        box(g, 0, 0, PW, PH, BG, YEL2);
        rect(g, 0, 0, PW, 3, YEL);
        for (int i = 0; i < 9; i++) rect(g, 2 + i * 14, 0, 7, 3, 0xFF111111);   // 黄黒のテープ
        header(g, t);
        switch (page) {
            case "play": drawPlay(g, t); break;
            case "result": drawResult(g, t); break;
            default: drawIntro(g, t); break;
        }
        drawParts(g, dt);
        if (!fbText.isEmpty() && t - fbAt < 1100 && page.equals("play")) {
            float k = easeBack(Math.min(1f, (t - fbAt) / 220f));
            bigShadow(g, fbText, PW / 2, 40, 1.4f * Math.max(0.2f, k), al(fbColor, 255 - (int) Math.max(0, (t - fbAt - 800) * 255 / 300)));
        }
        g.pose().popMatrix();
        super.extractRenderState(g);
    }

    private void header(GuiGraphicsExtractor g, long t) {
        rect(g, 0, 3, PW, 26, 0xFF14161A);
        icon(g, iconOf(game), 8, 7, 1.2f, 0xFFC928);
        text(g, Json.str(vm, "label", game), 34, 8, TEXT);
        String sub = page.equals("intro") ? "遊び方" : page.equals("result") ? "結果" : "プレイ中";
        text(g, sub, 34, 18, YEL);
        long left = Json.l(vm, "left", -1), max = Json.l(vm, "max", -1);
        if (left >= 0) {
            String s = "きょうの訓練 あと " + left + " / " + max + "回";
            right(g, s, PW - 70, 13, DIM);
        }
        btn(g, "閉じる", PW - 58, 7, 50, 16, RED, true, this::onClose);
        rect(g, 0, 29, PW, 1, LINE);
    }

    // ------------------------------------------------------------------ 遊び方

    private void drawIntro(GuiGraphicsExtractor g, long t) {
        String[] st = stepsOf(game);
        text(g, "遊び方", 14, 38, YEL);
        rect(g, 14, 48, 40, 1, YEL);
        int y = 56;
        for (int i = 0; i < st.length; i++) {
            disc(g, 24, y + 7, 8, YEL); center(g, String.valueOf(i + 1), 24, y + 3, 0xFF111111);
            List<String> ls = wrap(st[i], 172);
            for (int k = 0; k < ls.size(); k++) text(g, ls.get(k), 40, y + 2 + k * 10, TEXT);
            y += Math.max(24, ls.size() * 10 + 8);
        }
        // 種目ごとのひとこと(サーバーの設定の数字が入る)
        String info = "";
        switch (game) {
            case "GATE": info = "反応を測る回数: " + Json.l(vm, "tries", 3) + "回"; break;
            case "MASH": info = "制限時間: " + Json.l(vm, "sec", 10) + "秒"; break;
            case "SPRINT": info = "障害物: 最大" + Json.l(vm, "hurdles", 0) + "個" + (vm.containsKey("parSec") ? " / Sの目安: " + Json.d(vm, "parSec", 0) + "秒" : ""); break;
            case "POSTS": info = (vm.containsKey("posts") ? "ポスト: " + Json.l(vm, "posts", 4) + "か所 / " : "") + "制限 " + Json.l(vm, "postSec", 90) + "秒 / 強制終了キーで中断"; break;
            case "RHYTHM": info = "ラウンド: " + Json.l(vm, "rounds", 6) + "回(間違えるとそこで終了)"; break;
            default: info = "出題数: " + Json.l(vm, "rounds", 5) + "問" + (Json.l(vm, "qsec", 0) > 0 ? " / 1問 " + Json.l(vm, "qsec", 0) + "秒" : ""); break;
        }
        if (!info.isEmpty()) text(g, info, 14, 152, DIM);
        // 右: 動くデモ
        box(g, 214, 36, 154, 100, PANEL, LINE);
        demo(g, 216, 38, 150, 96, t);
        // 能力値
        int sy = 142;
        box(g, 214, sy, 154, 40, PANEL2, LINE);
        text(g, Json.str(vm, "statLabel", "") + " " + Json.l(vm, "value", 0), 220, sy + 5, TEXT);
        String best = Json.str(vm, "best", "");
        if (!best.isEmpty()) { int bi = Math.max(0, Arrays.asList(GL).indexOf(best)); right(g, "自己ベスト", 340, sy + 5, DIM); box(g, 344, sy + 3, 16, 12, mix(GC[bi], 0xFF000000, 0.4f), GC[bi]); center(g, best, 352, sy + 5, 0xFFFFFFFF); }
        double need = Json.d(vm, "need", 1), exp = Json.d(vm, "exp", 0);
        bar(g, 220, sy + 20, 142, 8, need <= 0 ? 0 : exp / need, YEL);
        text(g, "次の+1まで " + exp + " / " + need, 220, sy + 30, DIM);
        // 下の帯
        rect(g, 0, 190, PW, 1, LINE);
        boolean can = Json.b(vm, "can", false);
        String why = Json.str(vm, "err", "").isEmpty() ? Json.str(vm, "why", "") : Json.str(vm, "err", "");
        text(g, "利用料 " + com.keiba.core.Money.fmt(Json.l(vm, "fee", 0)), 14, 198, DIM);
        if (!why.isEmpty()) text(g, fit(why, 250), 14, 211, RED);
        else if (!Json.str(vm, "howto", "").isEmpty() && game.equals("SPRINT")) text(g, "走り終えたら、ゴールの台を右クリック", 14, 211, DIM);
        String go = game.equals("SPRINT") || game.equals("POSTS") ? "スタート!" : "はじめる";
        int pulse = (int) (40 * (0.5 + 0.5 * Math.sin(t / 220.0)));
        btn(g, go, PW - 150, 197, 136, 28, can ? mix(YEL, 0xFFFFFFFF, pulse / 255f) : YEL, can, () -> ClientActions.send("train.start", "game", game));
    }

    private void demo(GuiGraphicsExtractor g, int x, int y, int w, int h, long t) {
        double s = t / 1000.0;
        switch (game) {
            case "GATE": {
                double ph = s % 4.0;
                for (int i = 0; i < 4; i++) {
                    int cx = x + 25 + i * 33, cy = y + 34;
                    boolean on = ph < 2.6 && ph > 0.4 + i * 0.45;
                    disc(g, cx, cy, 12, 0xFF08090B);
                    if (on) { glow(g, cx, cy, 10, 0xE5484D, 90); disc(g, cx, cy, 10, RED); disc(g, cx - 3, cy - 3, 3, al(0xFFFFFF, 140)); }
                    else disc(g, cx, cy, 10, 0xFF2A2025);
                }
                if (ph >= 2.6 && ph < 3.7) { bigShadow(g, "GO!", x + w / 2, y + 58, 2f, GREEN); center(g, "← 今! クリック", x + w / 2, y + 82, YEL); }
                else center(g, ph < 2.6 ? "ランプを見る…" : "", x + w / 2, y + 66, DIM);
                break;
            }
            case "SPRINT": {
                int gy = y + 70;
                rect(g, x + 4, gy, w - 8, 3, 0xFF4A505B);
                int[] hx = {x + 48, x + 82, x + 116};
                for (int hxx : hx) { rect(g, hxx, gy - 14, 8, 14, ORANGE); rect(g, hxx, gy - 14, 8, 3, 0xFFFFFFFF); }
                double rx = x + 8 + ((s % 3.2) / 3.2) * (w - 30);
                double jy = 0;
                for (int hxx : hx) { double d = rx - hxx; if (Math.abs(d) < 16) jy = Math.max(jy, (1 - (d / 16) * (d / 16)) * 24); }
                icon(g, "horse", (int) rx, gy - 18 - (int) jy, 1f, 0xFFD84A);
                rect(g, x + w - 12, gy - 24, 3, 24, GREEN); rect(g, x + w - 12, gy - 24, 10, 6, GREEN);
                center(g, "ジャンプで越える!", x + w / 2, y + 84, DIM);
                break;
            }
            case "RHYTHM": {
                int[] order = {0, 2, 1, 3};
                int idx = (int) ((s % 4.0) / 0.8);
                boolean lit = (s % 0.8) < 0.5 && idx < 4;
                for (int i = 0; i < 4; i++) {
                    int px = x + 12 + i * 34;
                    boolean on = lit && order[idx] == i;
                    rect(g, px, y + 22, 28, 28, on ? PAD[i] : mix(PAD[i], 0xFF000000, 0.65f));
                    if (on) glow(g, px + 14, y + 36, 8, PAD[i] & 0xFFFFFF, 70);
                }
                center(g, (s % 4.0) < 3.2 ? "光る順番を覚える" : "同じ順にクリック!", x + w / 2, y + 66, TEXT);
                for (int i = 0; i < 4; i++) rect(g, x + w / 2 - 22 + i * 12, y + 80, 8, 6, i <= idx ? YEL : 0xFF3A3F49);
                break;
            }
            case "MASH": {
                for (int l = 0; l < 3; l++) {
                    int ly = y + 14 + l * 26;
                    rect(g, x + 4, ly + 20, w - 8, 1, 0xFF3A3F49);
                    double p = l == 1 ? (s % 2.5) / 2.5 : ((s % 2.5) / 2.5) * (l == 0 ? 0.8 : 0.62);
                    icon(g, "horse", x + 6 + (int) (p * (w - 36)), ly + 3, 0.9f, l == 1 ? 0xFFD84A : 0x8A94A0);
                }
                rect(g, x + w - 10, y + 10, 2, 80, GREEN);
                center(g, "連打 ×" + (int) ((s % 2.5) * 22), x + w / 2, y + 88, YEL);
                break;
            }
            case "POSTS": {
                int[][] pts = {{22, 70}, {52, 24}, {96, 62}, {128, 22}};
                for (int i = 0; i < 3; i++) line(g, x + pts[i][0], y + pts[i][1], x + pts[i + 1][0], y + pts[i + 1][1], 0xFF4A505B, 1);
                int cur = (int) ((s % 4.0));
                for (int i = 0; i < 4; i++) {
                    boolean nx = i == Math.min(3, cur + 1), done = i <= cur;
                    if (nx) glow(g, x + pts[i][0], y + pts[i][1], 6, 0xFFC928, 80);
                    disc(g, x + pts[i][0], y + pts[i][1], 8, done ? GREEN : nx ? YEL : 0xFF3A3F49);
                    center(g, String.valueOf(i + 1), x + pts[i][0], y + pts[i][1] - 4, 0xFF111111);
                }
                center(g, "光るポストを順に", x + w / 2, y + 86, DIM);
                break;
            }
            case "MENU": {
                bar(g, x + 10, y + 12, 50, 8, 0.75, RED); text(g, "疲労", x + 10, y + 2, DIM);
                int[] v = {70, 55, 22, 64, 48};
                for (int i = 0; i < 5; i++) { boolean low = i == 2; bar(g, x + 10, y + 32 + i * 11, 80 + (low ? 0 : 0), 7, v[i] / 100.0, low ? mix(ORANGE, 0xFFFFFFFF, (float) (0.5 + 0.5 * Math.sin(s * 5)) * 0.5f) : BLUE); }
                box(g, x + 100, y + 48, 44, 18, mix(GREEN, 0xFF000000, 0.4f), GREEN); center(g, "訓練", x + 122, y + 53, TEXT);
                break;
            }
            case "EYE": {
                for (int c = 0; c < 3; c++) {
                    int cx = x + 8 + c * 47; boolean sel = c == 1;
                    box(g, cx, y + 10, 42, 70, PANEL2, sel && ((int) (s * 3) % 2 == 0) ? YEL : LINE);
                    for (int r = 0; r < 4; r++) { boolean bad = sel ? r < 2 : r == 0 && c == 0; rect(g, cx + 6, y + 18 + r * 14, 28, 8, bad ? RED : mix(GREEN, 0xFF000000, 0.3f)); }
                }
                center(g, "×が2つ以上の馬!", x + w / 2, y + 86, DIM);
                break;
            }
            case "BLEND": {
                for (int i = 0; i < 3; i++) {
                    double f = Math.min(1, (s % 3.0) / 1.6) * (0.4 + 0.2 * i);
                    bar(g, x + 12, y + 18 + i * 22, 110, 10, f, i == 0 ? ORANGE : i == 1 ? GREEN : BLUE);
                    rect(g, x + 12 + (int) (110 * (0.4 + 0.2 * i)), y + 14 + i * 22, 2, 18, YEL);
                }
                center(g, "金の目印に合わせる", x + w / 2, y + 86, DIM);
                break;
            }
            case "GROWTH": {
                int n = (int) (((s % 3.0) / 2.4) * 120);
                for (int i = 0; i < Math.min(120, n); i++) {
                    double u = i / 120.0, yy = 1 / (1 + Math.exp(-9 * (u - 0.35)));
                    rect(g, x + 14 + i, y + 76 - (int) (yy * 56), 2, 2, YEL);
                }
                center(g, "早熟 ←  → 晩成", x + w / 2, y + 86, DIM);
                break;
            }
            default: {
                String[] ch = {"歩かせる", "冷やす", "巻く"};
                for (int i = 0; i < 3; i++) {
                    boolean done = (s % 3.6) > i * 1.0 + 0.5;
                    box(g, x + 10, y + 10 + i * 26, 130, 20, done ? mix(GREEN, 0xFF000000, 0.55f) : PANEL2, done ? GREEN : LINE);
                    text(g, (done ? "✔ " : (i + 1) + ". ") + ch[i], x + 16, y + 16 + i * 26, TEXT);
                }
                break;
            }
        }
    }

    // ------------------------------------------------------------------ プレイ

    /** 1問の制限時間(サーバーの設定)。バーが減り、0になったら時間切れを報告する。 */
    private void timeBar(GuiGraphicsExtractor g, long t) {
        long lim = Json.l(data(), "sec", 0);
        if (lim <= 0 || game.equals("RHYTHM") || game.equals("GATE") || game.equals("MASH")) return;
        long el = Math.max(0, t - qT0), tot = lim * 1000L;
        double frac = Math.max(0, 1.0 - el / (double) tot);
        rect(g, 0, 30, PW, 3, 0xFF0C0D10);
        rect(g, 0, 30, (int) (PW * frac), 3, frac > 0.5 ? GREEN : frac > 0.25 ? ORANGE : RED);
        right(g, String.format("%.0f", Math.ceil(Math.max(0, (tot - el) / 1000.0))) + "秒", PW - 8, 36, frac > 0.25 ? DIM : RED);
        if (el >= tot && !qTimeoutSent && fbText.isEmpty()) { qTimeoutSent = true; ClientActions.send("train.in", "game", game, "arg", "timeout"); }
        else if (el >= tot && !qTimeoutSent && t - fbAt > 900) { qTimeoutSent = true; ClientActions.send("train.in", "game", game, "arg", "timeout"); }
    }

    private void drawPlay(GuiGraphicsExtractor g, long t) {
        timeBar(g, t);
        switch (game) {
            case "GATE": playGate(g, t); break;
            case "MASH": playMash(g, t); break;
            case "RHYTHM": playRhythm(g, t); break;
            case "MENU": playMenu(g, t); break;
            case "EYE": playEye(g, t); break;
            case "BLEND": playBlend(g, t); break;
            case "GROWTH": playGrowth(g, t); break;
            case "CARE": playCare(g, t); break;
            default: center(g, "この種目は、世界で行います", PW / 2, 100, DIM); break;
        }
    }

    private void progressStrip(GuiGraphicsExtractor g, int q, int rounds, String label) {
        text(g, label, 14, 36, DIM);
        for (int i = 0; i < rounds; i++) {
            int x = 70 + i * 14;
            if (x > PW - 80) break;
            disc(g, x, 40, 4, i + 1 < q ? GREEN : i + 1 == q ? YEL : 0xFF3A3F49);
        }
    }

    private void quit(GuiGraphicsExtractor g, boolean session) {
        btn(g, "やめる(Esc)", 12, 211, 70, 18, 0xFF5A5F6B, true, () -> { ClientActions.send(session ? "train.abort" : "train.close", "game", game); onClose(); });
    }

    // ---- ゲート反応

    private void gateBegin() { gState = 0; gT0 = now() + 800; }

    private void gateReact() {
        long t = now();
        if (!page.equals("play") || !game.equals("GATE") || gTry >= gTries) return;
        if (gState == 0) { if (t < gT0) return; gMs[gTry] = 0; gState = 3; gShowAt = t; gTimedOut = false; }
        else if (gState == 1) { gMs[gTry] = Math.max(1, t - gGoAt); gState = 2; gShowAt = t; burst(PW / 2, 100, 16, GREEN, 70); }
    }

    private void playGate(GuiGraphicsExtractor g, long t) {
        progressStrip(g, Math.min(gTry + 1, gTries), gTries, "ゲート");
        if (gTry < gTries) {
            long delay = gTry < gDelay.length ? gDelay[gTry] : 2000;
            if (gState == 0 && t >= gT0 + delay) { gState = 1; gGoAt = t; }
            if (gState == 1 && t - gGoAt > 3000) { gMs[gTry] = 0; gState = 3; gShowAt = t; gTimedOut = true; }
            if ((gState == 2 || gState == 3) && t - gShowAt > 1500) {
                gTry++;
                if (gTry < gTries) gateBegin(); else gState = 4;   // 全部終わった(以降、gMs[gTry] を読まない)
            }
        }
        if (gTry >= gTries && !gSent) {
            gSent = true;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < gTries; i++) { if (i > 0) sb.append(','); sb.append(gMs[i]); }
            ClientActions.send("train.gate", "game", "GATE", "ms", sb.toString());
        }
        // ゲートの絵
        boolean go = gState == 1, fly = gState == 3;
        rect(g, 14, 48, PW - 28, 118, go ? mix(0xFF0C1A12, GREEN, 0.25f) : fly ? mix(0xFF1A0C0C, RED, 0.25f) : 0xFF0C0D10);
        rect(g, 14, 48, PW - 28, 1, LINE); rect(g, 14, 165, PW - 28, 1, LINE);
        for (int i = 0; i < 8; i++) rect(g, 14 + i * 46, 160, 24, 5, i % 2 == 0 ? YEL : 0xFF111111);
        rect(g, 40, 60, PW - 80, 58, 0xFF1D1F25); rect(g, 40, 60, PW - 80, 3, YEL2);
        long delayNow = gTry < gTries && gTry < gDelay.length ? gDelay[gTry] : 1;
        for (int i = 0; i < 4; i++) {
            int cx = 95 + i * 63, cy = 90;
            disc(g, cx, cy, 20, 0xFF08090B);
            boolean on = gState == 0 && t >= gT0 && t >= gT0 + delayNow * (i + 1) / 5 && gTry < gTries;
            if (on) { glow(g, cx, cy, 17, 0xE5484D, 100); disc(g, cx, cy, 17, RED); disc(g, cx - 5, cy - 5, 5, al(0xFFFFFF, 150)); }
            else disc(g, cx, cy, 17, fly ? 0xFF3A1A1A : 0xFF2A2025);
        }
        if (gState == 0) center(g, t < gT0 ? "READY…" : "ランプが消えたら!", PW / 2, 130, t < gT0 ? DIM : TEXT);
        else if (go) { float k = 1f + 0.12f * (float) Math.sin((t - gGoAt) / 60.0); bigShadow(g, "GO!", PW / 2, 124, 2.4f * k, GREEN); center(g, "クリック / スペース", PW / 2, 150, YEL); }
        else if (gState == 2 && gTry < gTries) { long ms = gMs[gTry]; double gsv = Json.d(vm, "gs", 300); int gi = ms <= gsv ? 4 : ms <= Json.d(vm, "ga", gsv + 80) ? 3 : ms <= Json.d(vm, "gb", gsv + 200) ? 2 : ms <= Json.d(vm, "gc", gsv + 450) ? 1 : 0; bigShadow(g, ms + " ms", PW / 2, 124, 2f, GC[gi]); }
        else if (fly) bigShadow(g, gTimedOut ? "反応なし…" : "フライング!", PW / 2, 124, 2f, RED);
        // 記録
        int bx = 14;
        for (int i = 0; i < gTries; i++) {
            boolean doneT = i < gTry || (i == gTry && (gState == 2 || gState == 3));
            box(g, bx, 172, 70, 22, PANEL2, doneT ? YEL2 : LINE);
            text(g, (i + 1) + "回目", bx + 6, 178, DIM);
            if (doneT) right(g, gMs[i] <= 0 ? "ミス" : gMs[i] + "ms", bx + 66, 178, gMs[i] <= 0 ? RED : GREEN);
            bx += 76;
        }
        if (gTry >= gTries) center(g, "集計中…", PW / 2 + 60, 178, DIM);
        center(g, "画面のどこでも クリック / スペース で反応", PW / 2, 200, DIM);
        quit(g, false);
    }

    // ---- 追い比べ

    private void mashBump() {
        long t = now();
        if (!page.equals("play") || !game.equals("MASH") || mState != 1) return;
        mCount++; mPulseAt = t;
        burst(PW / 2, 188, 3, YEL, 60);
    }

    private void playMash(GuiGraphicsExtractor g, long t) {
        long el = t - mT0;
        if (mState == 0 && el >= 3000) { mState = 1; mRun0 = t; }
        long run = t - mRun0;
        if (mState == 1 && run >= mSec * 1000L) mState = 2;
        if (mState == 2 && !mSent) { mSent = true; ClientActions.send("train.mash", "game", "MASH", "count", mCount); }
        double timeFrac = mState == 0 ? 0 : mState == 2 ? 1 : Math.min(1, run / (mSec * 1000.0));
        text(g, "のこり", 14, 36, DIM);
        bar(g, 50, 35, 250, 9, 1 - timeFrac, mState == 1 && timeFrac > 0.8 ? RED : YEL);
        right(g, mState == 0 ? mSec + "秒" : String.format("%.1f秒", Math.max(0, mSec - run / 1000.0)), PW - 14, 36, TEXT);
        // コース
        double p = Math.min(1.0, mCount / mGoal);
        int tx = 18, tw = PW - 36;
        for (int l = 0; l < 3; l++) {
            int ly = 52 + l * 30;
            rect(g, tx, ly, tw, 26, l == 1 ? 0xFF1B2A1F : 0xFF16191E);
            rect(g, tx, ly + 25, tw, 1, LINE);
            double fr = l == 1 ? p : Math.min(1, (mState == 0 ? 0 : Math.min(1, run / (mSec * 1000.0))) * (l == 0 ? 0.82 : 0.6) + 0.015 * Math.sin(t / 130.0 + l));
            if (mState == 0) fr = 0;
            int hx = tx + 4 + (int) (fr * (tw - 34));
            int bounce = mState == 1 ? (int) (2 * Math.sin(t / 70.0 + l)) : 0;
            icon(g, "horse", hx, ly + 3 + bounce, 1.1f, l == 1 ? 0xFFD84A : l == 0 ? 0x8AA0FF : 0xFF8A8A);
            if (l == 1) text(g, "あなた", tx + 4, ly + 2, YEL);
        }
        rect(g, tx + tw - 4, 52, 3, 88, GREEN);
        for (int i = 0; i < 6; i++) rect(g, tx + tw - 4, 52 + i * 15, 3, 7, 0xFFFFFFFF);
        // 目安の段階
        int by = 148;
        double tA = Json.d(vm, "pA", 85) / 100.0, tB = Json.d(vm, "pB", 65) / 100.0, tC = Json.d(vm, "pC", 45) / 100.0;
        bar(g, 14, by, PW - 28, 10, p, p >= 1 ? GC[4] : p >= tA ? GC[3] : p >= tB ? GC[2] : p >= tC ? GC[1] : GC[0]);
        double[] th = {tC, tB, tA, 1.0};
        for (int i = 0; i < 4; i++) {
            int mx = 14 + 1 + (int) ((PW - 30) * th[i]);
            rect(g, mx - 1, by - 2, 2, 14, 0xFFFFFFFF);
            center(g, GL[i + 1], Math.min(PW - 20, mx - 5), by + 13, GC[i + 1]);
        }
        // 連打ボタン
        int cx = PW / 2, cy = 196;
        long since = t - mPulseAt;
        float pulse = since < 120 ? 1f + 0.18f * (1 - since / 120f) : 1f;
        if (mState == 1) {
            glow(g, cx, cy, (int) (22 * pulse), 0xFFC928, 90);
            disc(g, cx, cy, (int) (24 * pulse), mix(YEL, 0xFFFFFFFF, since < 80 ? 0.5f : 0f));
            center(g, "追え!", cx, cy - 4, 0xFF111111);
            right(g, "×" + mCount, cx - 36, cy - 4, TEXT);
            text(g, mCount + " / " + (int) mGoal, cx + 36, cy - 4, DIM);
            if (run < 700) bigShadow(g, "GO!", cx, 100, 3f, al(GREEN, 255 - (int) (run * 255 / 700)));
        } else if (mState == 0) {
            int n = 3 - (int) Math.max(0, Math.min(2, el / 1000));
            float k = 1f + 0.35f * (1 - (Math.max(0, el) % 1000) / 1000f);
            bigShadow(g, String.valueOf(n), cx, 178, 3f * k, YEL);
        } else center(g, "集計中…", cx, 190, DIM);
        center(g, "クリック / スペース を連打!", PW / 2, 218, DIM);
        quit(g, false);
    }

    // ---- リズム騎乗

    private long rhStep() { return Math.max(150, Json.l(data(), "stepMs", 700)); }
    private long rhLit() { return Math.max(80, Json.l(data(), "litMs", 460)); }

    private void playRhythm(GuiGraphicsExtractor g, long t) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        String phase = Json.str(d, "phase", "show");
        int len = (int) Json.l(d, "len", 3), pos = (int) Json.l(d, "pos", 0);
        List<Object> seq = Json.list(d, "seq");
        long rounds = Json.l(d, "rounds", 5), round = Json.l(d, "round", 1), cleared = Json.l(d, "cleared", 0);
        text(g, "ラウンド", 14, 36, DIM);
        for (int i = 0; i < rounds; i++) { int x = 62 + i * 16; if (x > PW - 200) break; disc(g, x, 40, 5, i < cleared ? YEL : i + 1 == round ? mix(YEL, 0xFF000000, 0.5f) : 0xFF3A3F49); }
        // いま光らせるパッド
        int lit = -1;
        boolean showing = phase.equals("show");
        if (showing && t >= rhShowAt) {
            long e = t - rhShowAt;
            int idx = (int) (e / rhStep());
            if (idx < seq.size() && e % rhStep() < rhLit()) lit = ((Number) seq.get(idx)).intValue();
            if (idx >= seq.size() && e > seq.size() * rhStep() + 300 && !rhSent) { rhSent = true; ClientActions.send("train.in", "game", "RHYTHM", "arg", "ok"); }
        }
        String banner = showing ? (t < rhShowAt ? "よーい…" : "よく見て!") : phase.equals("input") ? "あなたの番!" : "";
        bigShadow(g, banner, PW / 2, 52, 1.2f, showing ? TEXT : YEL);
        // パッド
        boolean shake = t - rhMissAt < 350;
        for (int i = 0; i < 4; i++) {
            int px = 24 + i * 85, py = 82 + (shake ? (int) (3 * Math.sin(t / 25.0)) : 0), pw = 76, ph = 66;
            boolean pressed = i == rhPress && t - rhPressAt < 220;
            boolean on = lit == i || pressed;
            int c = PAD[i];
            rect(g, px, py + 4, pw, ph, 0xFF08090B);
            rect(g, px, py, pw, ph, on ? c : mix(c, 0xFF000000, 0.7f));
            rect(g, px + 3, py + 3, pw - 6, ph - 6, on ? mix(c, 0xFFFFFFFF, 0.25f) : mix(c, 0xFF000000, 0.55f));
            if (on) glow(g, px + pw / 2, py + ph / 2, 24, c & 0xFFFFFF, 80);
            center(g, PADN[i], px + pw / 2, py + 20, on ? 0xFF111111 : al(0xFFFFFF, 90));
            center(g, "[" + (i + 1) + "]", px + pw / 2, py + 40, on ? 0xFF111111 : al(0xFFFFFF, 70));
            if (phase.equals("input")) { final int pad = i; area(px, py, pw, ph, () -> rhPad(pad)); }
        }
        // 進み具合
        int total = len, bx = PW / 2 - total * 8;
        for (int i = 0; i < total; i++) {
            boolean doneD = phase.equals("input") && i < pos;
            disc(g, bx + i * 16 + 8, 168, 4, doneD ? GREEN : showing && lit >= 0 && t >= rhShowAt && (int) ((t - rhShowAt) / rhStep()) == i ? YEL : 0xFF3A3F49);
        }
        center(g, showing ? "光る順番を覚えましょう(" + len + "つ)" : "同じ順番に押す(" + Math.min(len, pos + 1) + "つめ)", PW / 2, 180, DIM);
        center(g, "キー 1 2 3 4 でも押せます", PW / 2, 196, DIM);
        quit(g, true);
    }

    private void rhPad(int pad) {
        if (!page.equals("play") || !game.equals("RHYTHM")) return;
        if (!"input".equals(Json.str(data(), "phase", ""))) return;
        rhPress = pad; rhPressAt = now();
        ClientActions.send("train.in", "game", "RHYTHM", "arg", String.valueOf(pad));
    }

    // ---- 問題系の共通部品

    private void choose(String arg) {
        pickAt = now();
        ClientActions.send("train.in", "game", game, "arg", arg);
    }

    private void cardBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int accent, boolean fbMark) {
        box(g, x, y, w, h, PANEL2, fbMark ? accent : LINE);
        rect(g, x, y, w, 2, accent);
    }

    private void resultMark(GuiGraphicsExtractor g, int x, int y, int w, int idx, long t) {
        // 直前の答えの印(正解の札に金のふち、えらんだ札にバツ)。短い時間だけ出す
        if (t - fbAt > 900 || fbText.isEmpty()) return;
        if (idx == fbAnswer) rect(g, x, y, w, 2, GREEN);
    }

    // ---- 調教メニュー判断

    private void playMenu(GuiGraphicsExtractor g, long t) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        progressStrip(g, (int) Json.l(d, "q", 1), (int) Json.l(d, "rounds", 5), "問題");
        long fat = Json.l(d, "fatigue", 0), mood = Json.l(d, "mood", 0);
        List<Object> names = Json.list(d, "names"), sts = Json.list(d, "stats");
        // 左: 馬の状態
        box(g, 14, 50, 150, 150, PANEL, LINE);
        icon(g, "horse", 20, 56, 1.6f, 0xFFD84A);
        text(g, "疲労", 56, 58, DIM);
        bar(g, 56, 68, 100, 10, fat / 100.0, fat >= 65 ? RED : fat >= 40 ? ORANGE : GREEN);
        rect(g, 56 + 1 + (int) (98 * 0.65), 65, 2, 16, YEL);
        text(g, String.valueOf(fat), 56, 82, fat >= 65 ? RED : TEXT);
        text(g, "やる気", 100, 82, DIM);
        for (int i = 0; i < 5; i++) disc(g, 134 + i * 7, 86, 2, (i - 2) <= mood ? YEL : 0xFF3A3F49);
        int minV = 999, minI = 0;
        for (int i = 0; i < sts.size(); i++) { int v = ((Number) sts.get(i)).intValue(); if (v < minV) { minV = v; minI = i; } }
        for (int i = 0; i < sts.size(); i++) {
            int v = ((Number) sts.get(i)).intValue();
            text(g, String.valueOf(names.get(i)), 22, 106 + i * 18, DIM);
            bar(g, 72, 105 + i * 18, 84, 9, v / 100.0, i == minI ? ORANGE : BLUE);
            right(g, String.valueOf(v), 160, 106 + i * 18, TEXT);
        }
        // 右: えらぶ
        text(g, "どうする?", 178, 50, YEL);
        String[] lab = new String[6];
        for (int i = 0; i < 5; i++) lab[i] = names.get(i) + "訓練";
        lab[5] = "放牧(休ませる)";
        int[] cc = {RED, ORANGE, YEL, BLUE, GREEN, PURPLE};
        for (int i = 0; i < 6; i++) {
            int cx = 178 + (i % 2) * 96, cy = 64 + (i / 2) * 44;
            cardBox(g, cx, cy, 92, 38, cc[i], false);
            icon(g, i == 5 ? "heart" : "sk_speed", cx + 6, cy + 10, 1.1f, cc[i] & 0xFFFFFF);
            text(g, fit(lab[i], 64), cx + 28, cy + 15, TEXT);
            resultMark(g, cx, cy, 92, i, t);
            final int arg = i; area(cx, cy, 92, 38, () -> choose(String.valueOf(arg)));
        }
        center(g, "ルール: 疲労65以上は放牧 / それ以外は、いちばん低い能力を鍛える", PW / 2, 206, DIM);
        quit(g, true);
    }

    // ---- 馬体チェック

    private void playEye(GuiGraphicsExtractor g, long t) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        progressStrip(g, (int) Json.l(d, "q", 1), (int) Json.l(d, "rounds", 5), "問題");
        List<Object> items = Json.list(d, "items"), bad = Json.list(d, "bad");
        text(g, "悪いところが2つ以上ある馬を選ぼう", 14, 50, YEL);
        int lx = 14, cw = 62, cx0 = 70;
        for (int r = 0; r < items.size(); r++) {
            @SuppressWarnings("unchecked") Map<String, Object> it = (Map<String, Object>) items.get(r);
            text(g, Json.str(it, "name", ""), lx, 96 + r * 18 + 4, DIM);
        }
        for (int h = 0; h < bad.size(); h++) {
            int x = cx0 + h * (cw + 4);
            @SuppressWarnings("unchecked") List<Object> row = (List<Object>) bad.get(h);
            boolean hot = t - fbAt < 900 && h == fbAnswer;
            box(g, x, 62, cw, 124, PANEL, hot ? GREEN : LINE);
            rect(g, x, 62, cw, 14, PANEL2);
            center(g, "馬" + (char) ('A' + h), x + cw / 2, 66, YEL);
            icon(g, "horse", x + cw / 2 - 9, 78, 1f, 0xFFD84A);
            for (int r = 0; r < items.size(); r++) {
                @SuppressWarnings("unchecked") Map<String, Object> it = (Map<String, Object>) items.get(r);
                boolean b = ((Number) row.get(r)).intValue() == 1;
                String st = Json.str(it, b ? "bad" : "good", "");
                int ry = 96 + r * 18;
                rect(g, x + 4, ry, cw - 8, 15, b ? mix(RED, 0xFF000000, 0.65f) : mix(GREEN, 0xFF000000, 0.8f));
                rect(g, x + 4, ry, 2, 15, b ? RED : GREEN);
                text(g, fit(st, cw - 14), x + 9, ry + 4, b ? 0xFFFFB3B3 : 0xFFB8F0D4);
            }
            final int arg = h; area(x, 62, cw, 124, () -> choose(String.valueOf(arg)));
        }
        center(g, "馬のカードをクリックして選ぶ", PW / 2, 196, DIM);
        quit(g, true);
    }

    // ---- 飼葉ブレンド

    private void playBlend(GuiGraphicsExtractor g, long t) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        progressStrip(g, (int) Json.l(d, "q", 1), (int) Json.l(d, "rounds", 3), "配合");
        List<Object> ing = Json.list(d, "ing"), nut = Json.list(d, "nut"), cnt = Json.list(d, "cnt"), tgt = Json.list(d, "target"), nowL = Json.list(d, "now"), vv = Json.list(d, "v");
        int scale = 18;
        text(g, "栄養(金の目印が目標)", 14, 50, YEL);
        int[] nc = {ORANGE, GREEN, BLUE};
        for (int k = 0; k < 3; k++) {
            int y = 64 + k * 22;
            int tv = ((Number) tgt.get(k)).intValue(), cv = ((Number) nowL.get(k)).intValue();
            text(g, String.valueOf(nut.get(k)), 14, y + 2, DIM);
            int bx = 80, bw = 190;
            bar(g, bx, y, bw, 12, Math.min(1.0, cv / (double) scale), cv == tv ? GREEN : cv > tv ? RED : nc[k]);
            int mx = bx + 1 + (int) ((bw - 2) * Math.min(1.0, tv / (double) scale));
            rect(g, mx - 1, y - 3, 3, 18, YEL);
            right(g, cv + " / " + tv, bx + bw + 52, y + 2, cv == tv ? GREEN : TEXT);
        }
        // 材料
        for (int i = 0; i < 3; i++) {
            int x = 14 + i * 120, y = 134, c = ((Number) cnt.get(i)).intValue();
            @SuppressWarnings("unchecked") List<Object> vr = (List<Object>) vv.get(i);
            cardBox(g, x, y, 114, 64, nc[i], false);
            text(g, String.valueOf(ing.get(i)), x + 8, y + 7, TEXT);
            StringBuilder sb = new StringBuilder();
            String[] ab = {"エ", "た", "ミ"};
            for (int k = 0; k < 3; k++) sb.append(ab[k]).append('+').append(((Number) vr.get(k)).intValue()).append(' ');
            text(g, sb.toString(), x + 8, y + 19, DIM);
            for (int s = 0; s < 6; s++) { int sx = x + 8 + s * 15; box(g, sx, y + 32, 12, 12, s < c ? mix(nc[i], 0xFF000000, 0.2f) : 0xFF0C0D10, s < c ? nc[i] : LINE); }
            final int ii = i;
            btn(g, "−", x + 6, y + 47, 48, 14, 0xFF5A5F6B, c > 0, () -> choose("-" + ii));
            btn(g, "＋", x + 60, y + 47, 48, 14, GREEN, c < 6, () -> choose("+" + ii));
        }
        btn(g, "この配合で出す", PW - 120, 200, 108, 26, YEL, true, () -> choose("go"));
        quit(g, true);
        text(g, "エ=エネルギー た=たんぱく質 ミ=ミネラル", 76, 214, DIM);
    }

    // ---- 成長の見極め

    private void playGrowth(GuiGraphicsExtractor g, long t) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        progressStrip(g, (int) Json.l(d, "q", 1), (int) Json.l(d, "rounds", 5), "問題");
        List<Object> clues = Json.list(d, "clues"), names = Json.list(d, "names");
        text(g, "この馬のようす", 14, 50, YEL);
        for (int i = 0; i < clues.size(); i++) {
            int x = 14 + i * 178;
            box(g, x, 62, 172, 44, 0xFF2A2618, YEL2);
            disc(g, x + 8, 64, 3, RED);
            List<String> ls = wrap(String.valueOf(clues.get(i)), 156);
            for (int k = 0; k < ls.size() && k < 3; k++) text(g, ls.get(k), x + 8, 70 + k * 10, 0xFFF3E6B3);
        }
        text(g, "成長のタイプは?", 14, 114, YEL);
        for (int i = 0; i < 5; i++) {
            int x = 14 + i * 73, y = 126, w = 69, h = 66;
            boolean hot = t - fbAt < 900 && i == fbAnswer;
            box(g, x, y, w, h, PANEL2, hot ? GREEN : LINE);
            rect(g, x, y, w, 2, mix(BLUE, ORANGE, i / 4f));
            // 成長曲線: タイプごとに山の来る時期が違う
            double mid = 0.22 + 0.14 * i;
            for (int px = 0; px < 57; px++) {
                double u = px / 56.0, yy = 1 / (1 + Math.exp(-10 * (u - mid)));
                int py = y + 46 - (int) (yy * 30);
                rect(g, x + 6 + px, py, 1, 2, i == fbPick && t - fbAt < 900 ? RED : YEL);
            }
            rect(g, x + 6, y + 48, 57, 1, 0xFF4A505B);
            center(g, String.valueOf(names.get(i)), x + w / 2, y + 52, TEXT);
            final int arg = i; area(x, y, w, h, () -> choose(String.valueOf(arg)));
        }
        center(g, "← 早く伸びる                     ゆっくり伸びる →", PW / 2, 198, DIM);
        quit(g, true);
    }

    // ---- ケアの手順

    private void playCare(GuiGraphicsExtractor g, long t) {
        Map<String, Object> d = data();
        if (d.isEmpty()) return;
        progressStrip(g, (int) Json.l(d, "q", 1), (int) Json.l(d, "rounds", 2), "場面");
        long mistakes = Json.l(d, "mistakes", 0), next = Json.l(d, "next", 0), total = Json.l(d, "total", 4);
        text(g, Json.str(d, "scene", ""), 14, 50, YEL);
        for (int i = 0; i < 4; i++) disc(g, PW - 24 - i * 14, 54, 5, i < 4 - mistakes ? RED : 0xFF3A3F49);
        right(g, "ミスできる数", PW - 70, 51, DIM);
        // 手順のレール(済みの手順がはまっていく)
        List<Object> doneS = Json.list(d, "doneSteps");
        total = Math.max(1, Math.min(8, total));
        int sw = (PW - 28 - (int) (total - 1) * 6) / (int) total;
        for (int i = 0; i < total; i++) {
            int x = 14 + i * (sw + 6);
            boolean ok = i < doneS.size();
            box(g, x, 66, sw, 28, ok ? mix(GREEN, 0xFF000000, 0.55f) : 0xFF0C0D10, ok ? GREEN : i == next ? YEL : LINE);
            center(g, ok ? "✔ " + fit(String.valueOf(doneS.get(i)), sw - 18) : String.valueOf(i + 1), x + sw / 2, 76, ok ? TEXT : DIM);
        }
        text(g, "つぎの手順を選ぼう", 14, 102, YEL);
        List<Object> cards = Json.list(d, "cards");
        int n = 0;
        for (Object o : cards) {
            @SuppressWarnings("unchecked") Map<String, Object> c = (Map<String, Object>) o;
            if (Json.b(c, "taken", false)) continue;
            int x = 14 + (n % 2) * 180, y = 116 + (n / 2) * 30;
            int id = (int) Json.l(c, "id", 0);
            boolean wrong = t - fbAt < 450 && id == fbPick && "ng".equals(Json.str(d, "ev", ""));
            int off = wrong ? (int) (3 * Math.sin(t / 25.0)) : 0;
            box(g, x + off, y, 172, 24, wrong ? mix(RED, 0xFF000000, 0.5f) : PANEL2, wrong ? RED : LINE);
            rect(g, x + off, y, 3, 24, wrong ? RED : YEL);
            text(g, fit(Json.str(c, "label", ""), 160), x + 10 + off, y + 8, TEXT);
            final int arg = id; area(x, y, 172, 24, () -> choose(String.valueOf(arg)));
            n++;
        }
        quit(g, true);
    }

    // ------------------------------------------------------------------ 結果

    private void burstResult() {
        int gr = Math.max(0, Math.min(4, (int) Json.l(vm, "grade", 0)));
        burst(110, 110, gr >= 3 ? 40 : 14, GC[gr], gr >= 3 ? 110 : 60);
        if (Json.l(vm, "to", 0) > Json.l(vm, "from", 0)) burst(290, 120, 30, YEL, 90);
    }

    private void drawResult(GuiGraphicsExtractor g, long t) {
        long e = t - pageAt;
        int gr = (int) Json.l(vm, "grade", 0);
        gr = Math.max(0, Math.min(4, gr));
        // 成績のハンコ
        float k = e < 600 ? Math.max(0.01f, easeBack(Math.min(1f, e / 600f))) : 1f;
        int cx = 110, cy = 105;
        glow(g, cx, cy, 44, GC[gr] & 0xFFFFFF, gr >= 3 ? 110 : 50);
        ring(g, cx, cy, 58, 4, GC[gr]);
        ring(g, cx, cy, 52, 1, al(GC[gr], 130));
        bigShadow(g, GL[gr], cx, cy - (int) (4 * 9 * k) + 6, 9f * k, GC[gr]);
        String cmt = gr == 4 ? "パーフェクト!" : gr == 3 ? "すばらしい!" : gr == 2 ? "いい調子" : gr == 1 ? "あと一歩" : "次はがんばろう";
        center(g, cmt, cx, 172, TEXT);
        String extra = Json.str(vm, "extra", "");
        if (!extra.isEmpty()) center(g, extra, cx, 184, DIM);
        // 能力値
        int rx = 196, rw = 172;
        box(g, rx, 40, rw, 112, PANEL, LINE);
        text(g, Json.str(vm, "stat", "") + "", rx + 10, 48, YEL);
        long from = Json.l(vm, "from", 0), to = Json.l(vm, "to", 0);
        boolean up = to > from;
        String vs = up ? from + " → " + to : String.valueOf(to);
        bigShadow(g, vs, rx + rw / 2, 66, 2.2f, up ? YEL : TEXT);
        if (up) { float fl = (float) (0.5 + 0.5 * Math.sin(t / 120.0)); center(g, "LEVEL UP!  +" + (to - from), rx + rw / 2, 92, mix(YEL, 0xFFFFFFFF, fl)); }
        double need = Math.max(0.1, Json.d(vm, "need", 1)), exp = Json.d(vm, "exp", 0);
        double fill = Math.min(1.0, e / 900.0) * Math.min(1.0, exp / need);
        bar(g, rx + 10, 108, rw - 20, 10, fill, up ? YEL : BLUE);
        text(g, Json.b(vm, "capped", false) ? "いまのランクの上限です" : "次の+1まで " + exp + " / " + need, rx + 10, 122, DIM);
        text(g, "訓練ポイント +" + Json.d(vm, "expGain", 0) + (Json.l(vm, "xp", 0) > 0 ? "   経験値 +" + Json.l(vm, "xp", 0) : ""), rx + 10, 135, TEXT);
        // 下
        rect(g, 0, 190, PW, 1, LINE);
        boolean can = Json.b(vm, "can", false);
        if (!can) text(g, fit(Json.str(vm, "why", ""), 240), 14, 200, RED);
        else text(g, "あと " + Json.l(vm, "left", 0) + "回 訓練できます", 14, 200, DIM);
        String again = game.equals("SPRINT") || game.equals("POSTS") ? "もう一度(台から)" : "もう一度";
        boolean world = game.equals("SPRINT") || game.equals("POSTS");
        btn(g, again, PW - 270, 197, 130, 26, YEL, can && !world, () -> ClientActions.send("train.start", "game", game));
        btn(g, "遊び方に戻る", PW - 136, 197, 124, 26, 0xFF5A5F6B, true, () -> ClientActions.send("train.intro", "game", game));
    }

    // ------------------------------------------------------------------ 入力

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x() / sc - ox, my = event.y() / sc - oy;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mx >= h.x1 && mx < h.x2 && my >= h.y1 && my < h.y2) { h.r.run(); return true; }
        }
        if (page.equals("play")) {
            if (game.equals("GATE")) { gateReact(); return true; }
            if (game.equals("MASH")) { mashBump(); return true; }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int k = event.key();
        long tk = now();
        boolean fresh = k < 0 || k >= keyAt.length || tk - keyAt[k] > 55;   // 押しっぱなしの自動連射(キーリピート)は数えない
        if (k >= 0 && k < keyAt.length) keyAt[k] = tk;
        if (page.equals("play")) {
            if (game.equals("MASH") && k != 256 && !(k >= 290 && k <= 314) && !(k >= 340 && k <= 347)) {   // 追い比べ: Esc以外のどのキーでも連打できる
                if (fresh) mashBump();
                return true;
            }
            if (k == 32 || k == 257) {
                if (game.equals("GATE")) { if (fresh) gateReact(); return true; }
            }
            if (game.equals("RHYTHM") && k >= 49 && k <= 52) { rhPad(k - 49); return true; }
        }
        if (page.equals("intro") && (k == 257 || k == 32) && Json.b(vm, "can", false)) { ClientActions.send("train.start", "game", game); return true; }
        return super.keyPressed(event);
    }
}
