package com.keiba.core;

import com.keiba.core.Jobs.Job;
import com.keiba.core.TrainPlan.Game;
import com.keiba.core.TrainPlan.Kind;
import com.keiba.core.TrainPlan.Station;

import java.util.*;

/**
 * ジョブ訓練場。建物(場所)の登録と、騎手・調教師のトレーニングの進み方(利用料・1日の回数・成績・能力値の伸び)を受け持つ。
 * 画面で遊ぶ種目は {@link TrainGames.Session}、世界で行う種目(ゲート反応・坂路ダッシュ・追い比べ・ポスト巡り)はここが時間を測る。
 * 建物を建てるのは mc 側(TrainingBuilder)で、台のブロックを右クリックされたら mc 側がここへ知らせる。
 */
public final class TrainCenter {
    public static final class Site {
        public String id = "", name = "", dim = "";
        public int x, y, z, rot;
        public boolean built, wantBuild;
        Map<String, Object> toMap() { return Json.map("id", id, "name", name, "dim", dim, "x", (long) x, "y", (long) y, "z", (long) z, "rot", (long) rot, "built", built, "wantBuild", wantBuild); }
        static Site fromMap(Map<String, Object> m) {
            Site s = new Site();
            s.id = Json.str(m, "id", ""); s.name = Json.str(m, "name", ""); s.dim = Json.str(m, "dim", ""); s.x = Json.i(m, "x", 0); s.y = Json.i(m, "y", 0); s.z = Json.i(m, "z", 0);
            s.rot = Json.i(m, "rot", 0); s.built = Json.b(m, "built", false); s.wantBuild = Json.b(m, "wantBuild", false);
            return s;
        }
    }

    /** 台を右クリックした結果としての場所の特定。 */
    public static final class Hit {
        public final Site site; public final Station station;
        Hit(Site s, Station t) { site = s; station = t; }
    }

    /** 時間が来て確定した結果(mc 側が本人に知らせる)。 */
    public static final class Event {
        public final String uuid, text; public final boolean ok, lamp; public final Site site; public final Station station;
        Event(String u, String t, boolean ok, boolean lamp, Site site, Station st) { uuid = u; text = t; this.ok = ok; this.lamp = lamp; this.site = site; this.station = st; }
    }

    private final GameData data;
    private Economy eco;
    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    private boolean loaded;
    private long seq;
    private final Map<String, Site> sites = new LinkedHashMap<>();
    private final Map<String, TrainGames.Session> sessions = new HashMap<>();
    /** 直前に終わった訓練の結果(画面に見せるための構造化データ)。取り出すと消える。 */
    private final Map<String, Map<String, Object>> lastDone = new HashMap<>();
    public synchronized Map<String, Object> takeResult(String uuid) { return lastDone.remove(uuid); }

