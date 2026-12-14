package com.keiba.core;

import com.keiba.core.TrainPlan.Game;

import java.util.*;

/**
 * ジョブ訓練場のミニゲーム。成績は 0=D 1=C 2=B 3=A 4=S。
 * 画面で遊ぶもの(リズム騎乗・調教メニュー判断・馬体チェック・飼葉ブレンド・成長の見極め・ケアの手順)は {@link Session} で、
 * 世界で行うもの(ゲート反応・坂路ダッシュ・追い比べ・ポスト巡り)の成績の付け方は静的メソッドにまとめてある。
 * 乱数は呼び出し側から受け取るので、同じ種なら同じ問題になる(テストしやすい)。
 */
public final class TrainGames {
    private TrainGames() {}

    public static final String[] GRADE = {"D", "C", "B", "A", "S"};

    /** 割合(0〜1)から成績。 */
    public static int gradeOfRatio(double r) { return r >= 0.999 ? 4 : r >= 0.8 ? 3 : r >= 0.6 ? 2 : r >= 0.4 ? 1 : 0; }

    // ------------------------------------------------------------------ 世界で行う種目の成績

    /** ゲート反応: 反応時間(ミリ秒)から。 */
    public static int gateGrade(long ms) {
        double s = TradeSettings.get("job.train.gate.s");
        return ms <= s ? 4 : ms <= s + TradeSettings.get("job.train.gate.stepA") ? 3 : ms <= s + TradeSettings.get("job.train.gate.stepB") ? 2
                : ms <= s + TradeSettings.get("job.train.gate.stepC") ? 1 : 0;
    }

    /** ゲート反応(複数回): 反応時間の平均から。フライング(0以下)・反応なしは 1200 ミリ秒とみなす。 */
    public static int gateGradeAll(long[] ms) {
        if (ms == null || ms.length == 0) return 0;
        long sum = 0, miss = Math.max(300, TradeSettings.l("job.train.gate.missMs"));
        for (long m : ms) sum += m <= 0 ? miss : Math.min(miss, m);
        return gateGrade(sum / ms.length);
    }

    /** 坂路ダッシュ: 距離(ブロック)と所要時間(ミリ秒)から。基準の速さ(障害物を飛び越えながら)で走り切れば S。 */
    public static int sprintGrade(double dist, long ms) {
        double par = TradeSettings.get("job.train.sprint.par");
        if (ms <= 0 || dist <= 0 || par <= 0) return 0;
        double r = (dist / par * 1000.0) / ms;
        return r >= 1.0 ? 4 : r >= TradeSettings.get("job.train.sprint.rA") / 100.0 ? 3 : r >= TradeSettings.get("job.train.sprint.rB") / 100.0 ? 2
                : r >= TradeSettings.get("job.train.sprint.rC") / 100.0 ? 1 : 0;
    }

    /** ポスト巡り: 回った距離の合計と所要時間から(曲がる分、目安の速さを少し落とす)。 */
    public static int postsGrade(double dist, long ms) { return paceGrade(dist, ms, TradeSettings.get("job.train.sprint.speed") * 0.85); }

    private static int paceGrade(double dist, long ms, double speed) {
        if (ms <= 0 || dist <= 0 || speed <= 0) return 0;
        double r = (dist / speed * 1000.0) / ms * 100.0;
        return r >= TradeSettings.get("job.train.posts.pS") ? 4 : r >= TradeSettings.get("job.train.posts.pA") ? 3
                : r >= TradeSettings.get("job.train.posts.pB") ? 2 : r >= TradeSettings.get("job.train.posts.pC") ? 1 : 0;
    }

    /** 追い比べ: 時間内に追えた回数から。 */
    public static int mashGrade(int count) {
        double s = TradeSettings.get("job.train.mash.s");
        return count >= s ? 4 : count >= s * TradeSettings.get("job.train.mash.pA") / 100.0 ? 3 : count >= s * TradeSettings.get("job.train.mash.pB") / 100.0 ? 2
                : count >= s * TradeSettings.get("job.train.mash.pC") / 100.0 ? 1 : 0;
    }

