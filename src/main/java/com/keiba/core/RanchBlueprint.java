package com.keiba.core;

import java.util.*;

/**
 * 牧場の設計図(Minecraft に依存しない)。レベル 1〜5 で敷地・家・厩舎・放牧場・庭が大きく豪華になる。
 *
 * 座標は牧場の中心を (0,0)、地面(芝の面)を y=0 とする。+x=東、+z=南(正面)、北=-z。門は南の辺(z=+depth/2)の中央。
 * 配置: 北側の帯に「家(西)」と「厩舎(東)」、その南に「放牧場(柵で囲った小さな庭)」と「調教コース(Lv4〜)」、
 * 一番南が広い「放牧地」。門から北へ石畳の道が通り、家の玄関と厩舎の入口へ分かれる。
 * 各セルは素材キー(m)と任意のパラメータ(p: 向き N/E/S/W や色番号)。後ろに書いたセルが同じ座標のセルを上書きする。
 * 実際のブロックへの対応(パレット)と向きの回転は Minecraft 側(RanchBuilder)が行う。
 *
 * 向きの約束: 階段の p は「のぼっていく向き(背の高い側)」、ベッドの p は「足→頭の向き」、
 * チェスト・かまど・ドアの p は「正面が向く向き」、はしごの p は「壁から離れる向き」。
 */
public final class RanchBlueprint {
    private RanchBlueprint() {}

    public static final int MAX_LEVEL = 5;
    /** 牧場のレベルごとの厩房(馬房)数・放牧場数。添字はレベル。 */
    public static final int[] STALLS = {0, 4, 6, 8, 12, 16};
    public static final int[] PADDOCKS = {0, 1, 1, 2, 2, 3};
    /** そのレベルに上げる費用(G)は costTo(管理画面で変更可)。 */
    
    public static final String[] NAMES = {"", "小さな牧場", "牧場", "立派な牧場", "大牧場", "名門の大牧場"};

    public static int clamp(int lv) { return Math.max(1, Math.min(MAX_LEVEL, lv)); }
    public static int width(int lv) { return 35 + 8 * (clamp(lv) - 1); }
    public static int depth(int lv) { return 39 + 6 * (clamp(lv) - 1); }
    public static int houseW(int lv) { return new int[]{0, 7, 9, 11, 13, 15}[clamp(lv)]; }
    public static int houseD(int lv) { return new int[]{0, 7, 7, 9, 9, 11}[clamp(lv)]; }
    public static long costTo(int lv) { return lv < 1 || lv > MAX_LEVEL ? -1 : lv < 2 ? 0 : TradeSettings.l("site.upgrade" + lv); }

    public static final class Cell {
        public final int x, y, z; public final String m, p;
        Cell(int x, int y, int z, String m, String p) { this.x = x; this.y = y; this.z = z; this.m = m; this.p = p; }
    }

    public static final class Plan {
        public final int level, minX, maxX, minZ, maxZ;
        public int height;
        public final List<Cell> cells = new ArrayList<>();
        public final Map<String, List<int[]>> spots = new LinkedHashMap<>();

        Plan(int level, int minX, int maxX, int minZ, int maxZ) { this.level = level; this.minX = minX; this.maxX = maxX; this.minZ = minZ; this.maxZ = maxZ; }

