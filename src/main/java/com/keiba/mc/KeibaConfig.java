package com.keiba.mc;

import net.neoforged.neoforge.common.ModConfigSpec;

/** サーバー設定(config/keiba-common.toml)。 */
public final class KeibaConfig {
    private KeibaConfig() {
    }

    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.ConfigValue<String> STORAGE_TYPE, JDBC_URL, JDBC_USER, JDBC_PASSWORD, JDBC_TABLE,
            JSON_DIR;
    public static final ModConfigSpec.BooleanValue WEB_ENABLED;
    public static final ModConfigSpec.IntValue WEB_PORT;
    public static final ModConfigSpec.ConfigValue<String> WEB_BIND, WEB_TOKEN, WEB_PUBLIC_URL, WEB_ORIGINS;
    public static final ModConfigSpec.BooleanValue WEB_TRUST_PROXY;
    public static final ModConfigSpec.DoubleValue YEAR_HOURS, TRAIN_SCALE;
    public static final ModConfigSpec.IntValue TRAIN_COOLDOWN_MIN, FEED_COOLDOWN_MIN, REST_COOLDOWN_MIN;
    public static final ModConfigSpec.IntValue LOOK_AHEAD;
    public static final ModConfigSpec.IntValue T_REGISTRATION, T_PREP, T_TRANSFER, T_STABLE, T_PADDOCK, T_GATE,
            T_RESULT, T_BACK;
    public static final ModConfigSpec.IntValue EMERALD_TO_G, STARTING_G, STARTER_FOAL_PRICE, FORECAST_SIMS;
    public static final ModConfigSpec.BooleanValue ASYNC_PREPARE;
    public static final ModConfigSpec.LongValue PUBLIC_MONEY;
    public static final ModConfigSpec.DoubleValue METERS_PER_BLOCK;
    public static final ModConfigSpec.BooleanValue RUN_WITHOUT_PLAYERS, TELEPORT_FALLBACK;
    public static final ModConfigSpec.BooleanValue KPI_ENABLED, PROTECT_ENABLED, PROTECT_HORSES, PROTECT_FARMS,
            STAFF_ENABLED, PROTECT_FIRE_TICK_OFF, PROTECT_NO_MONSTERS;
    public static final ModConfigSpec.BooleanValue RANCH_BUILD_ENABLED, RANCH_WORLD_CLOCK, RANCH_HORSES_MOVE;
    public static final ModConfigSpec.BooleanValue TRADE_ENABLED, SALE_NPCS, SALE_SEATS_SIT;
    public static final ModConfigSpec.IntValue SALE_NPC_RANGE;
    public static final ModConfigSpec.IntValue RANCH_MOVE_FEE, RANCH_MOVE_COOLDOWN_H, RANCH_SPACING, RANCH_RINGS;
    public static final ModConfigSpec.IntValue KPI_RETENTION_DAYS, KPI_RACE_LOG_MAX, PROTECT_FARM_RADIUS,
            PROTECT_VENUE_PADDING, PROTECT_BYPASS_OP_LEVEL, SPECTATORS, SPECTATOR_RANGE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("保存先").push("storage");
        STORAGE_TYPE = b.comment("json(既定) または mysql(JDBC)。mysql の場合はJDBCドライバがクラスパスに必要").define("type", "json");
        JSON_DIR = b.comment("jsonの保存ディレクトリ(サーバールートからの相対)").define("jsonDir", "keiba-data");
        JDBC_URL = b.define("jdbcUrl", "jdbc:mysql://localhost:3306/keiba?useSSL=false&characterEncoding=utf8");
        JDBC_USER = b.define("jdbcUser", "keiba");
        JDBC_PASSWORD = b.define("jdbcPassword", "");
        JDBC_TABLE = b.define("table", "keiba_kv");
        b.pop();
        b.comment("管理Webページ").push("web");
        WEB_ENABLED = b.define("enabled", true);
        WEB_PORT = b.defineInRange("port", 8765, 1, 65535);
        WEB_BIND = b.comment("公開する場合のみ 0.0.0.0 にする(トークン認証はあるが、HTTPSではない)").define("bindAddress", "127.0.0.1");
        WEB_TOKEN = b.comment("空なら初回起動時に自動生成して書き戻す").define("token", "");
        WEB_PUBLIC_URL = b.comment("プレイヤーに案内するマイページのアドレス(例 http://play.example.com:8765)。空ならポート番号だけ案内する")
                .define("publicUrl", "");
        WEB_ORIGINS = b.comment(
                "別のホストに置いた画面(React/Tauri/静的ホスティング)から呼ぶことを許すオリジン。カンマ区切り 例: https://keiba.example.com  ※サーバーのIPを隠すには、画面は別ホストに置き、このAPIはCloudflare Tunnel等の後ろに置いて bindAddress を 127.0.0.1 のままにする")
                .define("allowedOrigins", "");
        WEB_TRUST_PROXY = b.comment(
                "リバースプロキシ/トンネルの後ろで動かすとき true(IP制限を CF-Connecting-IP / X-Forwarded-For で行う)。直接公開しているときは false のまま")
                .define("trustProxy", false);
        b.pop();
        b.comment("ゲーム設定").push("game");
        YEAR_HOURS = b.comment("馬の1歳 = 実時間何時間か").defineInRange("yearHours", 12.0, 0.05, 1000.0);
        TRAIN_COOLDOWN_MIN = b.comment("訓練のクールタイム(分)。1頭ごと。一度訓練したらこの時間は訓練できない").defineInRange("trainCooldownMinutes", 60,
                0, 10080);
        FEED_COOLDOWN_MIN = b.comment("エサを与えるクールタイム(分)。1頭ごと").defineInRange("feedCooldownMinutes", 60, 0, 10080);
        REST_COOLDOWN_MIN = b.comment("放牧(休養)のクールタイム(分)。1頭ごと").defineInRange("restCooldownMinutes", 60, 0, 10080);
        TRAIN_SCALE = b.comment("訓練で伸びる量の倍率。クールタイムを長くしたぶん成長が遅くなるので、必要なら上げる").defineInRange("trainingGainScale", 1.0,
                0.1, 20.0);
        METERS_PER_BLOCK = b.comment("競馬場の縮尺。1ブロックが何mか(2.0なら1900mのコースは約950ブロック)").defineInRange("metersPerBlock", 2.0,
                0.5, 10.0);
        RUN_WITHOUT_PLAYERS = b.comment("参加者がいなくてもCOM馬だけで開催する(馬券は買える)").define("runWithoutPlayers", true);
        TELEPORT_FALLBACK = b.comment("NPCの輸送が間に合わないとき瞬間移動で補完する").define("teleportFallback", true);
        FORECAST_SIMS = b.comment("予想印・オッズ用のモンテカルロ試行回数").defineInRange("forecastSims", 200, 20, 2000);
        ASYNC_PREPARE = b.comment("受付終了時の重い予想計算を別スレッドで行う(サーバーのカクつき防止)。結果は同じ").define("asyncRacePrepare", true);
        PUBLIC_MONEY = b.comment("COM客の売上(券種ごと)").defineInRange("publicMoneyPerType", 300_000L, 0L, 1_000_000_000L);
        b.pop();
        b.comment("経済(G=ゲーム内通貨)").push("economy");
        EMERALD_TO_G = b.comment("エメラルド1個 = 何G").defineInRange("emeraldToG", 300_000, 1, 1_000_000_000);
        STARTING_G = b.comment("初回ログイン時にもらうG").defineInRange("startingG", 3_000_000, 0, 2_000_000_000);
        STARTER_FOAL_PRICE = b.defineInRange("starterFoalPrice", 1_500_000, 0, 2_000_000_000);
        b.pop();
        b.comment("KPI・行動ログ(管理Webの「KPI」タブで見られる)").push("kpi");
        KPI_ENABLED = b.comment("プレイヤーの行動・レース詳細を記録する").define("enabled", true);
        KPI_RETENTION_DAYS = b.comment("行動ログを残す日数(日ごとの集計とユーザー累計は残る)").defineInRange("retentionDays", 30, 1, 3650);
        KPI_RACE_LOG_MAX = b.comment("レース詳細(出走表・着順・払戻・実況)を残す件数").defineInRange("raceLogMax", 500, 10, 5000);
        b.pop();
        b.comment("破壊防止(競馬場・牧場・馬・NPC)").push("protection");
        PROTECT_ENABLED = b.comment("競馬場の範囲でブロックの破壊・設置・爆発・ピストン・液体・Mobの破壊を防ぐ").define("enabled", true);
        PROTECT_HORSES = b.comment("競馬馬とNPCを無敵にして、攻撃・ダメージ・乗っ取りを防ぐ").define("protectHorsesAndNpcs", true);
        PROTECT_FARMS = b.comment("馬の牧場(馬を迎えた場所)の周りも保護する").define("protectFarms", true);
        PROTECT_FARM_RADIUS = b.comment("牧場として保護する半径(ブロック)").defineInRange("farmRadius", 24, 4, 128);
        PROTECT_VENUE_PADDING = b.comment("競馬場の外側に余裕として保護する幅(ブロック)").defineInRange("venuePadding", 48, 0, 256);
        PROTECT_FIRE_TICK_OFF = b
                .comment(
                        "ワールド全体の火の延焼を止める(26.4ではゲームルール fire_spread_radius_around_player を0にする。doFireTickは廃止)。木材・葉の多い競馬場を火事から確実に守る最終手段(他の場所でも火が燃え広がらなくなる)。通常は着いた火を保護区域内で即消すので不要")
                .define("disableFireSpread", false);
        PROTECT_NO_MONSTERS = b.comment("競馬場・牧場の範囲では敵Mobを自然スポーンさせない").define("noMonsterSpawn", true);
        PROTECT_BYPASS_OP_LEVEL = b.comment("この権限レベル以上のクリエイティブプレイヤーは保護区域でも編集できる。-1で誰も編集できない")
                .defineInRange("bypassOpLevel", 2, -1, 4);
        b.pop();
        b.comment("牧場(1人1つまで。自動で建築。レベルが上がるほど豪華に)").push("ranch");
        RANCH_BUILD_ENABLED = b.comment("牧場の自動建築を有効にする(false なら新規・改築・引っ越しの申請を受け付けても工事しない)").define("enabled", true);
        RANCH_WORLD_CLOCK = b.comment("馬の1日の予定をマイクラの時刻(昼夜)に合わせる。false なら現実の時刻").define("useWorldClock", true);
        RANCH_HORSES_MOVE = b.comment("馬を予定表どおりに厩舎・放牧場・放牧地へ歩かせる").define("horsesFollowSchedule", true);
        RANCH_MOVE_FEE = b.comment("引っ越し代(G)").defineInRange("moveFee", 3_000_000, 0, 2_000_000_000);
        RANCH_MOVE_COOLDOWN_H = b.comment("次の引っ越しまでの時間(時間)").defineInRange("moveCooldownHours", 24, 0, 8760);
        RANCH_SPACING = b.comment("牧場の中心どうしの最小距離(ブロック)。最大の牧場が約67ブロックなので72以上").defineInRange("spacing", 96, 72, 1024);
        RANCH_RINGS = b.comment("自動で土地を探すとき、スポーン地点の周りを何周まで探すか").defineInRange("searchRings", 40, 2, 200);
        b.pop();
        b.comment("競馬場のスタッフと観客NPC").push("npc");
        STAFF_ENABLED = b.comment("競馬場に受付・店員・厩舎員・調教師・係員を常駐させる(いなくなったら自動で補充)").define("staff", true);
        SPECTATORS = b.comment("馬券が発売されているレースで、馬券を買って観戦する観客NPCの人数(0で無効)。すでに config がある場合は、ここを書き換えないと増えない").defineInRange("spectators", 32, 0, 120);
        SPECTATOR_RANGE = b.comment("プレイヤーがこの距離(ブロック)以内にいるときだけ観客を出す").defineInRange("spectatorRange", 128, 16, 512);
        b.pop();
        b.comment("開催タイミング(秒)").push("timing");
        LOOK_AHEAD = b.comment("先のレースまで出走登録を受け付ける数(競馬場ごと)。3なら「いま受付中+次+その次」まで登録できる。出走は受付締切の順").defineInRange("lookAhead",
                3, 1, 10);
        T_REGISTRATION = b.defineInRange("registration", 480, 5, 86400);
        T_PREP = b.defineInRange("prep", 120, 1, 86400);
        T_TRANSFER = b.defineInRange("transfer", 120, 1, 86400);
        T_STABLE = b.defineInRange("stable", 60, 1, 86400);
        T_PADDOCK = b.defineInRange("paddock", 600, 1, 86400);
        T_GATE = b.defineInRange("gate", 60, 1, 86400);
        T_RESULT = b.defineInRange("result", 60, 1, 86400);
        T_BACK = b.defineInRange("back", 120, 1, 86400);
        b.pop();
        b.comment("コンピューター馬主・セール会場・売買サイト(細かい数値は管理画面の「取引の設定」で変えられます)").push("trade");
        TRADE_ENABLED = b.comment("コンピューター馬主・セール・売買を有効にする").define("enabled", true);
        SALE_NPCS = b.comment("セール会場に司会・受け取り係・コンピューター馬主のNPCを出す").define("npcs", true);
        SALE_SEATS_SIT = b.comment("会場の観覧席を右クリックすると座って入札画面が開く(falseなら座らずに画面だけ開く)").define("seatsSit", true);
        SALE_NPC_RANGE = b.comment("プレイヤーがこの距離(ブロック)以内にいるときだけ会場のNPCと馬を動かす").defineInRange("npcRange", 160, 32, 512);
        b.pop();
        SPEC = b.build();
    }
}
