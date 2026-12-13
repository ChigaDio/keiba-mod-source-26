package com.keiba.core;

import com.keiba.core.Enums.Surface;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 競馬場テンプレート。周長・直線長などは実在コースをもとにした概算値で、
 * 厳密な再現ではない(ゲームのバランスとMinecraft上のサイズに合わせている)。
 * 管理画面から自由に数値を変えたり、新しいテンプレートを追加できる。
 * 引数: 周長, ホーム直線, ゴール後直線, 向こう正面(0=自動), 幅, 右回り
 */
public final class VenueTemplates {
    private VenueTemplates() {}

    public static final class Template {
        public String id, name, region, note = "";
        public RaceDef.VenueType type;
        public CourseLayout turf, dirt;
        /** 施設の規模(1=小〜3=大)。生成するスタンドの大きさに使う */
        public int scale = 2;
        public double rainBias = 0.2;
    }

    private static final Map<String, Template> ALL = new LinkedHashMap<>();

    public static Map<String, Template> all() { return ALL; }

    public static Template get(String id) { return ALL.get(id); }

    private static CourseLayout c(String name, Surface s, double circ, double home, double over, double back, double width, boolean cw) {
        CourseLayout l = new CourseLayout();
        l.name = name; l.surface = s; l.circumference = circ; l.homeStraight = home; l.overrun = over;
        l.backStraight = back; l.width = width; l.clockwise = cw;
        return l.build();
    }

    private static void add(String id, String name, String region, RaceDef.VenueType type, int scale, double rain, CourseLayout turf, CourseLayout dirt, String note) {
        Template t = new Template();
        t.id = id; t.name = name; t.region = region; t.type = type; t.scale = scale; t.rainBias = rain;
        t.turf = turf; t.dirt = dirt; t.note = note;
        ALL.put(id, t);
    }

