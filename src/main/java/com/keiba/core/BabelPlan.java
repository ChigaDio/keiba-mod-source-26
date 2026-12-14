package com.keiba.core;

import java.util.*;

/**
 * 競馬協会「バベルの塔」の設計図(ゲームに依存しない)。塔は軸にそろえた1本の塔(回転なし)。中心 (ox, oz)、地面の高さ oy。
 * 階 n(1〜21)の床の高さは slabY(n) = oy + (n-1)*8。床の上に7マスぶんの空間(dy=1〜7)があり、天井(dy=8)が上の階の床になる。
 * 段階(stage): 0=土台と広場、1〜21=各階、22=屋上。ゲーム側(mc.world.BabelBuilder)が段階ごとに buildStage を呼び、Sink に出力される指示どおりに置く。
 * 階の使いみち: 1=受付 2=カジノ 3=ハイランクカジノ 4=サポート 5=釣り堀 6〜12=貸し倉庫(16室) 13〜20=マンション(10室) 21=王冠の庭(住人だけ)。
 * 各階の真ん中は「エレベーターの塔」(壁に8基の入口)。右クリックで行き先の画面が開く。
 */
public final class BabelPlan {
    public static final int FH = 8, FLOORS = 21, PAD = 64, ROOF_STAGE = 22;
    public static final int STORAGE_FIRST = 6, STORAGE_LAST = 12, MANSION_FIRST = 13, MANSION_LAST = 20, CROWN = 21;
    public static final String[] TIER_NAME = {"スタンダード", "デラックス", "グランド", "ロイヤル"};

    public final int ox, oy, oz;
    public BabelPlan(int ox, int oy, int oz) { this.ox = ox; this.oy = oy; this.oz = oz; }

    // ================================================================== 階ごとの決まり
    /** 階の半幅。マンションは等級が上がるごとに、塔ごと太くなる(部屋が広くなる)。 */
    public static int half(int n) { return n <= 3 ? 40 : n <= 5 ? 34 : n <= 12 ? 28 : n <= 20 ? mansionOuter(tier(n)) + 1 : 14; }
    /** マンションの部屋の外側の端(ローカル座標)。等級0=23、1=32、2=42、3=54。 */
    /** 部屋の外のバルコニーの奥行き(グレード別) */
    public static final int[] TERRACE_DEPTH = {3, 4, 5, 6};
    /** スロットの台の数(2階=通常カジノ、3階=ハイランク)。 */
    public static int slotCount(int floor) { return floor == 2 ? 24 : floor == 3 ? 12 : 0; }
    public static int mansionOuter(int tier) { return new int[]{23, 32, 42, 54}[Math.max(0, Math.min(3, tier))]; }
    /** マンションの部屋の内側の端(ローカル座標)。等級0=14、1=17、2=21、3=25。広間(廊下)も、それだけ広くなる。 */
    public static int mansionInner(int tier) { return new int[]{14, 17, 21, 25}[Math.max(0, Math.min(3, tier))]; }
    /** 中央の部屋の半幅。等級0=7、1=10、2=13、3=17。 */
    public static int mansionMid(int tier) { return new int[]{7, 10, 13, 17}[Math.max(0, Math.min(3, tier))]; }
    public static int hub(int n) { return n <= 3 ? 12 : n <= 5 ? 10 : n <= 12 ? 10 : n <= 20 ? 8 : 6; }
    /** 床の面を何マス持ち上げるか(釣り堀は水の深さぶん)。 */
    public static int base(int n) { return n == 5 ? 3 : 0; }

    /** スロット台(階:番号)の上段ブロックの世界座標 [x, y, z, 向きのz(+1か-1)]。台の上に出すデータカウンタの位置に使う。ない台は null。 */
    public int[] slotPos(int floor, int id) {
        int slots = slotCount(floor);
        if (id < 1 || id > slots) return null;
        int i = (id - 1) % 12, z = id <= 12 ? -37 : 37, x = -33 + 6 * i;
        int d = z < 0 ? 1 : -1;
        return new int[]{ox + x, slabY(floor) + base(floor) + 2, oz + z, d};
    }

    public static String zone(int n) {
        if (n == 1) return "lobby";
        if (n == 2) return "casino";
        if (n == 3) return "vip";
        if (n == 4) return "support";
        if (n == 5) return "fishing";
        if (n >= STORAGE_FIRST && n <= STORAGE_LAST) return "storage";
        if (n >= MANSION_FIRST && n <= MANSION_LAST) return "mansion";
        return "crown";
    }

    public static String floorName(int n) {
        switch (zone(n)) {
            case "lobby": return "1階 受付ホール";
            case "casino": return "2階 カジノ";
            case "vip": return "3階 ハイランクカジノ";
            case "support": return "4階 サポートフロア";
            case "fishing": return "5階 釣り堀";
            case "storage": return n + "階 貸し倉庫";
            case "mansion": return n + "階 マンション(" + TIER_NAME[tier(n)] + ")";
            default: return "21階 王冠の庭";
        }
    }

    public static int tier(int n) { return n < MANSION_FIRST ? 0 : Math.min(3, (n - MANSION_FIRST) / 2); }
    public static int roomCount(int n) { String z = zone(n); return z.equals("storage") ? 16 : z.equals("mansion") ? 10 : 0; }
    public static int stageCount() { return ROOF_STAGE + 1; }

    // ================================================================== 位置
    public int slabY(int n) { return oy + (n - 1) * FH; }
    public int floorOfY(int y) { return Math.floorDiv(y - oy, FH) + 1; }
    public int[] box() { return new int[]{ox - PAD, ox + PAD, oy - 8, oy + FLOORS * FH + 24, oz - PAD, oz + PAD}; }
    public boolean inBox(int x, int y, int z) {
        int[] b = box();
        return x >= b[0] && x <= b[1] && y >= b[2] && y <= b[3] && z >= b[4] && z <= b[5];
    }

    /** エレベーターの前に着く位置 {x,y,z,向き}。 */
    public int[] arrival(int n) { return new int[]{ox, slabY(n) + 1 + base(n), oz - (hub(n) + 2), 180}; }

    // ================================================================== 部屋
    public static final class Room {
        public int number, floor, tier; public String type;                 // type: storage / mansion
        public int x0, x1, z0, z1;                                          // 中(ローカル)の範囲
        public int doorX, doorZ;                                            // ドアのマス(ローカル)
        public int frontX, frontZ, inX, inZ;                                // ドアの外側/内側に立つ位置(ローカル)
        public int yawIn;                                                   // 部屋に入る向き(度)
        public char side;                                                   // N/E/S/W
        public String label() { return number + "号室"; }
    }

    private static final Map<Integer, List<Room>> ROOMS = new HashMap<>();

