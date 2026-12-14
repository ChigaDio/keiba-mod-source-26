package com.keiba.core;

import com.keiba.core.Enums.Growth;
import com.keiba.core.Enums.Sex;
import com.keiba.core.Enums.Style;
import com.keiba.core.Jobs.GearKind;
import com.keiba.core.Jobs.Job;

import java.util.*;

/**
 * ジョブの依頼ボード: 馬主(だれでも)が報酬を預けて依頼を出し、そのジョブの人が引き受けて報酬を受け取る。
 *  ・GEAR(馬鉄屋へ): 指定の装備(種類・最低ランク)を作って納めてもらう。納められた装備は依頼主のものになる。
 *  ・APPRAISE(馬探屋へ): 自分の馬を、馬探屋のランクの見立て(牧場レベルより詳しいことがある)で見てもらう。
 *  ・HUNT(馬探屋へ・血統探し): 条件(性別・脚質・成長型・素質ランク)に合う野生の馬を捕まえて、引き渡してもらう。
 * 第4弾の拡張:
 *  ・指名: 特定のジョブの人だけに頼む(その人にだけ見える)。
 *  ・継続注文: 同じ依頼を、前の依頼が終わるたびに自動で出し続ける(回数ぶんの報酬を先に預かる)。GEAR・HUNTだけ。
 *  ・NPC依頼: 街の人(NPC)が、掲示板に依頼を出す(報酬はサーバーから)。GEAR(納めた装備は引き取られる)・APPRAISE(NPCの馬の鑑定)。
 *  ・信用: 依頼を完了するたびに、ジョブの人の信用点が増える(名指しの目安)。
 * 報酬は出したときに預かり(依頼主の所持金から引く)、完了で本人へ(手数料を引いて)、取り消し・期限切れで返す。
 * 設定: job.board.* (管理人Webの「ジョブ」)。計算と判定だけで、マイクラには触れない(引き渡した馬の移動は onMoved で知らせる)。
 */
public final class JobBoard {
    public enum Type { GEAR, APPRAISE, HUNT }
    public enum State { OPEN, DONE, CANCELLED, EXPIRED }
    public static final String NPC = "npc:";
    private static final String[] NPC_NAMES = {"牧場の旦那さん", "厩務員の源さん", "競馬好きの隠居さん", "旅の商人", "村の駒屋", "老舗の馬主さん", "見習いの娘さん", "元ジョッキーのおじさん", "港の馬喰さん", "山の牧童"};

    /** 依頼の内容(出すとき)。 */
    public static final class Spec {
        public Type type = Type.GEAR;
        public String kind = "", horseId = "", target = "";
        public int minRank = 1, times = 1, minQ = 1;
        public String sex = "", style = "", growth = "";   // 血統探しの条件(空=問わない)
        public long reward;
    }

    public static final class Req {
        public String id = "", owner = "", worker = "", kind = "", horseId = "", gearId = "", target = "", standingId = "", npcName = "";
        public String sex = "", style = "", growth = "", delivered = "";
        public int minQ = 1;
        public Type type = Type.GEAR;
        public State state = State.OPEN;
        public int minRank = 1;
        public long reward, createdMs, expiresMs, doneMs;
        public boolean npc;
        public List<String> result = new ArrayList<>();

        Map<String, Object> toMap() {
            return Json.map("id", id, "owner", owner, "worker", worker, "kind", kind, "horseId", horseId, "gearId", gearId, "type", type.name(), "state", state.name(),
                    "minRank", (long) minRank, "reward", reward, "createdMs", createdMs, "expiresMs", expiresMs, "doneMs", doneMs, "result", new ArrayList<Object>(result),
                    "target", target, "standingId", standingId, "npc", npc, "npcName", npcName, "sex", sex, "style", style, "growth", growth, "minQ", (long) minQ, "delivered", delivered);
        }
        static Req fromMap(Map<String, Object> m) {
            Req r = new Req();
            r.id = Json.str(m, "id", ""); r.owner = Json.str(m, "owner", ""); r.worker = Json.str(m, "worker", ""); r.kind = Json.str(m, "kind", "");
            r.horseId = Json.str(m, "horseId", ""); r.gearId = Json.str(m, "gearId", "");
            r.type = Json.en(m, "type", Type.class, Type.GEAR); r.state = Json.en(m, "state", State.class, State.OPEN);
            r.minRank = Math.max(1, Json.i(m, "minRank", 1)); r.reward = Json.l(m, "reward", 0); r.createdMs = Json.l(m, "createdMs", 0);
            r.expiresMs = Json.l(m, "expiresMs", 0); r.doneMs = Json.l(m, "doneMs", 0);
            r.target = Json.str(m, "target", ""); r.standingId = Json.str(m, "standingId", ""); r.npc = Json.b(m, "npc", false); r.npcName = Json.str(m, "npcName", "");
            r.sex = Json.str(m, "sex", ""); r.style = Json.str(m, "style", ""); r.growth = Json.str(m, "growth", ""); r.minQ = Math.max(1, Json.i(m, "minQ", 1)); r.delivered = Json.str(m, "delivered", "");
            for (Object o : Json.list(m, "result")) r.result.add(String.valueOf(o));
            return r;
        }
    }

