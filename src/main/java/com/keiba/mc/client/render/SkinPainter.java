package com.keiba.mc.client.render;

/**
 * NPC のスキン(64x64 ARGB)を手続き生成する。Minecraft に依存しない純Java。
 * 標準のプレイヤースキン配置(太い腕・64x64形式)に従う:
 * <pre>
 *  頭 (0,0)  帽子層 (32,0)  右脚 (0,16)  胴 (16,16)  右腕 (40,16)  左脚 (16,48)  左腕 (32,48)
 *  各箱 w x h x d の展開図: TOP=(u+d,v,w,d) BOTTOM=(u+d+w,v) -X=(u,v+d,d,h) FRONT=(u+d,v+d,w,h) +X=(u+d+w,v+d,d,h) BACK=(u+2d+w,v+d,w,h)
 * </pre>
 * ロール: 0=厩務員(つなぎ+キャップ) 1=調教師(ジャケット+帽子) 2=騎手(勝負服+ヘルメット) 3=場内係員(ベスト+制帽)
 *         4=受付(紺の制服+金のスカーフ) 5=店員(エプロン+バイザー) 6=厩舎員(ベスト+麦わら帽) 7=観客(シャツの色=silks)
 */
public final class SkinPainter {
    private SkinPainter() {}

    public static final int W = 64, H = 64;
    public static final int GROOM = 0, TRAINER = 1, JOCKEY = 2, ATTENDANT = 3, RECEPTION = 4, CLERK = 5, STABLEHAND = 6, SPECTATOR = 7, EXCHANGER = 8, TIPSTER = 9,
            POLICE = 10, INSPECTOR = 11, GANGSTER = 12, INFORMANT = 13, TYCOON = 14, BROKER = 15, ORGANIZER = 16, BANK_GUARD = 17, GANG_MEMBER = 18, BANK_TELLER = 19;

    private static final int TOP = 0, BOTTOM = 1, NEGX = 2, FRONT = 3, POSX = 4, BACK = 5;

    /** 面ごとのピクセル色関数。0 を返すと塗らない(透明のまま)。 */
    private interface Px { int at(int face, int lx, int ly); }

    public static int[] paint(int role, int silks) { return paint(role, silks, null); }

    /** design: 騎手の勝負服(柄・袖・帽子)。null なら silks の無地。 */
    public static int[] paint(int role, int silks, com.keiba.core.Livery.Silks design) {
        int[] px = new int[W * H];
        final com.keiba.core.Livery.Silks d = role == JOCKEY ? design : null;
        int rgbSilks = silks == 0 ? 0x2244AA : silks;
        int skin = new int[]{0xE2B48C, 0xF0C8A0, 0xE8BE96, 0xD2A074}[role & 3];
        int hair = new int[]{0x4A3322, 0x6A6A6A, 0x2A2018, 0x3A2A1C}[role & 3];

        // ---- 頭(ベース) ----
        box(px, 0, 0, 8, 8, 8, (f, x, y) -> head(f, x, y, skin, hair));
        // ---- 帽子層 ----
        box(px, 32, 0, 8, 8, 8, (f, x, y) -> hat(role, rgbSilks, d, f, x, y));
        // ---- 胴 ----
        box(px, 16, 16, 8, 12, 4, (f, x, y) -> body(role, rgbSilks, d, skin, f, x, y));
        // ---- 腕 ----
        Px arm = (f, x, y) -> arm(role, rgbSilks, d, skin, f, x, y);
        box(px, 40, 16, 4, 12, 4, arm);
        box(px, 32, 48, 4, 12, 4, arm);
        // ---- 脚 ----
        Px leg = (f, x, y) -> leg(role, rgbSilks, f, x, y);
        box(px, 0, 16, 4, 12, 4, leg);
        box(px, 16, 48, 4, 12, 4, leg);
        return px;
    }

