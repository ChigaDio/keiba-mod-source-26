package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceDef.VenueType;

import java.util.*;

/**
 * 地下競馬。裏パスポート(闇市で手に入れる・視聴者はページで買う)を持つ人だけが見られて、馬券を買えて、馬を出せる競馬。
 * <ul>
 * <li>会場は「地下競馬場」(東京と同じ大きさ。世界の一番下に建てる)。行けるのは裏パスポートのランク {@code ug.visitRank} 以上の人</li>
 * <li>レースは難しく、登録料はとても高く、賞金は莫大。1つのレースに出せる頭数は {@code ug.maxPerOwner}(既定1頭)</li>
 * <li>出走する相手は、地下にしか出ないダミー馬100頭(年も取らず・引退せず・戦績もつかない。全員が伝説級で、それぞれ専用の異名つき)</li>
 * <li>パスポートを持たない人には、地下のレース・登録・ニュース・記事・結果は一切出ない(出す側が {@link #canSee} で絞る)</li>
 * </ul>
 * 数値はすべて {@link TradeSettings}(「地下競馬」)と、レース・ダミー馬の管理画面から変えられる。
 */
public final class Underground {
    private Underground() {}

    public static final String VENUE_ID = "underground";
    public static final String TEMPLATE = "underground";
    public static final String META = "undergroundSeeded1", META_VENUE = "undergroundVenue1";
    public static final String RACE_PREFIX = "ug_";
    public static final String DUMMY_NOTE = "地下競馬のダミー馬";

    /** 記事・ニュースを作っている間だけ true(その間に書かれたものに「地下」の印がつく)。 */
    private static final ThreadLocal<Boolean> CTX = new ThreadLocal<>();
    public static boolean ctx() { return Boolean.TRUE.equals(CTX.get()); }
    public static void ctx(boolean on) { if (on) CTX.set(Boolean.TRUE); else CTX.remove(); }

    public static boolean on() { return TradeSettings.i("ug.enabled") != 0; }

    // ------------------------------------------------------------------ 種類の判定

    public static boolean isRace(RaceDef d) { return d != null && d.venueType == VenueType.UNDERGROUND; }
    public static boolean isVenue(Venue v) { return v != null && v.type == VenueType.UNDERGROUND; }

    public static boolean isInstance(GameData d, RaceInstance i) {
        return i != null && isRace(d.races.get(i.raceId));
    }

    // ------------------------------------------------------------------ 権利

    private static Map<String, Object> doc(Store s, String uuid) {
        return uuid == null || uuid.isEmpty() ? null : s.getMap(Store.NS_BLACK, uuid);
    }

    /** 裏パスポートを持ったことがあるか(視聴者が買った分も含む)。 */
    public static boolean has(Store s, String uuid) {
        Map<String, Object> m = doc(s, uuid);
        return m != null && Json.b(m, "ever", false);
    }

    public static int rank(Store s, String uuid) {
        Map<String, Object> m = doc(s, uuid);
        if (m == null || !Json.b(m, "ever", false)) return 0;
        return Math.max(1, Math.min(SpecialItems.MAX_RANK, Json.i(m, "rank", 1)));
    }

    /** 地下のレース・ニュース・記事を見られるか(裏パスポートがあり、地下競馬が開いている)。 */
    public static boolean canSee(Store s, String uuid) { return on() && has(s, uuid); }

    /** 地下のレースへ馬を登録できるか。 */
    public static boolean canEnterRace(Store s, String uuid) { return canSee(s, uuid) && rank(s, uuid) >= TradeSettings.i("ug.entryRank"); }

    /** 地下競馬場へ行けるか(ドア・テレポート)。 */
    public static boolean canVisit(Store s, String uuid) { return on() && has(s, uuid) && rank(s, uuid) >= TradeSettings.i("ug.visitRank"); }

    /** 登録できない理由(できるなら null)。 */
    public static String entryBlock(Store s, String uuid) {
        if (!on()) return "いま地下競馬は開いていません";
        if (!has(s, uuid)) return "このレースは見つかりません";
        int need = TradeSettings.i("ug.entryRank");
        if (rank(s, uuid) < need) return "地下競馬への登録には、裏パスポートのランク" + need + "以上が必要です";
        return null;
    }

    // ------------------------------------------------------------------ 視聴者の裏パスポート

