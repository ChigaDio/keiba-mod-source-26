package com.keiba.core;

import com.keiba.core.Jobs.GearKind;
import com.keiba.core.Jobs.Job;

import java.util.*;

/**
 * 馬鉄屋の装備(蹄鉄・ハミ・鞍)。耐久つきで、走るたびにすり減り、馬鉄屋に直してもらう。
 * 作れるのは馬鉄屋だけ。店(棚)に値段をつけて並べると、誰でも買える。馬に着けると、レースのとき能力が少し底上げされる
 * (効果は作った馬鉄屋のランクで決まり、合計は上限つき)。
 * 材料(マイクラのアイテム)を減らすのは mc 側。ここは料金・耐久・効果の計算と保存だけ。
 */
public final class JobCraft {
    /** 装備は、蹄鉄(3種のうち1つ)・ハミ・鞍の3つの枠に着ける。 */
    public static String slotOf(GearKind k) { return k.slot; }

    public static final class Gear {
        public String id = "", maker = "", holder = "", horseId = "";
        public GearKind kind = GearKind.SHOE_TURF;
        public int makerRank = 1, maxDur = 30;
        public boolean tough;
        /** 作った馬鉄屋のスキルによる、効果の上乗せ(割合)とすり減りの増減(割合)。作ったときに決まる。 */
        public double eff, wear;
        public double dur = 30;
        /** 0=店に並べていない */
        public long price;
        public long createdMs;

        public boolean broken() { return dur <= 0.0001; }
        public Map<String, Object> toMap() {
            return Json.map("id", id, "maker", maker, "holder", holder, "horseId", horseId, "kind", kind.name(), "makerRank", (long) makerRank, "maxDur", (long) maxDur,
                    "tough", tough, "eff", eff, "wear", wear, "dur", dur, "price", price, "createdMs", createdMs);
        }
        static Gear fromMap(Map<String, Object> m) {
            Gear g = new Gear();
            g.id = Json.str(m, "id", ""); g.maker = Json.str(m, "maker", ""); g.holder = Json.str(m, "holder", ""); g.horseId = Json.str(m, "horseId", "");
            g.kind = Json.en(m, "kind", GearKind.class, GearKind.SHOE_TURF); g.makerRank = Math.max(1, Json.i(m, "makerRank", 1)); g.maxDur = Math.max(1, Json.i(m, "maxDur", 30));
            g.tough = Json.b(m, "tough", false); g.eff = Json.d(m, "eff", 0); g.wear = Json.d(m, "wear", 0); g.dur = Json.d(m, "dur", g.maxDur); g.price = Json.l(m, "price", 0); g.createdMs = Json.l(m, "createdMs", 0);
            return g;
        }
    }

    /** 材料(マイクラのアイテム → 個数)。「材料の節約」スキルがあれば、2個以上のものが1つずつ減る。 */
    public static Map<String, Integer> materials(GearKind k, boolean save) {
        Map<String, Integer> m = new LinkedHashMap<>();
        switch (k) {
            case SHOE_TURF: m.put("minecraft:iron_ingot", 3); m.put("minecraft:wheat", 2); break;
            case SHOE_DIRT: m.put("minecraft:iron_ingot", 3); m.put("minecraft:brick", 2); break;
            case SHOE_WET: m.put("minecraft:iron_ingot", 3); m.put("minecraft:slime_ball", 2); break;
            case BIT: m.put("minecraft:iron_ingot", 2); m.put("minecraft:string", 2); break;
            case SADDLE: m.put("minecraft:leather", 5); m.put("minecraft:iron_ingot", 1); m.put("minecraft:string", 2); break;
            case LIGHT_SHOE: m.put("minecraft:iron_ingot", 2); m.put("minecraft:feather", 2); break;
            case HEAVY_SHOE: m.put("minecraft:iron_ingot", 5); m.put("minecraft:slime_ball", 1); break;
            case SNAFFLE: m.put("minecraft:iron_ingot", 2); m.put("minecraft:leather", 1); m.put("minecraft:string", 1); break;
            case RACING_SADDLE: m.put("minecraft:leather", 6); m.put("minecraft:iron_ingot", 2); m.put("minecraft:white_wool", 1); m.put("minecraft:string", 2); break;
            case BLINKERS: m.put("minecraft:leather", 2); m.put("minecraft:string", 2); m.put("minecraft:iron_nugget", 2); break;
            case HOOD: m.put("minecraft:white_wool", 3); m.put("minecraft:string", 1); break;
            case SHADOW_ROLL: m.put("minecraft:white_wool", 2); m.put("minecraft:leather", 1); m.put("minecraft:string", 1); break;
            case BANDAGE: m.put("minecraft:white_wool", 2); m.put("minecraft:string", 2); break;
            case PROTECTOR: m.put("minecraft:leather", 3); m.put("minecraft:iron_ingot", 1); m.put("minecraft:slime_ball", 1); break;
            case COOLING_BOOTS: m.put("minecraft:leather", 2); m.put("minecraft:snowball", 4); m.put("minecraft:iron_ingot", 1); break;
            case BLANKET: m.put("minecraft:white_wool", 4); m.put("minecraft:string", 1); break;
            case GIRTH: m.put("minecraft:leather", 3); m.put("minecraft:iron_ingot", 1); m.put("minecraft:string", 1); break;
            case NUMBER_CLOTH: m.put("minecraft:white_wool", 1); m.put("minecraft:string", 2); break;
            case CHARM_LUCK: m.put("minecraft:lapis_lazuli", 2); m.put("minecraft:gold_nugget", 3); m.put("minecraft:leather", 1); break;
            default: m.put("minecraft:gold_nugget", 4); m.put("minecraft:iron_ingot", 1); m.put("minecraft:string", 1); break;   // BELL
        }
        if (save) for (Map.Entry<String, Integer> e : m.entrySet()) if (e.getValue() > 1) e.setValue(e.getValue() - 1);
        return m;
    }