        void put(int x, int y, int z, String m) { put(x, y, z, m, ""); }
        void put(int x, int y, int z, String m, String p) { cells.add(new Cell(x, y, z, m, p)); if (y > height) height = y; }
        void fill(int x0, int y0, int z0, int x1, int y1, int z1, String m) {
            for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) put(x, y, z, m);
        }
        void spot(String k, int x, int y, int z) { spots.computeIfAbsent(k, kk -> new ArrayList<>()).add(new int[]{x, y, z}); }
        public List<int[]> spots(String k) { List<int[]> l = spots.get(k); return l == null ? Collections.emptyList() : l; }
        public int[] spot1(String k) { List<int[]> l = spots.get(k); return l == null || l.isEmpty() ? null : l.get(0); }
        public int stalls() { return spots("stall").size(); }
        public int paddocks() { return spots("paddock_area").size(); }
    }

    // ------------------------------------------------------------------ 設計図の作成

    public static Plan build(int level) {
        int lv = clamp(level);
        int W = width(lv), D = depth(lv), hx = W / 2, hz = D / 2;
        Plan p = new Plan(lv, -hx, hx, -hz, hz);
        Random rnd = new Random(7000L + lv);

        // --- 外周の柵と門
        for (int x = -hx; x <= hx; x++) { p.put(x, 1, -hz, "fence"); if (Math.abs(x) > 1) p.put(x, 1, hz, "fence"); }
        for (int z = -hz + 1; z < hz; z++) { p.put(-hx, 1, z, "fence"); p.put(hx, 1, z, "fence"); }
        for (int x = -1; x <= 1; x++) p.put(x, 1, hz, "fence_gate", "S");     // 門(馬は開けられないので、馬は敷地から出ない)
        for (int sx : new int[]{-2, 2}) {
            for (int y = 1; y <= 3; y++) p.put(sx, y, hz, "pillar");
            p.put(sx, 4, hz, lv >= 5 ? "gold" : (lv >= 2 ? "lamp" : "lantern"));
        }
        if (lv >= 3) for (int x = -1; x <= 1; x++) p.put(x, 4, hz, "beam");
        if (lv >= 5) { p.put(-2, 5, hz, "pole"); p.put(2, 5, hz, "pole"); p.put(-2, 6, hz, "wool_red"); p.put(2, 6, hz, "wool_white"); }

        // --- 区画の位置
        int zs0 = -hz + 3;                                   // 北の帯の北端
        int hw = houseW(lv), hd = houseD(lv);
        int hx0 = -hx + 3;
        int perRow = STALLS[lv] / 2;
        int sw = 3 * perRow + 1;
        int sx1 = hx - 3, sx0 = sx1 - sw + 1;
        int stripEnd = zs0 + Math.max(hd + 3, 9) - 1;
        int zAisle = zs0 + 4;

        // --- 石畳の道(門→北へ→家の玄関と厩舎の入口)
        int doorX = hx0 + hw / 2, doorZ = zs0 + hd - 1;
        for (int z = zAisle; z <= hz; z++) for (int x = -1; x <= 1; x++) p.put(x, 0, z, "path");
        for (int x = 0; x < sx0; x++) p.put(x, 0, zAisle, "path");
        int zFront = doorZ + 2;
        for (int x = Math.min(doorX, 0); x <= Math.max(doorX, 0); x++) p.put(x, 0, zFront, "path");
        for (int z = doorZ + 1; z <= zFront; z++) p.put(doorX, 0, z, "path");
        // 街灯
        if (lv >= 2) for (int z = hz - 3; z > zAisle + 3; z -= 6) for (int sx : new int[]{-2, 2}) { p.put(sx, 0, z, "path"); p.put(sx, 1, z, "fence_post"); p.put(sx, 2, z, "fence_post"); p.put(sx, 3, z, "fence_post"); p.put(sx, 4, z, "lantern"); }

        house(p, lv, hx0, zs0, hw, hd, doorX);
        stable(p, lv, sx0, sx1, zs0, zAisle);

        // --- 放牧場(柵で囲った庭)と調教コース
        int pw = lv >= 5 ? 14 : (lv >= 3 ? 12 : 10), pd = lv >= 5 ? 10 : (lv >= 3 ? 9 : 8);
        int band1 = stripEnd + 3;
        int[][] pads = new int[PADDOCKS[lv]][2];
        int pcx = hx / 2;
        if (lv <= 2) pads[0] = new int[]{-pcx, band1};
        else {
            pads[0] = new int[]{-pcx, band1}; pads[1] = new int[]{pcx, band1};
            if (lv >= 5) pads[2] = new int[]{-pcx, band1 + pd + 3};
        }
        for (int[] pc : pads) paddock(p, lv, pc[0] - pw / 2, pc[1], pw, pd);
        int bandEnd = band1 + pd - 1;
        if (lv >= 4) {
            int oz0 = band1 + pd + 3;                          // Lv4 は帯2、Lv5 も同じ位置(東側)
            oval(p, pcx, oz0 + 5, 11, 5);
            bandEnd = Math.max(bandEnd, oz0 + 12);
        }
        if (lv >= 5) bandEnd = Math.max(bandEnd, band1 + pd + 3 + pd - 1);

        // --- 木の位置(放牧地の目印にもなる)
        int[][] trees = {{-hx + 3, hz - 4}, {hx - 3, hz - 4}, {-hx + 3, -hz + 4}, {hx - 3, -hz + 4}, {-hx / 2, hz - 3}, {hx / 2, hz - 3}, {-hx + 3, 0}, {hx - 3, 0}};
        int nTrees = new int[]{0, 2, 4, 6, 6, 6}[lv];
        // --- 放牧地(一番南の広い草地)
        int pz0 = bandEnd + 3;
        if (lv >= 3) pond(p, -hx + 7, hz - 7, 3);
        for (int z = pz0; z <= hz - 3; z += 5) for (int x = -hx + 4; x <= hx - 4; x += 6) {
            if (Math.abs(x) <= 3) continue;
            if (lv >= 3 && Math.abs(x - (-hx + 7)) <= 4 && Math.abs(z - (hz - 7)) <= 4) continue;
            if (lv >= 4 && Math.abs(Math.abs(x) - 9) <= 4 && Math.abs(z - (hz - 8)) <= 4) continue;
            if (x >= hx - 8 && z >= hz - 6) continue;   // 水飲み場と干し草
            boolean nearTree = false;
            for (int i = 0; i < nTrees; i++) if (Math.abs(x - trees[i][0]) <= 3 && Math.abs(z - trees[i][1]) <= 3) nearTree = true;
            if (nearTree) continue;
            p.spot("pasture", x, 1, z);
        }
        if (p.spots("pasture").isEmpty()) p.spot("pasture", hx - 4, 1, hz - 3);
        // 放牧地の水飲み場と干し草
        hayAndTrough(p, hx - 6, hz - 3);

        // --- 庭・花壇・木
        if (lv >= 2) for (int x = hx0 + 1; x <= hx0 + hw - 2; x++) if (Math.abs(x - doorX) > 1) p.put(x, 1, doorZ + 1, "flower", String.valueOf((x + 3) & 7));
        if (lv >= 4) for (int sgn : new int[]{-1, 1}) if (sgn == 1 || lv >= 5) garden(p, sgn * 9, hz - 8, rnd);
        if (lv >= 3) well(p, hx0 + hw + 3, doorZ + 3);

        // --- 基準点
        p.spot("gate", 0, 1, hz - 1);
        p.spot("yard", 0, 1, hz - 4);
        p.spot("door", doorX, 1, doorZ + 1);
        p.spot("home", doorX, 1, doorZ + 3);
        p.spot("aisle", sx0 + 1, 1, zAisle);
        p.height += 2;
        return p;
    }

    // ------------------------------------------------------------------ 家

    private static void house(Plan p, int lv, int x0, int z0, int w, int d, int doorX) {
        int x1 = x0 + w - 1, z1 = z0 + d - 1;
        int floors = lv >= 4 ? 2 : 1;
        int wh = floors == 2 ? 7 : 3;
        String wall = lv >= 3 ? "wall_hi" : "wall";
        p.fill(x0, 0, z0, x1, 0, z1, "floor");
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
            if (!edge) continue;
            boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
            for (int y = 1; y <= wh; y++) {
                String m = corner ? "pillar" : wall;
                boolean win = !corner && (y == 2 || (floors == 2 && y == 6))
                        && (((z == z0 || z == z1) && (x - x0) % 3 == 1) || ((x == x0 || x == x1) && (z - z0) % 3 == 1));
                if (y == 4 && floors == 2) m = corner ? "pillar" : "beam";   // 階の境目の梁
                p.put(x, y, z, win ? "glass" : m);
            }
        }
        // 玄関ドア(正面=南の壁の中央)
        p.put(doorX, 1, z1, "door_lower", "S"); p.put(doorX, 2, z1, "door_upper", "S");
        // 切妻屋根(東西に棟)
        int half = d / 2, zc = z0 + half;
        for (int m = 0; m <= half + 1; m++) {
            int y = wh + (half + 1 - m);
            for (int x = x0 - 1; x <= x1 + 1; x++) {
                if (m == 0) { p.put(x, y, zc, "roof_block"); continue; }
                p.put(x, y, zc - m, "roof_stair", "S");
                p.put(x, y, zc + m, "roof_stair", "N");
            }
            if (m < half) for (int x : new int[]{x0, x1}) for (int yy = wh + 1; yy <= wh + (half - m); yy++) { p.put(x, yy, zc - m, wall); if (m > 0) p.put(x, yy, zc + m, wall); }
        }
        // 煙突
        if (lv >= 2) for (int y = wh + 1; y <= wh + half + 2; y++) p.put(x1 - 2, y, z0 + 1, "chimney");
        // ---- 内装(1階)
        p.put(x0 + 1, 1, z0 + 1, "bed_foot", "S"); p.put(x0 + 1, 1, z0 + 2, "bed_head", "S");
        p.put(x0 + 3, 1, z0 + 1, "crafting"); p.put(x0 + 4, 1, z0 + 1, "furnace", "S");
        p.put(x0 + 2, 1, z0 + 1, "desk", "S"); p.spot("desk", x0 + 2, 1, z0 + 1);   // 牧場の受付台(右クリックで牧場の画面)
        int chests = lv == 1 ? 1 : (lv == 2 ? 2 : (lv == 3 ? 3 : (lv == 4 ? 4 : 5)));
        for (int i = 0; i < chests; i++) {
            int cx = x1 - 1 - i;
            String m = (lv >= 3 && i == 2) ? "barrel" : "chest";
            p.put(cx, 1, z0 + 1, m, "S");
            p.spot("storage", cx, 1, z0 + 1);
        }
        if (lv >= 3) for (int x = x0 + 5; x < x1 - chests; x++) { p.put(x, 1, z0 + 1, "bookshelf"); p.put(x, 2, z0 + 1, "bookshelf"); }
        if (lv >= 2) for (int x = x0 + 2; x <= x1 - 2; x++) for (int z = z0 + 3; z <= z1 - 2; z++) p.put(x, 1, z, "carpet");
        // 天井ランタン(棟の下)
        p.put((x0 + x1) / 2, wh + half, zc, "lantern_hang");
        // ---- 2階(Lv4〜): 床・はしご・寝室・バルコニー
        if (floors == 2) {
            p.fill(x0 + 1, 4, z0 + 1, x1 - 1, 4, z1 - 1, "floor");
            for (int y = 1; y <= 5; y++) p.put(x1 - 1, y, z1 - 1, "ladder", "W");
            p.put(x0 + 1, 5, z0 + 1, "bed_foot", "S"); p.put(x0 + 1, 5, z0 + 2, "bed_head", "S");
            p.put(x0 + 3, 5, z0 + 1, "bed_foot", "S"); p.put(x0 + 3, 5, z0 + 2, "bed_head", "S");
            for (int x = x0 + 5; x <= x1 - 3; x++) { p.put(x, 5, z0 + 1, "bookshelf"); p.put(x, 6, z0 + 1, "bookshelf"); }
            p.put(x1 - 2, 5, z0 + 1, "chest", "S"); p.spot("storage", x1 - 2, 5, z0 + 1);
            int bx = (x0 + x1) / 2;
            p.put(bx, 5, z1, "door_lower", "S"); p.put(bx, 6, z1, "door_upper", "S");
            for (int x = x0 + 2; x <= x1 - 2; x++) for (int z = z1 + 1; z <= z1 + 2; z++) p.put(x, 4, z, "floor");
            for (int x = x0 + 2; x <= x1 - 2; x++) p.put(x, 5, z1 + 2, "fence");
            for (int z = z1 + 1; z <= z1 + 2; z++) { p.put(x0 + 2, 5, z, "fence"); p.put(x1 - 2, 5, z, "fence"); }
            for (int z = z1 + 1; z <= z1 + 2; z++) { p.put(x0 + 2, 1, z, "pillar"); p.put(x0 + 2, 2, z, "pillar"); p.put(x0 + 2, 3, z, "pillar"); }
            for (int z = z1 + 1; z <= z1 + 2; z++) { p.put(x1 - 2, 1, z, "pillar"); p.put(x1 - 2, 2, z, "pillar"); p.put(x1 - 2, 3, z, "pillar"); }
        }
        // 玄関の石段とランタン
        p.put(doorX - 1, 1, z1 + 1, "lantern"); p.put(doorX + 1, 1, z1 + 1, "lantern");
        // 屋根の旗(Lv5)
        if (lv >= 5) for (int x : new int[]{x0, x1}) { for (int y = wh + 1; y <= wh + 4; y++) p.put(x, y + 0, zc, "pole"); p.put(x, wh + 5, zc, "wool_red"); }
    }

    // ------------------------------------------------------------------ 厩舎

    private static void stable(Plan p, int lv, int sx0, int sx1, int z0, int zAisle) {
        int perRow = (sx1 - sx0) / 3;
        int wh = 3, z1 = z0 + 8;
        String wall = lv >= 3 ? "wall_hi" : "stable_wall";
        p.fill(sx0, 0, z0, sx1, 0, z1, "stable_floor");
        for (int x = sx0; x <= sx1; x++) for (int z = z0; z <= z1; z++) {
            boolean edge = x == sx0 || x == sx1 || z == z0 || z == z1;
            if (!edge) continue;
            boolean corner = (x == sx0 || x == sx1) && (z == z0 || z == z1);
            for (int y = 1; y <= wh; y++) {
                boolean opening = (x == sx0 || x == sx1) && Math.abs(z - zAisle) <= 1 && y <= 3;
                if (opening) continue;
                boolean win = !corner && y == 2 && (z == z0 || z == z1) && (x - sx0) % 3 == 1;
                p.put(x, y, z, corner ? "pillar" : (win ? "glass" : wall));
            }
        }
        // 馬房: 2列(北列と南列)。1房=2ブロック+仕切り1ブロック
        for (int i = 0; i < perRow; i++) {
            int xa = sx0 + 1 + 3 * i;
            for (int row = 0; row < 2; row++) {
                int zFront = row == 0 ? z0 + 3 : z1 - 3, zBack = row == 0 ? z0 + 1 : z1 - 1;
                int zMid = row == 0 ? z0 + 2 : z1 - 2;
                for (int z = Math.min(zFront, zBack); z <= Math.max(zFront, zBack); z++) {
                    if (i < perRow - 1) p.put(xa + 2, 1, z, "fence");
                }
                p.put(xa + 1, 1, zBack, "hay");
                p.spot("stall", xa, 1, zMid);
            }
        }
        // 吊りランタン
        for (int x = sx0 + 2; x < sx1; x += 6) p.put(x, 7, zAisle, "lantern_hang");
        // 屋根(東西に棟、棟は通路の上)
        int half = 4;
        for (int m = 0; m <= half + 1; m++) {
            int y = wh + (half + 1 - m);
            for (int x = sx0 - 1; x <= sx1 + 1; x++) {
                if (m == 0) { p.put(x, y, zAisle, "roof_block"); continue; }
                p.put(x, y, zAisle - m, "roof_stair", "S");
                p.put(x, y, zAisle + m, "roof_stair", "N");
            }
            if (m < half) for (int x : new int[]{sx0, sx1}) for (int yy = wh + 1; yy <= wh + (half - m); yy++) {
                p.put(x, yy, zAisle - m, wall); if (m > 0) p.put(x, yy, zAisle + m, wall);
            }
        }
        if (lv >= 4) for (int x = sx0 + 3; x < sx1; x += 8) { p.put(x, wh + half + 2, zAisle, "pole"); p.put(x, wh + half + 3, zAisle, (x / 8) % 2 == 0 ? "wool_red" : "wool_white"); }
    }

    // ------------------------------------------------------------------ 放牧場・調教コース・庭

    private static void paddock(Plan p, int lv, int x0, int z0, int w, int d) {
        int x1 = x0 + w - 1, z1 = z0 + d - 1, xm = (x0 + x1) / 2;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
            if (edge) { if (!(z == z0 && Math.abs(x - xm) <= 1)) p.put(x, 1, z, "fence"); }   // 北側(厩舎側)に3ブロックの出入口
            else if (lv >= 3 && (x == x0 + 1 || x == x1 - 1 || z == z0 + 1 || z == z1 - 1)) p.put(x, 0, z, "path_soft");
        }
        // 水飲み場(南西の隅)と干し草
        for (int x = x0 + 1; x <= x0 + 4; x++) for (int z = z1 - 3; z <= z1 - 1; z++) p.put(x, 0, z, (x >= x0 + 2 && x <= x0 + 3 && z == z1 - 2) ? "water" : "trough_edge");
        p.put(x1 - 1, 1, z1 - 1, "hay"); p.put(x1 - 2, 1, z1 - 1, "hay");
        p.spot("paddock_area", xm, 1, (z0 + z1) / 2);
        p.spot("paddock", xm, 1, z0 + 3);
        p.spot("paddock", x0 + 3 + (w >= 12 ? 2 : 0), 1, z0 + 3);
        p.spot("paddock", x1 - 3, 1, z0 + 3);
        p.spot("paddock", xm - 1, 1, z1 - 4);
        p.spot("paddock", x1 - 3, 1, z1 - 4);
    }

    /** 調教コース(Lv4〜): 楕円の土のコースを柵で囲む。北側に出入口。 */
    private static void oval(Plan p, int cx, int cz, int a, int b) {
        for (int dx = -a - 2; dx <= a + 2; dx++) for (int dz = -b - 2; dz <= b + 2; dz++) {
            double r = Math.sqrt((double) dx * dx / ((a + 0.5) * (a + 0.5)) + (double) dz * dz / ((b + 0.5) * (b + 0.5)));
            double ri = Math.sqrt((double) dx * dx / ((a - 3.0) * (a - 3.0)) + (double) dz * dz / ((b - 3.0) * (b - 3.0)));
            if (r <= 1.0 && ri >= 1.0) p.put(cx + dx, 0, cz + dz, "dirt_track");
            else if (r > 1.0 && r <= 1.14) { if (!(dz < 0 && Math.abs(dx) <= 1)) p.put(cx + dx, 1, cz + dz, "fence"); }
        }
        for (int k = 0; k < 8; k++) {
            double ang = Math.toRadians(k * 45 + 22.5);
            p.spot("oval", cx + (int) Math.round(Math.cos(ang) * (a - 1.5)), 1, cz + (int) Math.round(Math.sin(ang) * (b - 1.5)));
        }
    }

    private static void pond(Plan p, int cx, int cz, int r) {
        for (int dx = -r - 1; dx <= r + 1; dx++) for (int dz = -r - 1; dz <= r + 1; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d <= r) p.put(cx + dx, 0, cz + dz, "water"); else if (d <= r + 1.2) p.put(cx + dx, 0, cz + dz, "sand");
        }
    }

    private static void hayAndTrough(Plan p, int x, int z) {
        for (int dx = 0; dx < 3; dx++) { p.put(x + dx, 0, z, dx == 1 ? "water" : "trough_edge"); p.put(x + dx, 0, z - 1, "trough_edge"); p.put(x + dx, 0, z + 1, "trough_edge"); }
        p.put(x + 4, 1, z, "hay"); p.put(x + 4, 1, z - 1, "hay");
    }

    private static void garden(Plan p, int cx, int cz, Random rnd) {
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            boolean ring = Math.abs(dx) == 3 || Math.abs(dz) == 3;
            if (ring) p.put(cx + dx, 1, cz + dz, "hedge");
            else if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                if (dx == 0 && dz == 0) { p.put(cx, 0, cz, "water"); p.put(cx, 1, cz, "pole"); p.put(cx, 2, cz, "lantern"); } else p.put(cx + dx, 0, cz + dz, "trough_edge");
            } else p.put(cx + dx, 1, cz + dz, "flower", String.valueOf(rnd.nextInt(8)));
        }
        p.put(cx, 1, cz + 3, "air");   // 庭への入口(南側の生垣を1か所あける)
    }

    private static void well(Plan p, int x, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) p.put(x, 0, z, "water"); else p.put(x + dx, 1, z + dz, "stone");
        }
        for (int dx : new int[]{-1, 1}) for (int dz : new int[]{-1, 1}) { p.put(x + dx, 2, z + dz, "fence_post"); p.put(x + dx, 3, z + dz, "fence_post"); }
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) p.put(x + dx, 4, z + dz, "roof_slab");
    }

    private static void tree(Plan p, int x, int z, int h) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = h - 2; dy <= h + 1; dy++) {
            int ddy = dy - (h - 1);
            if (dx * dx + dz * dz + ddy * ddy <= 6) p.put(x + dx, dy, z + dz, "leaves");
        }
        for (int y = 1; y <= h; y++) p.put(x, y, z, "log");
    }

    // ------------------------------------------------------------------ 説明(画面・Web用)

    /** そのレベルの特徴(画面に出す)。 */
    public static List<String> features(int level) {
        int lv = clamp(level);
        List<String> f = new ArrayList<>();
        f.add(new String[]{"", "木の小さな家(ベッド・チェスト・かまど)", "家が広くなり、カーペットと2つめのチェスト、煙突", "レンガ造りの家・本棚・樽、道に街灯、井戸、池のある放牧地", "2階建ての家(寝室・バルコニー・はしご)、庭園と噴水", "名門の邸宅(5つのチェスト)、大きな庭園、金の門、旗"}[lv]);
        f.add("厩舎 " + STALLS[lv] + "頭分");
        f.add("放牧場 " + PADDOCKS[lv] + "か所" + (lv >= 4 ? " + 調教コース" : ""));
        f.add("敷地 " + width(lv) + "×" + depth(lv) + " ブロック");
        return f;
    }

    // ------------------------------------------------------------------ 回転

    /** ローカル(x,z)を 90度×quarter(時計回り、上から見て)回す。東(+x)→南(+z)→西→北。 */
    public static int[] rotate(int x, int z, int quarter) {
        int q = ((quarter % 4) + 4) % 4;
        switch (q) {
            case 1: return new int[]{-z, x};
            case 2: return new int[]{-x, -z};
            case 3: return new int[]{z, -x};
            default: return new int[]{x, z};
        }
    }

    /** 向き(N/E/S/W)を同じ回転で回す。 */
    public static String rotateFacing(String f, int quarter) {
        if (f == null || f.length() != 1) return f == null ? "" : f;
        String ring = "NESW";
        int i = ring.indexOf(f);
        if (i < 0) return f;
        return String.valueOf(ring.charAt((i + ((quarter % 4) + 4) % 4) % 4));
    }
}