    // ================================================================ ギャングの手下(見た目は look から自動)
    private static final int[] G_SKIN = {0xF0C8A0, 0xE2B48C, 0xD2A074, 0xB98660};
    private static final int[] G_HAIR = {0x1A1410, 0x4A3322, 0x6A6A6A, 0xB07A2A, 0x8A2A2A, 0xD8D8D8};
    private static final int[] G_SUIT = {0x15161B, 0x2B2F45, 0x3A2A2A, 0x2E3B2E, 0x4A4A52, 0x5B2A2A, 0x22344A, 0x3B3326};
    private static final int[] G_TIE = {0xAA1F1F, -1, 0x222222, 0xC9A227};

    /** look: 肌(0-3)・髪色(4-6bit)・髪型・服・帽子・ネクタイ。rgb=組織の色(帽子のバンド・肩章・ネクタイ)。 */
    public static int[] paintGang(int look, int rgb) {
        int[] p = com.keiba.core.Gang.lookParts(look);
        final int skin = G_SKIN[p[0] & 3], hair = G_HAIR[p[1] % 6], style = p[2] & 3, suit = G_SUIT[p[3] & 7], hat = p[4] % 5, tie = G_TIE[p[5] & 3] == -1 ? rgb : G_TIE[p[5] & 3];
        final int acc = rgb == 0 ? 0x7A1F1F : rgb;
        int[] px = new int[W * H];
        box(px, 0, 0, 8, 8, 8, (f, x, y) -> {
            int hc = style == 0 ? CoatPainter.scale(skin, .85f) : hair;
            int c = head(f, x, y, skin, hc);
            if (hat == 4 && f == FRONT && y == 4 && (x >= 1 && x <= 6)) return 0x111111;   // サングラス
            if (style == 3 && f == FRONT && y >= 2 && y <= 3 && (x == 0 || x == 7)) return hair;   // もみあげ
            return c;
        });
        box(px, 32, 0, 8, 8, 8, (f, x, y) -> {
            boolean side = f == NEGX || f == POSX || f == BACK || f == FRONT;
            switch (hat) {
                case 1: if (f == TOP) return 0x111114; if (side && y <= 1) return 0x111114; if (side && y == 2) return acc; if (f == FRONT && y == 3) return 0x0A0A0C; return 0;
                case 2: if (f == TOP) return acc; if (side && y <= 2) return acc; if (f == FRONT && y == 3 && x >= 1 && x <= 6) return CoatPainter.scale(acc, .7f); return 0;
                case 3: if (f == TOP) return 0x222226; if (side && y <= 1) return 0x222226; return 0;
                default: return 0;
            }
        });
        box(px, 16, 16, 8, 12, 4, (f, x, y) -> {
            if (f == FRONT) { if ((x == 3 || x == 4) && y <= 1) return 0xF0F0F0; if (x == 3 || x == 4) return tie; if (y == 8) return CoatPainter.scale(suit, 1.4f); return suit; }
            if (f == BACK) return y <= 1 ? acc : suit;
            return suit;
        });
        Px arm = (f, x, y) -> y >= 10 ? skin : (y <= 1 ? acc : suit);
        box(px, 40, 16, 4, 12, 4, arm);
        box(px, 32, 48, 4, 12, 4, arm);
        Px leg = (f, x, y) -> y >= 10 ? 0x0A0A0A : CoatPainter.scale(suit, .8f);
        box(px, 0, 16, 4, 12, 4, leg);
        box(px, 16, 48, 4, 12, 4, leg);
        return px;
    }