    public TrainCenter(GameData data) { this.data = data; }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "traincenter");
        if (m == null) return;
        seq = Json.l(m, "seq", 0);
        for (Object o : Json.list(m, "sites")) if (o instanceof Map) { Site s = Site.fromMap((Map<String, Object>) o); if (!s.id.isEmpty()) sites.put(s.id, s); }
    }
    private void save() {
        List<Object> l = new ArrayList<>(); for (Site s : sites.values()) l.add(s.toMap());
        data.store.putMap(Store.NS_META, "traincenter", Json.map("seq", seq, "sites", l));
    }

    // ------------------------------------------------------------------ 建物

    public synchronized Site addSite(String name, String dim, int x, int y, int z, int rot) {
        load();
        Site s = new Site();
        s.id = "tc" + (++seq); s.name = name == null || name.isEmpty() ? "ジョブ訓練場" + seq : name; s.dim = dim; s.x = x; s.y = y; s.z = z; s.rot = ((rot % 4) + 4) % 4; s.wantBuild = true;
        sites.put(s.id, s);
        save();
        return s;
    }
    public synchronized boolean removeSite(String id) { load(); boolean r = sites.remove(id) != null; if (r) save(); return r; }
    public synchronized Site site(String id) { load(); return sites.get(id); }
    public synchronized List<Site> sites() { load(); return new ArrayList<>(sites.values()); }
    public synchronized List<Site> pendingBuilds() { load(); List<Site> l = new ArrayList<>(); for (Site s : sites.values()) if (s.wantBuild) l.add(s); return l; }
    public synchronized boolean requestBuild(String id) { load(); Site s = sites.get(id); if (s == null) return false; s.wantBuild = true; save(); return true; }
    public synchronized void markBuilt(String id, boolean ok) { load(); Site s = sites.get(id); if (s == null) return; s.wantBuild = false; s.built = ok; save(); }

    /** ワールドの座標にある台(建物が建っているときだけ)。 */
    public synchronized Hit stationAt(String dim, int x, int y, int z) {
        load();
        for (Site s : sites.values()) {
            if (!s.built || !s.dim.equals(dim)) continue;
            Station st = TrainPlan.stationAtWorld(s.x, s.y, s.z, s.rot, x, y, z);
            if (st != null) return new Hit(s, st);
        }
        return null;
    }

    /** 台のワールド座標 [x, y, z]。 */
    public static int[] worldOf(Site s, Station st) { return TrainPlan.world(s.x, s.y, s.z, s.rot, st.u, st.w, st.h); }

    // ------------------------------------------------------------------ 回数・利用料

    private Jobs.Profile profileFor(String uuid, Game g) {
        Jobs.Profile p = data.jobs.profile(uuid);
        return p != null && p.job == g.job ? p : null;
    }

    public int dailyMax(String uuid) { return TradeSettings.i("job.train.daily") + (int) Math.round(data.jobs.sk(uuid, "tdaily")); }

    public synchronized int dailyLeft(String uuid, long now) {
        Jobs.Profile p = data.jobs.profile(uuid);
        if (p == null || p.job == null) return 0;
        long used = p.trainDay == Jobs.dayKey(now) ? p.trainCount : 0;
        return (int) Math.max(0, dailyMax(uuid) - used);
    }

    /** 始められるか(お金は払わない)。始められなければ理由。 */
    public synchronized String why(String uuid, Game g, long now) {
        if (!Jobs.enabled() || TradeSettings.i("job.train.on") == 0) return "ジョブ訓練場は、いまお休み中です";
        Jobs.Profile p = data.jobs.profile(uuid);
        if (p == null || p.job == null) return "ジョブに就いている人だけが使えます";
        if (p.job != g.job) return g.label + "は、" + g.job.label + "の訓練です(あなたは" + p.job.label + ")";
        if (dailyLeft(uuid, now) <= 0) return "きょうの訓練は終わりです(1日 " + dailyMax(uuid) + "回まで。朝に戻ります)";
        long cd = TradeSettings.l("job.train.cdSec") * 1000L;
        if (cd > 0 && p.lastTrainMs > 0 && now - p.lastTrainMs < cd) return "少し休みましょう(あと" + Math.max(1, (cd - (now - p.lastTrainMs) + 999) / 1000) + "秒)";
        if (p.stats.getOrDefault(g.stat, 0) >= Jobs.statCap(p.rank)) { /* 上限でも遊べる(経験値は入る)ので止めない */ }
        return null;
    }

    private Jobs.Res pay(String uuid, Game g, long now) {
        String w = why(uuid, g, now);
        if (w != null) return Jobs.Res.no(w);
        long fee = TradeSettings.l("job.train.fee");
        if (fee > 0 && !eco().withdraw(uuid, fee)) return Jobs.Res.no("利用料(" + Money.fmt(fee) + ")が足りません");
        return Jobs.Res.ok("");
    }

    // ------------------------------------------------------------------ 成績をまとめる

    private static final double[] XPM = {0.5, 0.75, 1.0, 1.5, 2.5};

    /** 成績を記録して、能力値を伸ばす。 */
    public synchronized Jobs.Res finish(String uuid, Game g, int grade, long now, String extra) {
        Jobs.Profile p = profileFor(uuid, g);
        if (p == null) return Jobs.Res.no("ジョブが変わったため、記録できませんでした");
        grade = Math.max(0, Math.min(4, grade));
        long dk = Jobs.dayKey(now);
        if (p.trainDay != dk) { p.trainDay = dk; p.trainCount = 0; }
        p.trainCount++; p.trainTotal++; p.lastTrainMs = now;
        double mul = Math.max(0.1, 1.0 + data.jobs.sk(uuid, "train")) * (data.fair == null ? 1.0 : data.fair.trainGainMul(now));
        double exp = TradeSettings.get("job.train.exp." + grade) * mul;
        int cur = p.stats.getOrDefault(g.stat, 0), cap = Jobs.statCap(p.rank), from = cur;
        double acc = p.trainExp.getOrDefault(g.stat, 0.0) + exp;
        while (cur < cap) {
            double need = TradeSettings.get("job.train.need.base") + TradeSettings.get("job.train.need.perStat") * cur;
            if (acc + 1e-9 < need) break;
            acc -= need; cur++;
        }
        boolean capped = cur >= cap;
        if (capped) acc = 0;
        p.stats.put(g.stat, cur); p.trainExp.put(g.stat, acc);
        p.trainBest.merge(g.name(), (long) grade, Math::max);
        long xp = data.jobs.addXp(uuid, Math.round(TradeSettings.get("job.train.xp") * XPM[grade]), now);
        data.jobs.touch();
        String lab = Jobs.STAT_LABEL.getOrDefault(g.stat, g.stat);
        String msg = g.label + " 成績" + TrainGames.GRADE[grade] + (extra == null || extra.isEmpty() ? "" : "(" + extra + ")") + " → " + lab + (cur > from ? " +" + (cur - from) + "(" + from + " → " + cur + ")" : capped ? "(いまのランクの上限です)" : " 訓練ポイント +" + Math.round(exp * 10) / 10.0) + (xp > 0 ? " 経験値+" + xp : "");
        data.log.add(uuid, "job", "🏋 " + msg, now);
        try { data.kpi.log("train_" + g.name(), uuid, null, null, grade + 1, g.name() + ":" + TrainGames.GRADE[grade], "game", now); } catch (RuntimeException ignored) { /* 数え上げの失敗で訓練を止めない */ }
        double needAfter = TradeSettings.get("job.train.need.base") + TradeSettings.get("job.train.need.perStat") * cur;
        lastDone.put(uuid, Json.map("game", g.name(), "label", g.label, "grade", (long) grade, "gradeLabel", TrainGames.GRADE[grade], "extra", extra == null ? "" : extra,
                "stat", lab, "from", (long) from, "to", (long) cur, "expGain", Math.round(exp * 10) / 10.0, "exp", Math.round(acc * 10) / 10.0, "need", Math.round(needAfter * 10) / 10.0,
                "capped", capped, "xp", xp, "msg", msg));
        return new Jobs.Res(true, msg, TrainGames.GRADE[grade], 0);
    }

    // ------------------------------------------------------------------ 画面で遊ぶ種目

    public synchronized Jobs.Res startUi(String uuid, Game g, long now, Rng rng) {
        if (g == null || g.world) return Jobs.Res.no("その種目は、台で行います");
        Jobs.Res r = pay(uuid, g, now);
        if (!r.ok) return r;
        TrainGames.Session ns = TrainGames.start(g, rng);
        if (ns != null) ns.qStart = now;
        sessions.put(uuid, ns);
        return Jobs.Res.ok("");
    }

    public synchronized TrainGames.Session session(String uuid) { return sessions.get(uuid); }
    public synchronized void abort(String uuid) { sessions.remove(uuid); }

    /** ボタンの入力。終わったときは、成績を記録して画面に結果を足す。 */
    public synchronized Map<String, Object> input(String uuid, String arg, long now) {
        TrainGames.Session s = sessions.get(uuid);
        if (s == null) return null;
        // 制限時間: 時間切れの報告、または経過時間が制限を(通信の余裕つきで)超えていたら、不正解として進める
        boolean late = s.limitSec > 0 && s.qStart > 0 && now - s.qStart > s.limitSec * 1000L + 2500L;
        if ("timeout".equals(arg) || late) {
            if (s.limitSec > 0 && (late || now - s.qStart >= s.limitSec * 1000L - 1500L)) { s.timeout(); s.qStart = now; }
        } else { int before = s.evN; s.input(arg); if (s.evN != before) s.qStart = now; }
        TrainGames.Frame f = s.frame();
        Map<String, Object> m = f.toMap();
        if (s.done()) {
            sessions.remove(uuid);
            Jobs.Res r = finish(uuid, s.game, s.grade(), now, "");
            m.put("result", r.msg);
        }
        return m;
    }

    public synchronized Map<String, Object> frameOf(String uuid) {
        TrainGames.Session s = sessions.get(uuid);
        return s == null ? null : s.frame().toMap();
    }

    // ------------------------------------------------------------------ 世界で行う種目

    private static final class GateRun { Site site; Station st; long armMs, litAt; boolean lit; }
    private static final class SprintRun { Site site; Station start; long startMs; }
    private static final class MashRun { Site site; Station st; long startMs; int count; }
    private static final class PostRun { Site site; int lane, next; long startMs; double dist; Station last; }
    private final Map<String, GateRun> gates = new HashMap<>();
    private final Map<String, SprintRun> sprints = new HashMap<>();
    private final Map<String, MashRun> mashes = new HashMap<>();
    private final Map<String, PostRun> posts = new HashMap<>();

    /** ゲート反応台を右クリック: 準備(ランプがランダムな時間のあとに点く)/ ランプが点いたあとなら反応を測る。 */
    public synchronized Jobs.Res gateClick(String uuid, Hit hit, long now, Rng rng) {
        GateRun r = gates.get(uuid);
        if (r == null || r.site != hit.site || r.st != hit.station) {
            Jobs.Res p = pay(uuid, Game.GATE, now);
            if (!p.ok) return p;
            r = new GateRun(); r.site = hit.site; r.st = hit.station; r.armMs = now; r.litAt = now + 1500 + rng.nextInt(0, 3000);
            gates.put(uuid, r);
            return Jobs.Res.ok("準備しました。ランプが点いた瞬間に、もう一度右クリック!");
        }
        gates.remove(uuid);
        if (!r.lit) { Jobs.Res f = finish(uuid, Game.GATE, 0, now, "フライング"); return new Jobs.Res(true, "フライング! " + f.msg, "fly", 0); }
        long ms = now - r.litAt;
        Jobs.Res f = finish(uuid, Game.GATE, TrainGames.gateGrade(ms), now, ms + "ミリ秒");
        return new Jobs.Res(true, f.msg, f.id, 0);
    }

    /** 坂路スタート台。 */
    public synchronized Jobs.Res sprintStart(String uuid, Hit hit, long now) {
        Jobs.Res p = pay(uuid, Game.SPRINT, now);
        if (!p.ok) return p;
        SprintRun r = new SprintRun(); r.site = hit.site; r.start = hit.station; r.startMs = now;
        sprints.put(uuid, r);
        return Jobs.Res.ok("スタート! レーンの先のゴール台まで走って、右クリック");
    }

    /** 坂路ゴール台。 */
    public synchronized Jobs.Res sprintGoal(String uuid, Hit hit, long now) {
        SprintRun r = sprints.get(uuid);
        if (r == null) return Jobs.Res.no("先に、手前のスタート台を右クリックしてください");
        if (r.site != hit.site || r.start.lane != hit.station.lane) return Jobs.Res.no("同じレーンのゴール台を右クリックしてください(スタートは " + r.start.lane + " 番レーン)");
        sprints.remove(uuid);
        long ms = now - r.startMs;
        if (ms > 90_000L) return Jobs.Res.no("時間がかかりすぎました。もう一度スタート台から");
        double d = TrainPlan.dist(r.start, hit.station);
        Jobs.Res f = finish(uuid, Game.SPRINT, TrainGames.sprintGrade(d, ms), now, String.format("%.1f秒", ms / 1000.0));
        return new Jobs.Res(true, f.msg, f.id, 0);
    }

    /** 追い比べ木馬: 最初の右クリックで時間が始まり、回数を数える。時間が終わると tick が結果を出す。 */
    public synchronized Jobs.Res mashClick(String uuid, Hit hit, long now) {
        MashRun r = mashes.get(uuid);
        long win = TradeSettings.l("job.train.mash.sec") * 1000L;
        if (r != null && now - r.startMs < win && r.st == hit.station) { r.count++; return new Jobs.Res(true, "", String.valueOf(r.count), 0); }
        if (r != null) mashes.remove(uuid);   // 終わっていた(tickが出す前)。結果は tick で確定するので、ここでは新しく始める
        Jobs.Res p = pay(uuid, Game.MASH, now);
        if (!p.ok) return p;
        r = new MashRun(); r.site = hit.site; r.st = hit.station; r.startMs = now; r.count = 1;
        mashes.put(uuid, r);
        return new Jobs.Res(true, "追い比べ スタート! " + TradeSettings.l("job.train.mash.sec") + "秒、右クリックし続けて!", "1", 0);
    }

    /** ポスト巡り: 1番から順に。 */
    public synchronized Jobs.Res postClick(String uuid, Hit hit, long now) {
        PostRun r = posts.get(uuid);
        int n = TrainPlan.posts(hit.station.lane).size();
        if (r == null || r.site != hit.site || r.lane != hit.station.lane) {
            if (hit.station.idx != 1) return Jobs.Res.no("1番のポストから回りましょう");
            Jobs.Res p = pay(uuid, Game.POSTS, now);
            if (!p.ok) return p;
            r = new PostRun(); r.site = hit.site; r.lane = hit.station.lane; r.next = 2; r.startMs = now; r.last = hit.station;
            posts.put(uuid, r);
            return Jobs.Res.ok("スタート! 2番のポストへ");
        }
        if (hit.station.idx == 1) { r.next = 2; r.startMs = now; r.dist = 0; r.last = hit.station; return Jobs.Res.ok("やり直し。2番のポストへ"); }
        if (hit.station.idx != r.next) return Jobs.Res.no("次は " + r.next + " 番のポストです");
        r.dist += TrainPlan.dist(r.last, hit.station); r.last = hit.station;
        if (r.next < n) { r.next++; return Jobs.Res.ok(r.next + "番のポストへ"); }
        posts.remove(uuid);
        long ms = now - r.startMs;
        if (ms > Math.max(20, TradeSettings.l("job.train.posts.limitSec")) * 1000L) return Jobs.Res.no("時間がかかりすぎました(制限 " + TradeSettings.l("job.train.posts.limitSec") + "秒)。もう一度1番から");
        Jobs.Res f = finish(uuid, Game.POSTS, TrainGames.postsGrade(r.dist, ms), now, String.format("%.1f秒", ms / 1000.0));
        return new Jobs.Res(true, f.msg, f.id, 0);
    }

    // ------------------------------------------------------------------ 画面で測る種目(ゲート反応・追い比べ)
    // 時間はクライアントが測る(ランプが画面に出た瞬間から押すまで)。サーバーは経過時間と矛盾する報告を弾く。

    private static final class GateTry { long startMs; long[] delays; }
    private static final class MashTry { long startMs; int sec; }
    private final Map<String, GateTry> gateTries = new HashMap<>();
    private final Map<String, MashTry> mashTries = new HashMap<>();

    /** ゲート反応を始める(利用料を払う)。id は、ランプが点くまでの待ち(ミリ秒)をカンマでつないだもの。 */
    public synchronized Jobs.Res gateBegin(String uuid, long now, Rng rng) {
        Jobs.Res p = pay(uuid, Game.GATE, now);
        if (!p.ok) return p;
        int n = Math.max(1, Math.min(5, TradeSettings.i("job.train.gate.tries")));
        int lo = TradeSettings.i("job.train.gate.minMs"), hi = Math.max(lo + 1, TradeSettings.i("job.train.gate.maxMs"));
        GateTry t = new GateTry(); t.startMs = now; t.delays = new long[n];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) { t.delays[i] = rng.nextInt(lo, hi); if (i > 0) sb.append(','); sb.append(t.delays[i]); }
        gateTries.put(uuid, t);
        return new Jobs.Res(true, "", sb.toString(), n);
    }

    /** ゲート反応の報告。ms[i] は反応時間(ミリ秒)、0以下はフライング・反応なし。 */
    public synchronized Jobs.Res gateReport(String uuid, long[] ms, long now) {
        GateTry t = gateTries.remove(uuid);
        if (t == null) return Jobs.Res.no("ゲート反応は、もう終わっています");
        if (ms == null || ms.length != t.delays.length) return Jobs.Res.no("報告が合いませんでした");
        long minWait = 0;
        for (int i = 0; i < ms.length; i++) { minWait += t.delays[i]; if (ms[i] > 0) { ms[i] = Math.max(100, Math.min(4000, ms[i])); minWait += (long) (ms[i] * 0.6); } }
        long el = now - t.startMs;
        if (el + 1500 < minWait) return Jobs.Res.no("時間が合わない報告でした(無効)");
        if (el > minWait + 30_000L * ms.length) return Jobs.Res.no("時間がかかりすぎたので、無効になりました");
        int fly = 0; long sum = 0, ok = 0;
        for (long m : ms) { if (m <= 0) fly++; else { sum += m; ok++; } }
        String extra = ok > 0 ? "平均" + (sum / ok) + "ミリ秒" + (fly > 0 ? "・ミス" + fly + "回" : "") : "すべてミス";
        Jobs.Res f = finish(uuid, Game.GATE, TrainGames.gateGradeAll(ms), now, extra);
        return new Jobs.Res(true, f.msg, f.id, 0);
    }

    /** 追い比べを始める(利用料を払う)。n は制限時間(秒)。 */
    public synchronized Jobs.Res mashBegin(String uuid, long now) {
        Jobs.Res p = pay(uuid, Game.MASH, now);
        if (!p.ok) return p;
        MashTry t = new MashTry(); t.startMs = now; t.sec = (int) Math.max(3, TradeSettings.l("job.train.mash.sec"));
        mashTries.put(uuid, t);
        return new Jobs.Res(true, "", "", t.sec);
    }

    public synchronized Jobs.Res mashReport(String uuid, int count, long now) {
        MashTry t = mashTries.remove(uuid);
        if (t == null) return Jobs.Res.no("追い比べは、もう終わっています");
        long el = now - t.startMs;
        if (el + 1500 < t.sec * 1000L) return Jobs.Res.no("時間が合わない報告でした(無効)");
        if (el > t.sec * 1000L + 60_000L) return Jobs.Res.no("時間がかかりすぎたので、無効になりました");
        int cap = (int) (t.sec * TradeSettings.get("job.train.mash.cps"));
        int n = Math.max(0, Math.min(cap, count));
        Jobs.Res f = finish(uuid, Game.MASH, TrainGames.mashGrade(n), now, n + "回");
        return new Jobs.Res(true, f.msg, f.id, 0);
    }

    /** 画面で測っている途中のものをやめる(成績なし)。 */
    public synchronized void abortTimed(String uuid) { gateTries.remove(uuid); mashTries.remove(uuid); }

    // ------------------------------------------------------------------ 走っている最中のようす(HUD・障害物の後片付け用)

    public static final class Run {
        public final String uuid; public final Game game; public final Site site; public final Station start;
        public final long startMs; public final int next, total;
        Run(String u, Game g, Site s, Station st, long t, int next, int total) { uuid = u; game = g; site = s; start = st; startMs = t; this.next = next; this.total = total; }
    }

    /** 坂路・ポスト巡りで、いま走っている人。 */
    public synchronized List<Run> runs() {
        List<Run> out = new ArrayList<>();
        for (Map.Entry<String, SprintRun> e : sprints.entrySet()) out.add(new Run(e.getKey(), Game.SPRINT, e.getValue().site, e.getValue().start, e.getValue().startMs, 0, 0));
        for (Map.Entry<String, PostRun> e : posts.entrySet()) out.add(new Run(e.getKey(), Game.POSTS, e.getValue().site, e.getValue().last, e.getValue().startMs, e.getValue().next, TrainPlan.posts(e.getValue().lane).size()));
        return out;
    }

    public synchronized boolean sprinting(String uuid) { return sprints.containsKey(uuid); }
    public synchronized void cancelSprint(String uuid) { sprints.remove(uuid); }
    public synchronized void cancelPosts(String uuid) { posts.remove(uuid); }

    // 障害物(坂路ダッシュのレーンに出す壁)の置き場所の記録。サーバーが落ちても、次の起動で片付けられるように保存する。
    public synchronized List<String> hurdleKeys() {
        Map<String, Object> m = data.store.getMap(Store.NS_META, "trainhurdles");
        List<String> out = new ArrayList<>();
        if (m != null) for (Object o : Json.list(m, "keys")) out.add(String.valueOf(o));
        return out;
    }
    public synchronized void hurdleKeys(Collection<String> keys) {
        data.store.putMap(Store.NS_META, "trainhurdles", Json.map("keys", new ArrayList<Object>(keys)));
    }

    /** 障害物を置く場所(レーンの [u, w] の組)。数と位置は毎回ランダム。互いに3ブロック以上あけて、スタート・ゴールの近くには置かない。 */
    public static List<int[]> hurdleSpots(Station start, Station goal, Rng rng) {
        int max = Math.max(0, Math.min(12, TradeSettings.i("job.train.sprint.hurdles")));
        List<int[]> out = new ArrayList<>();
        if (max == 0 || goal.w - start.w < 12) return out;
        int lo = start.w + 4, hi = goal.w - 4, n = max <= 2 ? max : rng.nextInt(Math.max(2, max - 2), max);
        List<Integer> ws = new ArrayList<>();
        for (int tries = 0; tries < 60 && ws.size() < n; tries++) {
            int w = rng.nextInt(lo, hi);
            boolean far = true;
            for (int o : ws) if (Math.abs(o - w) < 3) { far = false; break; }
            if (far) ws.add(w);
        }
        Collections.sort(ws);
        for (int w : ws) out.add(new int[]{start.u, w});
        return out;
    }

    /** 0.5秒ごと: ゲートのランプを点ける・反応がなかった人を確定する・追い比べの時間切れを確定する。 */
    public synchronized List<Event> tick(long now) {
        List<Event> out = new ArrayList<>();
        for (Iterator<Map.Entry<String, GateRun>> it = gates.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, GateRun> e = it.next(); GateRun r = e.getValue();
            if (!r.lit && now >= r.litAt) { r.lit = true; out.add(new Event(e.getKey(), "いま!", true, true, r.site, r.st)); }
            else if (r.lit && now - r.litAt > 4000) {
                it.remove();
                Jobs.Res f = finish(e.getKey(), Game.GATE, 0, now, "反応なし");
                out.add(new Event(e.getKey(), "反応がありませんでした。" + f.msg, false, false, r.site, r.st));
            }
        }
        long win = TradeSettings.l("job.train.mash.sec") * 1000L;
        for (Iterator<Map.Entry<String, MashRun>> it = mashes.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, MashRun> e = it.next(); MashRun r = e.getValue();
            if (now - r.startMs >= win) {
                it.remove();
                Jobs.Res f = finish(e.getKey(), Game.MASH, TrainGames.mashGrade(r.count), now, r.count + "回");
                out.add(new Event(e.getKey(), f.msg, true, false, r.site, r.st));
            }
        }
        sprints.values().removeIf(r -> now - r.startMs > 120_000L);
        posts.values().removeIf(r -> now - r.startMs > 180_000L);
        return out;
    }

    /** ランプが点いている(または点いて待っている)ゲートの台か。 */
    public synchronized boolean lampOn(Hit hit) {
        for (GateRun r : gates.values()) if (r.lit && r.site == hit.site && r.st == hit.station) return true;
        return false;
    }

    /** 何か訓練の途中か(画面の種目・ゲート・追い比べ・坂路・ポスト巡り)。ダウンしたときの強制終了の判断に使う。 */
    public synchronized boolean active(String uuid) {
        return sessions.containsKey(uuid) || gates.containsKey(uuid) || sprints.containsKey(uuid) || mashes.containsKey(uuid) || posts.containsKey(uuid)
                || gateTries.containsKey(uuid) || mashTries.containsKey(uuid);
    }

    public synchronized void forget(String uuid) { sessions.remove(uuid); gates.remove(uuid); sprints.remove(uuid); mashes.remove(uuid); posts.remove(uuid); }

    // ------------------------------------------------------------------ 画面用

    /** その人の訓練のようす(種目・成績・能力値と訓練ポイント・残り回数)。 */
    public synchronized Map<String, Object> viewOf(String uuid, long now) {
        load();
        Jobs.Profile p = data.jobs.profile(uuid);
        List<Object> sl = new ArrayList<>();
        for (Site s : sites.values()) sl.add(Json.map("id", s.id, "name", s.name, "dim", s.dim, "x", (long) s.x, "y", (long) s.y, "z", (long) s.z, "built", s.built, "building", s.wantBuild));
        Map<String, Object> m = Json.map("on", TradeSettings.i("job.train.on") != 0, "sites", sl, "fee", TradeSettings.l("job.train.fee"));
        if (p == null || p.job == null || (p.job != Job.JOCKEY && p.job != Job.TRAINER)) return m;
        long used = p.trainDay == Jobs.dayKey(now) ? p.trainCount : 0;
        m.put("left", (long) dailyLeft(uuid, now)); m.put("max", (long) dailyMax(uuid)); m.put("used", used); m.put("total", p.trainTotal);
        List<Object> gl = new ArrayList<>();
        for (Game g : Game.values()) {
            if (g.job != p.job) continue;
            Long best = p.trainBest.get(g.name());
            int cur = p.stats.getOrDefault(g.stat, 0);
            double need = TradeSettings.get("job.train.need.base") + TradeSettings.get("job.train.need.perStat") * cur;
            gl.add(Json.map("id", g.name(), "label", g.label, "howto", g.howto, "world", g.world, "stat", g.stat, "statLabel", Jobs.STAT_LABEL.getOrDefault(g.stat, g.stat), "value", (long) cur,
                    "exp", Math.round(p.trainExp.getOrDefault(g.stat, 0.0) * 10) / 10.0, "need", Math.round(need * 10) / 10.0, "best", best == null ? "" : TrainGames.GRADE[(int) Math.max(0L, Math.min(4L, best))]));
        }
        m.put("games", gl);
        return m;
    }
}