    private static Room mk(int floor, int idx, char side, int x0, int x1, int z0, int z1, int doorX, int doorZ, int fx, int fz, int ix, int iz, int yaw) {
        Room r = new Room();
        r.floor = floor; r.number = floor * 100 + idx; r.type = zone(floor); r.tier = tier(floor); r.side = side;
        r.x0 = x0; r.x1 = x1; r.z0 = z0; r.z1 = z1; r.doorX = doorX; r.doorZ = doorZ;
        r.frontX = fx; r.frontZ = fz; r.inX = ix; r.inZ = iz; r.yawIn = yaw;
        return r;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    public static synchronized List<Room> rooms(int n) {
        List<Room> c = ROOMS.get(n);
        if (c != null) return c;
        List<Room> l = new ArrayList<>();
        int idx = 1;
        if (zone(n).equals("storage")) {
            int[][] seg = {{-17, -10}, {-8, -1}, {1, 8}, {10, 17}};
            for (int[] s : seg) { int d = s[0] + 3; l.add(mk(n, idx++, 'N', s[0], s[1], -27, -19, d, -18, d, -17, d, -19, 180)); }
            for (int[] s : seg) { int d = s[0] + 3; l.add(mk(n, idx++, 'E', 19, 27, s[0], s[1], 18, d, 17, d, 19, d, 270)); }
            for (int i = 3; i >= 0; i--) { int[] s = seg[i]; int d = s[0] + 3; l.add(mk(n, idx++, 'S', s[0], s[1], 19, 27, d, 18, d, 17, d, 19, 0)); }
            for (int i = 3; i >= 0; i--) { int[] s = seg[i]; int d = s[0] + 3; l.add(mk(n, idx++, 'W', -27, -19, s[0], s[1], -18, d, -17, d, -19, d, 90)); }
        } else if (zone(n).equals("mansion")) {
            int t = tier(n), L = mansionOuter(t), R = mansionInner(t), xo = L - 1, m = mansionMid(t), zz = R - 2, dc = R - 3;
            int[][] sx = {{-xo, -(m + 2)}, {-m, m}, {m + 2, xo}};
            for (int[] s : sx) { int d = clamp((s[0] + s[1]) / 2, -dc, dc); l.add(mk(n, idx++, 'N', s[0], s[1], -L, -R, d, -(R - 1), d, -(R - 2), d, -R, 180)); }
            int[][] sz = {{-zz, -1}, {1, zz}};
            for (int[] s : sz) { int d = clamp(s[0] + (zz - 1) / 2, -dc, dc); l.add(mk(n, idx++, 'E', R, L, s[0], s[1], R - 1, d, R - 2, d, R, d, 270)); }
            for (int i = 2; i >= 0; i--) { int[] s = sx[i]; int d = clamp((s[0] + s[1]) / 2, -dc, dc); l.add(mk(n, idx++, 'S', s[0], s[1], R, L, d, R - 1, d, R - 2, d, R, 0)); }
            for (int i = 1; i >= 0; i--) { int[] s = sz[i]; int d = clamp(s[0] + (zz - 1) / 2, -dc, dc); l.add(mk(n, idx++, 'W', -L, -R, s[0], s[1], -(R - 1), d, -(R - 2), d, -R, d, 90)); }
        }
        l = Collections.unmodifiableList(l);
        ROOMS.put(n, l);
        return l;
    }

    /** 部屋の中の座標(d=ドア側から奥への深さ、l=横)→ 階の中のx,z。 */
    public static int[] roomP(Room r, int d, int l) {
        switch (r.side) {
            case 'N': return new int[]{r.x0 + l, r.z1 - d};
            case 'S': return new int[]{r.x0 + l, r.z0 + d};
            case 'W': return new int[]{r.x1 - d, r.z0 + l};
            default: return new int[]{r.x0 + d, r.z0 + l};
        }
    }

    /** 外壁のバルコニーの扉の横位置(l)。奥の寝室の家具(ベッド・チェスト・仕切り)にふさがれない所を、まん中に近い順に選ぶ。 */
    public static int terraceDoorCol(Room r, int t) {
        int W = (r.side == 'N' || r.side == 'S') ? r.x1 - r.x0 + 1 : r.z1 - r.z0 + 1, lc = (W - 1) / 2;
        if (t <= 0) return lc;
        Set<Integer> occ = new HashSet<>();
        int rooms = t == 2 ? 2 : 3;
        if (t == 1) { occ.add(W / 2); occ.add(W / 2 + 1); occ.add(0); occ.add(W - 1); rooms = 0; }
        for (int k = 0; k < rooms; k++) {
            int l0 = W * k / rooms, l1 = W * (k + 1) / rooms - 1, mid = (l0 + l1) / 2;
            occ.add(l0); occ.add(mid); if (l1 > l0 + 1) occ.add(l1);
            if (k > 0) { occ.add(l0 - 1); occ.add(l0); occ.add(l0 + 1); }
        }
        for (int dist = 0; dist < W; dist++) for (int sg = -1; sg <= 1; sg += 2) { int l = lc + sg * dist; if (l >= 1 && l < W - 1 && !occ.contains(l)) return l; }
        return lc;
    }

    public static Room room(int number) {
        int n = number / 100;
        if (n < STORAGE_FIRST || n > MANSION_LAST) return null;
        for (Room r : rooms(n)) if (r.number == number) return r;
        return null;
    }

    public static List<Room> allRooms() {
        List<Room> l = new ArrayList<>();
        for (int n = STORAGE_FIRST; n <= MANSION_LAST; n++) l.addAll(rooms(n));
        return l;
    }

    private static boolean contains(Room r, int lx, int lz) { return lx >= r.x0 && lx <= r.x1 && lz >= r.z0 && lz <= r.z1; }

    /** その場所(絶対座標)が部屋の中ならその部屋。 */
    public Room roomAt(int x, int y, int z) {
        int n = floorOfY(y);
        if (n < STORAGE_FIRST || n > MANSION_LAST) return null;
        int dy = y - slabY(n);
        if (dy < 1 || dy > FH - 1) return null;
        for (Room r : rooms(n)) if (contains(r, x - ox, z - oz)) return r;
        return null;
    }

    /** そのブロックが、部屋のドア(下・上の2マス)なら、その部屋。 */
    public Room roomDoorAt(int x, int y, int z) {
        int n = floorOfY(y);
        if (n < STORAGE_FIRST || n > MANSION_LAST) return null;
        int dy = y - slabY(n);
        if (dy != 1 && dy != 2) return null;
        for (Room r : rooms(n)) if (x - ox == r.doorX && z - oz == r.doorZ) return r;
        return null;
    }

    // ================================================================== ゴミ置き場(地下)
    /** 退去・引っ越しで出た荷物のチェストを置く地下の広間。塔の真下(広場の下)にあり、エレベーターの行き先から行く。1チェスト=1マス。 */
    public static final int TRASH_COLS = 35, TRASH_ROWS = 16, TRASH_CELLS = TRASH_COLS * TRASH_ROWS;

    /** チェストのマス(ローカル) {x, z}。idx は 0〜TRASH_CELLS-1。x は -34〜34 の2おき、z は -30〜30 の4おき。 */
    public static int[] trashCell(int idx) { return new int[]{-34 + 2 * (idx % TRASH_COLS), -30 + 4 * (idx / TRASH_COLS)}; }
    /** チェストの絶対座標 {x,y,z}。 */
    public int[] trashPos(int idx) { int[] c = trashCell(idx); return new int[]{ox + c[0], oy - 4, oz + c[1]}; }
    /** その座標がゴミ置き場のチェストのマスなら番号、でなければ -1。 */
    public int trashIndexAt(int x, int y, int z) {
        if (y != oy - 4) return -1;
        int lx = x - ox + 34, lz = z - oz + 30;
        if (lx < 0 || lz < 0 || lx % 2 != 0 || lz % 4 != 0) return -1;
        int c = lx / 2, r = lz / 4;
        return c < TRASH_COLS && r < TRASH_ROWS ? r * TRASH_COLS + c : -1;
    }
    /** ゴミ置き場の広間の中か(下の階の床より下)。 */
    public boolean inTrashHall(int x, int y, int z) { return y >= oy - 5 && y <= oy - 1 && Math.abs(x - ox) <= 36 && Math.abs(z - oz) <= 36; }
    /** ゴミ置き場に着く位置 {x,y,z,向き}。 */
    public int[] trashArrival() { return new int[]{ox, oy - 4, oz - 33, 0}; }

    // ================================================================== エレベーター
    private static final int[] LIFT_OFF = {-4, 4};

    /** そのブロックがエレベーターの入口(扉・柱・まぐさ)か。 */
    public boolean liftAt(int x, int y, int z) {
        int n = floorOfY(y);
        if (n < 1 || n > FLOORS) return false;
        int dy = y - slabY(n) - base(n);
        if (dy < 1 || dy > 4) return false;
        int h = hub(n), lx = x - ox, lz = z - oz;
        for (int off : LIFT_OFF) {
            if (Math.abs(lz) == h && Math.abs(lx - off) <= 1) return true;
            if (Math.abs(lx) == h && Math.abs(lz - off) <= 1) return true;
        }
        return false;
    }

    // ================================================================== 出力先
    public interface Sink {
        void fill(int x0, int y0, int z0, int x1, int y1, int z1, String block);
        void set(int x, int y, int z, String block);
        /** 右クリックで反応するブロック。kind: slot:<階>:<番号> bj:… rl:… desk:reception|resident|cashier:<階>|prize:<階> */
        void point(int x, int y, int z, String kind);
        void npc(Npc n);
    }

    public static final class Npc {
        public final String key, role, name; public final int x, y, z, yaw;
        Npc(String key, String role, String name, int x, int y, int z, int yaw) { this.key = key; this.role = role; this.name = name; this.x = x; this.y = y; this.z = z; this.yaw = yaw; }
        public Map<String, Object> toMap() { return Json.map("key", key, "role", role, "name", name, "x", (long) x, "y", (long) y, "z", (long) z, "yaw", (long) yaw); }
    }

    public static final class Info {
        public final Map<Long, String> points = new HashMap<>();
        public final List<Npc> npcs = new ArrayList<>();
    }

    public static long key(int x, int y, int z) { return ((long) (x + 2_000_000) << 40) ^ ((long) (z + 2_000_000) << 12) ^ (long) (y + 2048); }

    public Info analyze() {
        final Info info = new Info();
        Sink s = new Sink() {
            public void fill(int a, int b, int c, int d, int e, int f, String g) {}
            public void set(int x, int y, int z, String b) {}
            public void point(int x, int y, int z, String kind) { info.points.put(key(x, y, z), kind); }
            public void npc(Npc n) { info.npcs.add(n); }
        };
        for (int st = 0; st < stageCount(); st++) buildStage(st, s);
        return info;
    }

    public static String dir(int yaw) { switch (((yaw % 360) + 360) % 360) { case 0: return "south"; case 90: return "west"; case 180: return "north"; default: return "east"; } }
    public static String opposite(String d) { switch (d) { case "south": return "north"; case "north": return "south"; case "east": return "west"; default: return "east"; } }

    // ================================================================== 建てる
    public void buildStage(int st, Sink s) {
        if (st == 0) foundation(s);
        else if (st >= 1 && st <= FLOORS) new F(this, st, s).floor();
        else if (st == ROOF_STAGE) roof(s);
    }

    private void foundation(Sink s) {
        int P = PAD;
        s.fill(ox - P, oy - 6, oz - P, ox + P, oy - 1, oz + P, "minecraft:stone_bricks");
        s.fill(ox - P, oy, oz - P, ox + P, oy, oz + P, "minecraft:smooth_sandstone");
        s.fill(ox - P, oy + 1, oz - P, ox + P, oy + 24, oz + P, "minecraft:air");
        // 広場の模様(外周の縁と、入口へ続く道)
        s.fill(ox - P, oy, oz - P, ox + P, oy, oz - P, "minecraft:chiseled_sandstone");
        s.fill(ox - P, oy, oz + P, ox + P, oy, oz + P, "minecraft:chiseled_sandstone");
        s.fill(ox - P, oy, oz - P, ox - P, oy, oz + P, "minecraft:chiseled_sandstone");
        s.fill(ox + P, oy, oz - P, ox + P, oy, oz + P, "minecraft:chiseled_sandstone");
        s.fill(ox - 2, oy, oz + 41, ox + 2, oy, oz + P, "minecraft:cut_sandstone");
        // 街灯
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            int x = ox + sx * (PAD - 2), z = oz + sz * (PAD - 2);
            s.fill(x, oy + 1, z, x, oy + 4, z, "minecraft:sandstone_wall");
            s.set(x, oy + 5, z, "minecraft:lantern");
        }
        for (int i = -1; i <= 1; i += 2) {   // 入口の両脇の街灯
            int x = ox + i * 5, z = oz + 44;
            s.fill(x, oy + 1, z, x, oy + 3, z, "minecraft:sandstone_wall");
            s.set(x, oy + 4, z, "minecraft:lantern");
        }
        trashHall(s);
    }

    /** 地下のゴミ置き場の広間(床 oy-5、高さ4マス)。チェストは使うときに置く。入口は無く、エレベーターの行き先から行く。 */
    private void trashHall(Sink s) {
        s.fill(ox - 37, oy - 5, oz - 37, ox + 37, oy - 5, oz + 37, "minecraft:polished_deepslate");
        s.fill(ox - 36, oy - 4, oz - 36, ox + 36, oy - 1, oz + 36, "minecraft:air");
        s.fill(ox - 37, oy - 4, oz - 37, ox + 37, oy - 1, oz - 37, "minecraft:deepslate_bricks"); s.fill(ox - 37, oy - 4, oz + 37, ox + 37, oy - 1, oz + 37, "minecraft:deepslate_bricks");
        s.fill(ox - 37, oy - 4, oz - 37, ox - 37, oy - 1, oz + 37, "minecraft:deepslate_bricks"); s.fill(ox + 37, oy - 4, oz - 37, ox + 37, oy - 1, oz + 37, "minecraft:deepslate_bricks");
        // 通路の絨毯(チェストの列のあいだ)と、見えない明かり・ランタン
        for (int r = 0; r < TRASH_ROWS; r++) {
            int z = oz - 30 + 4 * r;
            s.fill(ox - 35, oy - 4, z + 2, ox + 35, oy - 4, z + 2, "minecraft:gray_carpet");
        }
        for (int x = -32; x <= 32; x += 8) for (int z = -32; z <= 32; z += 8) {
            s.set(ox + x, oy - 1, oz + z, "minecraft:lantern[hanging=true]");
            s.set(ox + x, oy - 2, oz + z, "minecraft:light[level=15]");
        }
        // 入口がわりの受付(右クリックで荷物の一覧と、1階へ戻るボタン)
        s.fill(ox - 2, oy - 4, oz - 36, ox + 2, oy - 4, oz - 36, "minecraft:polished_blackstone");
        s.set(ox, oy - 3, oz - 36, "minecraft:lectern[facing=south]");
        s.point(ox, oy - 3, oz - 36, "desk:trash");
        s.npc(new Npc("babel:trash", "CLERK", "ゴミ置き場の係", ox + 2, oy - 4, oz - 34, 0));
    }