    // ================================================================ 銀行の受付(女性の行員)
    /** 長い髪・まつ毛・口紅・紺のジャケットに金のリボンと名札・タイトスカートに黒いパンプス。頭の外側のレイヤーで髪にボリュームを出す。 */
    public static int[] paintTeller() {
        final int skin = 0xF7D8C0, hair = 0x4B2E22, hair2 = 0x6E4632, navy = 0x1D2336, navy2 = 0x2A3350, gold = 0xE0B83A, white = 0xF6F6F6, lip = 0xC4505C, blush = 0xF2A8A0;
        int[] px = new int[W * H];
        // 頭(ベース): 顔と髪の生え際
        box(px, 0, 0, 8, 8, 8, (f, x, y) -> {
            switch (f) {
                case TOP: return hair;
                case BOTTOM: return skin;
                case BACK: return hair;
                case NEGX: return (y <= 2 || x <= 2) ? hair : skin;           // 後ろ側(x=0)が髪
                case POSX: return (y <= 2 || x >= 5) ? hair : skin;
                default: {                                                    // 正面
                    if (y <= 1) return hair;
                    if (y == 2) return (x <= 1 || x >= 6 || x == 4) ? hair : (x == 3 ? CoatPainter.lerp(skin, hair, .5f) : skin);   // 流した前髪
                    if (y == 3) return (x == 1 || x == 2 || x == 5 || x == 6) ? CoatPainter.scale(hair, 1.15f) : (x == 0 || x == 7 ? hair : skin);   // 眉・まつ毛
                    if (y == 4) {
                        if (x == 0 || x == 7) return hair;
                        if (x == 1 || x == 6) return 0xFAFAFA;
                        if (x == 2 || x == 5) return 0x2E6E7A;                  // 青緑の瞳
                        return skin;
                    }
                    if (y == 5) {
                        if (x == 0 || x == 7) return hair;
                        if (x == 1 || x == 6) return blush;                      // ほお紅
                        if (x == 3 || x == 4) return CoatPainter.scale(skin, .95f);
                        return skin;
                    }
                    if (y == 6) return (x == 3 || x == 4) ? lip : ((x == 0 || x == 7) ? hair : skin);
                    return (x == 0 || x == 7) ? hair : skin;
                }
            }
        });
        // 頭(外側): 髪のボリューム・長い髪・金のヘアピン
        box(px, 32, 0, 8, 8, 8, (f, x, y) -> {
            int h = ((x + y) % 3 == 0) ? hair2 : hair;
            switch (f) {
                case TOP: return h;
                case BACK: return h;
                case NEGX: return (y <= 2 || x <= 3) ? h : 0;
                case POSX: return (y <= 2 || x >= 4) ? h : 0;
                case BOTTOM: return 0;
                default: {
                    if (y == 0) return h;
                    if (y == 1) return (x <= 4 || x >= 7) ? h : 0;               // 前髪(右側に分け目)
                    if (y == 2 && (x == 0 || x == 7)) return h;
                    if (y >= 3 && y <= 6 && (x == 0 || x == 7)) return h;       // 顔まわりの髪
                    if (y == 1 && x == 6) return gold;
                    return 0;
                }
            }
        });
        // 胴: 紺のジャケット+白いブラウス+金のリボン・名札。背中には長い髪
        box(px, 16, 16, 8, 12, 4, (f, x, y) -> {
            if (f == FRONT) {
                if (y <= 2 && x >= 3 && x <= 4) return y == 0 ? skin : white;     // 胸元
                if (y <= 3 && x >= 2 && x <= 5) return (x == 3 || x == 4) ? white : white;
                if (y == 2 && (x == 2 || x == 5)) return gold;                    // リボンの結び目
                if (y >= 3 && y <= 4 && x >= 2 && x <= 5 && (x == 3 || x == 4)) return gold;   // リボンの先
                if (y == 4 && x == 6) return white;                               // 名札
                if (y == 5 && x == 6) return gold;
                if (y == 9 || y == 10) return x == 3 || x == 4 ? gold : navy2;    // 腰のベルトとバックル
                if (x == 0 || x == 7) return navy2;                               // 縁取り
                return navy;
            }
            if (f == BACK) return (y <= 5 && x >= 1 && x <= 6) ? ((x + y) % 3 == 0 ? hair2 : hair) : navy;
            if (f == TOP || f == BOTTOM) return navy;
            return navy;
        });
        // 腕: ジャケットの袖+金のカフス+白い袖口+手
        Px arm = (f, x, y) -> {
            if (f == BOTTOM) return skin;
            if (y <= 6) return navy;
            if (y == 7) return gold;
            if (y <= 9) return white;
            return skin;
        };
        box(px, 40, 16, 4, 12, 4, arm);
        box(px, 32, 48, 4, 12, 4, arm);
        // 脚: タイトスカート+薄いストッキング+パンプス
        Px leg = (f, x, y) -> {
            if (f == BOTTOM) return 0x0E0E12;
            if (y <= 4) return y == 4 ? navy2 : navy;
            if (y >= 10) return 0x0E0E12;
            return 0xE2B89A;
        };
        box(px, 0, 16, 4, 12, 4, leg);
        box(px, 16, 48, 4, 12, 4, leg);
        return px;
    }

