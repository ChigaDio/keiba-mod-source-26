package com.keiba.core;

import java.util.Map;

/** プレイヤー1人につき1つの牧場の土地(場所・向き・レベル・建設の状態)。 */
public final class RanchSite {
    public static final String BUILT = "BUILT", P_BUILD = "PENDING_BUILD", P_UPGRADE = "PENDING_UPGRADE", P_MOVE = "PENDING_MOVE", P_DEMOLISH = "PENDING_DEMOLISH";

    public final String ownerUuid;
    public String ownerName = "";
    public String dim = "";
    public int x, z, y = Integer.MIN_VALUE;          // 中心。y は地面(芝の面)のブロックの高さ。MIN_VALUE=未決定(MCが決める)
    public int rot;                                  // 0〜3(90度刻み、時計回り)
    public int level = 1, targetLevel = 1;
    /** 見た目(建物の設計図)のレベル。0なら level と同じ。「土地だけ広げる」改築のあとは、建物は古いまま土地だけ広がるので level より低い */
    public int visLevel;
    /** 申請中の改築が「土地だけ広げる」か */
    public boolean expandOnly;
    public int appearance() { return visLevel > 0 ? visLevel : level; }
    public String state = P_BUILD;
    public long paid;                                // 申請中の注文で払った額(失敗したら返す)
    public long createdMs, builtMs, requestedMs, lastMoveMs;
    public int moves;
    public boolean auto;                             // 場所を自動で決める
    public String message = "";
    // 引っ越し中: 旧い場所(新しい場所ができたあとに取り壊す)
    public boolean hasPrev;
    public String prevDim = "";
    public int prevX, prevY, prevZ, prevRot, prevLevel;

    public RanchSite(String ownerUuid) { this.ownerUuid = ownerUuid; }

    public boolean pending() { return state.startsWith("PENDING"); }
    public boolean built() { return BUILT.equals(state); }
    public boolean placed() { return y != Integer.MIN_VALUE; }

    /** 建っているレベル(申請中のアップグレードは含まない)。 */
    public int builtLevel() { return level; }

    public RanchBlueprint.Plan plan() { return RanchBlueprint.build(appearance()); }

    /** 設計図のローカル座標 → ワールド座標 {x,y,z}。 */
    public int[] world(int lx, int ly, int lz) { return world(lx, ly, lz, x, y, z, rot); }

    public static int[] world(int lx, int ly, int lz, int ox, int oy, int oz, int rot) {
        int[] r = RanchBlueprint.rotate(lx, lz, rot);
        return new int[]{ox + r[0], oy + ly, oz + r[1]};
    }

    /** 設計図の範囲を覆うワールド座標の箱 {x0,z0,x1,z1}(余白 pad ブロック)。 */
    public int[] bounds(int pad) { return bounds(Math.max(level, targetLevel), x, z, rot, pad); }

    public static int[] bounds(int lv, int ox, int oz, int rot, int pad) {
        int hx = RanchBlueprint.width(lv) / 2 + 2, hz = RanchBlueprint.depth(lv) / 2 + 2;
        int[] a = RanchBlueprint.rotate(-hx, -hz, rot), b = RanchBlueprint.rotate(hx, hz, rot);
        return new int[]{ox + Math.min(a[0], b[0]) - pad, oz + Math.min(a[1], b[1]) - pad, ox + Math.max(a[0], b[0]) + pad, oz + Math.max(a[1], b[1]) + pad};
    }

    public String stateLabel() {
        switch (state) {
            case BUILT: return "営業中";
            case P_BUILD: return "建設待ち";
            case P_UPGRADE: return "改築待ち";
            case P_MOVE: return "引っ越し待ち";
            case P_DEMOLISH: return "取り壊し待ち";
            default: return state;
        }
    }

    public Map<String, Object> toMap() {
        return Json.map("owner", ownerUuid, "ownerName", ownerName, "dim", dim, "x", x, "y", y, "z", z, "rot", rot, "level", level, "targetLevel", targetLevel,
                "state", state, "paid", paid, "createdMs", createdMs, "builtMs", builtMs, "requestedMs", requestedMs, "lastMoveMs", lastMoveMs, "moves", moves, "auto", auto,
                "message", message, "hasPrev", hasPrev, "prevDim", prevDim, "prevX", prevX, "prevY", prevY, "prevZ", prevZ, "prevRot", prevRot, "prevLevel", prevLevel,
                "visLevel", visLevel, "expandOnly", expandOnly);
    }

    public static RanchSite fromMap(Map<String, Object> m) {
        RanchSite s = new RanchSite(Json.str(m, "owner", ""));
        s.ownerName = Json.str(m, "ownerName", ""); s.dim = Json.str(m, "dim", "");
        s.x = Json.i(m, "x", 0); s.y = Json.i(m, "y", Integer.MIN_VALUE); s.z = Json.i(m, "z", 0); s.rot = Json.i(m, "rot", 0);
        s.level = Json.i(m, "level", 1); s.targetLevel = Json.i(m, "targetLevel", s.level);
        s.state = Json.str(m, "state", BUILT); s.paid = Json.l(m, "paid", 0);
        s.createdMs = Json.l(m, "createdMs", 0); s.builtMs = Json.l(m, "builtMs", 0); s.requestedMs = Json.l(m, "requestedMs", 0); s.lastMoveMs = Json.l(m, "lastMoveMs", 0);
        s.moves = Json.i(m, "moves", 0); s.auto = Json.b(m, "auto", false); s.message = Json.str(m, "message", "");
        s.hasPrev = Json.b(m, "hasPrev", false); s.prevDim = Json.str(m, "prevDim", "");
        s.prevX = Json.i(m, "prevX", 0); s.prevY = Json.i(m, "prevY", 0); s.prevZ = Json.i(m, "prevZ", 0); s.prevRot = Json.i(m, "prevRot", 0); s.prevLevel = Json.i(m, "prevLevel", 1);
        s.visLevel = Json.i(m, "visLevel", 0); s.expandOnly = Json.b(m, "expandOnly", false);
        return s;
    }
}