    static {
        // ---- 中央(JRA) ----
        add("tokyo", "東京競馬場", "関東", RaceDef.VenueType.CENTRAL, 3, 0.18,
                c("東京 芝", Surface.TURF, 2083, 526, 260, 520, 31, false).slope(180, 380, 1.0),
                c("東京 ダート", Surface.DIRT, 1899, 502, 250, 480, 25, false),
                "長い直線と大きな坂。力のある馬が活躍する(左回り)");
        add("nakayama", "中山競馬場", "関東", RaceDef.VenueType.CENTRAL, 2, 0.25,
                c("中山 芝", Surface.TURF, 1840, 310, 150, 440, 24, true).slope(130, 300, 2.2),
                c("中山 ダート", Surface.DIRT, 1493, 308, 140, 400, 25, true).slope(120, 280, 1.6),
                "小回りで直線に急坂。器用さとパワーが必要");
        add("hanshin", "阪神競馬場", "関西", RaceDef.VenueType.CENTRAL, 3, 0.25,
                c("阪神 芝", Surface.TURF, 2089, 357, 200, 500, 28, true).slope(110, 290, 1.8),
                c("阪神 ダート", Surface.DIRT, 1518, 353, 190, 440, 24, true).slope(100, 270, 1.5),
                "外回りは長い直線、内回りは小回り");
        add("kyoto", "京都競馬場", "関西", RaceDef.VenueType.CENTRAL, 3, 0.2,
                c("京都 芝", Surface.TURF, 1894, 404, 200, 480, 27, true).slope(520, 760, 0.8),
                c("京都 ダート", Surface.DIRT, 1608, 329, 180, 420, 25, true),
                "3コーナーの坂の上り下りが特徴の平坦な直線");
        add("chukyo", "中京競馬場", "中部", RaceDef.VenueType.CENTRAL, 2, 0.25,
                c("中京 芝", Surface.TURF, 1706, 413, 160, 420, 27, false).slope(160, 360, 2.0),
                c("中京 ダート", Surface.DIRT, 1530, 411, 160, 400, 25, false).slope(150, 340, 1.8),
                "直線が長く急坂がある(左回り)");
        add("niigata", "新潟競馬場", "北陸", RaceDef.VenueType.CENTRAL, 2, 0.3,
                c("新潟 芝", Surface.TURF, 2223, 659, 250, 700, 30, false),
                c("新潟 ダート", Surface.DIRT, 1473, 354, 180, 420, 25, false),
                "日本一長い直線(外回り)。平坦(左回り)");
        add("sapporo", "札幌競馬場", "北海道", RaceDef.VenueType.CENTRAL, 2, 0.15,
                c("札幌 芝", Surface.TURF, 1641, 266, 140, 400, 25, true),
                c("札幌 ダート", Surface.DIRT, 1487, 264, 140, 380, 24, true),
                "洋芝の小回りコース");
        add("hakodate", "函館競馬場", "北海道", RaceDef.VenueType.CENTRAL, 1, 0.2,
                c("函館 芝", Surface.TURF, 1627, 262, 130, 380, 25, true).slope(0, 200, 0.9),
                c("函館 ダート", Surface.DIRT, 1476, 260, 130, 360, 24, true),
                "洋芝で時計がかかる。直線が短い");
        add("fukushima", "福島競馬場", "東北", RaceDef.VenueType.CENTRAL, 1, 0.25,
                c("福島 芝", Surface.TURF, 1600, 292, 130, 380, 25, true).slope(100, 250, 1.2),
                c("福島 ダート", Surface.DIRT, 1445, 296, 130, 360, 24, true),
                "小回り。先行馬に有利になりやすい");
        add("kokura", "小倉競馬場", "九州", RaceDef.VenueType.CENTRAL, 1, 0.3,
                c("小倉 芝", Surface.TURF, 1615, 293, 130, 370, 25, true).slope(120, 270, 1.4),
                c("小倉 ダート", Surface.DIRT, 1445, 291, 130, 350, 24, true),
                "小回りで下り坂からの仕掛けが重要");
        // ---- 地下(裏パスポート ランク3以上) ----
        add("underground", "地下競馬場", "地下", RaceDef.VenueType.UNDERGROUND, 3, 0.0,
                c("地下 芝", Surface.TURF, 2083, 526, 260, 520, 31, false).slope(180, 380, 1.0),
                c("地下 ダート", Surface.DIRT, 1899, 502, 250, 480, 25, false),
                "世界の最下層に建つ、東京と同じ大きさの競馬場。溶岩の灯りだけで走る。裏パスポートの上位の人だけが来られる");
        // ---- カスタム競馬場(東京と同じ大きさ。ターフの内側は湖) ----
        add("custom", "カスタム競馬場", "カスタム", RaceDef.VenueType.CUSTOM, 3, 0.15,
                c("カスタム 芝", Surface.TURF, 2083, 526, 260, 520, 31, false).slope(180, 380, 1.0),
                c("カスタム ダート", Surface.DIRT, 1899, 502, 250, 480, 25, false),
                "プレイヤーが日時と条件を決めて開く、特別なレースの競馬場。東京と同じ大きさで、内側には湖と美しい風景が広がる");
        // ---- 地方 ----
        add("ooi", "大井競馬場", "南関東", RaceDef.VenueType.LOCAL, 2, 0.25,
                c("大井 芝", Surface.TURF, 1500, 300, 130, 340, 22, false),
                c("大井 ダート", Surface.DIRT, 1600, 386, 160, 400, 25, false),
                "日本最大の地方競馬場。広いコース(ダート主体・左回り)");
        add("kawasaki", "川崎競馬場", "南関東", RaceDef.VenueType.LOCAL, 1, 0.25,
                null, c("川崎 ダート", Surface.DIRT, 1200, 300, 110, 260, 20, false),
                "コーナーのきつい小回りダート");
        add("funabashi", "船橋競馬場", "南関東", RaceDef.VenueType.LOCAL, 1, 0.25,
                null, c("船橋 ダート", Surface.DIRT, 1400, 308, 120, 320, 22, false),
                "小回りで先行有利になりやすい");
        add("urawa", "浦和競馬場", "南関東", RaceDef.VenueType.LOCAL, 1, 0.3,
                null, c("浦和 ダート", Surface.DIRT, 1200, 220, 100, 260, 20, false),
                "日本一直線の短い小回りコース");
        add("morioka", "盛岡競馬場", "東北", RaceDef.VenueType.LOCAL, 1, 0.2,
                c("盛岡 芝", Surface.TURF, 1600, 300, 120, 360, 25, false),
                c("盛岡 ダート", Surface.DIRT, 1400, 300, 120, 340, 22, false),
                "芝・ダート両方ある地方");
        add("kanazawa", "金沢競馬場", "北陸", RaceDef.VenueType.LOCAL, 1, 0.35,
                null, c("金沢 ダート", Surface.DIRT, 1200, 236, 100, 260, 20, true), "小さな右回りダート");
        add("kochi", "高知競馬場", "四国", RaceDef.VenueType.LOCAL, 1, 0.3,
                null, c("高知 ダート", Surface.DIRT, 1100, 230, 90, 240, 20, true), "ナイター開催が名物の小回り");
        add("saga", "佐賀競馬場", "九州", RaceDef.VenueType.LOCAL, 1, 0.3,
                null, c("佐賀 ダート", Surface.DIRT, 1100, 240, 90, 240, 20, true), "小回りの右回りダート");
        // ---- 海外(中央扱い) ----
        add("longchamp", "ロンシャン競馬場(仏)", "海外", RaceDef.VenueType.OVERSEAS, 3, 0.35,
                c("ロンシャン 芝", Surface.TURF, 2750, 530, 300, 760, 30, true).slope(400, 800, -0.8),
                null, "起伏と長い直線のある、海外風のコース");
        add("ascot", "アスコット競馬場(英)", "海外", RaceDef.VenueType.OVERSEAS, 3, 0.35,
                c("アスコット 芝", Surface.TURF, 2700, 600, 280, 700, 30, true).slope(300, 560, 1.4),
                null, "直線が上り坂のタフなコース");
        add("churchill", "チャーチルダウンズ競馬場(米)", "海外", RaceDef.VenueType.OVERSEAS, 3, 0.2,
                c("チャーチルダウンズ 芝", Surface.TURF, 1600, 320, 140, 380, 24, false),
                c("チャーチルダウンズ ダート", Surface.DIRT, 1609, 376, 150, 420, 24, false),
                "広い左回りのダート主体のコース");
        add("shatin", "シャティン競馬場(香)", "海外", RaceDef.VenueType.OVERSEAS, 3, 0.2,
                c("シャティン 芝", Surface.TURF, 1900, 430, 200, 520, 28, true),
                c("シャティン ダート", Surface.DIRT, 1600, 340, 160, 420, 24, true),
                "香港の主要競馬場");
        add("meydan", "メイダン競馬場(首)", "海外", RaceDef.VenueType.OVERSEAS, 3, 0.02,
                c("メイダン 芝", Surface.TURF, 2400, 400, 250, 640, 30, true),
                c("メイダン ダート", Surface.DIRT, 2000, 400, 220, 560, 26, true),
                "砂漠の夜のレース場をイメージしたコース");
        add("flemington", "フレミントン競馬場(豪)", "海外", RaceDef.VenueType.OVERSEAS, 3, 0.25,
                c("フレミントン 芝", Surface.TURF, 2300, 450, 220, 600, 30, true).slope(150, 300, 0.6),
                null, "メルボルンカップの舞台");
    }

    /** テンプレートから競馬場を作る。 */
    public static Venue createVenue(Template t, String venueId, String name) {
        Venue v = new Venue();
        v.id = venueId; v.name = name == null || name.isEmpty() ? t.name : name;
        v.type = t.type; v.templateId = t.id; v.rainBias = t.rainBias;
        if (t.turf != null) v.courses.put(Surface.TURF, CourseLayout.fromMap(t.turf.toMap()));
        if (t.dirt != null) v.courses.put(Surface.DIRT, CourseLayout.fromMap(t.dirt.toMap()));
        return v;
    }

    public static List<String> ids() { return new ArrayList<>(ALL.keySet()); }
}
