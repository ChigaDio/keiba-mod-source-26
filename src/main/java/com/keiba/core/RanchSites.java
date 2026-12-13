package com.keiba.core;

import java.util.*;
import java.util.function.BiPredicate;

/**
 * 牧場の土地の管理: 1人1つ・建設・レベルアップ・引っ越し・取り壊し。Minecraft に依存しない。
 * ワールドへの建築は Minecraft 側(RanchBuilder)が「待ちの注文」(pending)を順に処理して行い、終わったら complete
 * / fail を呼ぶ。
 * お金は申請時に引き落とし、建築に失敗したら返す。場所を決めるのに高さが要るので、y は建築側が決める。
 */
public final class RanchSites {
    /** 引っ越し代(G)と、引っ越しできる間隔(ミリ秒)。 */
    public static long moveFee = 3_000_000;
    public static long moveCooldownMs = 24L * 3_600_000L;
    /** 牧場どうしの最小距離(中心間、ブロック。四角の距離)。最大の牧場(Lv5)が約67ブロックなので、それ以上にする。 */
    public static int spacing = 96;
    /** 自動配置の中心(ワールドのスポーン付近)と、探す範囲(格子の外向きの輪の数)。 */
    public static volatile int landX = 0, landZ = 0;
    public static int maxRings = 40;
    /** 置けない場所の判定(競馬場の範囲・ワールドの端など)。true なら置けない。MC側が設定する。 */
    public static volatile BiPredicate<Integer, Integer> blocked = null;
    /** 牧場の時計(0〜24)。MC側がワールドの時刻から毎秒更新する。負なら実際の時刻(ローカル)を使う。 */
    public static volatile double clockHour = -1;

    private final GameData data;
    private final Economy eco;
    private final Map<String, RanchSite> cache = new LinkedHashMap<>();
    private boolean loaded;

    public RanchSites(GameData data, Economy eco) {
        this.data = data;
        this.eco = eco;
    }

    // ------------------------------------------------------------------ 取得

    private void ensureLoaded() {
        if (loaded)
            return;
        for (String id : data.store.ids(Store.NS_RANCH_SITES)) {
            Map<String, Object> m = data.store.getMap(Store.NS_RANCH_SITES, id);
            if (m != null)
                cache.put(id, RanchSite.fromMap(m));
        }
        loaded = true;
    }

    private void save(RanchSite s) {
        cache.put(s.ownerUuid, s);
        data.store.putMap(Store.NS_RANCH_SITES, s.ownerUuid, s.toMap());
    }

    public synchronized RanchSite get(String uuid) {
        ensureLoaded();
        return cache.get(uuid);
    }

    public synchronized List<RanchSite> all() {
        ensureLoaded();
        return new ArrayList<>(cache.values());
    }

    /** 建築側が処理する待ちの注文(古い順)。 */
    public synchronized List<RanchSite> pending() {
        ensureLoaded();
        List<RanchSite> l = new ArrayList<>();
        for (RanchSite s : cache.values())
            if (s.pending())
                l.add(s);
        l.sort(Comparator.comparingLong(a -> a.requestedMs));
        return l;
    }