    /** 画面で遊ぶ種目の成績。割合(0〜1)を、その種目の S/A/B/C の線(%)と比べる。 */
    public static int qGrade(Game g, double ratio) {
        String k = "job.train." + g.name().toLowerCase() + ".";
        double r = ratio * 100.0 + 1e-6;
        return r >= TradeSettings.get(k + "pS") ? 4 : r >= TradeSettings.get(k + "pA") ? 3 : r >= TradeSettings.get(k + "pB") ? 2 : r >= TradeSettings.get(k + "pC") ? 1 : 0;
    }

    static int cfg(Game g, String key, int lo, int hi) { return Math.max(lo, Math.min(hi, TradeSettings.i("job.train." + g.name().toLowerCase() + "." + key))); }

    // ------------------------------------------------------------------ 画面で遊ぶ種目

    public static final class Btn {
        public final String label, arg;
        Btn(String label, String arg) { this.label = label; this.arg = arg; }
    }

    public static final class Frame {
        public String title = "";
        public final List<String> lines = new ArrayList<>();
        public final List<Btn> buttons = new ArrayList<>();
        public boolean done;
        public int grade;
        /** 専用の画面(クライアント)が絵にするための、種目ごとの構造化データ。lines/buttons は文字だけの代わり(テスト・古い画面用)。 */
        public String game = "";
        public final Map<String, Object> data = new LinkedHashMap<>();
        public Map<String, Object> toMap() {
            List<Object> ls = new ArrayList<>(lines);
            List<Object> bs = new ArrayList<>(); for (Btn b : buttons) bs.add(Json.map("label", b.label, "arg", b.arg));
            return Json.map("title", title, "lines", ls, "buttons", bs, "done", done, "grade", (long) grade, "gradeLabel", done ? GRADE[grade] : "", "game", game, "data", data);
        }
    }

    public abstract static class Session {
        public final Game game; protected final Rng rng; protected final int rounds;
        protected boolean done; protected int grade;
        /** 1問(1手)の制限時間(秒・0=なし)。いまの問題が始まった時刻は qStart(サーバーが操作のたびに更新)。 */
        public final int limitSec; public long qStart;
        Session(Game g, Rng rng) {
            this.game = g; this.rng = rng; this.rounds = cfg(g, "rounds", 2, 15);
            this.limitSec = g == Game.RHYTHM ? 0 : cfg(g, "sec", 0, 120);
        }
        /** 時間切れ(クライアントの報告、またはサーバーが経過時間で判断)。いまの問題を不正解にして進める。 */
        public final void timeout() { if (!done && limitSec > 0) onTimeout(); }
        protected void onTimeout() {}
        public boolean done() { return done; }
        public int grade() { return grade; }
        /** いまの画面。 */
        public abstract Frame frame();
        /** ボタンが押された(arg はボタンの arg)。 */
        public abstract void input(String arg);
        protected Frame base() { Frame f = new Frame(); f.title = game.label; f.game = game.name(); f.done = done; f.grade = grade; f.data.put("sec", (long) limitSec); f.data.put("ev", ev); f.data.put("evN", (long) evN); f.data.put("pick", (long) lastPick); f.data.put("answer", (long) lastAnswer); return f; }
        /** 直前の操作の結果(画面の演出用): ev = 結果の種類、evN = 何回目か(同じ結果でも新しい演出になる)。 */
        protected String ev = ""; protected int evN, lastPick = -1, lastAnswer = -1;
        protected void event(String e) { ev = e; evN++; }
        protected void judge(int pick, int answer) { lastPick = pick; lastAnswer = answer; event(pick == answer ? "ok" : "ng"); }
    }

    public static Session start(Game g, Rng rng) {
        switch (g) {
            case RHYTHM: return new Rhythm(rng);
            case MENU: return new Menu(rng);
            case EYE: return new Eye(rng);
            case BLEND: return new Blend(rng);
            case GROWTH: return new GrowthGuess(rng);
            case CARE: return new Care(rng);
            default: return null;
        }
    }