    private final GameData data;
    private Economy eco;
    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    private boolean loaded;
    private long seq;
    private final Map<String, Gear> gears = new LinkedHashMap<>();

    public JobCraft(GameData data) { this.data = data; }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "jobgear");
        if (m == null) return;
        seq = Json.l(m, "seq", 0);
        for (Object o : Json.list(m, "gears")) if (o instanceof Map) { Gear g = Gear.fromMap((Map<String, Object>) o); if (!g.id.isEmpty()) gears.put(g.id, g); }
    }

    private void save() {
        List<Object> l = new ArrayList<>();
        for (Gear g : gears.values()) l.add(g.toMap());
        data.store.putMap(Store.NS_META, "jobgear", Json.map("seq", seq, "gears", l));
    }

    private String name(String uuid) { return Players.nameOf(data, uuid); }
    private void tell(String uuid, String text, long now) { if (uuid != null && !uuid.isEmpty()) data.log.add(uuid, "job", text, now); }

    public synchronized Gear gear(String id) { load(); return gears.get(id); }

    /** 依頼ボードの納品: 装備の持ち主を変える(馬に着けていない・壊れていない・店に出していないもの。出していれば棚から下ろす)。 */
    synchronized Jobs.Res giveGear(String from, String to, String id) {
        load();
        Gear g = gears.get(id);
        if (g == null || !g.holder.equals(from)) return new Jobs.Res(false, "その装備は、あなたのものではありません", "");
        if (!g.horseId.isEmpty()) return new Jobs.Res(false, "馬に着けている装備は納められません(先にはずしてください)", "");
        if (g.broken()) return new Jobs.Res(false, "壊れた装備は納められません", "");
        if (to.startsWith("npc:")) gears.remove(id);   // 街の人(NPC)に納めた装備は、引き取られて消える
        else { g.holder = to; g.price = 0; }
        save();
        return new Jobs.Res(true, "", id);
    }
    public synchronized List<Gear> gearsOf(String holder) {
        load();
        List<Gear> l = new ArrayList<>();
        for (Gear g : gears.values()) if (g.holder.equals(holder)) l.add(g);
        return l;
    }
    public synchronized List<Gear> shelf() {
        load();
        List<Gear> l = new ArrayList<>();
        for (Gear g : gears.values()) if (g.price > 0 && g.horseId.isEmpty()) l.add(g);
        l.sort(Comparator.comparingLong((Gear g) -> g.price));
        return l;
    }
    public synchronized List<Gear> onHorse(String horseId) {
        load();
        List<Gear> l = new ArrayList<>();
        for (Gear g : gears.values()) if (!horseId.isEmpty() && g.horseId.equals(horseId)) l.add(g);
        return l;
    }

    // ------------------------------------------------------------------ 作る・並べる・買う

    /** 作る。材料は呼び出し側(mc)が持ち物から確かめて、成功したあとで減らす。 */
    public synchronized Jobs.Res craft(String smith, GearKind kind, long now) {
        load();
        if (!Jobs.enabled()) return new Jobs.Res(false, "ジョブは、いまお休み中です", "");
        Jobs.Profile p = data.jobs.profile(smith);
        if (p == null || p.job != Job.FARRIER) return new Jobs.Res(false, "馬鉄屋だけが作れます", "");
        if (kind == null) return new Jobs.Res(false, "その装備はありません", "");
        int held = 0;
        for (Gear g : gears.values()) if (g.holder.equals(smith)) held++;
        int maxHeld = maxHeld(smith);
        if (kind.minRank > p.rank) return new Jobs.Res(false, kind.label + "は、ランク" + kind.minRank + "から作れます(いまランク" + p.rank + ")", "");
        if (kind.art() && data.jobs.sk(smith, "art") <= 0) return new Jobs.Res(false, kind.label + "は、スキル「細工の技」を覚えると作れます", "");
        if (held >= maxHeld) return new Jobs.Res(false, "持てる装備がいっぱいです(" + maxHeld + "個)。店に並べるか、売りましょう", "");
        long cost = Math.round(Jobs.gearCraftCost(p.rank) * JobFacility.craftCostMul(data.fac.level(smith, Job.FARRIER)) * data.fair.forgeCostMul(now) * Math.max(0.3, 1.0 + data.jobs.sk(smith, "cost")));   // 鍛冶場・名工フェアの割引・スキル
        if (cost > 0 && !eco().withdraw(smith, cost)) return new Jobs.Res(false, "加工代(" + Money.fmt(cost) + ")が足りません", "");
        Gear g = new Gear();
        g.id = "g" + (++seq); g.kind = kind; g.maker = smith; g.holder = smith; g.makerRank = p.rank; g.tough = p.skills.contains("f_tough");
        g.maxDur = Math.max(1, (int) Math.round(Jobs.gearMaxDurability(p.rank, g.tough) * JobFacility.durMul(data.fac.level(smith, Job.FARRIER)) * data.fair.forgeDurMul(now) * (1.0 + data.jobs.sk(smith, "dur")))); g.dur = g.maxDur; g.createdMs = now;
        g.eff = data.jobs.sk(smith, "eff"); g.wear = data.jobs.sk(smith, "wear");
        gears.put(g.id, g);
        String extra = "";
        if (held + 1 < maxHeld && new Rng(now ^ (seq * 7919L)).chance(Math.max(0, data.jobs.sk(smith, "dbl")))) {
            Gear g2 = new Gear();
            g2.id = "g" + (++seq); g2.kind = kind; g2.maker = smith; g2.holder = smith; g2.makerRank = g.makerRank; g2.tough = g.tough; g2.maxDur = g.maxDur; g2.dur = g.maxDur; g2.eff = g.eff; g2.wear = g.wear; g2.createdMs = now;
            gears.put(g2.id, g2);
            extra = " ・もう1つできました!";
        }
        data.jobs.addXp(smith, TradeSettings.l("job.xp.craft"), now);
        save();
        return new Jobs.Res(true, kind.label + "を作りました(耐久 " + g.maxDur + "・効果 +" + pct(Jobs.gearEffect(g.makerRank) * (1 + g.eff)) + "%)" + extra, g.id);
    }

    /** 持てる装備の数(スキル「広い工房」で増える。馬鉄屋でない人は基本の数)。 */
    public int maxHeld(String uuid) { return TradeSettings.i("job.gear.maxHeld") + (int) Math.round(data.jobs.sk(uuid, "held")); }

    static String pct(double frac) { return String.valueOf(Math.round(frac * 1000) / 10.0); }

    public synchronized Jobs.Res list(String uuid, String id, long price) {
        load();
        Gear g = gears.get(id);
        if (g == null || !g.holder.equals(uuid)) return new Jobs.Res(false, "あなたの装備ではありません", "");
        if (!g.horseId.isEmpty()) return new Jobs.Res(false, "馬に着けている装備は並べられません。先にはずしてください", "");
        long max = TradeSettings.l("job.gear.priceMax");
        if (price < 0 || price > max) return new Jobs.Res(false, "値段は0〜" + Money.fmt(max) + "のあいだで決めてください(0で取り下げ)", "");
        g.price = price;
        save();
        return new Jobs.Res(true, price == 0 ? "店から下げました" : "店に並べました(" + Money.fmt(price) + ")", id);
    }

    public synchronized Jobs.Res buy(String buyer, String id, long now) {
        load();
        Gear g = gears.get(id);
        if (g == null || g.price <= 0 || !g.horseId.isEmpty()) return new Jobs.Res(false, "その装備は、もう売られていません", "");
        if (g.holder.equals(buyer)) return new Jobs.Res(false, "自分の装備です", "");
        int held = 0;
        for (Gear x : gears.values()) if (x.holder.equals(buyer)) held++;
        if (held >= Math.max(maxHeld(buyer), TradeSettings.i("job.gear.maxHeld"))) return new Jobs.Res(false, "持てる装備がいっぱいです", "");
        if (!eco().withdraw(buyer, g.price)) return new Jobs.Res(false, "お金が足りません(" + Money.fmt(g.price) + ")", "");
        eco().deposit(g.holder, g.price);
        tell(g.holder, "🛒 " + name(buyer) + " さんが「" + g.kind.label + "」を買いました(" + Money.fmt(g.price) + ")", now);
        if (data.jobs.is(g.maker, Job.FARRIER) && g.maker.equals(g.holder)) data.jobs.addXp(g.maker, TradeSettings.l("job.xp.sale"), now);
        long paid = g.price;
        g.holder = buyer; g.price = 0;
        save();
        return new Jobs.Res(true, g.kind.label + "を買いました(" + Money.fmt(paid) + ")", id);
    }

    // ------------------------------------------------------------------ 着ける・はずす・直す

    public synchronized Jobs.Res equip(String owner, String id, String horseId) {
        load();
        Gear g = gears.get(id);
        if (g == null || !g.holder.equals(owner)) return new Jobs.Res(false, "あなたの装備ではありません", "");
        Horse h = data.horse(horseId);
        if (h == null || !owner.equals(h.ownerUuid) || h.deceased) return new Jobs.Res(false, "あなたの馬ではありません", "");
        if (g.broken()) return new Jobs.Res(false, "壊れています。馬鉄屋に直してもらいましょう", "");
        if (g.price > 0) g.price = 0;
        String slot = slotOf(g.kind);
        for (Gear x : gears.values()) if (x != g && x.horseId.equals(horseId) && slotOf(x.kind).equals(slot)) x.horseId = "";
        g.horseId = horseId;
        save();
        return new Jobs.Res(true, h.name + " に「" + g.kind.label + "」を着けました", id);
    }

    public synchronized Jobs.Res unequip(String owner, String id) {
        load();
        Gear g = gears.get(id);
        if (g == null || !g.holder.equals(owner)) return new Jobs.Res(false, "あなたの装備ではありません", "");
        if (g.horseId.isEmpty()) return new Jobs.Res(false, "着けていません", "");
        g.horseId = "";
        save();
        return new Jobs.Res(true, "「" + g.kind.label + "」をはずしました", id);
    }

    /** 直す。直してもらう馬鉄屋(smith)は誰でも(自分でも)よい。料金は、直す馬鉄屋のランクで決まる。 */
    public synchronized Jobs.Res repair(String owner, String id, String smith, long now) {
        load();
        Gear g = gears.get(id);
        if (g == null || !g.holder.equals(owner)) return new Jobs.Res(false, "あなたの装備ではありません", "");
        Jobs.Profile p = data.jobs.profile(smith);
        if (p == null || p.job != Job.FARRIER) return new Jobs.Res(false, "その人は馬鉄屋ではありません", "");
        if (!smith.equals(owner) && !p.accepting) return new Jobs.Res(false, "その馬鉄屋は、いま依頼を受け付けていません", "");
        int missing = (int) Math.ceil(g.maxDur - g.dur - 0.0001);
        if (missing <= 0) return new Jobs.Res(false, "傷んでいません", "");
        long cost = Math.round(Jobs.gearRepairCost(p.rank, missing) * JobFacility.repairCostMul(data.fac.level(smith, Job.FARRIER)) * data.fair.forgeCostMul(now));
        if (p.skills.contains("f_save")) cost = Math.round(cost * 0.85);
        cost = Math.round(cost * Math.max(0.3, 1.0 + data.jobs.sk(smith, "rep")));
        if (cost > 0 && !eco().withdraw(owner, cost)) return new Jobs.Res(false, "修理代(" + Money.fmt(cost) + ")が足りません", "");
        if (cost > 0 && !smith.equals(owner)) eco().deposit(smith, cost);
        g.dur = g.maxDur;
        if (!smith.equals(owner)) { tell(smith, "🔧 " + name(owner) + " さんの「" + g.kind.label + "」を直しました(" + Money.fmt(cost) + ")", now); data.jobs.addXp(smith, TradeSettings.l("job.xp.repair"), now); }
        save();
        return new Jobs.Res(true, "「" + g.kind.label + "」を直しました(" + Money.fmt(cost) + ")", id);
    }

    /** 修理の見積もり(0=傷んでいない)。 */
    public synchronized long repairQuote(String id, String smith) {
        load();
        Gear g = gears.get(id); Jobs.Profile p = data.jobs.profile(smith);
        if (g == null || p == null || p.job != Job.FARRIER) return -1;
        int missing = (int) Math.ceil(g.maxDur - g.dur - 0.0001);
        if (missing <= 0) return 0;
        long c = Math.round(Jobs.gearRepairCost(p.rank, missing) * JobFacility.repairCostMul(data.fac.level(smith, Job.FARRIER)) * data.fair.forgeCostMul(System.currentTimeMillis()));
        if (p.skills.contains("f_save")) c = Math.round(c * 0.85);
        return Math.round(c * Math.max(0.3, 1.0 + data.jobs.sk(smith, "rep")));
    }

    /** 馬が売られた・亡くなった・手放された: 着けた装備を持ち主の手元に戻す。 */
    public synchronized void releaseHorse(String horseId) {
        load();
        boolean ch = false;
        for (Gear g : gears.values()) if (g.horseId.equals(horseId)) { g.horseId = ""; ch = true; }
        if (ch) save();
    }

    // ------------------------------------------------------------------ レースへの反映

    /** 装備1つの、このレースでの効果(割合)。蹄鉄は馬場(芝/ダート/重い馬場)が合っているときだけ。 */
    public static double effectOf(Gear g, RaceDef def, RaceInstance inst) {
        if (g.broken()) return 0;
        boolean heavy = inst != null && (inst.ground == Enums.Ground.SOFT || inst.ground == Enums.Ground.HEAVY || inst.ground == Enums.Ground.YIELDING);
        switch (g.kind) {
            case SHOE_TURF: if (def.surface != Enums.Surface.TURF) return 0; break;
            case SHOE_DIRT: if (def.surface != Enums.Surface.DIRT) return 0; break;
            case SHOE_WET: if (!heavy) return 0; break;
            case LIGHT_SHOE: if (heavy) return 0; break;
            case HEAVY_SHOE: if (!heavy) return 0; break;
            default: break;
        }
        return Jobs.gearEffect(g.makerRank) * (1.0 + g.eff);
    }

    /** 能力ごとの上乗せ(割合): {スピード, スタミナ, パワー, 根性(賢さ), 柔軟}。 */
    private static double[] perStat(GearKind k, double e) {
        double[] a = new double[5];
        // Stats の並び: 0=speed 1=stamina 2=power 3=wit 4=flex(Stats.NAMES の順)
        switch (k) {
            case SHOE_TURF: case SHOE_DIRT: case SHOE_WET: a[0] = e; a[2] = e; break;
            case BIT: a[3] = e; a[1] = e * 0.5; break;
            case SADDLE: a[1] = e; a[0] = e * 0.5; a[4] = e * 0.5; break;
            case LIGHT_SHOE: a[0] = e * 1.5; a[4] = e * 0.5; break;
            case HEAVY_SHOE: a[2] = e * 1.2; a[1] = e * 0.8; break;
            case SNAFFLE: a[3] = e * 1.3; a[1] = e * 0.8; break;
            case RACING_SADDLE: a[0] = e * 0.9; a[1] = e * 0.7; a[4] = e * 0.7; break;
            case BLINKERS: a[3] = e * 1.2; a[0] = e * 0.6; break;
            case HOOD: a[3] = e * 1.0; a[4] = e * 0.4; break;
            case SHADOW_ROLL: a[3] = e * 0.8; a[1] = e * 0.6; a[4] = e * 0.4; break;
            case BANDAGE: a[1] = e * 0.9; a[4] = e * 0.9; break;
            case PROTECTOR: a[2] = e * 1.2; a[1] = e * 0.5; break;
            case COOLING_BOOTS: a[1] = e * 1.2; a[4] = e * 0.8; break;
            case BLANKET: a[1] = e * 1.2; break;
            case GIRTH: a[2] = e * 0.9; a[4] = e * 0.9; break;
            case NUMBER_CLOTH: a[3] = e * 1.1; break;
            case CHARM_LUCK: for (int i = 0; i < 5; i++) a[i] = e * 0.45; break;
            default: a[3] = e * 0.9; a[4] = e * 0.9; break;   // BELL
        }
        return a;
    }

    /**
     * 出走表が決まったとき: 出走する馬が着けている装備の分、能力を底上げする(合計は上限つき)。
     * 着けた装備のIDを Entry.gear に記録して、レース後にすり減らす。出走表(entrants)を直接書き換えるので、
     * 結果の再現(決定的)はそのまま保たれる。
     */
    public synchronized void apply(RaceInstance inst, RaceDef def) {
        load();
        if (inst == null || inst.entrants == null || def == null || !Jobs.enabled()) return;
        for (RaceInstance.Entry en : inst.entries) {
            if (en.com) continue;
            List<Gear> on = new ArrayList<>();
            for (Gear x : onHorse(en.horseId)) if (x.holder.equals(en.ownerUuid)) on.add(x);   // 馬を手放していたら、装備は付いてこない
            if (on.isEmpty()) continue;
            double[] sum = new double[5];
            StringBuilder used = new StringBuilder();
            for (Gear g : on) {
                double e = effectOf(g, def, inst);
                if (e <= 0) continue;
                double[] a = perStat(g.kind, e);
                for (int i = 0; i < 5; i++) sum[i] += a[i];
                if (used.length() > 0) used.append(',');
                used.append(g.id);
            }
            if (used.length() == 0) continue;
            en.gear = used.toString();
            Entrant e = null;
            for (Entrant x : inst.entrants) if (x.id != null && x.id.equals(en.horseId)) e = x;
            if (e == null) continue;
            double cap = Jobs.gearEffectCap();
            for (int i = 0; i < 5; i++) {
                double up = Math.min(cap, sum[i]);
                if (up > 0) e.stats.set(i, (int) Math.round(e.stats.get(i) * (1.0 + up)));
            }
        }
    }

    /** レースのあと: 着けていた装備がすり減る(馬鉄屋のランクが高いほど減りにくい)。壊れたら持ち主に知らせる。 */
    public synchronized void wear(RaceInstance inst, long now) {
        load();
        if (inst == null) return;
        boolean ch = false;
        for (RaceInstance.Entry en : inst.entries) {
            if (en.gear == null || en.gear.isEmpty()) continue;
            for (String id : en.gear.split(",")) {
                Gear g = gears.get(id.trim());
                if (g == null || g.broken()) continue;
                g.dur = Math.max(0, g.dur - Jobs.gearWearPerRace(g.makerRank) * Math.max(0.1, 1.0 + g.wear));
                ch = true;
                if (g.broken()) tell(g.holder, "⚠ 「" + g.kind.label + "」が壊れました。馬鉄屋に直してもらうと、また使えます", now);
            }
            en.gear = "";
        }
        if (ch) save();
    }

    // ------------------------------------------------------------------ 画面用

    public Map<String, Object> view(Gear g, String viewer) {
        Horse h = g.horseId.isEmpty() ? null : data.horse(g.horseId);
        return Json.map("id", g.id, "kind", g.kind.name(), "label", g.kind.label, "desc", g.kind.desc, "slot", slotOf(g.kind), "maker", g.maker, "makerName", name(g.maker),
                "holder", g.holder, "holderName", name(g.holder), "makerRank", (long) g.makerRank, "maxDur", (long) g.maxDur, "dur", Math.round(g.dur * 10) / 10.0, "broken", g.broken(),
                "tough", g.tough, "minRank", (long) g.kind.minRank, "effectPct", Math.round(Jobs.gearEffect(g.makerRank) * (1 + g.eff) * 1000) / 10.0, "price", g.price, "horseId", g.horseId, "horse", h == null ? "" : h.name,
                "mine", viewer.equals(g.holder));
    }

    public synchronized List<Object> viewOf(String uuid) {
        List<Object> l = new ArrayList<>();
        for (Gear g : gearsOf(uuid)) l.add(view(g, uuid));
        return l;
    }

    public synchronized List<Object> shelfView(String viewer) {
        List<Object> l = new ArrayList<>();
        for (Gear g : shelf()) if (l.size() < 60) l.add(view(g, viewer));
        return l;
    }
}