    /** 継続注文。回数ぶんの報酬を先に預かり(escrow)、前の依頼が終わって間隔があくたびに、1件ずつ依頼を出す。 */
    public static final class Standing {
        public String id = "", owner = "", target = "";
        public Spec spec = new Spec();
        public int remaining, total, misses;
        public long escrow, nextMs, createdMs, doneMs;
        public boolean active = true;
        Map<String, Object> toMap() {
            return Json.map("id", id, "owner", owner, "target", target, "type", spec.type.name(), "kind", spec.kind, "minRank", (long) spec.minRank, "reward", spec.reward,
                    "sex", spec.sex, "style", spec.style, "growth", spec.growth, "minQ", (long) spec.minQ, "remaining", (long) remaining, "total", (long) total, "misses", (long) misses,
                    "escrow", escrow, "nextMs", nextMs, "createdMs", createdMs, "doneMs", doneMs, "active", active);
        }
        static Standing fromMap(Map<String, Object> m) {
            Standing s = new Standing();
            s.id = Json.str(m, "id", ""); s.owner = Json.str(m, "owner", ""); s.target = Json.str(m, "target", "");
            s.spec.type = Json.en(m, "type", Type.class, Type.GEAR); s.spec.kind = Json.str(m, "kind", ""); s.spec.minRank = Math.max(1, Json.i(m, "minRank", 1)); s.spec.reward = Json.l(m, "reward", 0);
            s.spec.sex = Json.str(m, "sex", ""); s.spec.style = Json.str(m, "style", ""); s.spec.growth = Json.str(m, "growth", ""); s.spec.minQ = Math.max(1, Json.i(m, "minQ", 1)); s.spec.target = s.target;
            s.remaining = Json.i(m, "remaining", 0); s.total = Json.i(m, "total", 0); s.misses = Json.i(m, "misses", 0); s.escrow = Json.l(m, "escrow", 0);
            s.nextMs = Json.l(m, "nextMs", 0); s.createdMs = Json.l(m, "createdMs", 0); s.doneMs = Json.l(m, "doneMs", 0); s.active = Json.b(m, "active", true);
            return s;
        }
    }

    private final GameData data;
    private Economy eco;
    private boolean loaded;
    private long seq, sseq;
    private final Map<String, Req> reqs = new LinkedHashMap<>();
    private final Map<String, Standing> stands = new LinkedHashMap<>();
    private final Map<String, Long> lastNpc = new HashMap<>();
    /** 引き渡した馬の持ち主が変わったことを知らせる(マイクラ側が馬の居場所を直す)。(馬, 前の持ち主, 新しい持ち主) */
    public volatile Trade.TriConsumer<Horse, String, String> onMoved = (h, a, b) -> { };