    // ---- リズム騎乗: 合図の順番を覚えて、同じ順に押す
    static final class Rhythm extends Session {
        static final String[] SYM = {"赤", "青", "黄", "緑"};
        int round = 1, pos; boolean showing = true; int[] seq; int cleared;
        Rhythm(Rng r) { super(Game.RHYTHM, r); make(); }
        void make() { seq = new int[Math.min(cfg(Game.RHYTHM, "maxLen", 3, 20), cfg(Game.RHYTHM, "startLen", 2, 10) + (round - 1) * cfg(Game.RHYTHM, "lenStep", 0, 3))]; for (int i = 0; i < seq.length; i++) seq[i] = rng.nextInt(4); pos = 0; showing = true; }
        public Frame frame() {
            Frame f = base();
            f.data.put("round", (long) round); f.data.put("rounds", (long) rounds); f.data.put("len", (long) seq.length); f.data.put("pos", (long) pos);
            f.data.put("stepMs", (long) cfg(Game.RHYTHM, "stepMs", 150, 2000)); f.data.put("litMs", (long) cfg(Game.RHYTHM, "litMs", 80, 1500));
            f.data.put("cleared", (long) cleared); f.data.put("phase", done ? "end" : showing ? "show" : "input");
            if (showing && !done) { List<Object> sl = new ArrayList<>(); for (int v : seq) sl.add((long) v); f.data.put("seq", sl); }
            f.lines.add("ラウンド " + round + " / " + rounds + "(合図 " + seq.length + "つ)");
            if (done) { f.lines.add(cleared + "ラウンド成功"); return f; }
            if (showing) {
                StringBuilder sb = new StringBuilder("合図: ");
                for (int i = 0; i < seq.length; i++) { if (i > 0) sb.append(" → "); sb.append(SYM[seq[i]]); }
                f.lines.add(sb.toString()); f.lines.add("順番を覚えたら「覚えた」を押してください。");
                f.buttons.add(new Btn("覚えた(入力へ)", "ok"));
            } else {
                f.lines.add("同じ順番で押してください(" + (pos + 1) + "つめ / " + seq.length + ")");
                for (int i = 0; i < 4; i++) f.buttons.add(new Btn(SYM[i], String.valueOf(i)));
            }
            return f;
        }
        public void input(String arg) {
            if (done) return;
            if (showing) { if ("ok".equals(arg)) { showing = false; event("go"); } return; }
            int v; try { v = Integer.parseInt(arg); } catch (NumberFormatException e) { return; }
            if (v < 0 || v > 3) return;
            if (v != seq[pos]) { lastPick = v; lastAnswer = seq[pos]; event("miss"); finish(); return; }
            lastPick = v; lastAnswer = v;
            if (++pos >= seq.length) { cleared++; if (round >= rounds) { event("round"); finish(); return; } round++; make(); event("round"); return; }
            event("pad");
        }
        void finish() { done = true; grade = qGrade(Game.RHYTHM, cleared / (double) rounds); }
    }