    // ================================================================ 展開図の走査
    private static void box(int[] px, int u, int v, int w, int h, int d, Px p) {
        rect(px, TOP, u + d, v, w, d, p);
        rect(px, BOTTOM, u + d + w, v, w, d, p);
        rect(px, NEGX, u, v + d, d, h, p);
        rect(px, FRONT, u + d, v + d, w, h, p);
        rect(px, POSX, u + d + w, v + d, d, h, p);
        rect(px, BACK, u + 2 * d + w, v + d, w, h, p);
    }

    private static void rect(int[] px, int face, int x0, int y0, int fw, int fh, Px p) {
        for (int y = 0; y < fh; y++) {
            for (int x = 0; x < fw; x++) {
                int c = p.at(face, x, y);
                if (c != 0) {
                    // 布の質感: 位置から決まる ±3% の明るさ揺らぎ
                    float n = 0.97f + CoatPainter.hash(0x5EEDL, x0 + x, y0 + y, face) * 0.06f;
                    px[(y0 + y) * W + x0 + x] = 0xFF000000 | CoatPainter.scale(c, n);
                }
            }
        }
    }

    // ================================================================ 各部位
    private static int head(int f, int x, int y, int skin, int hair) {
        switch (f) {
            case TOP:
                return hair;
            case BOTTOM:
                return skin;
            case BACK:
                return y <= 5 ? hair : skin;
            case NEGX:
            case POSX:
                return y <= 2 ? hair : skin;
            default: // FRONT
                if (y <= 1) return hair;
                if (y == 2 && (x == 0 || x == 7)) return hair;
                if (y == 3 && (x == 1 || x == 2 || x == 5 || x == 6)) return CoatPainter.lerp(skin, hair, .6f);   // 眉
                if (y == 4) {
                    if (x == 1 || x == 6) return 0xF4F4F4;
                    if (x == 2 || x == 5) return 0x3A2C20;
                }
                if (y == 5 && (x == 3 || x == 4)) return CoatPainter.scale(skin, .92f);                          // 鼻
                if (y == 6 && x >= 3 && x <= 4) return 0xA05A4A;                                                  // 口
                return skin;
        }
    }