    /** 視聴者の裏パスポートの提案の状態。条件を満たしていれば offer=true。 */
    public static Map<String, Object> viewerOffer(GameData d, String uuid, long now) {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean viewer = Viewers.isViewer(uuid);
        long price = TradeSettings.l("ug.viewerPrice");
        int needW = TradeSettings.i("ug.viewerWatch"), needB = TradeSettings.i("ug.viewerBets");
        long w = viewer ? d.badges.count(uuid, "watch") : 0, b = viewer ? d.badges.count(uuid, "bets") : 0;
        boolean has = has(d.store, uuid);
        Map<String, Object> m = doc(d.store, uuid);
        long declined = m == null ? 0 : Json.l(m, "ugDeclined", 0);
        long gap = TradeSettings.l("ug.viewerRepeatHours") * 3_600_000L;
        boolean cool = declined <= 0 || now - declined >= gap;
        boolean ok = viewer && on() && TradeSettings.i("ug.viewerSale") != 0 && !has && w >= needW && b >= needB;
        out.put("has", has);
        out.put("offer", ok && cool);
        out.put("eligible", ok);
        out.put("price", price);
        out.put("watch", w); out.put("needWatch", needW);
        out.put("bets", b); out.put("needBets", needB);
        out.put("rank", TradeSettings.i("ug.viewerRank"));
        return out;
    }