    // ---- 調教メニュー判断
    static final class Menu extends Session {
        static final String[] NAMES = {"スピード", "スタミナ", "パワー", "賢さ", "柔軟"};
        int q = 1, correct, fatigue, mood, answer; int[] st = new int[5];
        Menu(Rng r) { super(Game.MENU, r); make(); }
        void make() {
            int line = cfg(Game.MENU, "fatigue", 30, 95), gap = cfg(Game.MENU, "gap", 1, 20);
            fatigue = rng.chance(0.5) ? Math.max(5, Math.min(99, line + rng.nextInt(-8, 8))) : rng.nextInt(10, 95);   // 半分は、線のすぐ近く(紛らわしい)
            mood = rng.nextInt(-2, 2);
            int low = rng.nextInt(5), mn = 999;
            for (int i = 0; i < 5; i++) { st[i] = rng.nextInt(30, 89); if (i != low) mn = Math.min(mn, st[i]); }
            st[low] = Math.max(1, mn - rng.nextInt(gap, gap + 6));   // 一番低い能力と2番目の差は、設定の幅以上
            answer = fatigue >= line ? 5 : low;
        }
        void next() { if (q >= rounds) { done = true; grade = qGrade(Game.MENU, correct / (double) rounds); return; } q++; make(); }
        @Override protected void onTimeout() { judge(-1, answer); event("time"); next(); }
        public Frame frame() {
            Frame f = base();
            f.data.put("q", (long) Math.min(q, rounds)); f.data.put("rounds", (long) rounds); f.data.put("correct", (long) correct);
            f.data.put("fatigue", (long) fatigue); f.data.put("mood", (long) mood);
            List<Object> nl = new ArrayList<>(), sl = new ArrayList<>(); for (int i = 0; i < 5; i++) { nl.add(NAMES[i]); sl.add((long) st[i]); }
            f.data.put("names", nl); f.data.put("stats", sl);
            f.lines.add("問題 " + Math.min(q, rounds) + " / " + rounds);
            if (done) { f.lines.add(correct + "問正解"); return f; }
            f.data.put("hint", (long) TradeSettings.i("job.train.menu.hint")); f.data.put("line", (long) cfg(Game.MENU, "fatigue", 30, 95));
            f.lines.add("疲労 " + fatigue + " / やる気 " + (mood > 0 ? "+" : "") + mood);
            StringBuilder sb = new StringBuilder("能力: ");
            for (int i = 0; i < 5; i++) { if (i > 0) sb.append(" ・ "); sb.append(NAMES[i]).append(' ').append(st[i]); }
            f.lines.add(sb.toString()); if (TradeSettings.i("job.train.menu.hint") > 0) f.lines.add("きまり: 疲労が" + cfg(Game.MENU, "fatigue", 30, 95) + "以上なら休ませる。そうでなければ、いちばん低い能力を鍛える。");
            for (int i = 0; i < 5; i++) f.buttons.add(new Btn(NAMES[i] + "訓練", String.valueOf(i)));
            f.buttons.add(new Btn("放牧(休ませる)", "5"));
            return f;
        }
        public void input(String arg) {
            if (done) return;
            int v; try { v = Integer.parseInt(arg); } catch (NumberFormatException e) { return; }
            if (v < 0 || v > 5) return;
            judge(v, answer);
            if (v == answer) correct++;
            next();
        }
    }

    // ---- 馬体チェック: 悪いところが2つ以上ある馬を探す
    static final class Eye extends Session {
        static final String[][] ITEMS = {{"歩様", "軽やか", "左前をかばう"}, {"毛づや", "つやがある", "ぱさついている"}, {"食欲", "旺盛", "残している"}, {"息づかい", "落ち着いている", "荒い"}, {"脚元", "ひんやり", "熱をもっている"}};
        int q = 1, correct, answer; boolean[][] bad = new boolean[5][5];
        Eye(Rng r) { super(Game.EYE, r); make(); }
        void make() {
            answer = rng.nextInt(5);
            for (int h = 0; h < 5; h++) {
                Arrays.fill(bad[h], false);
                int n = h == answer ? 2 + (rng.chance(0.3) ? 1 : 0) : (rng.chance(TradeSettings.get("job.train.eye.decoy") / 100.0) ? 1 : 0);
                List<Integer> idx = new ArrayList<>(List.of(0, 1, 2, 3, 4)); Collections.shuffle(idx, new Random(rng.nextLong()));
                for (int i = 0; i < n; i++) bad[h][idx.get(i)] = true;
            }
        }
        public Frame frame() {
            Frame f = base();
            f.data.put("q", (long) Math.min(q, rounds)); f.data.put("rounds", (long) rounds); f.data.put("correct", (long) correct);
            List<Object> il = new ArrayList<>(), bl = new ArrayList<>();
            for (int i = 0; i < 5; i++) il.add(Json.map("name", ITEMS[i][0], "good", ITEMS[i][1], "bad", ITEMS[i][2]));
            for (int h = 0; h < 5; h++) { List<Object> row = new ArrayList<>(); for (int i = 0; i < 5; i++) row.add(bad[h][i] ? 1L : 0L); bl.add(row); }
            f.data.put("items", il); f.data.put("bad", bl);
            f.lines.add("問題 " + Math.min(q, rounds) + " / " + rounds);
            if (done) { f.lines.add(correct + "問正解"); return f; }
            f.lines.add("悪いところが2つ以上ある馬を選んでください。");
            for (int h = 0; h < 5; h++) {
                StringBuilder sb = new StringBuilder((char) ('A' + h) + ": ");
                for (int i = 0; i < 5; i++) { if (i > 0) sb.append(" / "); sb.append(ITEMS[i][0]).append(' ').append(ITEMS[i][bad[h][i] ? 2 : 1]); }
                f.lines.add(sb.toString());
            }
            for (int h = 0; h < 5; h++) f.buttons.add(new Btn("馬" + (char) ('A' + h), String.valueOf(h)));
            return f;
        }
        void next() { if (q >= rounds) { done = true; grade = qGrade(Game.EYE, correct / (double) rounds); return; } q++; make(); }
        @Override protected void onTimeout() { judge(-1, answer); event("time"); next(); }
        public void input(String arg) {
            if (done) return;
            int v; try { v = Integer.parseInt(arg); } catch (NumberFormatException e) { return; }
            if (v < 0 || v > 4) return;
            judge(v, answer);
            if (v == answer) correct++;
            next();
        }
    }