    /** 帽子・ヘルメット(頭の外側レイヤー)。 */
    private static int hat(int role, int silks, com.keiba.core.Livery.Silks d, int f, int x, int y) {
        boolean sideRow = (f == NEGX || f == POSX || f == BACK || f == FRONT);
        switch (role) {
            case GROOM: {                                   // キャップ
                int cap = 0x4A6FA5;
                if (f == TOP) return cap;
                if (sideRow && y <= 2) return cap;
                if (f == FRONT && y == 3 && x >= 1 && x <= 6) return 0x2F4A73;   // つば
                return 0;
            }
            case TRAINER: {                                 // 中折れ帽
                int felt = 0x6B4A2B;
                if (f == TOP) return felt;
                if (sideRow && y <= 1) return felt;
                if (sideRow && y == 2) return 0x2B2B2B;     // リボン
                if (sideRow && y == 3) return 0x4E3720;     // つば
                return 0;
            }
            case JOCKEY: {                                  // ヘルメット(勝負服の帽色)
                if (d != null) {
                    if (f == FRONT && y == 3) return 0x151515;
                    if ((f == NEGX || f == POSX) && y >= 4 && y <= 6 && x == 3) return 0x151515;
                    if (f == TOP) return d.capAt(x, y, 8, 8);
                    if (sideRow && y <= 3) return d.capAt(x, y, 8, 4);
                    return 0;
                }
                if (f == TOP) return silks;
                if (sideRow && y <= 3 && !(f == FRONT && y == 3)) return silks;
                if (f == FRONT && y == 3) return 0x151515;   // ひさし
                if ((f == NEGX || f == POSX) && y >= 4 && y <= 6 && x == 3) return 0x151515;  // あご紐
                return 0;
            }
            case RECEPTION: return 0;                       // 帽子なし
            case CLERK: {                                   // 緑のバイザー
                int visor = 0x2E7D4F;
                if (f == TOP && y <= 3) return visor;
                if (sideRow && y <= 1) return visor;
                if (f == FRONT && y == 2 && x >= 1 && x <= 6) return 0x1F5A38;
                return 0;
            }
            case STABLEHAND: {                              // 麦わら帽子
                int straw = 0xD8C070;
                if (f == TOP) return straw;
                if (sideRow && y <= 1) return straw;
                if (sideRow && y == 2) return 0xB89A4A;
                return 0;
            }
            case TIPSTER: {                                 // 中折れ帽(勝負師の色)+金のバンド
                if (f == TOP) return silks;
                if (sideRow && y <= 1) return silks;
                if (sideRow && y == 2) return 0xD8B45A;
                if (sideRow && y == 3) return CoatPainter.scale(silks, .6f);
                return 0;
            }
            case SPECTATOR: {                               // キャップ(silks色)
                if (f == TOP) return silks;
                if (sideRow && y <= 2) return silks;
                if (f == FRONT && y == 3 && x >= 1 && x <= 6) return CoatPainter.scale(silks, .7f);
                return 0;
            }
            case POLICE: {                                  // 警官の制帽(紺+金の帽章+白い帯)
                int cap = 0x15234A;
                if (f == TOP) return cap;
                if (sideRow && y <= 2) return y == 2 ? 0xEDEDED : cap;
                if (f == FRONT && y == 3 && x >= 1 && x <= 6) return 0x0B1430;
                if (f == FRONT && y == 1 && (x == 3 || x == 4)) return 0xE0B83A;
                return 0;
            }
            case BANK_GUARD: {                              // 黒い制帽+ランク色の帯と金の帽章
                if (f == TOP) return 0x15161B;
                if (sideRow && y <= 2) return y == 2 ? silks : 0x15161B;
                if (f == FRONT && y == 3 && x >= 1 && x <= 6) return 0x0B0B0F;
                if (f == FRONT && y == 1 && (x == 3 || x == 4)) return 0xE0B83A;
                return 0;
            }
            case INSPECTOR: {                               // 灰色の中折れ帽+黒いバンド
                int hat = 0x6E7480;
                if (f == TOP) return hat;
                if (sideRow && y <= 1) return hat;
                if (sideRow && y == 2) return 0x1C1C22;
                if (f == FRONT && y == 3 && x >= 0 && x <= 7) return 0x565B66;
                return 0;
            }
            case GANGSTER: {                                // 黒いフェドーラ+赤いバンド
                if (f == TOP) return 0x111114;
                if (sideRow && y <= 1) return 0x111114;
                if (sideRow && y == 2) return 0xA3151B;
                if (f == FRONT && y == 3 && x >= 0 && x <= 7) return 0x0A0A0C;
                return 0;
            }
            case INFORMANT: {                               // 深いフード(顔が影になる)
                int hood = 0x4B3F34;
                if (f == TOP) return hood;
                if (sideRow && y <= 3) return hood;
                if (f == FRONT && y >= 4 && y <= 5 && (x <= 0 || x >= 7)) return hood;
                if (f == FRONT && y == 4 && x >= 1 && x <= 6) return 0x1A1612;
                return 0;
            }
            case TYCOON: {                                  // シルクハット+金のバンド
                if (f == TOP) return 0x0E0E12;
                if (sideRow && y <= 1) return 0x0E0E12;
                if (sideRow && y == 2) return 0xD8B040;
                if (f == FRONT && y == 3 && x >= 0 && x <= 7) return 0x0E0E12;
                return 0;
            }
            case ORGANIZER: {                               // 赤黒のシルクハット+金のリボン
                if (f == TOP) return 0x1A0C10;
                if (sideRow && y <= 1) return 0x1A0C10;
                if (sideRow && y == 2) return 0xB3171F;
                if (f == FRONT && y == 3 && x >= 0 && x <= 7) return 0x1A0C10;
                return 0;
            }
            case BROKER: {                                  // 紫のターバン+宝石
                int tb = 0x5B2A86;
                if (f == TOP) return tb;
                if (sideRow && y <= 2) return (y == 1 && f == FRONT && (x == 3 || x == 4)) ? 0xE8C94A : tb;
                if (sideRow && y == 3) return CoatPainter.scale(tb, .7f);
                return 0;
            }
            default: {                                      // 係員の制帽
                int cap = 0x1F2A44;
                if (f == TOP) return cap;
                if (sideRow && y <= 2) return cap;
                if (f == FRONT && y == 3 && x >= 1 && x <= 6) return 0x141B2D;
                if (f == FRONT && y == 1 && (x == 3 || x == 4)) return 0xD9B24A;   // 帽章
                return 0;
            }
        }
    }

