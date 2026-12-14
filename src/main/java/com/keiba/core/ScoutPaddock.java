package com.keiba.core;

import com.keiba.core.Jobs.Job;

import java.util.*;

/**
 * 馬探放牧ブロック(馬探屋がひとり1つだけ置ける)。置くと、捕まえた馬がそのブロックの上へ集まり、設定した範囲(半径)のなかだけで動く。
 * ブロックを壊すと、馬はその場所に残る(範囲の見張りはなくなる)。別の場所に置き直すと、全員がそこへ集まる。
 * ここは「誰が・どこに・半径いくつで置いているか」と、集めている馬の名簿だけを持つ。馬を動かすのは mc 側(PaddockService)。
 */
public final class ScoutPaddock {
    public static final class Rec {
        public String uuid = "", dim = "";
        public int x, y, z;
        public int radius = 10;
        /** ブロックがいま置かれているか(壊されたら false。馬は残る) */
        public boolean active;
        public long placedMs;
        /** このブロックに集めた馬(壊れたあとも、牧場の自動移動の対象から外すために覚えておく) */
        public final Set<String> held = new LinkedHashSet<>();

        Map<String, Object> toMap() {
            return Json.map("uuid", uuid, "dim", dim, "x", (long) x, "y", (long) y, "z", (long) z, "radius", (long) radius, "active", active, "placedMs", placedMs, "held", new ArrayList<Object>(held));
        }
        static Rec fromMap(Map<String, Object> m) {
            Rec r = new Rec();
            r.uuid = Json.str(m, "uuid", ""); r.dim = Json.str(m, "dim", ""); r.x = Json.i(m, "x", 0); r.y = Json.i(m, "y", 0); r.z = Json.i(m, "z", 0);
            r.radius = Json.i(m, "radius", 10); r.active = Json.b(m, "active", false); r.placedMs = Json.l(m, "placedMs", 0);
            for (Object o : Json.list(m, "held")) r.held.add(String.valueOf(o));
            return r;
        }
    }

    private final GameData data;
    private boolean loaded;
    private final Map<String, Rec> recs = new LinkedHashMap<>();

    public ScoutPaddock(GameData data) { this.data = data; }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "scoutpaddock");
        if (m == null) return;
        for (Object o : Json.list(m, "recs")) if (o instanceof Map) { Rec r = Rec.fromMap((Map<String, Object>) o); if (!r.uuid.isEmpty()) recs.put(r.uuid, r); }
    }

    private void save() {
        List<Object> l = new ArrayList<>();
        for (Rec r : recs.values()) l.add(r.toMap());
        data.store.putMap(Store.NS_META, "scoutpaddock", Json.map("recs", l));
    }

    public static int rMin() { return (int) Math.max(1, Math.round(TradeSettings.get("job.paddock.rMin"))); }
    public static int rMax() { return (int) Math.max(rMin(), Math.round(TradeSettings.get("job.paddock.rMax"))); }
    public static int clampR(double r) { return (int) Math.max(rMin(), Math.min(rMax(), Math.round(r))); }

    public synchronized Rec get(String uuid) { load(); return recs.get(uuid); }
    /** いまブロックを置いているか。 */
    public synchronized boolean isActive(String uuid) { load(); Rec r = recs.get(uuid); return r != null && r.active; }
    public synchronized List<Rec> all() { load(); return new ArrayList<>(recs.values()); }

    /** その場所に置かれた放牧ブロックの持ち主(なければ null)。 */
    public synchronized Rec at(String dim, int x, int y, int z) {
        load();
        for (Rec r : recs.values()) if (r.active && r.dim.equals(dim) && r.x == x && r.y == y && r.z == z) return r;
        return null;
    }

    /** 名簿に載っている馬か(牧場の自動移動の対象から外す)。 */
    public synchronized boolean holds(String horseId) {
        load();
        for (Rec r : recs.values()) if (r.held.contains(horseId)) return true;
        return false;
    }

    /** 置く。馬探屋だけ。すでに別の場所にいま置いていれば置けない(ブロックが実際に残っているかは mc 側で確かめて、なければ deactivate してから呼ぶ)。 */
    public synchronized Jobs.Res place(String uuid, String dim, int x, int y, int z, long now) {
        load();
        if (!Jobs.enabled()) return new Jobs.Res(false, "ジョブは、いまお休み中です", "", 0);
        if (!data.jobs.is(uuid, Job.SCOUT)) return new Jobs.Res(false, "馬探放牧ブロックは、馬探屋だけが使えます", "", 0);
        Rec r = recs.get(uuid);
        if (r != null && r.active && !(r.dim.equals(dim) && r.x == x && r.y == y && r.z == z))
            return new Jobs.Res(false, "放牧ブロックは、ひとり1つまでです(いまは " + r.x + ", " + r.y + ", " + r.z + " にあります)。先にそれを壊してください", "", 0);
        if (r == null) { r = new Rec(); r.uuid = uuid; r.radius = clampR(TradeSettings.get("job.paddock.rDefault")); recs.put(uuid, r); }
        r.dim = dim; r.x = x; r.y = y; r.z = z; r.active = true; r.placedMs = now;
        r.radius = clampR(r.radius);
        r.held.clear();
        for (Horse h : data.scout.caught(uuid)) r.held.add(h.id);
        save();
        return new Jobs.Res(true, "放牧ブロックを置きました。捕まえた馬 " + r.held.size() + "頭が集まります(範囲 半径" + r.radius + "ブロック)", "", r.held.size());
    }

    /** ブロックがなくなった(壊れた)。馬はその場所に残る。 */
    public synchronized void deactivate(String uuid) {
        load();
        Rec r = recs.get(uuid);
        if (r != null && r.active) { r.active = false; save(); }
    }

    /** 範囲(半径)を決める。持ち主だけ(呼ぶ側で確かめる)。 */
    public synchronized Jobs.Res setRadius(String uuid, int radius) {
        load();
        Rec r = recs.get(uuid);
        if (r == null || !r.active) return new Jobs.Res(false, "放牧ブロックを置いていません", "", 0);
        int v = clampR(radius);
        r.radius = v;
        save();
        return new Jobs.Res(true, "範囲を 半径" + v + "ブロックにしました(" + rMin() + "〜" + rMax() + "まで)", "", v);
    }

    /** 新しく捕まえた馬を名簿に足す(ブロックを置いているときだけ)。 */
    public synchronized void addHeld(String uuid, String horseId) {
        load();
        Rec r = recs.get(uuid);
        if (r != null && r.active && r.held.add(horseId)) save();
    }

    /** 売った・逃がした馬を名簿から外す。 */
    public synchronized void forget(String horseId) {
        load();
        boolean ch = false;
        for (Rec r : recs.values()) ch |= r.held.remove(horseId);
        if (ch) save();
    }

    public synchronized Map<String, Object> view(String uuid) {
        load();
        Rec r = recs.get(uuid);
        if (r == null) return Json.map("has", false, "min", (long) rMin(), "max", (long) rMax());
        return Json.map("has", true, "active", r.active, "dim", r.dim, "x", (long) r.x, "y", (long) r.y, "z", (long) r.z, "radius", (long) r.radius, "held", (long) r.held.size(), "min", (long) rMin(), "max", (long) rMax());
    }
}