    private void roof(Sink s) {
        int n = FLOORS, H = half(n), S = slabY(n) + FH;     // 21階の天井の面
        s.fill(ox - H, S, oz - H, ox + H, S, oz + H, "minecraft:smooth_quartz");
        s.fill(ox - H + 1, S, oz - H + 1, ox + H - 1, S, oz + H - 1, "minecraft:glass");
        s.fill(ox - H, S + 1, oz - H, ox + H, S + 1, oz - H, "minecraft:quartz_wall");
        s.fill(ox - H, S + 1, oz + H, ox + H, S + 1, oz + H, "minecraft:quartz_wall");
        s.fill(ox - H, S + 1, oz - H, ox - H, S + 1, oz + H, "minecraft:quartz_wall");
        s.fill(ox + H, S + 1, oz - H, ox + H, S + 1, oz + H, "minecraft:quartz_wall");
        // 中央の尖塔と四隅の小塔(王冠)
        s.fill(ox - 1, S + 1, oz - 1, ox + 1, S + 14, oz + 1, "minecraft:quartz_pillar");
        s.fill(ox, S + 15, oz, ox, S + 18, oz, "minecraft:quartz_pillar");
        s.set(ox, S + 19, oz, "minecraft:sea_lantern");
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            int x = ox + sx * H, z = oz + sz * H;
            s.fill(x, S + 1, z, x, S + 6, z, "minecraft:quartz_pillar");
            s.set(x, S + 7, z, "minecraft:sea_lantern");
        }
    }

    // ------------------------------------------------------------------ 1階ぶんの作図(ローカル座標 = 塔の中心が原点)
    private static final class F {
        final BabelPlan p; final int n, H, h, S, L; final Sink s; final String zone;
        F(BabelPlan p, int n, Sink s) { this.p = p; this.n = n; this.s = s; this.H = half(n); this.h = hub(n); this.S = p.slabY(n); this.L = S + base(n); this.zone = zone(n); }

        // ローカル→絶対。dy は床(S)から
        void fill(int x0, int dy0, int z0, int x1, int dy1, int z1, String b) { s.fill(p.ox + Math.min(x0, x1), S + dy0, p.oz + Math.min(z0, z1), p.ox + Math.max(x0, x1), S + dy1, p.oz + Math.max(z0, z1), b); }
        void set(int x, int dy, int z, String b) { s.set(p.ox + x, S + dy, p.oz + z, b); }
        /** 立つ面(釣り堀では持ち上がった面)から。 */
        void setL(int x, int dy, int z, String b) { s.set(p.ox + x, L + dy, p.oz + z, b); }
        void fillL(int x0, int dy0, int z0, int x1, int dy1, int z1, String b) { s.fill(p.ox + Math.min(x0, x1), L + dy0, p.oz + Math.min(z0, z1), p.ox + Math.max(x0, x1), L + dy1, p.oz + Math.max(z0, z1), b); }
        void pointL(int x, int dy, int z, String kind) { s.point(p.ox + x, L + dy, p.oz + z, kind); }
        void npc(String key, String role, String name, int x, int z, int yaw) { s.npc(new Npc(key, role, name, p.ox + x, L + 1, p.oz + z, yaw)); }

        String wall() {
            switch (zone) {
                case "lobby": return "minecraft:smooth_sandstone";
                case "casino": return "minecraft:cut_red_sandstone";
                case "vip": return "minecraft:red_nether_bricks";
                case "support": case "fishing": return "minecraft:cut_sandstone";
                case "storage": return "minecraft:stone_bricks";
                case "mansion": { String[] w = {"minecraft:quartz_bricks", "minecraft:smooth_quartz", "minecraft:polished_diorite", "minecraft:white_concrete"}; return w[tier(n)]; }
                default: return "minecraft:smooth_quartz";
            }
        }
        String pillar() {
            switch (zone) {
                case "casino": case "vip": return "minecraft:chiseled_red_sandstone";
                case "storage": return "minecraft:chiseled_stone_bricks";
                case "mansion": case "crown": return "minecraft:quartz_pillar";
                default: return "minecraft:chiseled_sandstone";
            }
        }
        String floorMat() {
            switch (zone) {
                case "lobby": return "minecraft:quartz_block";
                case "casino": return "minecraft:red_terracotta";
                case "vip": return "minecraft:black_concrete";
                case "support": return "minecraft:smooth_stone";
                case "storage": return "minecraft:polished_andesite";
                case "mansion": return "minecraft:polished_diorite";
                default: return "minecraft:grass_block";
            }
        }
        String ceil() { return zone.equals("casino") || zone.equals("vip") ? "minecraft:cut_red_sandstone" : "minecraft:cut_sandstone"; }

        void floor() {
            // 空間をあける→外壁→窓→天井
            fill(-(H - 1), 1, -(H - 1), H - 1, FH - 1, H - 1, "minecraft:air");
            fill(-(H - 1), 0, -(H - 1), H - 1, 0, H - 1, floorMat());
            fill(-H, 1, -H, H, FH - 1, -H, wall()); fill(-H, 1, H, H, FH - 1, H, wall());
            fill(-H, 1, -H, -H, FH - 1, H, wall()); fill(H, 1, -H, H, FH - 1, H, wall());
            for (int c = -H + 2; c <= H - 2; c++) {
                if (Math.floorMod(c, 6) == 0) {      // 柱
                    fill(c, 1, -H, c, FH - 1, -H, pillar()); fill(c, 1, H, c, FH - 1, H, pillar());
                    fill(-H, 1, c, -H, FH - 1, c, pillar()); fill(H, 1, c, H, FH - 1, c, pillar());
                } else if (zone.equals("lobby") || zone.equals("casino") || zone.equals("vip") || zone.equals("support") || zone.equals("fishing") || zone.equals("crown") || zone.equals("mansion")) {
                    fill(c, 3, -H, c, 5, -H, "minecraft:glass"); fill(c, 3, H, c, 5, H, "minecraft:glass");
                    fill(-H, 3, c, -H, 5, c, "minecraft:glass"); fill(H, 3, c, H, 5, c, "minecraft:glass");
                }
            }
            for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) fill(sx * H, 1, sz * H, sx * H, FH - 1, sz * H, pillar());
            fill(-H, FH, -H, H, FH, H, ceil());
            // 帯(外壁の上と下に飾り)
            fill(-H, 1, -H, H, 1, -H, pillar()); fill(-H, 1, H, H, 1, H, pillar()); fill(-H, 1, -H, -H, 1, H, pillar()); fill(H, 1, -H, H, 1, H, pillar());
            // 上の階が狭いときのテラス
            if (n < FLOORS && half(n + 1) < H) {
                String w = "minecraft:sandstone_wall";
                fill(-H, FH + 1, -H, H, FH + 1, -H, w); fill(-H, FH + 1, H, H, FH + 1, H, w);
                fill(-H, FH + 1, -H, -H, FH + 1, H, w); fill(H, FH + 1, -H, H, FH + 1, H, w);
                for (int c = -H; c <= H; c += 8) {
                    set(c, FH + 2, -H, "minecraft:lantern"); set(c, FH + 2, H, "minecraft:lantern"); set(-H, FH + 2, c, "minecraft:lantern"); set(H, FH + 2, c, "minecraft:lantern");
                }
            }
            if (n == 1) { fill(-3, 1, H, 3, 4, H, "minecraft:air"); fill(-4, 5, H, 4, 5, H, "minecraft:chiseled_sandstone"); }   // 入口
            if (zone.equals("fishing")) fishing();      // 水と足場を先に(あとで塔の壁が上書きする)
            hubAndLifts();
            switch (zone) {
                case "lobby": lobby(); break;
                case "casino": casino(false); break;
                case "vip": casino(true); break;
                case "support": support(); break;
                case "fishing": break;
                case "storage": case "mansion": rooms(); break;
                default: crown();
            }
            lights();
        }

        void lights() {
            // 見えない明かり(光源ブロック)を天井の下に格子状に置いて、どの階も暗くならないようにする
            boolean rm = zone.equals("storage") || zone.equals("mansion");
            int ext = rm ? (zone.equals("storage") ? 15 : mansionInner(tier(n)) - 2) : H - 3, stp = rm ? 5 : 5;   // 部屋のある階は、中央の広間だけ(壁に穴をあけないため)
            for (int x = -ext; x <= ext; x += stp) for (int z = -ext; z <= ext; z += stp) {
                if (Math.abs(x) <= h && Math.abs(z) <= h) continue;
                set(x, FH - 2, z, "minecraft:light[level=15]");
            }
            // 天井のランタン(格子状・通路や広間に。部屋の中は furnish が付ける)
            if (zone.equals("storage") || zone.equals("mansion")) {
                int hi = zone.equals("storage") ? 17 : mansionInner(tier(n)) - 2;
                for (int x = -hi; x <= hi; x += 4) for (int z = -hi; z <= hi; z += 4) {
                    if (Math.abs(x) <= h && Math.abs(z) <= h) continue;
                    if (Math.abs(x) > hi - 0 || Math.abs(z) > hi) continue;
                    if (Math.max(Math.abs(x), Math.abs(z)) < h + 1) continue;
                    set(x, FH - 1, z, "minecraft:lantern[hanging=true]");
                }
                return;
            }
            int step = zone.equals("vip") ? 6 : 8;
            for (int x = -H + 4; x <= H - 4; x += step) for (int z = -H + 4; z <= H - 4; z += step) {
                if (Math.abs(x) <= h + 1 && Math.abs(z) <= h + 1) continue;
                if (zone.equals("crown")) continue;
                if (zone.equals("fishing")) { set(x, FH - 1, z, "minecraft:lantern[hanging=true]"); continue; }
                set(x, FH - 1, z, "minecraft:sea_lantern");
            }
        }

        // ---- エレベーターの塔
        void hubAndLifts() {
            String hw = zone.equals("mansion") || zone.equals("crown") ? "minecraft:smooth_quartz" : "minecraft:smooth_sandstone";
            fill(-h, 1, -h, h, FH - 1, -h, hw); fill(-h, 1, h, h, FH - 1, h, hw); fill(-h, 1, -h, -h, FH - 1, h, hw); fill(h, 1, -h, h, FH - 1, h, hw);
            fill(-h + 1, 1, -h + 1, h - 1, FH - 1, h - 1, "minecraft:air");
            fill(-h + 1, 1, -h + 1, h - 1, 1, h - 1, "minecraft:smooth_stone");
            fill(-h + 1, FH - 1, -h + 1, h - 1, FH - 1, h - 1, "minecraft:sea_lantern");
            fill(-h, 1, -h, -h, FH - 1, -h, "minecraft:quartz_pillar"); fill(h, 1, -h, h, FH - 1, -h, "minecraft:quartz_pillar");
            fill(-h, 1, h, -h, FH - 1, h, "minecraft:quartz_pillar"); fill(h, 1, h, h, FH - 1, h, "minecraft:quartz_pillar");
            for (int off : LIFT_OFF) {
                lift(off, -h, "north", true); lift(off, h, "south", true);
                lift(-h, off, "west", false); lift(h, off, "east", false);
            }
        }

        /** 入口1基: 柱3本(両脇+上)と鉄の扉。(x,z)は壁の真ん中のマス。 */
        void lift(int x, int z, String out, boolean alongX) {
            for (int d = -1; d <= 1; d++) {
                int xx = alongX ? x + d : x, zz = alongX ? z : z + d;
                fillL(xx, 1, zz, xx, 3, zz, d == 0 ? "minecraft:air" : "minecraft:quartz_pillar");
                setL(xx, 4, zz, "minecraft:chiseled_quartz_block");
            }
            setL(x, 1, z, "minecraft:iron_door[facing=" + out + ",half=lower,hinge=left,open=false]");
            setL(x, 2, z, "minecraft:iron_door[facing=" + out + ",half=upper,hinge=left,open=false]");
            setL(x, 3, z, "minecraft:sea_lantern");
        }

        // ---- 1階 受付ホール
        void lobby() {
            // ===== 1階 ホテルのエントランスホール =====
            // 床: 市松のクォーツに、黒と赤の象嵌(輪)。エレベーターの塔のまわりと、入口へ続く道
            for (int x = -(H - 1); x <= H - 1; x++) for (int z = -(H - 1); z <= H - 1; z++)
                if (Math.floorMod(x + z, 2) == 0) set(x, 0, z, "minecraft:smooth_quartz");
            for (int r : new int[]{16, 31}) {
                fill(-r, 0, -r, r, 0, -r, "minecraft:black_concrete"); fill(-r, 0, r, r, 0, r, "minecraft:black_concrete");
                fill(-r, 0, -r, -r, 0, r, "minecraft:black_concrete"); fill(r, 0, -r, r, 0, r, "minecraft:black_concrete");
            }
            for (int r : new int[]{15, 30}) {
                fill(-r, 0, -r, r, 0, -r, "minecraft:orange_terracotta"); fill(-r, 0, r, r, 0, r, "minecraft:orange_terracotta");
                fill(-r, 0, -r, -r, 0, r, "minecraft:orange_terracotta"); fill(r, 0, -r, r, 0, r, "minecraft:orange_terracotta");
            }
            fill(-14, 0, -14, 14, 0, 14, "minecraft:red_concrete"); fill(-13, 0, -13, 13, 0, 13, "minecraft:polished_diorite");
            for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {   // 四隅の広間の柱
                int x = sx * 24, z = sz * 24;
                fill(x - 1, 1, z - 1, x + 1, FH - 1, z + 1, "minecraft:chiseled_sandstone");
                fill(x - 1, 1, z - 1, x + 1, 1, z + 1, "minecraft:polished_blackstone"); fill(x - 1, FH - 1, z - 1, x + 1, FH - 1, z + 1, "minecraft:polished_blackstone");
                set(x, 3, z - 2, "minecraft:lantern"); set(x, 3, z + 2, "minecraft:lantern");
            }
            // 入口から続く赤い絨毯と、両側の柱・植え込み・噴水
            fill(-3, 0, 14, 3, 0, H - 1, "minecraft:cut_sandstone");
            fill(-2, 1, 14, 2, 1, H - 1, "minecraft:red_carpet");
            fill(-3, 0, 14, -3, 0, H - 1, "minecraft:black_concrete"); fill(3, 0, 14, 3, 0, H - 1, "minecraft:black_concrete");
            for (int z = 16; z <= 36; z += 5) for (int sx = -1; sx <= 1; sx += 2) {
                int x = sx * 6;
                fill(x, 1, z, x, FH - 2, z, "minecraft:quartz_pillar");
                set(x, 1, z, "minecraft:chiseled_quartz_block"); set(x, FH - 2, z, "minecraft:chiseled_quartz_block");
                set(x - sx, 4, z, "minecraft:lantern[hanging=false]");
            }
            for (int sx = -1; sx <= 1; sx += 2) fountain(sx * 15, 27);
            // フロント(受付): 奥の壁に鍵棚、手前にカウンター
            fill(-12, 1, -30, 12, 1, -30, "minecraft:dark_oak_planks"); fill(-12, 2, -30, 12, 5, -30, "minecraft:bookshelf");
            fill(-12, 6, -30, 12, 6, -30, "minecraft:dark_oak_planks");
            for (int x = -10; x <= 10; x += 4) { fill(x, 3, -30, x, 3, -30, "minecraft:sea_lantern"); }
            fill(-12, 1, -29, -12, 6, -29, "minecraft:quartz_pillar"); fill(12, 1, -29, 12, 6, -29, "minecraft:quartz_pillar");
            fill(-5, 1, -22, 5, 1, -22, "minecraft:quartz_block"); fill(-5, 2, -22, 5, 2, -22, "minecraft:dark_oak_slab[type=bottom]");
            fill(-6, 1, -22, -6, 3, -22, "minecraft:quartz_pillar"); fill(6, 1, -22, 6, 3, -22, "minecraft:quartz_pillar");
            set(-6, 4, -22, "minecraft:lantern"); set(6, 4, -22, "minecraft:lantern");
            for (int x = -5; x <= 5; x++) pointL(x, 1, -22, "desk:reception");
            fill(-6, 0, -26, 6, 0, -24, "minecraft:red_concrete");
            npc("babel:reception", "RECEPTION", "受付", 0, -24, 0);
            // 住人窓口(ホテルのコンシェルジュデスク)
            fill(11, 1, -30, 19, 1, -30, "minecraft:dark_oak_planks"); fill(11, 2, -30, 19, 4, -30, "minecraft:bookshelf");
            fill(12, 1, -22, 18, 1, -22, "minecraft:quartz_block"); fill(12, 2, -22, 18, 2, -22, "minecraft:dark_oak_slab[type=bottom]");
            fill(11, 1, -22, 11, 3, -22, "minecraft:quartz_pillar"); fill(19, 1, -22, 19, 3, -22, "minecraft:quartz_pillar");
            for (int x = 12; x <= 18; x++) pointL(x, 1, -22, "desk:resident");
            fill(12, 0, -26, 18, 0, -24, "minecraft:blue_concrete");
            npc("babel:resident", "CLERK", "住人窓口", 15, -24, 0);
            // 西にも住人窓口(権利書・引っ越し・退去)
            fill(-19, 1, -30, -11, 1, -30, "minecraft:dark_oak_planks"); fill(-19, 2, -30, -11, 4, -30, "minecraft:bookshelf");
            fill(-18, 1, -22, -12, 1, -22, "minecraft:quartz_block"); fill(-18, 2, -22, -12, 2, -22, "minecraft:dark_oak_slab[type=bottom]");
            fill(-19, 1, -22, -19, 3, -22, "minecraft:quartz_pillar"); fill(-11, 1, -22, -11, 3, -22, "minecraft:quartz_pillar");
            for (int x = -18; x <= -12; x++) pointL(x, 1, -22, "desk:resident");
            fill(-18, 0, -26, -12, 0, -24, "minecraft:blue_concrete");
            npc("babel:resident:W", "CLERK", "住人窓口(引っ越し・退去)", -15, -24, 0);
            npc("babel:guide:E", "ATTENDANT", "案内係", 30, 0, 90);
            npc("babel:guide:W", "ATTENDANT", "案内係", -30, 0, 270);
            npc("babel:guide:S", "ATTENDANT", "案内係", 0, 30, 180);
            // 四隅のラウンジ(ソファと絨毯とテーブル)
            lounge(-31, -31, "red_carpet"); lounge(31, -31, "blue_carpet"); lounge(-31, 31, "blue_carpet"); lounge(31, 31, "red_carpet");
            // ホテルのバー(東の壁ぎわ)と、図書のラウンジ(西の壁ぎわ)
            bar(); library();
            // 天井: 梁と、シャンデリア
            for (int z : new int[]{-32, -24, -16, 16, 24, 32}) fill(-(H - 1), FH - 1, z, H - 1, FH - 1, z, "minecraft:dark_oak_planks");
            for (int x : new int[]{-32, -24, -16, 16, 24, 32}) fill(x, FH - 1, -(H - 1), x, FH - 1, H - 1, "minecraft:dark_oak_planks");
            fill(-13, FH - 1, -13, 13, FH - 1, 13, "minecraft:dark_oak_planks");
            for (int[] c : new int[][]{{-20, -20}, {20, -20}, {-20, 20}, {20, 20}, {0, -20}, {0, 20}}) chandelier(c[0], c[1]);
            // 看板がわりの壁の飾り
            for (int x = -5; x <= 5; x += 2) set(x, 5, -H + 1, "minecraft:sea_lantern");
        }

        /** 噴水: 丸い水盤(縁と水)。水は床より上に置く(下は地下のゴミ置き場の空洞なので、床には水を置かない)。 */
        void fountain(int cx, int cz) {
            fill(cx - 3, 1, cz - 3, cx + 3, 1, cz + 3, "minecraft:quartz_block");
            fill(cx - 2, 1, cz - 2, cx + 2, 1, cz + 2, "minecraft:water");
            fill(cx - 3, 2, cz - 3, cx + 3, 2, cz - 3, "minecraft:quartz_slab"); fill(cx - 3, 2, cz + 3, cx + 3, 2, cz + 3, "minecraft:quartz_slab");
            fill(cx - 3, 2, cz - 3, cx - 3, 2, cz + 3, "minecraft:quartz_slab"); fill(cx + 3, 2, cz - 3, cx + 3, 2, cz + 3, "minecraft:quartz_slab");
            fill(cx, 1, cz, cx, 4, cz, "minecraft:quartz_pillar"); set(cx, 5, cz, "minecraft:sea_lantern");
            set(cx - 1, 2, cz, "minecraft:water"); set(cx + 1, 2, cz, "minecraft:water"); set(cx, 2, cz - 1, "minecraft:water"); set(cx, 2, cz + 1, "minecraft:water");
        }

        /** シャンデリア: 天井から真ん中の棒(エンドロッド)と、吊りランタンの輪。 */
        void chandelier(int cx, int cz) {
            set(cx, FH - 1, cz, "minecraft:dark_oak_planks");
            fill(cx, FH - 3, cz, cx, FH - 2, cz, "minecraft:end_rod[facing=down]");
            set(cx, FH - 4, cz, "minecraft:glowstone");
            for (int[] d : new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
                fill(cx + d[0] / 2, FH - 2, cz + d[1] / 2, cx + d[0], FH - 2, cz + d[1], "minecraft:dark_oak_fence");
                set(cx + d[0], FH - 3, cz + d[1], "minecraft:lantern[hanging=true]");
            }
        }

        /** ソファ1列: (x0,z0)〜(x1,z1) に、背もたれが facing の側を向くように階段を並べる。 */
        void sofa(int x0, int z0, int x1, int z1, String facing) {
            fill(x0, 1, z0, x1, 1, z1, "minecraft:dark_oak_stairs[facing=" + facing + ",half=bottom]");
        }

        /** ラウンジ: 9×9の絨毯、真ん中に低いテーブル、3方向にソファ、角に鉢植え。南(または北)は通路側に空ける。 */
        void lounge(int cx, int cz, String carpet) {
            int open = cz < 0 ? 1 : -1;               // 通路側(部屋の中心側)の向き(z)
            fill(cx - 4, 1, cz - 4, cx + 4, 1, cz + 4, "minecraft:" + carpet);
            fill(cx - 4, 0, cz - 4, cx + 4, 0, cz + 4, "minecraft:polished_blackstone");
            fill(cx - 1, 1, cz - 1, cx + 1, 1, cz + 1, "minecraft:dark_oak_slab[type=bottom]");
            set(cx, 2, cz, "minecraft:lantern");
            int wx = cx < 0 ? -1 : 1, wz = cz < 0 ? -1 : 1;   // 壁側
            fill(cx - 3, 1, cz + wz * 3, cx + 3, 1, cz + wz * 3, "minecraft:air");
            sofa(cx - 3, cz + wz * 3, cx + 3, cz + wz * 3, wz < 0 ? "north" : "south");             // 壁側(背もたれは壁)
            sofa(cx + wx * 3, cz - 2, cx + wx * 3, cz + 2, wx < 0 ? "west" : "east");              // 端のソファ
            fill(cx + wx * 3, 1, cz + wz * 3, cx + wx * 3, 1, cz + wz * 3, "minecraft:dark_oak_fence");
            set(cx + wx * 3, 2, cz + wz * 3, "minecraft:lantern");
            sofa(cx - wx * 2, cz + open * 0 - 0, cx - wx * 2, cz + open * 0, wx < 0 ? "east" : "west");
            set(cx - wx * 4, 1, cz + open * 4, "minecraft:potted_fern"); set(cx + wx * 4, 1, cz + open * 4, "minecraft:potted_fern");
            fill(cx - 1, 1, cz + wz * 4, cx + 1, 1, cz + wz * 4, "minecraft:potted_azalea_bush");
        }

        /** バー(東の壁ぎわ): L字でなく真っすぐのカウンターと、背面の酒棚、スツール。 */
        void bar() {
            int bx = 34;
            fill(bx, 1, -10, bx, 1, 10, "minecraft:dark_oak_planks"); fill(bx, 2, -10, bx, 2, 10, "minecraft:dark_oak_slab[type=top]");
            for (int z = -9; z <= 9; z += 2) set(bx, 1, z, "minecraft:barrel[facing=west]");
            for (int z = -9; z <= 9; z += 3) { set(bx - 2, 1, z, "minecraft:dark_oak_fence"); set(bx - 2, 2, z, "minecraft:dark_oak_slab[type=bottom]"); }   // スツール
            fill(bx + 3, 1, -10, bx + 3, 1, 10, "minecraft:dark_oak_planks"); fill(bx + 3, 2, -10, bx + 3, 5, 10, "minecraft:bookshelf");
            for (int z = -9; z <= 9; z += 3) { set(bx + 2, 2, z, "minecraft:brewing_stand"); set(bx + 2, 1, z, "minecraft:dark_oak_planks"); }
            fill(bx + 3, 6, -10, bx + 3, 6, 10, "minecraft:sea_lantern");
            fill(bx - 1, 0, -10, bx + 2, 0, 10, "minecraft:polished_blackstone");
            fill(bx, 3, -10, bx, 3, -10, "minecraft:lantern"); fill(bx, 3, 10, bx, 3, 10, "minecraft:lantern");
        }

        /** 図書のラウンジ(西の壁ぎわ): 壁一面の本棚と、読書席。 */
        void library() {
            int wx = -36;
            fill(wx, 1, -12, wx, 5, 12, "minecraft:bookshelf");
            for (int z = -10; z <= 10; z += 4) { fill(wx, 3, z, wx, 3, z, "minecraft:lantern"); }
            fill(-35, 0, -12, -32, 0, 12, "minecraft:dark_oak_planks");
            for (int z = -10; z <= 10; z += 5) {
                fill(-34, 1, z, -33, 1, z, "minecraft:dark_oak_slab[type=bottom]");
                fill(-34, 1, z - 1, -34, 1, z - 1, "minecraft:dark_oak_stairs[facing=east,half=bottom]");
                fill(-34, 1, z + 1, -34, 1, z + 1, "minecraft:dark_oak_stairs[facing=east,half=bottom]");
                set(-33, 2, z, "minecraft:lantern");
            }
        }

        // ---- 2・3階 カジノ(ラスベガス風: 黒い床に色の象嵌、星空の天井、ネオン、スロット台の列、ディーラー卓)
        void casino(boolean vip) {
            String carpet = vip ? "minecraft:purple_carpet" : "minecraft:red_carpet";
            String neonA = vip ? "minecraft:pearlescent_froglight" : "minecraft:ochre_froglight";      // ネオンの色(VIPは紫、通常は黄)
            String neonB = vip ? "minecraft:verdant_froglight" : "minecraft:pearlescent_froglight";
            String hot = vip ? "minecraft:magenta_concrete" : "minecraft:red_concrete", warm = vip ? "minecraft:purple_concrete" : "minecraft:orange_concrete";
            // 床: 黒の上に、ひし形の象嵌と、エレベーターの塔のまわりの輪
            fill(-(H - 1), 0, -(H - 1), H - 1, 0, H - 1, "minecraft:black_concrete");
            for (int x = -(H - 1); x <= H - 1; x++) for (int z = -(H - 1); z <= H - 1; z++) {
                int d = Math.abs(x) + Math.abs(z);
                if (d % 12 == 0) set(x, 0, z, hot);
                else if (d % 12 == 6 && Math.floorMod(x + z, 2) == 0) set(x, 0, z, warm);
            }
            fill(-(h + 4), 0, -(h + 4), h + 4, 0, h + 4, "minecraft:black_concrete");
            for (int r = h + 2; r <= h + 3; r++) {
                fill(-r, 0, -r, r, 0, -r, neonA); fill(-r, 0, r, r, 0, r, neonA); fill(-r, 0, -r, -r, 0, r, neonA); fill(r, 0, -r, r, 0, r, neonA);
            }
            // 天井: 黒に星(エレベーターの塔のまわりだけ)
            for (int x = -(H - 1); x <= H - 1; x++) for (int z = -(H - 1); z <= H - 1; z++) {
                if (Math.abs(x) <= h && Math.abs(z) <= h) continue;
                set(x, FH - 1, z, Math.floorMod(x * 7 + z * 13, 11) == 0 ? "minecraft:sea_lantern" : "minecraft:black_concrete");
            }
            // 壁ぎわのネオン(壁の黒い羽目板と光の帯)
            for (int zz : new int[]{-(H - 1), H - 1}) { fill(-(H - 1), 1, zz, H - 1, 6, zz, "minecraft:black_concrete"); fill(-(H - 1), 6, zz, H - 1, 6, zz, neonA); fill(-(H - 1), 1, zz, H - 1, 1, zz, hot); }
            fill(-1, 1, -(H - 3), 1, 1, -(h + 1), carpet);     // 絨毯の道
            fill(-2, 1, H - 3, 2, 1, h + 1, carpet);            // 南の道
            // 道のアーチ(ネオン)
            for (int zz : new int[]{-20, 20}) {
                fill(-4, 1, zz, -4, 5, zz, "minecraft:black_concrete"); fill(4, 1, zz, 4, 5, zz, "minecraft:black_concrete");
                fill(-4, 6, zz, 4, 6, zz, "minecraft:black_concrete"); fill(-3, 6, zz, 3, 6, zz, neonA);
                set(-4, 3, zz, neonB); set(4, 3, zz, neonB); set(0, 5, zz, "minecraft:shroomlight");
            }
            // ネオンの柱(塔のまわりの四隅)
            for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
                int x = sx * 19, z = sz * 19;
                fill(x, 1, z, x, 6, z, "minecraft:black_concrete");
                for (int dy : new int[]{2, 4, 6}) fill(x - 1, dy, z, x + 1, dy, z, neonA);
                for (int dy : new int[]{2, 4, 6}) fill(x, dy, z - 1, x, dy, z + 1, neonA);
            }
            // カウンター(チップ交換所・景品交換所): 黒い台に光の帯の看板
            for (int sx = -1; sx <= 1; sx += 2) {
                int cx = sx * 20; boolean chip = sx < 0;
                fill(cx, 1, -2, cx, 1, 2, chip ? warm : "minecraft:cyan_concrete"); fill(cx, 2, -2, cx, 2, 2, "minecraft:smooth_quartz_slab");
                fill(cx + sx * 1, 1, -3, cx + sx * 1, 4, -3, "minecraft:black_concrete"); fill(cx + sx * 1, 1, 3, cx + sx * 1, 4, 3, "minecraft:black_concrete");
                fill(cx + sx, 4, -3, cx + sx, 4, 3, neonA);
                fill(cx, 5, -3, cx, 5, 3, "minecraft:black_concrete"); fill(cx, 5, -2, cx, 5, 2, neonB);
                fill(cx, 6, -3, cx, 6, 3, "minecraft:sea_lantern");
            }
            for (int z = -2; z <= 2; z++) pointL(-20, 1, z, "desk:cashier:" + n);
            npc("babel:cashier:" + n, "EXCHANGER", vip ? "VIPチップ交換" : "チップ交換所", -22, 0, 270);
            for (int z = -2; z <= 2; z++) pointL(20, 1, z, "desk:prize:" + n);
            npc("babel:prize:" + n, "CLERK", vip ? "VIP景品交換" : "景品交換所", 22, 0, 90);
            // スロット
            int slots = vip ? 12 : 24, id = 1;
            for (int i = 0; i < 12 && id <= slots; i++) slot(-33 + 6 * i, -37, id++, vip);
            for (int i = 0; i < 12 && id <= slots; i++) slot(-33 + 6 * i, 37, id++, vip);
            // ブラックジャック
            int[][] bj = {{-26, -22}, {26, -22}, {-26, 22}, {26, 22}, {0, -24}};
            int nbj = vip ? 3 : 5;
            int[] pick = vip ? new int[]{0, 1, 4} : new int[]{0, 1, 2, 3, 4};
            for (int i = 0; i < nbj; i++) {
                int tx = bj[pick[i]][0], tz = bj[pick[i]][1];
                fill(tx - 2, 1, tz, tx + 2, 1, tz, vip ? "minecraft:black_concrete" : "minecraft:green_concrete");
                fill(tx - 2, 2, tz, tx + 2, 2, tz, vip ? "minecraft:purple_carpet" : "minecraft:green_carpet");
                fill(tx - 3, 1, tz, tx - 3, 1, tz, "minecraft:dark_oak_planks"); fill(tx + 3, 1, tz, tx + 3, 1, tz, "minecraft:dark_oak_planks");   // 卓の縁
                for (int x = tx - 2; x <= tx + 2; x++) pointL(x, 1, tz, "bj:" + n + ":" + (i + 1));
                for (int x = tx - 2; x <= tx + 2; x += 2) { set(x, 1, tz + 2, "minecraft:dark_oak_fence"); set(x, 2, tz + 2, "minecraft:red_carpet"); }   // スツール
                fill(tx - 3, 6, tz - 1, tx + 3, 6, tz + 1, "minecraft:black_concrete"); fill(tx - 2, 6, tz, tx + 2, 6, tz, neonA);   // 卓の上の天蓋と灯り
                set(tx - 2, 5, tz, "minecraft:lantern[hanging=true]"); set(tx + 2, 5, tz, "minecraft:lantern[hanging=true]");
                npc("babel:bj:" + n + ":" + (i + 1), "ATTENDANT", "ディーラー", tx, tz - 2, 0);
            }
            // ルーレット
            int[][] rl = vip ? new int[][]{{-14, -29}, {14, -29}} : new int[][]{{-14, -29}, {14, -29}, {0, 33}};
            for (int i = 0; i < rl.length; i++) {
                int tx = rl[i][0], tz = rl[i][1];
                for (int x = tx - 1; x <= tx + 1; x++) for (int z = tz - 1; z <= tz + 1; z++) set(x, 1, z, Math.floorMod(x + z, 2) == 0 ? "minecraft:red_concrete" : "minecraft:black_concrete");
                set(tx, 1, tz, "minecraft:green_concrete");
                setL(tx, 2, tz, "minecraft:red_carpet");
                for (int x = tx - 1; x <= tx + 1; x++) for (int z = tz - 1; z <= tz + 1; z++) pointL(x, 1, z, "rl:" + n + ":" + (i + 1));
                for (int dx : new int[]{-2, 2}) for (int dz : new int[]{-2, 2}) { set(tx + dx, 1, tz + dz, "minecraft:dark_oak_fence"); set(tx + dx, 2, tz + dz, "minecraft:lantern"); }
                fill(tx - 1, 6, tz - 1, tx + 1, 6, tz + 1, "minecraft:black_concrete"); set(tx, 6, tz, neonA); set(tx, 5, tz, "minecraft:lantern[hanging=true]");
                npc("babel:rl:" + n + ":" + (i + 1), "ATTENDANT", "ルーレットのディーラー", tx, tz - 3, 0);
            }
        }

        /** スロット台(幅1・高さ2の専用ブロック): 上段にリール窓と台番号の看板、下段にボタンとレバー。壁を背にして、中央側(通路)を向く。
         *  両脇は黒い仕切り。点(右クリック)は下段・上段の2マス。見た目はモデルで描く(keiba:slot_machine)。 */
        void slot(int x, int z, int id, boolean vip) {
            int wz = z < 0 ? -1 : 1, d = -wz;
            String face = d > 0 ? "south" : "north", v = vip ? "true" : "false";
            fill(x - 1, 1, Math.min(z, z + d), x + 1, 6, Math.max(z, z + d), "minecraft:air");                   // 前の作りのなごりを消す
            fill(x - 1, 1, z, x - 1, 3, z, "minecraft:black_concrete"); fill(x + 1, 1, z, x + 1, 3, z, "minecraft:black_concrete");   // 仕切り
            set(x, 1, z, "keiba:slot_machine[facing=" + face + ",half=lower,num=" + id + ",vip=" + v + "]");
            set(x, 2, z, "keiba:slot_machine[facing=" + face + ",half=upper,num=" + id + ",vip=" + v + "]");
            set(x, 1, z + d, "minecraft:red_carpet");                              // 立つ位置の敷物
            pointL(x, 1, z, "slot:" + n + ":" + id); pointL(x, 2, z, "slot:" + n + ":" + id);
        }

        // ---- 4階 サポート(クラフト・金床・エンチャント・醸造など)
        void support() {
            String[] st = {"minecraft:crafting_table", "minecraft:anvil[facing=east]", "minecraft:grindstone[face=floor,facing=north]", "minecraft:smithing_table", "minecraft:loom[facing=south]",
                    "minecraft:stonecutter[facing=south]", "minecraft:cartography_table", "minecraft:fletching_table", "minecraft:furnace[facing=south]", "minecraft:blast_furnace[facing=south]",
                    "minecraft:smoker[facing=south]", "minecraft:brewing_stand", "minecraft:composter"};
            int x = -24;
            for (String b : st) { fill(x, 1, -22, x, 1, -22, "minecraft:smooth_stone"); set(x, 2, -22, b); x += 4; }
            for (int sx = -1; sx <= 1; sx += 2) enchant(sx * 22, 20);
            enchant(0, 24);
            for (int bx = -24; bx <= 24; bx += 8) { set(bx, 1, 28, "minecraft:cauldron"); }
            npc("babel:support", "ATTENDANT", "サポート係", 0, -15, 180);
        }

        void enchant(int cx, int cz) {
            fill(cx - 2, 1, cz - 2, cx + 2, 1, cz + 2, "minecraft:smooth_quartz");
            set(cx, 2, cz, "minecraft:enchanting_table");
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != 2) continue;
                if (dx == 0 && dz == 2) continue;      // 入口
                set(cx + dx, 2, cz + dz, "minecraft:bookshelf"); set(cx + dx, 3, cz + dz, "minecraft:bookshelf");
            }
        }

        // ---- 5階 釣り堀
        void fishing() {
            int b = base(n), w = H - 1;
            fill(-w, 1, -w, w, b, w, "minecraft:water");
            // 足場(柱): 水面と同じ高さまで積む
            String pl = "minecraft:oak_planks";
            fill(-w, 1, -(h + 3), w, b, -(h + 1), pl); fill(-w, 1, h + 1, w, b, h + 3, pl);          // 東西にのびる通路
            fill(-(h + 3), 1, -w, -(h + 1), b, w, pl); fill(h + 1, 1, -w, h + 3, b, w, pl);          // 南北にのびる通路
            fill(-w, 1, -w, w, b, -w + 2, pl); fill(-w, 1, w - 2, w, b, w, pl);                      // 外周
            fill(-w, 1, -w, -w + 2, b, w, pl); fill(w - 2, 1, -w, w, b, w, pl);
            fill(-(h + 1), 1, -(h + 1), h + 1, b, h + 1, pl);                                         // 塔のまわり
            // 通路の端の柵と灯り
            npc("babel:fishing", "ATTENDANT", "釣り堀の係", 0, -(h + 3), 180);
        }

        // ---- 6〜20階 貸し倉庫・マンション
        void rooms() {
            boolean st = zone.equals("storage");
            if (st) {
                for (int s2 = -1; s2 <= 1; s2 += 2) for (int s3 = -1; s3 <= 1; s3 += 2) fill(s2 > 0 ? 18 : -27, 1, s3 > 0 ? 18 : -27, s2 > 0 ? 27 : -18, FH - 1, s3 > 0 ? 27 : -18, "minecraft:stone_bricks");
                fill(-17, 1, -18, 17, FH - 1, -18, wall()); fill(-17, 1, 18, 17, FH - 1, 18, wall());
                fill(-18, 1, -17, -18, FH - 1, 17, wall()); fill(18, 1, -17, 18, FH - 1, 17, wall());
                for (int c : new int[]{-9, 0, 9}) {
                    fill(c, 1, -27, c, FH - 1, -19, wall()); fill(c, 1, 19, c, FH - 1, 27, wall());
                    fill(-27, 1, c, -19, FH - 1, c, wall()); fill(19, 1, c, 27, FH - 1, c, wall());
                }
                fill(-17, 0, -17, 17, 0, 17, "minecraft:polished_andesite");
            } else {
                int t = tier(n), L = mansionOuter(t), R = mansionInner(t), xo = L - 1, m = mansionMid(t), zz = R - 2;
                fill(-(xo + 1), 1, -(R - 1), xo + 1, FH - 1, -(R - 1), wall()); fill(-(xo + 1), 1, R - 1, xo + 1, FH - 1, R - 1, wall());
                fill(-(R - 1), 1, -zz, -(R - 1), FH - 1, zz, wall()); fill(R - 1, 1, -zz, R - 1, FH - 1, zz, wall());
                for (int sx = -1; sx <= 1; sx += 2) { fill(sx * (m + 1), 1, -L, sx * (m + 1), FH - 1, -R, wall()); fill(sx * (m + 1), 1, R, sx * (m + 1), FH - 1, L, wall()); fill(sx * (xo + 1), 1, -L, sx * (xo + 1), FH - 1, -R, wall()); fill(sx * (xo + 1), 1, R, sx * (xo + 1), FH - 1, L, wall()); }
                fill(R, 1, 0, L, FH - 1, 0, wall()); fill(-L, 1, 0, -R, FH - 1, 0, wall());
                fill(-(R - 2), 0, -(R - 2), R - 2, 0, R - 2, "minecraft:smooth_quartz");
            }
            // 住人の案内係
            npc("babel:concierge:" + n, "CLERK", st ? "倉庫の管理人" : "コンシェルジュ", 1, -(h + 1), 180);
            for (Room r : BabelPlan.rooms(n)) {
                door(r);
                if (!st) window(r);
                clear(r);
                furnish(r);
            }
        }

        void door(Room r) {
            String d = opposite(dir(r.yawIn));
            String wood = st() ? "minecraft:spruce_door" : new String[]{"minecraft:oak_door", "minecraft:birch_door", "minecraft:dark_oak_door", "minecraft:crimson_door"}[tier(n)];
            fill(r.doorX, 1, r.doorZ, r.doorX, 2, r.doorZ, "minecraft:air");
            set(r.doorX, 1, r.doorZ, wood + "[facing=" + d + ",half=lower,hinge=left,open=false]");
            set(r.doorX, 2, r.doorZ, wood + "[facing=" + d + ",half=upper,hinge=left,open=false]");
            // ドアの上の部屋番号がわりの灯り
            set(r.doorX, 3, r.doorZ, "minecraft:sea_lantern");
        }

        boolean st() { return zone.equals("storage"); }

        void window(Room r) {
            // 外壁側に大きな窓(マンションのみ)
            int cx = (r.x0 + r.x1) / 2, cz = (r.z0 + r.z1) / 2;
            switch (r.side) {
                case 'N': fill(cx - 1, 2, -H, cx + 1, 5, -H, "minecraft:glass"); break;
                case 'S': fill(cx - 1, 2, H, cx + 1, 5, H, "minecraft:glass"); break;
                case 'W': fill(-H, 2, cz - 1, -H, 5, cz + 1, "minecraft:glass"); break;
                default: fill(H, 2, cz - 1, H, 5, cz + 1, "minecraft:glass");
            }
        }

        void clear(Room r) { fill(r.x0, 1, r.z0, r.x1, FH - 1, r.z1, "minecraft:air"); }

        /** 部屋の中の家具(初期状態)。 */
        void furnish(Room r) {
            int t = tier(n);
            boolean store = st();
            String fl = store ? "minecraft:spruce_planks" : new String[]{"minecraft:oak_planks", "minecraft:birch_planks", "minecraft:dark_oak_planks", "minecraft:polished_blackstone"}[t];
            fill(r.x0, 0, r.z0, r.x1, 0, r.z1, fl);
            int cx = (r.x0 + r.x1) / 2, cz = (r.z0 + r.z1) / 2;
            set(cx, FH - 1, cz, "minecraft:lantern[hanging=true]");
            String towardDoor = opposite(dir(r.yawIn));
            // 奥の壁ぞい(ドアの反対側)の座標を返すための補助
            int[] back = backCells(r);
            if (store) {
                for (int i = 0; i < back.length; i += 2) {
                    String b = (i / 2) % 2 == 0 ? "minecraft:barrel[facing=up]" : "minecraft:chest[facing=" + towardDoor + "]";
                    set(back[i], 1, back[i + 1], b);
                }
            } else {
                furnishMansion(r, t, cx, cz, towardDoor);
            }
        }

        // ---- マンションの間取り(グレードごと): スタンダード=1K、デラックス=1LDK、グランド=2LDK、ロイヤル=3LDK
        int[] P(Room r, int d, int l) {
            switch (r.side) {
                case 'N': return new int[]{r.x0 + l, r.z1 - d};
                case 'S': return new int[]{r.x0 + l, r.z0 + d};
                case 'W': return new int[]{r.x1 - d, r.z0 + l};
                default: return new int[]{r.x0 + d, r.z0 + l};
            }
        }
        int depthOf(Room r) { return (r.side == 'N' || r.side == 'S') ? r.z1 - r.z0 + 1 : r.x1 - r.x0 + 1; }
        int widthOf(Room r) { return (r.side == 'N' || r.side == 'S') ? r.x1 - r.x0 + 1 : r.z1 - r.z0 + 1; }
        void putP(Room r, int d, int l, int dy, String b) { int[] q = P(r, d, l); set(q[0], dy, q[1], b); }
        void wallP(Room r, int d0, int l0, int d1, int l1, String b) {   // (d0,l0)〜(d1,l1) の壁(高さ1〜3)。軸に平行な線
            for (int d = Math.min(d0, d1); d <= Math.max(d0, d1); d++) for (int l = Math.min(l0, l1); l <= Math.max(l0, l1); l++)
                for (int y = 1; y <= 3; y++) putP(r, d, l, y, b);
        }
        void gapP(Room r, int d, int l, int w, boolean alongLat) {   // 壁に出入口(幅w、高さ2)をあける
            for (int k = 0; k < w; k++) for (int y = 1; y <= 2; y++) { if (alongLat) putP(r, d, l + k, y, "minecraft:air"); else putP(r, d + k, l, y, "minecraft:air"); }
        }
        void bedP(Room r, int d, int l, String bed) {   // d が足、d+1 が頭(奥向き)
            String f = dir(((r.yawIn % 360) + 360) % 360);
            putP(r, d, l, 1, bed + "[facing=" + f + ",part=foot]"); putP(r, d + 1, l, 1, bed + "[facing=" + f + ",part=head]");
        }

        boolean resetting = false;
        void furnishMansion(Room r, int t, int cx, int cz, String towardDoor) {
            int D = depthOf(r), W = widthOf(r);
            String[] carpet = {"minecraft:white_carpet", "minecraft:light_blue_carpet", "minecraft:purple_carpet", "minecraft:red_carpet"};
            String[] wallB = {"minecraft:white_concrete", "minecraft:smooth_quartz", "minecraft:polished_diorite", "minecraft:quartz_bricks"};
            String[] bedC = {"minecraft:red_bed", "minecraft:light_blue_bed", "minecraft:purple_bed", "minecraft:blue_bed"};
            String pw = wallB[t];
            fill(r.x0 + 1, 1, r.z0 + 1, r.x1 - 1, 1, r.z1 - 1, carpet[t]);
            // 明かり: グレードが上がるほど増える(光源ブロックで、天井の下を明るく)
            for (int d = 1; d < D; d += 3) for (int l = 1; l < W; l += 4) putP(r, d, l, FH - 2, "minecraft:light[level=15]");
            for (int l = 2; l < W - 1; l += 4) putP(r, 2, l, FH - 1, t >= 2 ? "minecraft:sea_lantern" : "minecraft:lantern[hanging=true]");
            int rd = D - 3;   // 寝室エリアの手前の壁(奥から3列分が寝室)
            if (!resetting) terrace(r, t, D, W);   // バルコニーは部屋の外。初期化(resetRoom)では触らない
            // ---- キッチン(ドアの左手前): 全グレード
            putP(r, 0, 0, 1, "minecraft:smoker[facing=" + towardDoor + "]"); putP(r, 1, 0, 1, "minecraft:furnace[facing=" + towardDoor + "]");
            putP(r, 2, 0, 1, "minecraft:cauldron"); putP(r, 3, 0, 1, "minecraft:crafting_table");
            putP(r, 0, 1, 1, "minecraft:barrel[facing=up]");
            // ---- ダイニング(テーブル: フェンス+感圧板)
            int ld = (r.side == 'N' || r.side == 'S') ? r.doorX - r.x0 : r.doorZ - r.z0;   // ドアの横位置。テーブルはその正面を避ける
            int[] tl = ld >= W / 2 ? new int[]{2, 4} : new int[]{W - 6, W - 4};
            for (int l : tl) { putP(r, 2, l, 1, "minecraft:oak_fence"); putP(r, 2, l, 2, "minecraft:oak_pressure_plate"); }
            if (t == 0) {
                // 1K: ワンルーム。奥にベッド、壁ぎわに道具
                bedP(r, D - 2, 1, bedC[0]);
                putP(r, D - 1, W - 2, 1, "minecraft:chest[facing=" + towardDoor + "]"); putP(r, D - 1, W - 3, 1, "minecraft:bookshelf");
                putP(r, D - 2, W - 1, 1, "minecraft:enchanting_table");
                return;
            }
            // ---- 寝室エリアとの間仕切り(1LDK以上)
            wallP(r, rd, 0, rd, W - 1, pw);
            for (int l = 0; l < W; l += 3) putP(r, rd, l, 2, "minecraft:glass_pane");   // ところどころ窓がわりのガラス
            gapP(r, rd, terraceDoorCol(r, t), 1, true);   // バルコニーの扉へ通じる通路(ベッドにふさがれないように)
            // リビング: ソファ(階段)・本棚・テレビ代わりの暗いブロック
            String face = towardDoor;
            putP(r, 1, W - 3, 1, "minecraft:quartz_stairs[facing=" + face + "]"); putP(r, 1, W - 2, 1, "minecraft:quartz_stairs[facing=" + face + "]"); putP(r, 1, W - 1, 1, "minecraft:quartz_stairs[facing=" + face + "]");
            putP(r, rd - 1, W - 1, 1, "minecraft:bookshelf"); putP(r, rd - 1, W - 1, 2, "minecraft:bookshelf"); putP(r, rd - 1, W - 2, 1, "minecraft:bookshelf"); putP(r, rd - 1, W - 2, 2, "minecraft:bookshelf");
            putP(r, rd - 1, 0, 1, "minecraft:enchanting_table"); putP(r, rd - 1, 1, 1, "minecraft:anvil[facing=east]");
            putP(r, 3, W - 1, 1, "minecraft:chest[facing=" + towardDoor + "]");
            if (t == 1) {
                gapP(r, rd, W / 2, 2, true);
                bedP(r, rd + 1, W / 2, bedC[1]); bedP(r, rd + 1, W / 2 + 1, bedC[1]);
                putP(r, D - 1, 0, 1, "minecraft:chest[facing=" + towardDoor + "]"); putP(r, D - 1, W - 1, 1, "minecraft:brewing_stand");
                return;
            }
            // ---- 寝室を2つ(2LDK)・3つ(3LDK)に分ける
            int rooms = t == 2 ? 2 : 3;
            for (int k = 1; k < rooms; k++) wallP(r, rd + 1, W * k / rooms, D - 1, W * k / rooms, pw);
            for (int k = 0; k < rooms; k++) {
                int l0 = W * k / rooms, l1 = W * (k + 1) / rooms - 1, mid = (l0 + l1) / 2;
                gapP(r, rd, mid, 1, true);
                bedP(r, rd + 1, mid, bedC[t]);
                putP(r, D - 1, l0, 1, "minecraft:chest[facing=" + towardDoor + "]");
                if (l1 > l0 + 1) putP(r, D - 1, l1, 1, t == 3 ? "minecraft:enchanting_table" : "minecraft:bookshelf");
            }
            if (t == 3) {   // ロイヤル: 豪華な内装(石英の柱・金のブロックの飾り・シャンデリア・ビーコンがわりの海のランタン)
                for (int l : new int[]{2, W - 3}) for (int y = 1; y <= 3; y++) putP(r, 4 - 1, l, y, "minecraft:quartz_pillar");
                putP(r, 0, W - 1, 1, "minecraft:yellow_concrete"); putP(r, 0, W - 1, 2, "minecraft:lantern");
                putP(r, 2, W / 2, FH - 2, "minecraft:chain"); putP(r, 2, W / 2, FH - 1, "minecraft:sea_lantern");
                for (int l = 1; l < W - 1; l += 2) putP(r, 1, l, 1, "minecraft:red_carpet");
            }
        }

        /**
         * バルコニー(部屋の外): 外壁の外側に、部屋ごとのバルコニーをつくり、外壁の扉でつなぐ。
         * 両脇は石レンガの壁で仕切られ(お隣と行き来できない)、先のほうは手すりで落ちないようにしてある。空は開いている。
         * グレードが上がるほど、奥行きが深く・植木鉢・ベンチ・テーブル・灯りが増え、ロイヤルには小さな露天風呂(浅い水)がつく。
         */
        void terrace(Room r, int t, int D, int W) {
            int AD = TERRACE_DEPTH[t], dA = D + 1, dB = D + AD, lc = terraceDoorCol(r, t);
            String face = opposite(dir(r.yawIn)), door = "minecraft:spruce_door";
            String[] floorB = {"minecraft:spruce_planks", "minecraft:smooth_stone", "minecraft:polished_andesite", "minecraft:smooth_quartz"};
            String fl = floorB[t];
            putP(r, D, lc, 0, "minecraft:stone_bricks");   // 扉の足もとの床
            for (int y = 1; y <= 2; y++) putP(r, D, lc, y, "minecraft:air");
            putP(r, D, lc, 1, door + "[facing=" + face + ",half=lower,hinge=left,open=false]");
            putP(r, D, lc, 2, door + "[facing=" + face + ",half=upper,hinge=left,open=false]");
            putP(r, D, lc, 3, "minecraft:sea_lantern");
            // 床と、お隣との仕切り・手すり
            for (int d = dA; d <= dB; d++) for (int l = 0; l < W; l++) putP(r, d, l, 0, fl);
            for (int d = dA; d <= dB + 1; d++) for (int l : new int[]{-1, W}) {
                putP(r, d, l, 0, "minecraft:stone_bricks"); putP(r, d, l, 1, "minecraft:stone_brick_wall"); putP(r, d, l, 2, "minecraft:stone_brick_wall");
                if ((d - dA) % 3 == 0) putP(r, d, l, 3, "minecraft:lantern");
            }
            for (int l = 0; l < W; l++) {   // 手すり(石の土台+ガラス窓つき)
                putP(r, dB + 1, l, 0, "minecraft:stone_bricks"); putP(r, dB + 1, l, 1, "minecraft:stone_brick_wall");
                putP(r, dB + 1, l, 2, l % 4 == 2 ? "minecraft:stone_brick_wall" : "minecraft:glass_pane");
            }
            for (int l = 2; l < W; l += 4) putP(r, dB + 1, l, 3, "minecraft:lantern");
            // 植木鉢(手すりぞい・両端): 扉の正面の通り道(lc±1)はあけておく
            String[] pots = {"minecraft:potted_fern", "minecraft:potted_azalea_bush", "minecraft:potted_red_tulip", "minecraft:potted_oxeye_daisy"};
            int potEvery = new int[]{6, 4, 3, 2}[t];
            for (int l = 1; l < W - 1; l += potEvery) { if (Math.abs(l - lc) <= 1) continue; putP(r, dB, l, 1, pots[(l / potEvery + t) % pots.length]); }
            // ベンチ(階段): 手すりの手前・扉の正面を避けて
            if (t >= 1) for (int l = 2; l < W - 2; l += 5) { if (Math.abs(l - lc) <= 2) continue; putP(r, dB - 1, l, 1, "minecraft:spruce_stairs[facing=south,half=bottom]"); putP(r, dB - 1, l + 1, 1, "minecraft:spruce_stairs[facing=south,half=bottom]"); }
            // テーブル(フェンス+感圧板)とランタン
            int tcount = new int[]{0, 1, 2, 3}[t];
            for (int k = 0; k < tcount; k++) {
                int l = Math.max(2, Math.min(W - 3, (W * (2 * k + 1)) / (2 * tcount)));
                if (Math.abs(l - lc) <= 1) l = l + 3 <= W - 3 ? l + 3 : l - 3;
                putP(r, dA + 1, l, 1, "minecraft:spruce_fence"); putP(r, dA + 1, l, 2, "minecraft:spruce_pressure_plate");
            }
            // 柱の灯り(グレード2〜): フェンス+ランタンの灯台
            if (t >= 2) for (int l = 1; l < W; l += 6) { if (Math.abs(l - lc) <= 1) continue; putP(r, dA, l, 1, "minecraft:spruce_fence"); putP(r, dA, l, 2, "minecraft:spruce_fence"); putP(r, dA, l, 3, "minecraft:lantern"); }
            // ロイヤル: 小さな露天風呂(深さ1の水を、石英のふちで囲む)を、扉から遠い端に
            if (t >= 3) {
                int l0 = 1, l1 = 4;
                if (lc <= 6) { l0 = W - 5; l1 = W - 2; }
                for (int d = dB - 3; d <= dB; d++) for (int l = l0 - 1; l <= l1 + 1; l++) {
                    boolean rim = d == dB - 3 || l == l0 - 1 || l == l1 + 1;
                    putP(r, d, l, 1, rim ? "minecraft:smooth_quartz" : "minecraft:water");
                    putP(r, d, l, 2, "minecraft:air");
                }
            }
            // 明かり(見えない光源を、バルコニーの上のほうに)
            for (int d = dA + 1; d <= dB; d += 4) for (int l = 1; l < W; l += 5) putP(r, d, l, 6, "minecraft:light[level=15]");
        }

        /** 奥の壁ぞいに並べるマス(x,z の組を並べた配列)。ドアの反対側の壁の1列めを、ドアの正面を避けて。 */
        int[] backCells(Room r) {
            List<Integer> l = new ArrayList<>();
            switch (r.side) {
                case 'N': for (int x = r.x0 + 1; x <= r.x1 - 1; x += 2) { l.add(x); l.add(r.z0); } break;
                case 'S': for (int x = r.x0 + 1; x <= r.x1 - 1; x += 2) { l.add(x); l.add(r.z1); } break;
                case 'W': for (int z = r.z0 + 1; z <= r.z1 - 1; z += 2) { l.add(r.x0); l.add(z); } break;
                default: for (int z = r.z0 + 1; z <= r.z1 - 1; z += 2) { l.add(r.x1); l.add(z); }
            }
            int[] a = new int[l.size()];
            for (int i = 0; i < a.length; i++) a[i] = l.get(i);
            return a;
        }

        void bed(Room r, String bed) {
            // 奥の壁の隅に、壁に頭を向けて置く(足から頭への向き = 奥)
            switch (r.side) {
                case 'N': fillBed(r.x0, r.z0 + 1, bed, "north", 0, -1); break;
                case 'S': fillBed(r.x0, r.z1 - 1, bed, "south", 0, 1); break;
                case 'W': fillBed(r.x0 + 1, r.z0, bed, "west", -1, 0); break;
                default: fillBed(r.x1 - 1, r.z0, bed, "east", 1, 0);
            }
        }

        /** (x,z)が足、(x+dx,z+dz)が頭。facing は足から頭への向き。 */
        void fillBed(int x, int z, String bed, String facing, int dx, int dz) {
            set(x, 1, z, bed + "[facing=" + facing + ",part=foot]");
            set(x + dx, 1, z + dz, bed + "[facing=" + facing + ",part=head]");
        }

        // ---- 21階 王冠の庭
        void crown() {
            fill(-(H - 1), 0, -(H - 1), H - 1, 0, H - 1, "minecraft:grass_block");
            for (int x = -(H - 1); x <= H - 1; x++) for (int z = -(H - 1); z <= H - 1; z++) {
                if (Math.abs(x) <= h + 1 && Math.abs(z) <= h + 1) continue;
                int hsh = Math.floorMod(x * 31 + z * 17, 11);
                if (hsh == 0) set(x, 1, z, "minecraft:poppy"); else if (hsh == 3) set(x, 1, z, "minecraft:dandelion"); else if (hsh == 6) set(x, 1, z, "minecraft:azure_bluet");
            }
            fill(-1, 0, -(H - 1), 1, 0, -(h + 1), "minecraft:stone_bricks");        // 小道
            for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) tree(sx * 11, sz * 11);
            npc("babel:crown", "ATTENDANT", "王冠の庭の係", 0, -(h + 4), 180);
        }

        void tree(int x, int z) {
            fill(x, 1, z, x, 4, z, "minecraft:oak_log");
            fill(x - 2, 4, z - 2, x + 2, 5, z + 2, "minecraft:oak_leaves[persistent=true]");
            fill(x - 1, 6, z - 1, x + 1, 6, z + 1, "minecraft:oak_leaves[persistent=true]");
            set(x, 4, z, "minecraft:oak_log");
        }
    }

    /** 部屋の中を空にして、初期の家具を置き直す(部屋の手放し・初期化のとき)。 */
    public void resetRoom(Room r, Sink s) {
        F f = new F(this, r.floor, s);
        f.resetting = true;
        f.clear(r);
        f.furnish(r);
    }
}