    private static int body(int role, int silks, com.keiba.core.Livery.Silks d, int skin, int f, int x, int y) {
        switch (role) {
            case GROOM: {                                   // 白シャツ+青いつなぎ
                int shirt = 0xE9E1CF, overall = 0x3F63A6;
                if (f == FRONT) {
                    if (y <= 4) {
                        if (x >= 1 && x <= 6) return (y == 4 && (x == 1 || x == 6)) ? 0xD9B24A : overall;
                        return shirt;
                    }
                    return overall;
                }
                if (f == BACK) return y >= 4 ? overall : (x == 1 || x == 6 ? overall : shirt);
                if (f == NEGX || f == POSX) return y >= 5 ? overall : shirt;
                return shirt;
            }
            case TRAINER: {                                 // ジャケット+シャツ+ネクタイ
                int jacket = 0x2F5D3B;
                if (f == FRONT) {
                    if (x >= 3 && x <= 4 && y <= 5) return (y >= 1) ? 0xA32A2A : 0xF2F2F2;
                    if (x == 2 || x == 5) return y <= 4 ? CoatPainter.scale(jacket, .8f) : jacket;
                    if (y == 7 || y == 9) return (x == 5) ? 0x1A1A1A : jacket;
                    return jacket;
                }
                return jacket;
            }
            case JOCKEY: {                                  // 勝負服
                if (d != null) {
                    if (f == FRONT && y == 0 && x >= 2 && x <= 5) return 0xF2F2F2;  // 襟
                    int fw = (f == NEGX || f == POSX) ? 4 : 8, fh = (f == TOP || f == BOTTOM) ? 4 : 12;
                    return d.bodyAt(x, y, fw, fh);
                }
                int contrast = CoatPainter.luminance(silks) > 150 ? 0x202020 : 0xF2F2F2;
                if (f == FRONT && y == 0 && x >= 2 && x <= 5) return 0xF2F2F2;  // 襟
                if ((f == FRONT || f == BACK) && (y == 4 || y == 5)) return contrast;   // たすき状の帯
                return silks;
            }
            case RECEPTION: {                               // 紺のジャケット+白ブラウス+金のスカーフ
                int jacket = 0x1F2A44;
                if (f == FRONT) {
                    if (x >= 3 && x <= 4 && y <= 2) return 0xF2F2F2;
                    if (x >= 2 && x <= 5 && y >= 3 && y <= 4) return 0xD9B24A;
                    return jacket;
                }
                return jacket;
            }
            case CLERK: {                                   // 白シャツ+緑のエプロン
                if (f == FRONT) return (x >= 1 && x <= 6 && y >= 3) ? 0x2E7D4F : 0xF2F2F2;
                if (f == BACK) return y == 4 ? 0x2E7D4F : 0xF2F2F2;
                return 0xF2F2F2;
            }
            case STABLEHAND: {                              // 生成りのシャツ+茶色のベスト
                int shirt = 0xE2D4B0, vest = 0x6B4A2B;
                if (f == FRONT) return (x >= 3 && x <= 4) ? shirt : vest;
                if (f == BACK) return vest;
                return y <= 3 ? shirt : vest;
            }
            case TIPSTER: {                                 // 羽織(勝負師の色)+白い襟+金の帯
                if (f == FRONT && (x == 3 || x == 4) && y <= 2) return 0xF2F2F2;
                if ((f == FRONT || f == BACK) && y == 7) return 0xD8B45A;
                return silks;
            }
            case SPECTATOR: {                               // シャツ(silks色)+白い横帯
                if ((f == FRONT || f == BACK) && y == 6) return 0xF2F2F2;
                return silks;
            }
            case POLICE: {                                  // 紺の制服+金ボタン+腰のベルト
                int u = 0x1B2D5E;
                if (f == FRONT) { if ((x == 3 || x == 4) && y <= 2) return 0xEDEDED; if ((x == 3 || x == 4) && y % 3 == 1) return 0xE0B83A; if (y == 8) return 0x111111; return u; }
                if (f == BACK) return y == 8 ? 0x111111 : u;
                return u;
            }
            case BANK_GUARD: {                              // 炭色の制服+ランク色の肩章・バッジ・ベルト
                int u = 0x23252C;
                if (f == FRONT) { if ((x == 3 || x == 4) && y <= 1) return 0xEDEDED; if (y == 4 && x >= 5) return silks; if (y == 8) return silks; if (y <= 1 && (x == 0 || x == 7)) return silks; return u; }
                if (f == BACK) return y == 8 ? silks : u;
                return u;
            }
            case INSPECTOR: {                               // 灰色のスーツ+白シャツ+青いネクタイ
                if (f == FRONT) { if ((x == 3 || x == 4) && y <= 1) return 0xF0F0F0; if ((x == 3 || x == 4)) return 0x2A4A8A; return 0x747A86; }
                return 0x747A86;
            }
            case GANGSTER: {                                // 黒いスーツ+白シャツ+赤いネクタイ+縦縞
                if (f == FRONT) { if ((x == 3 || x == 4) && y <= 1) return 0xF0F0F0; if (x == 3 || x == 4) return 0xB3141B; return (x % 3 == 0) ? 0x2A2A30 : 0x131316; }
                return (x % 3 == 0) ? 0x2A2A30 : 0x131316;
            }
            case INFORMANT: {                               // 茶色のトレンチコート+立てた襟
                if (f == FRONT) { if (y <= 1) return 0x6B5A48; if (x == 3 || x == 4) return 0x2E251C; return 0x5A4A39; }
                return 0x5A4A39;
            }
            case TYCOON: {                                  // 燕尾服+金のベスト+蝶ネクタイ
                if (f == FRONT) { if (y == 1 && x >= 2 && x <= 5) return 0xB3141B; if (x >= 2 && x <= 5) return 0xD8B040; return 0x0E0E12; }
                return 0x0E0E12;
            }
            case ORGANIZER: {                               // 黒いコート+赤い裏地・金の飾り
                if (f == FRONT) { if (x == 3 || x == 4) return 0xB3171F; if (y == 7) return 0xD8B040; return 0x1A0C10; }
                return 0x1A0C10;
            }
            case BROKER: {                                  // 紫のローブ+金の飾り帯
                if ((f == FRONT || f == BACK) && y == 7) return 0xD8B040;
                if (f == FRONT && (x == 3 || x == 4)) return 0x3F1B63;
                return 0x5B2A86;
            }
            default: {                                      // 白シャツ+蛍光ベスト
                int shirt = 0xEDEDED, vest = 0xC9D43A;
                if (f == FRONT) {
                    if (x >= 3 && x <= 4) return 0x7A7A7A;  // ファスナー
                    if (y == 5 || y == 9) return 0xD8D8D8;  // 反射帯
                    return vest;
                }
                if (f == BACK) return (y == 5 || y == 9) ? 0xD8D8D8 : vest;
                if (f == TOP || f == BOTTOM) return shirt;
                return y <= 7 ? shirt : vest;
            }
        }
    }