    public JobBoard(GameData data) { this.data = data; }

    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    private String name(String uuid) { return uuid.startsWith(NPC) ? uuid.substring(NPC.length()) : Players.nameOf(data, uuid); }
    private void tell(String uuid, String text, long now) { if (uuid != null && !uuid.isEmpty() && !uuid.startsWith(NPC)) data.log.add(uuid, "job", text, now); }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "jobboard");
        if (m == null) return;
        seq = Json.l(m, "seq", 0); sseq = Json.l(m, "sseq", 0);
        for (Object o : Json.list(m, "reqs")) if (o instanceof Map) { Req r = Req.fromMap((Map<String, Object>) o); if (!r.id.isEmpty()) reqs.put(r.id, r); }
        for (Object o : Json.list(m, "stands")) if (o instanceof Map) { Standing s = Standing.fromMap((Map<String, Object>) o); if (!s.id.isEmpty()) stands.put(s.id, s); }
        if (m.get("lastNpc") instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) m.get("lastNpc")).entrySet()) if (e.getValue() instanceof Number n) lastNpc.put(e.getKey(), n.longValue());
    }

    private void save() {
        List<Object> l = new ArrayList<>(), sl = new ArrayList<>();
        for (Req r : reqs.values()) l.add(r.toMap());
        for (Standing s : stands.values()) sl.add(s.toMap());
        data.store.putMap(Store.NS_META, "jobboard", Json.map("seq", seq, "sseq", sseq, "reqs", l, "stands", sl, "lastNpc", new LinkedHashMap<String, Object>(lastNpc)));
    }

    public static Job jobOf(Type t) { return t == Type.GEAR ? Job.FARRIER : Job.SCOUT; }
    public static long fee(long reward) { return Math.round(reward * Math.max(0, Math.min(50, TradeSettings.get("job.board.feePct"))) / 100.0); }

    public synchronized Req get(String id) { load(); return reqs.get(id); }
    public synchronized Standing standing(String id) { load(); return stands.get(id); }

    private static String sexLabel(String s) { return "COLT".equals(s) ? "牡" : "FILLY".equals(s) ? "牝" : ""; }
    private static String styleLabel(String s) { try { return s.isEmpty() ? "" : Style.valueOf(s).label; } catch (RuntimeException e) { return ""; } }
    private static String growthLabel(String s) { try { return s.isEmpty() ? "" : Growth.valueOf(s).label; } catch (RuntimeException e) { return ""; } }

    /** 血統探しの条件を、1行の文にする。 */
    public static String huntText(String sex, String style, String growth, int minQ) {
        List<String> p = new ArrayList<>();
        if (!sexLabel(sex).isEmpty()) p.add(sexLabel(sex) + "馬");
        if (!styleLabel(style).isEmpty()) p.add("脚質" + styleLabel(style));
        if (!growthLabel(growth).isEmpty()) p.add(growthLabel(growth) + "型");
        p.add("素質★" + Math.max(1, minQ) + "以上");
        return "野生の馬(" + String.join("・", p) + ")";
    }

    /** 野生の馬 h が条件に合うか。合わなければ理由。 */
    public static String huntCheck(Horse h, String sex, String style, String growth, int minQ) {
        if (!sex.isEmpty() && !sex.equals(h.sex.name())) return "性別が合いません(" + sexLabel(sex) + "馬の依頼です)";
        if (!style.isEmpty() && !style.equals(h.style.name())) return "脚質が合いません(" + styleLabel(style) + "の依頼です)";
        if (!growth.isEmpty() && !growth.equals(h.growth.name())) return "成長型が合いません(" + growthLabel(growth) + "の依頼です)";
        if (h.wildQ < Math.max(1, minQ)) return "素質が足りません(★" + Math.max(1, minQ) + "以上の依頼です" + (h.wildQ <= 0 ? "。この馬は素質の記録がありません" : "。この馬は★" + h.wildQ) + ")";
        return null;
    }

    // ------------------------------------------------------------------ 出す・取り消す

    public synchronized Jobs.Res post(String owner, Type type, String kind, int minRank, String horseId, long reward, long now) {
        Spec s = new Spec(); s.type = type == null ? Type.GEAR : type; s.kind = kind == null ? "" : kind; s.minRank = minRank; s.horseId = horseId == null ? "" : horseId; s.reward = reward;
        if (type == null) return new Jobs.Res(false, "依頼の種類が不正です", "");
        return post(owner, s, now);
    }

    /** 検査して、内容の文(what)を返す。問題があれば null と理由。 */
    private String validate(String owner, Spec s, String[] why) {
        long lo = s.type == Type.HUNT ? Math.max(TradeSettings.l("job.board.rewardMin"), TradeSettings.l("job.board.hunt.rewardMin")) : TradeSettings.l("job.board.rewardMin"), hi = TradeSettings.l("job.board.rewardMax");
        if (s.reward < lo) { why[0] = "報酬は " + Money.fmt(lo) + " 以上にしてください"; return null; }
        if (s.reward > hi) { why[0] = "報酬は " + Money.fmt(hi) + " までです"; return null; }
        s.minRank = Math.max(1, Math.min(Jobs.MAX_RANK, s.minRank));
        if (!s.target.isEmpty()) {
            Jobs.Profile tp = data.jobs.profile(s.target);
            if (s.target.equals(owner)) { why[0] = "自分には頼めません"; return null; }
            if (tp == null || tp.job != jobOf(s.type)) { why[0] = "その人は" + jobOf(s.type).label + "ではありません"; return null; }
            if (tp.rank < s.minRank) { why[0] = "その人はランク" + tp.rank + "です(ランク" + s.minRank + "以上の依頼です)"; return null; }
        }
        if (s.type == Type.GEAR) {
            GearKind k; try { k = GearKind.valueOf(s.kind); } catch (RuntimeException e) { why[0] = "その装備はありません"; return null; }
            s.kind = k.name();
            return k.label + (s.minRank > 1 ? "(ランク" + s.minRank + "以上の作)" : "");
        }
        if (s.type == Type.HUNT) {
            if (!s.sex.isEmpty() && sexLabel(s.sex).isEmpty()) { why[0] = "性別の条件が不正です"; return null; }
            if (!s.style.isEmpty() && styleLabel(s.style).isEmpty()) { why[0] = "脚質の条件が不正です"; return null; }
            if (!s.growth.isEmpty() && growthLabel(s.growth).isEmpty()) { why[0] = "成長型の条件が不正です"; return null; }
            s.minQ = Math.max(1, Math.min(5, s.minQ));
            return huntText(s.sex, s.style, s.growth, s.minQ);
        }
        Horse h = data.horse(s.horseId);
        if (h == null || h.deceased || !owner.equals(h.ownerUuid)) { why[0] = "見てもらえるのは、自分の馬だけです"; return null; }
        for (Req x : reqs.values()) if (x.state == State.OPEN && x.type == Type.APPRAISE && x.horseId.equals(s.horseId)) { why[0] = "その馬の鑑定は、もう依頼中です"; return null; }
        s.horseId = h.id;
        return h.name + " の鑑定";
    }

    public synchronized Jobs.Res post(String owner, Spec s, long now) {
        load();
        if (!Jobs.enabled()) return new Jobs.Res(false, "ジョブは、いまお休み中です", "");
        if (s == null || s.type == null) return new Jobs.Res(false, "依頼の種類が不正です", "");
        String[] why = {""};
        String what = validate(owner, s, why);
        if (what == null) return new Jobs.Res(false, why[0], "");
        if (s.times > 1) return postStanding(owner, s, what, now);
        int open = 0;
        for (Req r : reqs.values()) if (r.owner.equals(owner) && r.state == State.OPEN && r.standingId.isEmpty()) open++;
        if (open >= TradeSettings.i("job.board.maxOpen")) return new Jobs.Res(false, "出せる依頼は、同時に " + TradeSettings.i("job.board.maxOpen") + "件までです", "");
        if (!eco().withdraw(owner, s.reward)) return new Jobs.Res(false, "所持金が足りません(報酬 " + Money.fmt(s.reward) + " を預けます)", "");
        Req r = make(owner, s, now);
        reqs.put(r.id, r);
        save();
        if (!s.target.isEmpty()) tell(s.target, "📋 " + name(owner) + " さんから、あなたに指名の依頼が届きました: " + what + "(報酬 " + Money.fmt(s.reward) + ")。ジョブの「依頼ボード」を見てください", now);
        return new Jobs.Res(true, "依頼を出しました: " + what + (s.target.isEmpty() ? "" : "(" + name(s.target) + " さんを指名)") + "(報酬 " + Money.fmt(s.reward) + "を預かりました)", r.id);
    }

    private Req make(String owner, Spec s, long now) {
        Req r = new Req();
        r.id = "q" + (++seq);
        r.type = s.type; r.owner = owner; r.reward = s.reward; r.createdMs = now; r.kind = s.kind; r.horseId = s.horseId; r.target = s.target;
        r.minRank = s.minRank; r.sex = s.sex; r.style = s.style; r.growth = s.growth; r.minQ = s.minQ;
        r.expiresMs = now + TradeSettings.l("job.board.expireHours") * 3_600_000L;
        return r;
    }

    private Jobs.Res postStanding(String owner, Spec s, String what, long now) {
        if (s.type == Type.APPRAISE) return new Jobs.Res(false, "鑑定は、継続注文にできません(馬ごとの依頼です)", "");
        int max = TradeSettings.i("job.board.stand.maxOpen");
        if (max <= 0) return new Jobs.Res(false, "継続注文は、いま使えません", "");
        int n = 0; for (Standing x : stands.values()) if (x.owner.equals(owner) && x.active) n++;
        if (n >= max) return new Jobs.Res(false, "継続注文は、同時に " + max + "件までです", "");
        int times = Math.min(s.times, TradeSettings.i("job.board.stand.maxTimes"));
        long total = s.reward * times;
        if (!eco().withdraw(owner, total)) return new Jobs.Res(false, "所持金が足りません(" + times + "回ぶん " + Money.fmt(total) + " を預けます)", "");
        Standing st = new Standing();
        st.id = "s" + (++sseq); st.owner = owner; st.target = s.target; st.spec = s; st.remaining = times; st.total = times; st.escrow = total; st.createdMs = now; st.nextMs = now;
        stands.put(st.id, st);
        spawn(st, now);
        save();
        if (!s.target.isEmpty()) tell(s.target, "📋 " + name(owner) + " さんから、あなたに継続の注文が届きました: " + what + "(" + times + "回・1回 " + Money.fmt(s.reward) + ")", now);
        return new Jobs.Res(true, "継続注文を出しました: " + what + "(1回 " + Money.fmt(s.reward) + " × " + times + "回。" + Money.fmt(total) + "を預かりました)", st.id);
    }

    /** 継続注文の1回ぶんを、ボードに出す(報酬は注文の預かりから移す)。 */
    private void spawn(Standing st, long now) {
        Spec s = st.spec;
        Req r = make(st.owner, s, now);
        r.standingId = st.id; r.reward = s.reward;
        st.escrow -= s.reward; st.remaining--;
        st.nextMs = Ops.after(now, TradeSettings.l("job.board.stand.everyMin") * 60_000L);
        reqs.put(r.id, r);
    }

    public synchronized Jobs.Res cancel(String owner, String id, long now) {
        load();
        Req r = reqs.get(id);
        if (r != null && r.owner.equals(owner) && !r.standingId.isEmpty() && r.state == State.OPEN) return cancelStanding(owner, r.standingId, now);
        if (r == null || !r.owner.equals(owner)) return new Jobs.Res(false, "その依頼はありません", "");
        if (r.state != State.OPEN) return new Jobs.Res(false, "もう終わっている依頼です", "");
        r.state = State.CANCELLED; r.doneMs = now;
        eco().deposit(owner, r.reward);
        save();
        return new Jobs.Res(true, "依頼を取り消しました(報酬 " + Money.fmt(r.reward) + " を返しました)", id);
    }

    /** 継続注文をやめる。いま出ている依頼と、残りの預かりが返る。 */
    public synchronized Jobs.Res cancelStanding(String owner, String sid, long now) {
        load();
        Standing st = stands.get(sid);
        if (st == null || !st.owner.equals(owner)) return new Jobs.Res(false, "その注文はありません", "");
        if (!st.active) return new Jobs.Res(false, "もう終わっている注文です", "");
        long back = st.escrow;
        for (Req r : reqs.values()) if (st.id.equals(r.standingId) && r.state == State.OPEN) { r.state = State.CANCELLED; r.doneMs = now; back += r.reward; }
        st.active = false; st.escrow = 0; st.remaining = 0; st.doneMs = now;
        if (back > 0) eco().deposit(owner, back);
        save();
        return new Jobs.Res(true, "継続注文をやめました(預かっていた " + Money.fmt(back) + " を返しました)", sid);
    }

    // ------------------------------------------------------------------ 引き受ける

    private String check(Req r, String worker, Jobs.Profile p) {
        if (r == null) return "その依頼はありません";
        if (r.state != State.OPEN) return "その依頼は、もう終わっています";
        if (r.owner.equals(worker)) return "自分の依頼は引き受けられません";
        if (!r.target.isEmpty() && !r.target.equals(worker)) return "この依頼は、指名された人だけが引き受けられます";
        if (p == null || p.job != jobOf(r.type)) return jobOf(r.type).label + "の依頼です";
        if (p.rank < r.minRank) return "ランク" + r.minRank + "以上の" + jobOf(r.type).label + "だけが引き受けられます";
        return null;
    }

    private void finish(Req r, String worker, long now) {
        r.state = State.DONE; r.worker = worker; r.doneMs = now;
        long pay = r.reward - fee(r.reward);
        eco().deposit(worker, pay);   // NPCの依頼の報酬は、サーバーから出る
        long bonus = 0;
        Jobs.Profile p = data.jobs.profile(worker);
        if (p != null && data.fair != null) {
            bonus = Math.round(r.reward * data.fair.forgeBoardPct(now));
            if (bonus > 0 && r.type == Type.GEAR) eco().deposit(worker, bonus); else bonus = 0;
        }
        if (p != null) p.rep += TradeSettings.l("job.board.rep.perDone");
        data.jobs.addXp(worker, TradeSettings.l("job.xp.board"), now);
        if (p != null) data.jobs.touch();
        tell(worker, "📋 依頼を完了しました: 報酬 " + Money.fmt(pay) + "(手数料 " + Money.fmt(fee(r.reward)) + ")" + (bonus > 0 ? "・名工フェアの上乗せ " + Money.fmt(bonus) : ""), now);
    }

    /** 馬鉄屋: 自分の装備 gearId を納める(種類と最低ランクが合うもの)。 */
    public synchronized Jobs.Res fulfillGear(String worker, String id, String gearId, long now) {
        load();
        Req r = reqs.get(id);
        Jobs.Profile p = data.jobs.profile(worker);
        String bad = check(r, worker, p);
        if (bad != null) return new Jobs.Res(false, bad, "");
        if (r.type != Type.GEAR) return new Jobs.Res(false, "これは装備の依頼ではありません", "");
        JobCraft.Gear g = data.craft.gear(gearId);
        if (g == null || !g.holder.equals(worker)) return new Jobs.Res(false, "納める装備を選んでください", "");
        if (!g.kind.name().equals(r.kind)) return new Jobs.Res(false, "種類が違います(" + GearKind.valueOf(r.kind).label + "の依頼です)", "");
        if (g.makerRank < r.minRank) return new Jobs.Res(false, "ランク" + r.minRank + "以上の作の装備が必要です(これはランク" + g.makerRank + ")", "");
        Jobs.Res t = data.craft.giveGear(worker, r.owner, gearId);
        if (!t.ok) return t;
        r.gearId = gearId;
        finish(r, worker, now);
        save();
        tell(r.owner, "📋 " + GearKind.valueOf(r.kind).label + " が納められました(" + name(worker) + " さん)。装備はマイページの「ジョブ→装備」にあります", now);
        return new Jobs.Res(true, "納めました。報酬 " + Money.fmt(r.reward - fee(r.reward)) + " を受け取りました", id);
    }

    /** NPCの鑑定の馬: 依頼のIDから決まる(誰が見ても同じ馬)。 */
    private Horse npcHorse(Req r, long now) {
        long seed = r.id.hashCode() * 2654435761L + r.createdMs;
        Rng rng = new Rng(seed);
        double lvl = TradeSettings.get("job.scout.qualityBase") + TradeSettings.get("job.scout.qualityStep") * (rng.nextInt(4));
        Horse h = StarterHorses.foal(seed, rng.chance(0.5) ? Sex.COLT : Sex.FILLY, now - Math.round((0.6 + rng.nextDouble() * 1.2) * Training.CFG.yearMs), "npc-" + r.id, data.skills, (int) Math.round(lvl));
        return h;
    }

    /** 馬探屋: 依頼の馬を、自分のランクの見立てで見る。見立ては依頼主に届く。 */
    public synchronized Jobs.Res fulfillAppraise(String worker, String id, long now) {
        load();
        Req r = reqs.get(id);
        Jobs.Profile p = data.jobs.profile(worker);
        String bad = check(r, worker, p);
        if (bad != null) return new Jobs.Res(false, bad, "");
        if (r.type != Type.APPRAISE) return new Jobs.Res(false, "これは鑑定の依頼ではありません", "");
        Horse h;
        if (r.npc) h = npcHorse(r, now);
        else {
            h = data.horse(r.horseId);
            if (h == null || h.deceased || !r.owner.equals(h.ownerUuid)) {
                r.state = State.CANCELLED; r.doneMs = now; eco().deposit(r.owner, r.reward); save();
                return new Jobs.Res(false, "その馬はもう依頼主の馬ではないので、依頼は取り下げられました", "");
            }
        }
        List<String> notes = Appraisal.comments(h, Jobs.scoutLevel(p.rank), worker, now);
        r.result = new ArrayList<>(notes);
        finish(r, worker, now);
        save();
        tell(r.owner, "📋 " + h.name + " の鑑定が届きました(" + name(worker) + " さん・ランク" + p.rank + "): " + String.join(" / ", notes), now);
        return new Jobs.Res(true, "鑑定しました。報酬 " + Money.fmt(r.reward - fee(r.reward)) + " を受け取りました", id);
    }

    /** 馬探屋(血統探し): 捕まえた野生の馬 horseId を、依頼主へ引き渡す。 */
    public synchronized Jobs.Res fulfillHunt(String worker, String id, String horseId, long now) {
        load();
        Req r = reqs.get(id);
        Jobs.Profile p = data.jobs.profile(worker);
        String bad = check(r, worker, p);
        if (bad != null) return new Jobs.Res(false, bad, "");
        if (r.type != Type.HUNT) return new Jobs.Res(false, "これは血統探しの依頼ではありません", "");
        Horse h = data.horse(horseId);
        if (h == null || h.deceased || !worker.equals(h.ownerUuid)) return new Jobs.Res(false, "渡す馬を選んでください(自分の馬だけ)", "");
        if (!h.caught) return new Jobs.Res(false, "渡せるのは、自分で野生から捕まえた馬だけです", "");
        String cond = huntCheck(h, r.sex, r.style, r.growth, r.minQ);
        if (cond != null) return new Jobs.Res(false, cond, "");
        if (!h.saleRef.isEmpty()) return new Jobs.Res(false, "売りに出している馬は渡せません", "");
        if (!h.clubId.isEmpty()) return new Jobs.Res(false, "一口馬主・シンジケートの馬は渡せません", "");
        if (h.location != Enums.Location.FARM) return new Jobs.Res(false, "牧場にいない馬は渡せません", "");
        if (!h.registeredRaceId.isEmpty()) return new Jobs.Res(false, "レースに登録している馬は渡せません", "");
        int n = 0; for (Horse x : data.horsesOf(r.owner)) if (!x.deceased) n++;
        if (n >= Ranch.maxHorses) return new Jobs.Res(false, "依頼主の牧場がいっぱいなので、いまは渡せません", "");
        String from = h.ownerUuid;
        data.craft.releaseHorse(h.id);   // 着けていた装備は、馬探屋の手元に戻る
        h.ownerUuid = r.owner; h.ownerName = name(r.owner);
        h.saleRef = ""; h.location = Enums.Location.FARM; h.farmPos = ""; h.registeredRaceId = ""; h.studAvailable = false; h.caught = false;
        data.saveHorse(h);
        Valuation.invalidate(data);
        try { onMoved.accept(h, from, r.owner); } catch (RuntimeException ignored) { }
        r.delivered = h.id; r.result = new ArrayList<>(List.of(h.name + "(" + h.sex.label + "・素質★" + h.wildQ + ")"));
        finish(r, worker, now);
        save();
        tell(r.owner, "📋 探していた馬「" + h.name + "」が届きました(" + name(worker) + " さん)。牧場にいます", now);
        return new Jobs.Res(true, "「" + h.name + "」を渡しました。報酬 " + Money.fmt(r.reward - fee(r.reward)) + " を受け取りました", id);
    }

    // ------------------------------------------------------------------ 期限・継続注文・NPC依頼

    public synchronized void tick(long now) {
        load();
        boolean ch = false;
        for (Iterator<Req> it = reqs.values().iterator(); it.hasNext(); ) {
            Req r = it.next();
            if (r.state == State.OPEN && now >= r.expiresMs) {
                r.state = State.EXPIRED; r.doneMs = now; ch = true;
                Standing st = r.standingId.isEmpty() ? null : stands.get(r.standingId);
                if (r.npc) { /* NPCの依頼は、お金が動いていない */ }
                else if (st != null && st.active) {   // 継続注文: 報酬は注文に戻して、次の間隔でもう一度出す(続けて誰も受けないときは終わる)
                    st.escrow += r.reward; st.remaining++; st.misses++;
                    if (st.misses >= 3) endStanding(st, now, "3回続けて、引き受ける人がいなかったため");
                } else eco().deposit(r.owner, r.reward);
                tell(r.owner, "📋 依頼の期限が切れました。" + (st != null && st.active ? "継続注文は、また次の間隔で出ます" : "報酬 " + Money.fmt(r.reward) + " を返しました"), now);
            } else if (r.state != State.OPEN && now - r.doneMs > 7 * 86_400_000L) { it.remove(); ch = true; }
        }
        for (Standing st : new ArrayList<>(stands.values())) {
            if (!st.active) { if (now - st.doneMs > 7 * 86_400_000L) { stands.remove(st.id); ch = true; } continue; }
            boolean open = false;
            for (Req r : reqs.values()) if (st.id.equals(r.standingId) && r.state == State.OPEN) open = true;
            if (open) continue;
            if (st.remaining <= 0) { endStanding(st, now, "全部の依頼が終わったため"); ch = true; continue; }
            if (now >= st.nextMs) { spawn(st, now); ch = true; }
        }
        if (tickNpc(now)) ch = true;
        if (ch) save();
    }

    private void endStanding(Standing st, long now, String why) {
        st.active = false; st.doneMs = now;
        if (st.escrow > 0) { eco().deposit(st.owner, st.escrow); tell(st.owner, "📋 継続注文が終わりました(" + why + ")。残りの預かり " + Money.fmt(st.escrow) + " を返しました", now); }
        else tell(st.owner, "📋 継続注文が終わりました(" + why + ")", now);
        st.escrow = 0; st.remaining = 0;
    }

    /** NPC依頼: ジョブごとに、決めた数まで・決めた間隔で出す。報酬はサーバーから。 */
    private boolean tickNpc(long now) {
        if (!Jobs.enabled() || TradeSettings.i("job.board.npc.on") == 0 || TradeSettings.l("job.board.npc.reward") <= 0) return false;
        boolean ch = false;
        long every = TradeSettings.l("job.board.npc.everyMin") * 60_000L;
        for (Job j : new Job[]{Job.FARRIER, Job.SCOUT}) {
            int open = 0;
            for (Req r : reqs.values()) if (r.npc && r.state == State.OPEN && jobOf(r.type) == j) open++;
            if (open >= TradeSettings.i("job.board.npc.keep")) continue;
            Long last = lastNpc.get(j.name());
            if (last != null && Ops.elapsed(last, now) < every) continue;
            Rng rng = new Rng(now / 1000 * 31 + seq * 7 + j.ordinal());
            Req r = new Req();
            r.id = "q" + (++seq); r.npc = true; r.owner = NPC + NPC_NAMES[rng.nextInt(NPC_NAMES.length)]; r.createdMs = now;
            r.expiresMs = Ops.after(now, TradeSettings.l("job.board.npc.expireMin") * 60_000L);
            r.minRank = 1 + rng.nextInt(3);
            r.reward = Math.round(TradeSettings.get("job.board.npc.reward") * (1 + 0.6 * (r.minRank - 1)) * (0.85 + 0.3 * rng.nextDouble()));
            if (j == Job.FARRIER) { r.type = Type.GEAR; { List<GearKind> ok = new ArrayList<>(); for (GearKind gk : GearKind.values()) if (!gk.art() && gk.minRank <= 3) ok.add(gk); r.kind = ok.get(rng.nextInt(ok.size())).name(); } }
            else { r.type = Type.APPRAISE; }
            reqs.put(r.id, r);
            lastNpc.put(j.name(), now);
            ch = true;
        }
        return ch;
    }

    /** NPCの装備依頼の納品(装備は引き取られて消える)。 */
    public synchronized Jobs.Res fulfillNpcGear(String worker, String id, String gearId, long now) { return fulfillGear(worker, id, gearId, now); }

    // ------------------------------------------------------------------ 画面用

    private String whatOf(Req r) {
        if (r.type == Type.GEAR) return GearKind.valueOf(r.kind).label;
        if (r.type == Type.HUNT) return huntText(r.sex, r.style, r.growth, r.minQ);
        if (r.npc) return "馬の鑑定(" + name(r.owner) + "の馬)";
        Horse h = r.horseId.isEmpty() ? null : data.horse(r.horseId);
        return (h == null ? "(馬)" : h.name) + " の鑑定";
    }

    public synchronized Map<String, Object> view(Req r, String viewer, long now) {
        Jobs.Profile p = data.jobs.profile(viewer);
        Job need = jobOf(r.type);
        return Json.map("id", r.id, "type", r.type.name(), "job", need.name(), "jobLabel", need.label, "what", whatOf(r), "kind", r.kind, "minRank", (long) r.minRank,
                "reward", r.reward, "pay", r.reward - fee(r.reward), "owner", name(r.owner), "mine", r.owner.equals(viewer), "state", r.state.name(), "npc", r.npc,
                "sex", r.sex, "style", r.style, "growth", r.growth, "target", r.target.isEmpty() ? "" : name(r.target), "toMe", r.target.equals(viewer) && !viewer.isEmpty(), "standing", !r.standingId.isEmpty(), "minQ", (long) r.minQ,
                "leftMin", Math.max(0, Ops.elapsed(now, r.expiresMs) / 60_000L), "worker", r.worker.isEmpty() ? "" : name(r.worker), "result", new ArrayList<Object>(r.result),
                "canTake", r.state == State.OPEN && !r.owner.equals(viewer) && (r.target.isEmpty() || r.target.equals(viewer)) && p != null && p.job == need && p.rank >= r.minRank,
                "bonusPct", data.fair == null || r.type != Type.GEAR ? 0.0 : data.fair.forgeBoardPct(now) * 100.0);
    }

    private Map<String, Object> standView(Standing s, long now) {
        Spec sp = s.spec;
        String what = sp.type == Type.GEAR ? GearKind.valueOf(sp.kind).label : huntText(sp.sex, sp.style, sp.growth, sp.minQ);
        return Json.map("id", s.id, "type", sp.type.name(), "what", what, "reward", sp.reward, "remaining", (long) s.remaining, "total", (long) s.total, "escrow", s.escrow, "active", s.active,
                "target", s.target.isEmpty() ? "" : name(s.target), "minRank", (long) sp.minRank, "nextInMin", s.active ? Math.max(0, Ops.elapsed(now, s.nextMs) / 60_000L) : 0L);
    }

    /** 名指しできる人(そのジョブに就いている人): 信用・ランク・受付中かどうか。 */
    public synchronized List<Object> candidates(Job j, String viewer) {
        List<Object> l = new ArrayList<>();
        List<Jobs.Profile> ps = new ArrayList<>();
        for (String u : data.jobs.members(j)) { Jobs.Profile p = data.jobs.profile(u); if (p != null && !u.equals(viewer)) ps.add(p); }
        ps.sort((a, b) -> Long.compare(b.rep, a.rep));
        for (Jobs.Profile p : ps) { if (l.size() >= 30) break; l.add(Json.map("uuid", p.uuid, "name", name(p.uuid), "rank", (long) p.rank, "rep", p.rep, "accepting", p.accepting)); }
        return l;
    }

    /** 画面用: 自分が出した依頼(終わったものも少し)と継続注文、自分のジョブで引き受けられる依頼。 */
    public synchronized Map<String, Object> viewOf(String viewer, long now) {
        load();
        List<Object> mine = new ArrayList<>(), open = new ArrayList<>(), st = new ArrayList<>();
        Jobs.Profile p = data.jobs.profile(viewer);
        List<Req> all = new ArrayList<>(reqs.values());
        all.sort(Comparator.comparingLong((Req x) -> -x.createdMs));
        for (Req r : all) {
            if (r.owner.equals(viewer)) { if (mine.size() < 30) mine.add(view(r, viewer, now)); }
            else if (r.state == State.OPEN && p != null && p.job == jobOf(r.type) && (r.target.isEmpty() || r.target.equals(viewer)) && open.size() < 40) open.add(view(r, viewer, now));
        }
        open.sort((a, b) -> Boolean.compare(Json.b((Map<String, Object>) b, "toMe", false), Json.b((Map<String, Object>) a, "toMe", false)));   // 自分への指名を先頭に
        for (Standing s : stands.values()) if (s.owner.equals(viewer) && (s.active || now - s.doneMs < 86_400_000L)) st.add(standView(s, now));
        return Json.map("mine", mine, "open", open, "standing", st, "maxOpen", TradeSettings.l("job.board.maxOpen"), "rewardMin", TradeSettings.l("job.board.rewardMin"),
                "rewardMax", TradeSettings.l("job.board.rewardMax"), "feePct", TradeSettings.get("job.board.feePct"), "expireHours", TradeSettings.l("job.board.expireHours"),
                "standMax", TradeSettings.l("job.board.stand.maxOpen"), "standTimes", TradeSettings.l("job.board.stand.maxTimes"), "standEveryMin", TradeSettings.l("job.board.stand.everyMin"),
                "huntRewardMin", Math.max(TradeSettings.l("job.board.rewardMin"), TradeSettings.l("job.board.hunt.rewardMin")), "rep", p == null ? 0L : p.rep);
    }
}