    /** 牧場の時計(時)。 */
    public static double hourNow(long nowMs) {
        if (clockHour >= 0)
            return clockHour % 24;
        if (Ops.active()) {   // 営業時間のあいだに、牧場の1日(朝6時→翌朝)がひと巡りする
            long open = Ops.dayStart(Ops.dayIndex(nowMs));
            double f = Math.max(0, Math.min(1, (nowMs - open) / (double) Ops.windowMs()));
            return (6.0 + 24.0 * f) % 24.0;
        }
        java.time.ZonedDateTime t = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneId.systemDefault());
        return t.getHour() + t.getMinute() / 60.0;
    }

    // ------------------------------------------------------------------ 場所

    private boolean tooClose(String dim, int x, int z, String exceptOwner) {
        for (RanchSite o : cache.values()) {
            if (o.ownerUuid.equals(exceptOwner) && !o.hasPrev)
                continue;
            if (o.dim.equals(dim) && Math.max(Math.abs(o.x - x), Math.abs(o.z - z)) < spacing)
                return true;
            if (o.hasPrev && o.prevDim.equals(dim) && Math.max(Math.abs(o.prevX - x), Math.abs(o.prevZ - z)) < spacing
                    && !o.ownerUuid.equals(exceptOwner))
                return true;
        }
        return false;
    }

    private boolean isBlocked(int x, int z) {
        BiPredicate<Integer, Integer> b = blocked;
        return b != null && b.test(x, z);
    }

    public synchronized boolean canPlace(String dim, int x, int z, String owner) {
        ensureLoaded();
        return !tooClose(dim, x, z, owner) && !isBlocked(x, z);
    }

    /** 明示座標での再探索用。別牧場との距離だけを厳密に守る。 */
    public synchronized boolean canPlaceNearby(String dim, int x, int z, String owner) {
        ensureLoaded();
        return !tooClose(dim, x, z, owner);
    }

    /** 空いている場所を、スポーンの周りの格子から渦巻き状に探す。無ければ null。 */
    public synchronized int[] allocate(String dim, String exceptOwner) {
        ensureLoaded();
        for (int ring = 1; ring <= maxRings; ring++) {
            for (int i = -ring; i <= ring; i++)
                for (int j = -ring; j <= ring; j++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != ring)
                        continue;
                    int x = landX + i * spacing, z = landZ + j * spacing;
                    if (tooClose(dim, x, z, exceptOwner) || isBlocked(x, z))
                        continue;
                    return new int[] { x, z };
                }
        }
        return null;
    }

    private Ranch.Res checkSpot(String dim, int x, int z, String owner) {
        if (tooClose(dim, x, z, owner))
            return Ranch.Res.fail("他の牧場に近すぎます(中心どうしを " + spacing + " ブロック以上あけてください)");
        // 明示座標はここで競馬場・ボーダーを拒否しない。
        // RanchBuilderが周辺の安全な陸地へ再配置する。
        return null;
    }

    // ------------------------------------------------------------------ 申請

    /** 牧場を建てる。x,z が null なら自動で決める。1人1つまで。 */
    public synchronized Ranch.Res requestBuild(String uuid, String name, String dim, Integer x, Integer z, int rot,
            long now) {
        return requestBuild(uuid, name, dim, x, z, null, rot, now);
    }

    public synchronized Ranch.Res requestBuild(String uuid, String name, String dim, Integer x, Integer z,
            Integer groundY,
            int rot, long now) {
        ensureLoaded();
        if (cache.containsKey(uuid))
            return Ranch.Res.fail("牧場はひとり1つまでです(引っ越しはできます)");
        int px, pz;
        boolean auto = x == null || z == null;
        if (auto) {
            int[] a = allocate(dim, uuid);
            if (a == null)
                return Ranch.Res.fail("空いている土地が見つかりませんでした。管理者に相談してください");
            px = a[0];
            pz = a[1];
        } else {
            px = x;
            pz = z;
            Ranch.Res bad = checkSpot(dim, px, pz, uuid);
            if (bad != null)
                return bad;
        }
        RanchSite s = new RanchSite(uuid);
        s.ownerName = name == null ? "" : name;
        s.dim = dim;
        s.x = px;
        s.z = pz;
        s.rot = ((rot % 4) + 4) % 4;
        s.auto = auto;
        s.level = 1;
        s.targetLevel = 1;
        s.state = RanchSite.P_BUILD;
        s.createdMs = now;
        s.requestedMs = now;
        s.paid = 0;
        s.y = groundY != null ? groundY : Integer.MIN_VALUE;
        save(s);
        data.kpi.log("ranch_build", uuid, name, null, 0, "Lv1 " + dim + " " + px + "," + pz + (auto ? " (自動)" : ""),
                "sys", now);
        return Ranch.Res.ok("牧場の建設を受け付けました。まもなく建ちます");
    }

    /** 「土地だけ広げる」改築に対応した建築側か(対応していない版では false にする) */
    public static volatile boolean expandSupported = true;

    public synchronized Ranch.Res requestUpgrade(String uuid, long now) { return requestUpgrade(uuid, now, false); }

    /** expandOnly=true: 建物はいまの見た目のまま、土地だけ広げる(施設のレベルは上がる)。false: 建物も新しいレベルの見た目に建て直す。 */
    public synchronized Ranch.Res requestUpgrade(String uuid, long now, boolean expandOnly) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s == null)
            return Ranch.Res.fail("まだ牧場がありません");
        if (s.pending())
            return Ranch.Res.fail("工事中です。終わるまでお待ちください");
        if (s.level >= RanchBlueprint.MAX_LEVEL)
            return Ranch.Res.fail("牧場はすでに最高レベルです");
        int next = s.level + 1;
        long cost = RanchBlueprint.costTo(next);
        if (!eco.withdraw(uuid, cost))
            return Ranch.Res.fail("所持金が足りません(" + Money.fmt(cost) + ")");
        s.targetLevel = next;
        s.expandOnly = expandOnly && expandSupported;
        s.state = RanchSite.P_UPGRADE;
        s.paid = cost;
        s.requestedMs = now;
        s.message = "";
        save(s);
        data.kpi.log("ranch_upgrade", uuid, s.ownerName, null, cost, "Lv" + s.level + "→Lv" + next, "sys", now);
        return Ranch.Res.ok("牧場を Lv" + next + "「" + RanchBlueprint.NAMES[next] + "」へ改築します(" + Money.fmt(cost) + ")");
    }

    /** 引っ越し。x,z が null なら自動。引っ越し代と間隔(クールタイム)がある。建物はレベルごと新しい場所に建て直す。 */
    public synchronized Ranch.Res requestMove(String uuid, String dim, Integer x, Integer z, int rot, long now) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s == null)
            return Ranch.Res.fail("まだ牧場がありません");
        if (s.pending())
            return Ranch.Res.fail("工事中です。終わるまでお待ちください");
        long left = moveLeftMs(s, now);
        if (left > 0)
            return Ranch.Res.fail("引っ越しは あと " + Training.waitText(left) + " できません");
        int px, pz;
        boolean auto = x == null || z == null;
        if (auto) {
            int[] a = allocate(dim, null); // 今の自分の土地も「ふさがっている」扱い(別の場所へ移る)
            if (a == null)
                return Ranch.Res.fail("空いている土地が見つかりませんでした");
            px = a[0];
            pz = a[1];
        } else {
            px = x;
            pz = z;
            Ranch.Res bad = checkSpot(dim, px, pz, uuid);
            if (bad != null)
                return bad;
            if (dim.equals(s.dim) && Math.max(Math.abs(s.x - px), Math.abs(s.z - pz)) < 8)
                return Ranch.Res.fail("今の場所とほとんど同じです");
        }
        if (!eco.withdraw(uuid, moveFee))
            return Ranch.Res.fail("引っ越し代が足りません(" + Money.fmt(moveFee) + ")");
        s.hasPrev = true;
        s.prevDim = s.dim;
        s.prevX = s.x;
        s.prevY = s.y;
        s.prevZ = s.z;
        s.prevRot = s.rot;
        s.prevLevel = s.appearance();
        s.dim = dim;
        s.x = px;
        s.z = pz;
        s.y = Integer.MIN_VALUE;
        s.rot = ((rot % 4) + 4) % 4;
        s.auto = auto;
        s.targetLevel = s.level;
        s.state = RanchSite.P_MOVE;
        s.paid = moveFee;
        s.requestedMs = now;
        s.message = "";
        save(s);
        data.kpi.log("ranch_move", uuid, s.ownerName, null, moveFee, s.prevX + "," + s.prevZ + " → " + px + "," + pz,
                "sys", now);
        return Ranch.Res.ok("引っ越しを受け付けました(" + Money.fmt(moveFee) + ")。新しい牧場が建ったら馬も移ります");
    }

    /** 管理者による取り壊し。 */
    public synchronized Ranch.Res requestDemolish(String uuid, long now) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s == null)
            return Ranch.Res.fail("牧場がありません");
        if (s.pending() && !RanchSite.P_DEMOLISH.equals(s.state))
            return Ranch.Res.fail("工事中です。終わってからにしてください");
        s.state = RanchSite.P_DEMOLISH;
        s.requestedMs = now;
        s.paid = 0;
        save(s);
        return Ranch.Res.ok("取り壊しを受け付けました");
    }

    public static long moveLeftMs(RanchSite s, long now) {
        if (s.lastMoveMs <= 0)
            return 0;
        return Math.max(0, s.lastMoveMs + moveCooldownMs - now);
    }

    // ------------------------------------------------------------------ 建築側からの報告

    /** 工事が終わった。y=地面の高さ(建て直しや引っ越しのときは新しい場所の高さ)。馬の帰る場所も新しい牧場へ更新する。 */
    public synchronized void complete(String uuid, int y, long now) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s == null)
            return;
        String st = s.state;
        if (RanchSite.P_DEMOLISH.equals(st)) {
            cache.remove(uuid);
            data.store.delete(Store.NS_RANCH_SITES, uuid);
            return;
        }
        if (RanchSite.P_UPGRADE.equals(st)) {
            int ap = s.appearance();
            s.level = s.targetLevel;
            s.visLevel = s.expandOnly && ap < s.level ? ap : 0;
            s.expandOnly = false;
        }
        if (RanchSite.P_BUILD.equals(st) || RanchSite.P_MOVE.equals(st)) {
            s.y = y;
            s.builtMs = now;
        }
        if (RanchSite.P_MOVE.equals(st)) {
            s.lastMoveMs = now;
            s.moves++;
        }
        s.hasPrev = false;
        s.state = RanchSite.BUILT;
        s.paid = 0;
        s.message = "";
        save(s);
        updateHorseHome(s);
    }

    /** 工事を始められなかった(場所が悪い・ディメンションが無い等)。お金を返して元に戻す。 */
    public synchronized void fail(String uuid, String reason, long now) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s == null)
            return;
        if (s.paid > 0)
            eco.deposit(uuid, s.paid);
        String st = s.state;
        if (RanchSite.P_BUILD.equals(st)) {
            cache.remove(uuid);
            data.store.delete(Store.NS_RANCH_SITES, uuid);
            return;
        }
        if (RanchSite.P_MOVE.equals(st) && s.hasPrev) {
            s.dim = s.prevDim;
            s.x = s.prevX;
            s.y = s.prevY;
            s.z = s.prevZ;
            s.rot = s.prevRot;
            s.level = s.prevLevel;
            s.hasPrev = false;
        }
        s.targetLevel = s.level;
        s.state = RanchSite.BUILT;
        s.paid = 0;
        s.message = reason == null ? "" : reason;
        save(s);
    }

    /** 建築側が安全な場所へ再配置した中心座標と高さを記録する。 */
    public synchronized void setLocation(String uuid, int x, int y, int z) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s != null) {
            s.x = x;
            s.y = y;
            s.z = z;
            save(s);
        }
    }

    /** 建築側が決めた高さ(地面)を、工事の前に記録する(再起動しても同じ場所に建てられるように)。 */
    public synchronized void setGround(String uuid, int y) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        if (s != null) {
            s.y = y;
            save(s);
        }
    }

    /** 馬の「帰る場所」(farmPos)を牧場の庭に合わせる。レース後や輸送の帰り先になる。 */
    private void updateHorseHome(RanchSite s) {
        if (!s.placed())
            return;
        int[] yard = RanchBlueprint.build(s.appearance()).spot1("yard");
        if (yard == null)
            return;
        int[] w = s.world(yard[0], yard[1], yard[2]);
        String pos = s.dim + "," + w[0] + "," + w[1] + "," + w[2];
        for (Horse h : data.horsesOf(s.ownerUuid)) {
            if (h.deceased)
                continue;
            h.farmPos = pos;
            data.saveHorse(h);
        }
    }

    // ------------------------------------------------------------------ 画面用

    /** 牧場の状態(Web/ゲーム画面用)。 */
    public synchronized Map<String, Object> view(String uuid, long now) {
        ensureLoaded();
        RanchSite s = cache.get(uuid);
        long bal = eco.balance(uuid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("moveFee", moveFee);
        m.put("moveCooldownMin", moveCooldownMs / 60_000L);
        m.put("maxLevel", RanchBlueprint.MAX_LEVEL);
        m.put("hour", Math.round(hourNow(now) * 10) / 10.0);
        m.put("hourText", RanchSchedule.hourText(hourNow(now)));
        List<Object> levels = new ArrayList<>();
        for (int lv = 1; lv <= RanchBlueprint.MAX_LEVEL; lv++)
            levels.add(Json.map("level", lv, "name", RanchBlueprint.NAMES[lv], "cost", RanchBlueprint.costTo(lv),
                    "features", new ArrayList<Object>(RanchBlueprint.features(lv)),
                    "stalls", RanchBlueprint.STALLS[lv], "paddocks", RanchBlueprint.PADDOCKS[lv]));
        m.put("levels", levels);
        m.put("has", s != null);
        if (s == null) {
            m.put("canBuild", true);
            return m;
        }
        m.put("level", s.level);
        m.put("levelName", RanchBlueprint.NAMES[RanchBlueprint.clamp(s.level)]);
        m.put("state", s.state);
        m.put("stateLabel", s.stateLabel());
        m.put("pending", s.pending());
        m.put("dim", s.dim);
        m.put("x", s.x);
        m.put("y", s.placed() ? s.y : null);
        m.put("z", s.z);
        m.put("rot", s.rot);
        m.put("moves", s.moves);
        m.put("message", s.message);
        m.put("stalls", RanchBlueprint.STALLS[RanchBlueprint.clamp(s.appearance())]);
        m.put("paddocks", RanchBlueprint.PADDOCKS[RanchBlueprint.clamp(s.appearance())]);
        m.put("size", RanchBlueprint.width(s.level) + "×" + RanchBlueprint.depth(s.level));
        m.put("features", new ArrayList<Object>(RanchBlueprint.features(s.level)));
        boolean idle = s.built();
        boolean maxed = s.level >= RanchBlueprint.MAX_LEVEL;
        long up = maxed ? -1 : RanchBlueprint.costTo(s.level + 1);
        m.put("upgradeCost", up);
        m.put("canUpgrade", idle && !maxed && bal >= up);
        if (!maxed)
            m.put("next", Json.map("level", s.level + 1, "name", RanchBlueprint.NAMES[s.level + 1], "features",
                    new ArrayList<Object>(RanchBlueprint.features(s.level + 1))));
        long left = moveLeftMs(s, now);
        m.put("moveLeftMs", left);
        m.put("moveLeftText", left > 0 ? Training.waitText(left) : "");
        m.put("canMove", idle && left <= 0 && bal >= moveFee);
        return m;
    }
}