    private static int arm(int role, int silks, com.keiba.core.Livery.Silks d, int skin, int f, int x, int y) {
        if (f == BOTTOM) return role == JOCKEY ? 0xF2F2F2 : skin;
        switch (role) {
            case GROOM:
                return y <= 6 ? 0xE9E1CF : skin;            // 袖まくり
            case TRAINER:
                if (y == 10) return 0xF2F2F2;
                return y <= 9 ? 0x2F5D3B : skin;
            case JOCKEY:
                if (y >= 10) return 0xF2F2F2;               // 手袋
                if (d != null) return d.sleeveAt(x, y, 4, 10);
                if (y == 4) return CoatPainter.luminance(silks) > 150 ? 0x202020 : 0xF2F2F2;
                return silks;
            case RECEPTION: return y <= 9 ? 0x1F2A44 : skin;
            case CLERK: return y <= 3 ? 0xF2F2F2 : skin;
            case STABLEHAND: return y <= 4 ? 0xE2D4B0 : skin;
            case SPECTATOR: return y <= 4 ? silks : skin;
            case TIPSTER: return y <= 9 ? silks : skin;
            case POLICE: return y <= 9 ? 0x1B2D5E : (y >= 10 ? 0xEDEDED : skin);
            case BANK_GUARD: return y <= 9 ? 0x23252C : (y == 9 ? silks : skin);
            case INSPECTOR: return y <= 9 ? 0x747A86 : skin;
            case GANGSTER: return y <= 9 ? 0x131316 : skin;
            case INFORMANT: return y <= 10 ? 0x5A4A39 : skin;
            case TYCOON: return y <= 9 ? 0x0E0E12 : (y == 10 ? 0xF0F0F0 : skin);
            case ORGANIZER: return y <= 10 ? 0x1A0C10 : skin;
            case BROKER: return y <= 10 ? 0x5B2A86 : skin;
            default:
                return y <= 3 ? 0xEDEDED : skin;            // 半袖
        }
    }