    // ---- 飼葉ブレンド: 材料の個数を決めて、目標の栄養に合わせる
    static final class Blend extends Session {
        static final String[] ING = {"燕麦", "牧草", "ニンジン"}, NUT = {"エネルギー", "たんぱく質", "ミネラル"};
        static final int[][] V = {{3, 1, 0}, {1, 2, 1}, {0, 1, 3}};   // 材料1つあたりの栄養
        int q = 1, points, lastDiff; int[] cnt = new int[3], target = new int[3]; final int puzzles;
        Blend(Rng r) { super(Game.BLEND, r); puzzles = rounds; make(); }
        void make() {
            Arrays.fill(cnt, 0); Arrays.fill(target, 0);
            int mc = cfg(Game.BLEND, "maxCnt", 1, 6);
            for (int i = 0; i < 3; i++) { int c = rng.nextInt(0, mc); for (int k = 0; k < 3; k++) target[k] += V[i][k] * c; }
            if (target[0] + target[1] + target[2] == 0) target[0] = 3;
        }
        @Override protected void onTimeout() { input("go"); }
        int[] now() { int[] n = new int[3]; for (int i = 0; i < 3; i++) for (int k = 0; k < 3; k++) n[k] += V[i][k] * cnt[i]; return n; }
        public Frame frame() {
            Frame f = base();
            f.data.put("q", (long) Math.min(q, puzzles)); f.data.put("rounds", (long) puzzles); f.data.put("points", (long) points); f.data.put("lastDiff", (long) lastDiff);
            { List<Object> il = new ArrayList<>(), nl = new ArrayList<>(), cl = new ArrayList<>(), tl = new ArrayList<>(), vl = new ArrayList<>(), ol = new ArrayList<>(); int[] nn = now();
              for (int i = 0; i < 3; i++) { il.add(ING[i]); nl.add(NUT[i]); cl.add((long) cnt[i]); tl.add((long) target[i]); ol.add((long) nn[i]); List<Object> row = new ArrayList<>(); for (int k = 0; k < 3; k++) row.add((long) V[i][k]); vl.add(row); }
              f.data.put("ing", il); f.data.put("nut", nl); f.data.put("cnt", cl); f.data.put("target", tl); f.data.put("now", ol); f.data.put("v", vl); }
            f.lines.add("問題 " + Math.min(q, puzzles) + " / " + puzzles);
            if (done) { f.lines.add("合計 " + points + " / " + puzzles * 4 + " 点"); return f; }
            f.lines.add("目標: " + NUT[0] + " " + target[0] + " ・ " + NUT[1] + " " + target[1] + " ・ " + NUT[2] + " " + target[2]);
            int[] n = now();
            f.lines.add("いま: " + NUT[0] + " " + n[0] + " ・ " + NUT[1] + " " + n[1] + " ・ " + NUT[2] + " " + n[2]);
            for (int i = 0; i < 3; i++) f.lines.add(ING[i] + " " + cnt[i] + "個(1個で " + NUT[0] + "+" + V[i][0] + " " + NUT[1] + "+" + V[i][1] + " " + NUT[2] + "+" + V[i][2] + ")");
            for (int i = 0; i < 3; i++) { f.buttons.add(new Btn(ING[i] + " +1", "+" + i)); f.buttons.add(new Btn(ING[i] + " -1", "-" + i)); }
            f.buttons.add(new Btn("この配合で出す", "go"));
            return f;
        }
        public void input(String arg) {
            if (done || arg == null || arg.isEmpty()) return;
            if (arg.equals("go")) {
                int[] n = now(); int diff = 0; for (int k = 0; k < 3; k++) diff += Math.abs(n[k] - target[k]);
                lastDiff = diff; event(diff == 0 ? "ok" : diff <= 4 ? "near" : "ng");
                points += diff == 0 ? 4 : diff <= 2 ? 3 : diff <= 4 ? 2 : diff <= 6 ? 1 : 0;
                if (q >= puzzles) { done = true; grade = qGrade(Game.BLEND, points / (puzzles * 4.0)); return; }
                q++; make(); return;
            }
            int i; try { i = Integer.parseInt(arg.substring(1)); } catch (NumberFormatException e) { return; }
            if (i < 0 || i > 2) return;
            if (arg.charAt(0) == '+') cnt[i] = Math.min(6, cnt[i] + 1); else if (arg.charAt(0) == '-') cnt[i] = Math.max(0, cnt[i] - 1);
        }
    }