    /**
     * 視聴者の画面に渡す分。サプライズなので、持っているか(has)と、いま買う場面か(offer。このときだけ値段)だけ。
     * 条件の数や進み具合・「もうすぐ買える」などは、出さない。
     */
    public static Map<String, Object> viewerPublic(Map<String, Object> o) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean offer = Json.b(o, "offer", false);
        m.put("has", Json.b(o, "has", false));
        m.put("offer", offer);
        if (offer) m.put("price", Json.l(o, "price", 0));
        return m;
    }

    /** 「いまはいい」: しばらくは出さない。 */
    public static void viewerDecline(GameData d, String uuid, long now) {
        if (!Viewers.isViewer(uuid)) return;
        Map<String, Object> m = doc(d.store, uuid);
        if (m == null) m = new LinkedHashMap<>();
        m.put("ugDeclined", now);
        d.store.putMap(Store.NS_BLACK, uuid, m);
    }

    /** 視聴者が裏パスポートを買う。条件を満たしていないと買えない。返りは null=成功 / 理由。 */
    public static String viewerBuy(GameData d, Economy eco, String uuid, long now) {
        if (!Viewers.isViewer(uuid)) return "視聴者のアカウントではありません";
        Map<String, Object> o = viewerOffer(d, uuid, now);
        if (Json.b(o, "has", false)) return "もう裏パスポートを持っています";
        if (!on() || TradeSettings.i("ug.viewerSale") == 0) return "いまは取り扱っていません";
        if (!Json.b(o, "eligible", false)) return "まだ条件を満たしていません(観戦" + o.get("needWatch") + "レース・馬券" + o.get("needBets") + "枚)";
        long price = Json.l(o, "price", 0);
        if (!eco.withdraw(uuid, price)) return "所持金が足りません(" + Money.fmt(price) + ")";
        Map<String, Object> m = doc(d.store, uuid);
        if (m == null) m = new LinkedHashMap<>();
        m.put("ever", true); m.put("rank", Math.max(1, Math.min(SpecialItems.MAX_RANK, TradeSettings.i("ug.viewerRank")))); m.put("since", now); m.put("viaViewer", true);
        m.remove("ugDeclined");
        d.store.putMap(Store.NS_BLACK, uuid, m);
        d.kpi.log("black_passport", uuid, "", null, price, "viewer buy", "black", now);
        return null;
    }

    // ------------------------------------------------------------------ 初期データ

    private static RaceDef race(String id, String name, Surface sf, int dist, long feeOku100, long prizeOku100, String glory, String desc) {
        RaceDef d = new RaceDef();
        d.id = id; d.name = name; d.grade = Grade.G1; d.venueType = VenueType.UNDERGROUND; d.surface = sf; d.distance = dist;
        d.ageRule = AgeRule.THREE_UP; d.setsSenior = false;
        d.entryFee = feeOku100 * 1_000_000L;      // 100万G単位で書く(150 → 1億5,000万G)
        d.prize = prizeOku100 * 1_000_000L;
        d.minField = 12; d.maxField = 16;
        d.comLevel = 1050;
        d.gloryTitle = glory; d.description = desc; d.winSkillPoints = 200;
        d.prizeShare = new double[] { 0.60, 0.20, 0.10, 0.06, 0.04 };
        return d;
    }

    /** 地下競馬の初期レース。登録料はとても高く、賞金は莫大(管理画面のレースの画面で、いつでも変えられる)。 */
    public static List<RaceDef> races() {
        List<RaceDef> l = new ArrayList<>();
        l.add(race("ug_magma_sprint", "溶岩スプリント", Surface.TURF, 1200, 150, 3000, "灼熱の疾風", "地下で最も速い者を決める短距離戦。登録料も賞金も地上の比ではない。"));
        l.add(race("ug_styx_mile", "冥河マイル", Surface.TURF, 1600, 200, 4000, "冥河の渡し守", "三途の川を渡るように、一瞬の判断が命運を分けるマイル戦。"));
        l.add(race("ug_obsidian_cup", "黒曜の裁き", Surface.TURF, 2000, 300, 6000, "黒曜の審判", "黒曜石の走路で行われる、地下の中距離の頂上戦。"));
        l.add(race("ug_abyss_dirt", "奈落ダート", Surface.DIRT, 1800, 250, 5000, "奈落の覇者", "奈落の底を駆けるダート戦。踏み込んだら戻れない。"));
        l.add(race("ug_inferno_long", "業火の長距離", Surface.TURF, 3000, 400, 8000, "業火の走者", "燃える大地を長く走り抜ける、地下で最も過酷な長距離戦。"));
        l.add(race("ug_hades_derby", "冥府ダービー", Surface.TURF, 2400, 500, 10000, "冥府の王子", "地下の世代戦。ここを勝った馬の名は、闇市で語り継がれる。"));
        l.add(race("ug_deep_dirt", "深淵ダート王", Surface.DIRT, 2100, 400, 9000, "深淵の主", "深い闇の中、砂を蹴って走るダートの王決定戦。"));
        RaceDef last = race("ug_overlord", "冥王杯", Surface.TURF, 2500, 800, 20000, "冥王", "地下競馬の最高峰。予選にあたる地下のレースを1つ勝った馬だけが出られる。");
        last.requiredWins.addAll(List.of("ug_magma_sprint", "ug_styx_mile", "ug_obsidian_cup", "ug_abyss_dirt", "ug_inferno_long", "ug_hades_derby", "ug_deep_dirt"));
        last.requiredWinsNote = "地下の予選(冥王杯以外の地下のレース)を1つ勝った馬だけが出られます";
        last.minField = 14;
        l.add(last);
        return l;
    }

    private static Titles.TitleDef title(String id, String name, String desc, Titles.TitleDef.Kind k, long th, long rewardG, int color, String... targets) {
        Titles.TitleDef t = new Titles.TitleDef();
        t.id = id; t.name = name; t.description = desc; t.kind = k; t.threshold = th; t.rewardG = rewardG; t.color = color;
        t.targets.addAll(Arrays.asList(targets));
        return t;
    }

    /** 地下の異名(称号)。地下のレースを勝つと、そのレースの異名がつく。 */
    public static List<Titles.TitleDef> titles() {
        List<Titles.TitleDef> l = new ArrayList<>();
        Titles.TitleDef.Kind rw = Titles.TitleDef.Kind.RACE_WIN;
        long r = 200_000_000L;
        l.add(title("ug_t_sprint", "灼熱の疾風", "溶岩スプリントを勝った", rw, 1, r, 0xFF7043, "ug_magma_sprint"));
        l.add(title("ug_t_mile", "冥河の渡し守", "冥河マイルを勝った", rw, 1, r, 0x4DD0E1, "ug_styx_mile"));
        l.add(title("ug_t_cup", "黒曜の審判", "黒曜の裁きを勝った", rw, 1, r * 2, 0x9575CD, "ug_obsidian_cup"));
        l.add(title("ug_t_dirt", "奈落の覇者", "奈落ダートを勝った", rw, 1, r * 2, 0x8D6E63, "ug_abyss_dirt"));
        l.add(title("ug_t_long", "業火の走者", "業火の長距離を勝った", rw, 1, r * 3, 0xFF5722, "ug_inferno_long"));
        l.add(title("ug_t_derby", "冥府の王子", "冥府ダービーを勝った", rw, 1, r * 4, 0xBA68C8, "ug_hades_derby"));
        l.add(title("ug_t_deep", "深淵の主", "深淵ダート王を勝った", rw, 1, r * 3, 0x607D8B, "ug_deep_dirt"));
        l.add(title("ug_t_lord", "冥王", "冥王杯を勝った。地下の頂点", rw, 1, r * 10, 0xFFD54F, "ug_overlord"));
        l.add(title("ug_t_all", "地下を統べる者", "地下のすべてのレースを勝った", Titles.TitleDef.Kind.ALL_RACES_WIN, 1, r * 25, 0xE040FB,
                "ug_magma_sprint", "ug_styx_mile", "ug_obsidian_cup", "ug_abyss_dirt", "ug_inferno_long", "ug_hades_derby", "ug_deep_dirt", "ug_overlord"));
        return l;
    }

    public static Titles.CrownDef crown() {
        Titles.CrownDef c = new Titles.CrownDef();
        c.id = "ug_crown"; c.name = "地下八冠"; c.description = "地下競馬の8つのレースをすべて勝った、伝説の馬";
        c.raceIds.addAll(List.of("ug_magma_sprint", "ug_styx_mile", "ug_obsidian_cup", "ug_abyss_dirt", "ug_inferno_long", "ug_hades_derby", "ug_deep_dirt", "ug_overlord"));
        c.titleName = "地下八冠"; c.rewardG = 5_000_000_000L; c.rewardSkillPoints = 500; c.hallOfFame = true;
        return c;
    }

    /** 50頭のダミー馬の {名前, 異名, 見た目}(1頭ずつ専用。異名は見た目に合わせてあり、使い回さない)。 */
    static final String[][] DUMMY_NAMES = {
        {"ブラックオーバーロード", "漆黒の覇王", "overlord#0"}, {"ナイトモナーク", "夜闇の帝王", "overlord#1"}, {"ダークソブリン", "暗黒の君主", "overlord#2"}, {"エボニーカイザー", "黒檀の皇帝", "overlord#3"}, {"ヘルブレイズ", "業火の暴君", "overlord#4"},
        {"グリーンブラスター", "爆ぜる緑影", "creeper#0"}, {"フューズスプリンター", "導火線の韋駄天", "creeper#1"}, {"モスバースト", "苔むした爆走", "creeper#2"}, {"スニークボマー", "背後に轟く者", "creeper#3"},
        {"アイアンタイタン", "鉄塊の守護者", "golem#0"}, {"ストーンガーディアン", "石壁の番人", "golem#1"}, {"ヴァインコロッサス", "蔦まとう巨像", "golem#2"}, {"ポピーキーパー", "花を抱く巨人", "golem#3"},
        {"エンドウィング", "終焉を翔ける翼", "dragon#0"}, {"ヴォイドドレイク", "虚空の飛竜", "dragon#1"}, {"パープルブレス", "紫煙の吐息", "dragon#2"}, {"オブシディアンワイバーン", "黒曜の翼竜", "dragon#3"}, {"スターフォールウィング", "星降る竜翼", "dragon#4"},
        {"セレスティアルウィング", "天空の白翼", "pegasus#0"}, {"クラウドランナー", "雲海を駆ける者", "pegasus#1"}, {"シルバーフェザー", "銀羽の天馬", "pegasus#2"}, {"ドーンペガサス", "暁を告げる翼", "pegasus#3"},
        {"ツインホーンデビル", "双角の黒馬", "bicorn#0"}, {"ネザーバイコーン", "冥界の双角", "bicorn#1"}, {"ブラッドホーン", "血濡れの二本角", "bicorn#2"}, {"エクリプスホーン", "日蝕の角持ち", "bicorn#3"},
        {"ホーリーホーン", "聖角の貴婦人", "unicorn#0"}, {"クリスタルユニコーン", "水晶の一角獣", "unicorn#1"}, {"ミスティックホーン", "霧を裂く一角", "unicorn#2"}, {"アメジストホーン", "紫晶の聖獣", "unicorn#3"},
        {"ボーンナイト", "白骨の騎士", "skeleton#0"}, {"ラトルファントム", "カタカタ鳴る亡霊", "skeleton#1"}, {"スカルロード", "骸の貴公子", "skeleton#2"}, {"ボーンブレイカー", "骨砕きの暴れ馬", "skeleton#3"},
        {"ゾンビーロード", "蘇りの王", "zombie#0"}, {"グールランナー", "墓場の疾走者", "zombie#1"}, {"ロットステッド", "腐れ駆ける屍馬", "zombie#2"},
        {"マグマクラウン", "溶岩の冠", "magma#0"}, {"イグニスヴォルト", "焔の雷", "magma#1"}, {"バーニングソウル", "燃え盛る魂", "magma#2"}, {"ヴォルケーノゴッド", "噴火の神", "magma#3"},
        {"フロストバロン", "凍てつく男爵", "frost#0"}, {"ダイヤモンドヘル", "氷獄の金剛", "frost#1"}, {"ブリザードクイーン", "吹雪の女帝", "frost#2"}, {"アイスレクイエム", "氷柱の鎮魂歌", "frost#3"},
        {"スペクターウィング", "亡霊の翼", "wraith#0"}, {"レイスハウンド", "怨霊の猟犬", "wraith#1"}, {"ペイルホース", "蒼ざめた馬", "wraith#2"}, {"ファントムロア", "幻影の咆哮", "wraith#3"}, {"グリムリーパー", "刈り取る影", "wraith#4"},
    };

    /** 追加の50頭: マイクラ既存の敵モデル(クリーパー・アイアンゴーレム・エンダードラゴン・クモ・ラヴェジャー・ホグリン・ファントム)を、色・模様を変えて使う。{名前, 異名, 見た目}。 */
    static final String[][] DUMMY_NAMES_MOB = {
        {"スカーレットフューズ", "緋色の導火線", "mob:creeper#0"}, {"ネザークリーパー", "獄炎の爆ぜ者", "mob:creeper#1"}, {"アイスクラッカー", "凍てつく爆弾魔", "mob:creeper#2"}, {"ゴールドバースト", "黄金の起爆者", "mob:creeper#3"}, {"ミッドナイトフューズ", "真夜中の導火線", "mob:creeper#4"}, {"ペイルボマー", "色褪せた爆走", "mob:creeper#5"}, {"ピンクパニック", "桃色の大惨事", "mob:creeper#6"},
        {"コッパーガーディアン", "銅像の守護者", "mob:iron_golem#0"}, {"ラストタイタン", "錆びた巨人", "mob:iron_golem#1"}, {"ゴールドコロッサス", "黄金の巨像", "mob:iron_golem#2"}, {"ブラックスチール", "黒鉄の番人", "mob:iron_golem#3"}, {"クリムゾンゴーレム", "紅蓮の鉄人", "mob:iron_golem#4"}, {"アズールウォール", "蒼穹の城壁", "mob:iron_golem#5"}, {"モスジャイアント", "苔むす巨神", "mob:iron_golem#6"},
        {"ヴォイドサーペント", "虚空の竜王", "mob:ender_dragon#0"}, {"クリムゾンドレイク", "紅蓮の飛竜", "mob:ender_dragon#1"}, {"エメラルドウィング", "翠玉の翼竜", "mob:ender_dragon#2"}, {"ゴールドドラゴン", "黄金の覇竜", "mob:ender_dragon#3"}, {"フロストワイバーン", "氷嵐の竜", "mob:ender_dragon#4"}, {"ミッドナイトドレイク", "夜天の竜", "mob:ender_dragon#5"}, {"ソーラーレックス", "太陽を喰らう竜", "mob:ender_dragon#6"}, {"ホワイトドラゴン", "白銀の竜帝", "mob:ender_dragon#7"},
        {"スカーレットウィドウ", "緋の黒後家", "mob:spider#0"}, {"ヴェノムクロウラー", "猛毒の這い手", "mob:spider#1"}, {"アイスタランチュラ", "氷晶の八脚", "mob:spider#2"}, {"ゴールドウィーバー", "黄金の織り手", "mob:spider#3"}, {"ゴーストスパイダー", "白き糸の亡霊", "mob:spider#4"}, {"ネザーウィドウ", "獄炎の八本脚", "mob:spider#5"}, {"パープルフェイト", "紫紺の運命糸", "mob:spider#6"},
        {"ストームライノ", "嵐を呼ぶ猛獣", "mob:ravager#0"}, {"ラヴァクラッシャー", "溶岩の突進者", "mob:ravager#1"}, {"ボーンライノ", "白骨の破城槌", "mob:ravager#2"}, {"ゴールドライノ", "黄金の破壊者", "mob:ravager#3"}, {"ミッドナイトホーン", "暗夜の獣王", "mob:ravager#4"}, {"ヴァインバッファロー", "蔦まとう暴れ牛", "mob:ravager#5"}, {"フロストクラッシュ", "氷河の猛進", "mob:ravager#6"},
        {"クリムゾンボア", "紅蓮の猪王", "mob:hoglin#0"}, {"ゴールドタスク", "黄金牙", "mob:hoglin#1"}, {"ブラックバーサーカー", "黒き狂戦士", "mob:hoglin#2"}, {"ボーンタスク", "白牙の暴君", "mob:hoglin#3"}, {"ネザーハンマー", "獄界の鉄槌", "mob:hoglin#4"}, {"ブルーボア", "蒼き突進", "mob:hoglin#5"}, {"モスタスク", "苔牙の古猪", "mob:hoglin#6"},
        {"ナイトメアウィング", "悪夢の翼", "mob:phantom#0"}, {"ゴールデンファントム", "黄金の幻翼", "mob:phantom#1"}, {"クリムゾンバット", "紅の夜行者", "mob:phantom#2"}, {"エメラルドミラージュ", "翠の蜃気楼", "mob:phantom#3"}, {"ホワイトゴースト", "純白の亡霊翼", "mob:phantom#4"}, {"ソウルフレア", "魂炎の滑空者", "mob:phantom#5"}, {"ヴァイオレットナイト", "菫色の夜襲", "mob:phantom#6"},
    };

    /** 地下のダミー馬の表(馬の見た目の50頭 + マイクラの敵モデルの50頭)。 */
    static String[][] allDummyRows() {
        String[][] a = new String[DUMMY_NAMES.length + DUMMY_NAMES_MOB.length][];
        System.arraycopy(DUMMY_NAMES, 0, a, 0, DUMMY_NAMES.length);
        System.arraycopy(DUMMY_NAMES_MOB, 0, a, DUMMY_NAMES.length, DUMMY_NAMES_MOB.length);
        return a;
    }

    /** 地下専用のダミー馬100頭(馬の見た目50 + マイクラの敵モデル50)。同じ引数なら毎回同じ顔ぶれになる。全員が伝説級で、それぞれ専用の異名を持つ。 */
    public static List<DummyHorse> dummies(SkillLibrary lib) {
        List<DummyHorse> out = new ArrayList<>();
        Rng rng = new Rng(0x0DEAD5EEDL);
        Set<String> used = new HashSet<>();
        int[] dists = {1200, 1600, 2000, 2400, 3000};
        String[][] rows = allDummyRows();
        for (int i = 0; i < rows.length; i++) {
            Surface sf = i % 3 == 2 ? Surface.DIRT : Surface.TURF;
            int dist = dists[i % dists.length];
            double level = DummyHorse.Cls.UNDERGROUND.baseLevel * (0.97 + rng.nextDouble() * 0.11);
            Entrant e = ComHorses.build(level, true, 0.35, sf, dist, rng, lib, used);
            DummyHorse d = new DummyHorse();
            d.id = "d_underground_" + String.format("%03d", i + 1);
            d.name = rows[i][0]; d.nickname = rows[i][1]; d.look = rows[i][2]; d.cls = DummyHorse.Cls.UNDERGROUND; d.note = DUMMY_NOTE;
            d.stats = e.stats; d.style = e.style; d.skills = e.skills; d.silks = e.silks; d.temper = e.temper; d.jockeyName = "";
            // 伝説級: どの馬場・距離・脚質でも A 以上、得意なところは S
            Aptitudes a = Aptitudes.all(Apt.A);
            a.turf = sf == Surface.TURF ? Apt.S : Apt.A; a.dirt = sf == Surface.DIRT ? Apt.S : Apt.A;
            switch (DistanceType.of(dist)) { case SPRINT: a.sprint = Apt.S; break; case MILE: a.mile = Apt.S; break; case MIDDLE: a.middle = Apt.S; break; default: a.longD = Apt.S; }
            switch (d.style) { case NIGE: a.nige = Apt.S; break; case SENKO: a.senko = Apt.S; break; case SASHI: a.sashi = Apt.S; break; default: a.oikomi = Apt.S; }
            d.apt = a;
            used.add(d.name);
            out.add(d);
        }
        return out;
    }

    private static final String META_LOOKS = "ug_looks_v1";

    /**
     * すでに作ってあるダミー馬(地下の50頭)を、見た目つきの名前・異名に1度だけ置き換える(IDは d_underground_001〜050 のまま、能力はそのまま)。
     * 管理画面で名前を直してあっても置き換わる。適用済みなら false。
     */
    public static boolean applyLooks(GameData d) {
        if (d.store.getMap(Store.NS_META, META_LOOKS) != null) return false;
        int n = 0;
        for (int i = 0; i < DUMMY_NAMES.length; i++) {
            DummyHorse h = d.dummies.get("d_underground_" + String.format("%03d", i + 1));
            if (h == null || (h.look != null && !h.look.isEmpty())) continue;
            h.name = DUMMY_NAMES[i][0]; h.nickname = DUMMY_NAMES[i][1]; h.look = DUMMY_NAMES[i][2];
            d.saveDummy(h); n++;
        }
        d.store.putMap(Store.NS_META, META_LOOKS, Json.map("done", true, "updated", n));
        return true;
    }

    private static final String META_MOBS = "ug_mobs_v1";

    /** すでにあるワールドに、マイクラの敵モデルの見た目のダミー馬50頭(d_underground_051〜100)を1度だけ足す。足した数を返す(適用済みなら -1)。 */
    public static int applyMobs(GameData d) {
        if (d.store.getMap(Store.NS_META, META_MOBS) != null) return -1;
        int n = 0;
        for (DummyHorse h : dummies(d.skills)) if (!d.dummies.containsKey(h.id)) { d.saveDummy(h); n++; }
        d.store.putMap(Store.NS_META, META_MOBS, Json.map("done", true, "added", n));
        return n;
    }

    /** 初期データ(レース・異名・三冠・ダミー馬)を、既存のワールドにも1度だけ入れる。同じIDは上書きしない。入れたレースの数を返す(適用済みなら -1)。 */
    public static int applyOnce(GameData d) {
        if (d.store.getMap(Store.NS_META, META) != null) return -1;
        int n = 0;
        for (RaceDef r : races()) if (!d.races.containsKey(r.id)) { d.saveRace(r); n++; }
        for (Titles.TitleDef t : titles()) if (!d.titles.containsKey(t.id)) d.saveTitle(t);
        Titles.CrownDef c = crown();
        if (!d.crowns.containsKey(c.id)) d.saveCrown(c);
        boolean any = false;
        for (DummyHorse h : d.dummies.values()) if (h.cls == DummyHorse.Cls.UNDERGROUND) { any = true; break; }
        if (!any) for (DummyHorse h : dummies(d.skills)) if (!d.dummies.containsKey(h.id)) d.saveDummy(h);
        d.store.putMap(Store.NS_META, META, Json.map("done", true, "added", n));
        return n;
    }

    /** 地下競馬場のデータ(ローテーションつき)がなければ1度だけ作る。管理画面で消したものは、あとから作り直さない。作ったら true。 */
    public static boolean ensureVenue(GameData d) { return createVenue(d, false); }

    /** force=true なら、管理者が一度消していても(META_VENUE があっても)作る。建設コマンド・管理タブレットから。 */
    public static boolean createVenue(GameData d, boolean force) {
        if (d.venues.containsKey(VENUE_ID) || (!force && d.store.getMap(Store.NS_META, META_VENUE) != null)) return false;
        VenueTemplates.Template t = VenueTemplates.get(TEMPLATE);
        if (t == null) return false;
        Venue v = VenueTemplates.createVenue(t, VENUE_ID, "地下競馬場");
        List<String> rot = new ArrayList<>();
        for (RaceDef r : races()) if (d.races.containsKey(r.id)) rot.add(r.id);
        // 最後の冥王杯は、予選のあとに来るよう末尾に。同じ順で2周目も入れて、待ちを短くする
        v.rotation = rot;
        d.saveVenue(v);
        d.store.putMap(Store.NS_META, META_VENUE, Json.map("done", true));
        return true;
    }
}