    private static int leg(int role, int silks, int f, int x, int y) {
        switch (role) {
            case GROOM:
                return y >= 9 ? 0x4A3320 : 0x3F63A6;        // 長靴+つなぎ
            case TRAINER:
                return y >= 10 ? 0x2A2018 : 0xB9A57A;
            case JOCKEY:
                return y >= 8 ? ((y == 8) ? 0x6B4A2B : 0x1A1A1A) : 0xF0F0F0;   // 白い乗馬ズボン+黒い長靴
            case RECEPTION: return y >= 10 ? 0x111111 : 0x1F2A44;
            case CLERK: return y >= 10 ? 0x1A1A1A : 0x333844;
            case STABLEHAND: return y >= 9 ? 0x3A2A1C : 0x6B5236;
            case SPECTATOR: return y >= 10 ? 0xEDEDED : 0x3A5A8C;
            case TIPSTER: return y >= 10 ? 0x1A1410 : 0x2B2F45;
            case POLICE: return y >= 10 ? 0x0A0A0A : 0x14234A;
            case BANK_GUARD: return y >= 10 ? 0x0A0A0A : 0x1B1C22;
            case INSPECTOR: return y >= 10 ? 0x1A1A1A : 0x4B505B;
            case GANGSTER: return y >= 10 ? 0x0A0A0A : 0x1B1B20;
            case INFORMANT: return y >= 10 ? 0x2A2118 : 0x4A3C2E;
            case TYCOON: return y >= 10 ? 0x0A0A0A : 0x16161C;
            case ORGANIZER: return y >= 10 ? 0x0A0A0A : 0x2A0F14;
            case BROKER: return y >= 9 ? 0x2B1647 : 0x4A2272;
            default:
                return y >= 10 ? 0x111111 : 0x23304F;
        }
    }
}