    // ---- 成長の見極め: 手がかりから、成長のタイプを当てる
    static final class GrowthGuess extends Session {
        static final String[] NAME = {"早熟", "早め", "普通", "遅め", "晩成"};
        static final String[][] CLUE = {
                {"生まれた頃から体つきがしっかりしている", "2歳の春には、もう仕上がって見える", "幼いうちから落ち着いて調教に応える"},
                {"幼い頃から力強く、春から夏にかけて力をつける", "体の完成が少し早い", "調教の効きが、早い時期から出ている"},
                {"体のつくりは平均的で、バランスがいい", "成長はゆっくりでも早すぎでもない", "どの時期も、まんべんなく伸びている"},
                {"体はまだ線が細いが、秋には目に見えて伸びる", "春はもたつくが、夏以降に力をつける", "ゆっくり仕上がってくる様子がある"},
                {"骨格が大きく、成長に時間がかかっている", "本格化は3歳の秋以降になりそう", "いまは未完成で、先に楽しみがある"}};
        int q = 1, correct, answer; String[] clues = new String[2];
        GrowthGuess(Rng r) { super(Game.GROWTH, r); make(); }
        void make() {
            answer = rng.nextInt(5);
            List<String> c = new ArrayList<>(Arrays.asList(CLUE[answer])); Collections.shuffle(c, new Random(rng.nextLong()));
            clues[0] = c.get(0); clues[1] = c.get(1);
            if (rng.nextInt(1, 100) <= TradeSettings.i("job.train.growth.mix")) {   // 隣のタイプの手がかりが混ざる(紛らわしい)
                int nb = answer == 0 ? 1 : answer == 4 ? 3 : (rng.chance(0.5) ? answer + 1 : answer - 1);
                clues[rng.nextInt(2)] = CLUE[nb][rng.nextInt(3)];
            }
        }
        void next() { if (q >= rounds) { done = true; grade = qGrade(Game.GROWTH, correct / (double) rounds); return; } q++; make(); }
        @Override protected void onTimeout() { judge(-1, answer); event("time"); next(); }
        public Frame frame() {
            Frame f = base();
            f.data.put("q", (long) Math.min(q, rounds)); f.data.put("rounds", (long) rounds); f.data.put("correct", (long) correct);
            f.data.put("clues", new ArrayList<Object>(Arrays.asList(clues[0], clues[1]))); f.data.put("names", new ArrayList<Object>(Arrays.asList((Object[]) NAME)));
            f.lines.add("問題 " + Math.min(q, rounds) + " / " + rounds);
            if (done) { f.lines.add(correct + "問正解"); return f; }
            f.lines.add("この馬のようす:"); f.lines.add("・" + clues[0]); f.lines.add("・" + clues[1]);
            f.lines.add("成長のタイプは? (早熟 ← → 晩成)");
            for (int i = 0; i < 5; i++) f.buttons.add(new Btn(NAME[i], String.valueOf(i)));
            return f;
        }
        public void input(String arg) {
            if (done) return;
            int v; try { v = Integer.parseInt(arg); } catch (NumberFormatException e) { return; }
            if (v < 0 || v > 4) return;
            judge(v, answer);
            if (v == answer) correct++;
            next();
        }
    }

    // ---- ケアの手順: 正しい順番に押す
    static final class Care extends Session {
        static final String[] SCENE = {"レースのあとで、汗だくの馬", "脚元に熱をもっている馬", "放牧地で擦り傷をつくった馬"};
        static final String[][] STEPS = {
                {"歩かせて体をほぐす", "水を少しずつ与える", "汗をぬぐって体を拭く", "馬着をかけて休ませる"},
                {"歩かせてようすを見る", "脚を冷やす", "脚をやさしくもむ", "バンテージを巻く", "馬房で休ませる"},
                {"傷のまわりを洗う", "消毒する", "薬をぬる", "清潔にして休ませる"}};
        int scene, nextStep, mistakes, points, played; int[] order; boolean[] taken;
        Care(Rng r) { super(Game.CARE, r); scene = rng.nextInt(3); begin(); }
        void begin() {
            int n = STEPS[scene].length;
            order = new int[n]; for (int i = 0; i < n; i++) order[i] = i;
            for (int i = n - 1; i > 0; i--) { int j = rng.nextInt(i + 1); int t = order[i]; order[i] = order[j]; order[j] = t; }
            taken = new boolean[n]; nextStep = 0; mistakes = 0;
        }
        int scenes() { return rounds; }
        @Override protected void onTimeout() { mistakes++; lastPick = -1; lastAnswer = nextStep; event("time"); }
        public Frame frame() {
            Frame f = base();
            f.data.put("q", (long) Math.min(played + 1, scenes())); f.data.put("rounds", (long) scenes()); f.data.put("points", (long) points);
            f.data.put("scene", SCENE[scene]); f.data.put("next", (long) nextStep); f.data.put("mistakes", (long) mistakes); f.data.put("total", (long) STEPS[scene].length);
            { List<Object> cl = new ArrayList<>(), dl = new ArrayList<>();
              for (int i = 0; i < order.length; i++) cl.add(Json.map("id", (long) order[i], "label", STEPS[scene][order[i]], "taken", taken[order[i]]));
              for (int i = 0; i < nextStep; i++) dl.add(STEPS[scene][i]);
              f.data.put("cards", cl); f.data.put("doneSteps", dl); }
            f.lines.add("場面 " + Math.min(played + 1, scenes()) + " / " + scenes());
            if (done) { f.lines.add("合計 " + points + " / " + scenes() * 4 + " 点"); return f; }
            f.lines.add(SCENE[scene] + "。正しい順番に、手順を選んでください。(まちがい " + mistakes + "回)");
            for (int i = 0; i < order.length; i++) if (!taken[order[i]]) f.buttons.add(new Btn(STEPS[scene][order[i]], String.valueOf(order[i])));
            StringBuilder sb = new StringBuilder("済み: ");
            for (int i = 0; i < nextStep; i++) { if (i > 0) sb.append(" → "); sb.append(STEPS[scene][i]); }
            if (nextStep > 0) f.lines.add(sb.toString());
            return f;
        }
        public void input(String arg) {
            if (done) return;
            int v; try { v = Integer.parseInt(arg); } catch (NumberFormatException e) { return; }
            if (v < 0 || v >= order.length || taken[v]) return;
            if (v != nextStep) { mistakes++; lastPick = v; lastAnswer = nextStep; event("ng"); return; }
            taken[v] = true; nextStep++; lastPick = v; lastAnswer = v; event("ok");
            if (nextStep >= order.length) {
                points += Math.max(0, 4 - mistakes * TradeSettings.i("job.train.care.penalty")); played++; event("scene");
                if (played >= scenes()) { done = true; grade = qGrade(Game.CARE, points / (scenes() * 4.0)); return; }
                scene = (scene + 1 + rng.nextInt(2)) % 3; begin();
            }
        }
    }
}
