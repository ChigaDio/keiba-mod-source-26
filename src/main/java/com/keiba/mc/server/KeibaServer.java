package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.world.TrackBuilder;
import com.keiba.web.WebAdmin;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.security.SecureRandom;

/** サーバー側のゲーム状態をまとめて持つ。サーバー起動中だけ get() が non-null。 */
public final class KeibaServer {
    static final Logger LOG = LoggerFactory.getLogger("keiba");
    private static KeibaServer INSTANCE;

    public static KeibaServer get() {
        return INSTANCE;
    }

    private final MinecraftServer server;
    private Store store;
    private GameData data;
    private Economy economy;
    private Scheduler scheduler;
    private RaceDirector director;
    private RanchService ranch;
    private UiService ui;
    private WebAdmin web;
    private AbuseService abuse;
    private AutoRaces autoRaces;
    private Accounts fallbackAccounts;
    private RanchSites fallbackSites;
    private com.keiba.mc.world.RanchBuilder ranchBuilder;
    private RanchLife life;
    private TradeHub hub;
    private com.keiba.web.TradeApi tradeApi;
    private SaleStage stage;
    private com.keiba.mc.world.SaleHallBuilder hallBuilder;
    private FarmStage farmStage;
    private com.keiba.mc.world.FarmBuilder farmBuilder;
    private ExchangeService exchange;
    private com.keiba.mc.world.ExchangeBuilder exchangeBuilder;
    private BabelService babelService;
    private com.keiba.mc.world.BabelBuilder babelBuilder;
    private Backup backup;
    private int tickCount;
    private final com.keiba.mc.world.SpectatorService crowd = new com.keiba.mc.world.SpectatorService(this);
    private final StateBars bars = new StateBars(this);
    private final TipsterService tipsters = new TipsterService(this);
    private final BlackService black = new BlackService(this);
    private final com.keiba.mc.world.VisionService vision = new com.keiba.mc.world.VisionService(this);
    private final com.keiba.mc.world.VenueStaff staff = new com.keiba.mc.world.VenueStaff(this);
    private final UgEventDirector ugEvents = new UgEventDirector(this);
    private final WorldEventDirector worldEvents = new WorldEventDirector(this);
    private final LogPusher logPusher = new LogPusher(this);
    private final java.util.Map<java.util.UUID, Long> joinedAt = new java.util.concurrent.ConcurrentHashMap<>();

    private KeibaServer(MinecraftServer s) {
        this.server = s;
    }

    public com.keiba.mc.world.SpectatorService crowd() {
        return crowd;
    }

    public com.keiba.mc.world.VisionService vision() {
        return vision;
    }

    public UgEventDirector ugEvents() {
        return ugEvents;
    }

    public com.keiba.mc.world.VenueStaff staff() {
        return staff;
    }

    public RanchLife life() {
        return life;
    }

    /** コンピューター馬主・セール・売買(無効のときは null)。 */
    public TradeHub trade() {
        return hub;
    }

    public com.keiba.web.TradeApi tradeApi() {
        return tradeApi;
    }

    public StateBars bars() {
        return bars;
    }

    public SaleStage stage() {
        return stage;
    }

    public com.keiba.mc.world.SaleHallBuilder hallBuilder() {
        return hallBuilder;
    }

    public FarmStage farmStage() {
        return farmStage;
    }

    public com.keiba.mc.world.FarmBuilder farmBuilder() {
        return farmBuilder;
    }

    public ExchangeService exchange() {
        return exchange;
    }

    public BabelService babel() {
        return babelService;
    }

    private JobService jobService;

    public JobService jobs() {
        if (jobService == null) jobService = new JobService(this);
        return jobService;
    }

    private WildService wildService;

    /** 野生馬(馬探屋)のゲーム側。 */
    public WildService wild() {
        if (wildService == null) wildService = new WildService(this);
        return wildService;
    }

    private PaddockService paddockService;

    /** 馬探放牧ブロックのゲーム側。 */
    public PaddockService paddock() {
        if (paddockService == null) paddockService = new PaddockService(this);
        return paddockService;
    }

    private TrainService trainService;

    /** ジョブ訓練場のゲーム側。 */
    public TrainService train() {
        if (trainService == null) trainService = new TrainService(this);
        return trainService;
    }

    private ConciergeService conciergeService;

    /** バベルの塔のコンシェルジュ・倉庫番。 */
    public ConciergeService concierge() {
        if (conciergeService == null) conciergeService = new ConciergeService(this);
        return conciergeService;
    }

    /** 新聞を渡す(ルームサービス)。出ている新聞がどの競馬場にもなければ理由を返す。成功は null。 */
    public String givePaperTo(net.minecraft.server.level.ServerPlayer sp) {
        for (Venue v : data.venues.values()) {
            RaceFactory.Prepared pr = paperRace(v);
            if (pr == null) continue;
            java.util.Map<String, Object> face = PaperFace.build(pr, now());
            if (face == null) continue;
            net.minecraft.world.item.ItemStack st = com.keiba.mc.item.ModItems.makePaper(face);
            if (!sp.getInventory().add(st)) sp.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
            return null;
        }
        return "出走表の確定した次のレースがありません";
    }

    private GangService gangService;

    /** ギャング(組織・手下)のゲーム側。 */
    public GangService gang() {
        if (gangService == null) gangService = new GangService(this);
        return gangService;
    }

    private BankService bankService;
    private com.keiba.mc.world.BankBuilder bankBuilder;

    /** 銀行のゲーム側(窓口・金庫・警備員・死亡時の没収)。 */
    public BankService bank() {
        if (bankService == null) bankService = new BankService(this);
        return bankService;
    }

    public com.keiba.mc.world.BankBuilder bankBuilder() {
        if (bankBuilder == null) bankBuilder = new com.keiba.mc.world.BankBuilder(this);
        return bankBuilder;
    }

    private com.keiba.mc.world.TrainingBuilder trainBuilder;

    public com.keiba.mc.world.TrainingBuilder trainBuilder() {
        if (trainBuilder == null) trainBuilder = new com.keiba.mc.world.TrainingBuilder(this);
        return trainBuilder;
    }

    public com.keiba.mc.world.BabelBuilder babelBuilder() {
        return babelBuilder;
    }

    public com.keiba.mc.world.ExchangeBuilder exchangeBuilder() {
        return exchangeBuilder;
    }

    /** 牧場の土地・注文の管理(Webと同じもの。Webが動いていないときだけ自前)。 */
    public RanchSites sites() {
        return web != null ? web.ranch().sites
                : (fallbackSites != null ? fallbackSites : (fallbackSites = new RanchSites(data, economy)));
    }

    /** サーバーに入った/出たを行動ログへ(退出時の amount はプレイ時間のミリ秒)。 */
    public void logJoin(net.minecraft.server.level.ServerPlayer p) {
        long n = now();
        joinedAt.put(p.getUUID(), n);
        if (data != null)
            data.kpi.log("join", p.getStringUUID(), p.getGameProfile().name(), null, 0, "", "mc", n);
    }

    public void logLeave(net.minecraft.server.level.ServerPlayer p) {
        long n = now();
        Long t = joinedAt.remove(p.getUUID());
        if (data != null)
            data.kpi.log("leave", p.getStringUUID(), p.getGameProfile().name(), null, t == null ? 0 : n - t, "",
                    "mc", n);
    }

    private void logLeaveAll(long n) {
        for (java.util.Map.Entry<java.util.UUID, Long> e : joinedAt.entrySet())
            data.kpi.log("leave", e.getKey().toString(), Players.nameOf(data, e.getKey().toString()), null,
                    n - e.getValue(), "(サーバー停止)", "mc", n);
        joinedAt.clear();
    }

    public MinecraftServer server() {
        return server;
    }

    public Store store() {
        return store;
    }

    public GameData data() {
        return data;
    }

    public Economy economy() {
        return economy;
    }

    public Scheduler scheduler() {
        return scheduler;
    }

    public RaceDirector director() {
        return director;
    }

    public RanchService ranch() {
        return ranch;
    }

    public UiService ui() {
        return ui;
    }

    public WebAdmin web() {
        return web;
    }

    /** 荒らし対策・全体通知(ゲーム側)。 */
    public AbuseService abuse() {
        return abuse;
    }

    public AutoRaces autoRaces() {
        return autoRaces;
    }

    /** ログイン用アカウント。Web が動いていればその Accounts(セッションを共有するため)。 */
    public Accounts accounts() {
        return web != null ? web.accounts()
                : (fallbackAccounts != null ? fallbackAccounts : (fallbackAccounts = new Accounts(store)));
    }

    /** 馬データを書き換える処理(Webの牧場操作・自動レース)と同じ鍵。 */
    public Object ranchLock() {
        return web != null ? web.ranch() : this;
    }

    /** チャットに出す秘密(パスワード・トークン)の伏せ字。コピーボタンで本物が入る。 */
    public static final String MASK = "********";

    /** 公開アドレス(末尾の / なし)。コンフィグの公開URLが空なら、サーバーのアドレスの代わりの目印を入れる。 */
    public String webBase() {
        String u = KeibaConfig.WEB_PUBLIC_URL.get();
        if (u == null || u.isBlank())
            u = "http://<サーバーのアドレス>:" + KeibaConfig.WEB_PORT.get();
        while (u.endsWith("/"))
            u = u.substring(0, u.length() - 1);
        return u;
    }

    /** プレイヤーに案内するマイページのアドレス。 */
    public String myPageUrl() {
        return webBase() + "/my/";
    }

    /** 管理WebのアドレスにURLトークンをつけたもの(OPだけに見せる)。 */
    public String adminUrl() {
        return webBase() + "/?token=" + KeibaConfig.WEB_TOKEN.get();
    }

    // ---- チャットのクリックできるボタン(コピー・開く・コマンド実行)
    private static net.minecraft.network.chat.Component btn(String label, net.minecraft.network.chat.ClickEvent click,
            String hover) {
        return net.minecraft.network.chat.Component.literal("§b[" + label + "]").withStyle(st -> st.withClickEvent(click)
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(
                        net.minecraft.network.chat.Component.literal(hover))));
    }

    public static net.minecraft.network.chat.Component copyBtn(String label, String text) {
        return btn(label, new net.minecraft.network.chat.ClickEvent.CopyToClipboard(text), "クリックでクリップボードにコピー");
    }

    public static net.minecraft.network.chat.Component runBtn(String label, String command, String hover) {
        return btn(label, new net.minecraft.network.chat.ClickEvent.RunCommand(command), hover);
    }

    /** ブラウザで開くボタン。アドレスが目印のまま(<...>)だと開けないので、そのときは null。 */
    public static net.minecraft.network.chat.Component openBtn(String label, String url) {
        try {
            if (url.contains("<"))
                return null;
            return btn(label, new net.minecraft.network.chat.ClickEvent.OpenUrl(java.net.URI.create(url)), "クリックでブラウザを開く");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 説明文のうしろに、ボタンを並べた1行のメッセージ。null のボタンは飛ばす。 */
    public static net.minecraft.network.chat.Component line(String text, net.minecraft.network.chat.Component... buttons) {
        net.minecraft.network.chat.MutableComponent m = net.minecraft.network.chat.Component.literal(text);
        for (net.minecraft.network.chat.Component b : buttons)
            if (b != null)
                m.append(net.minecraft.network.chat.Component.literal(" ")).append(b);
        return m;
    }

    public BlackService black() {
        return black;
    }

    public TipsterService tipsters() {
        return tipsters;
    }

    public long now() {
        return System.currentTimeMillis();
    }

    public ServerLevel levelOf(Venue v) {
        try {
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, Identifier.parse(v.dimension));
            ServerLevel lv = server.getLevel(key);
            return lv != null ? lv : server.overworld();
        } catch (RuntimeException e) {
            return server.overworld();
        }
    }

    // ------------------------------------------------------------------ 起動・停止

    public static void start(MinecraftServer s) {
        KeibaServer k = new KeibaServer(s);
        try {
            k.init();
            INSTANCE = k;
        } catch (Throwable t) {
            LOG.error("[keiba] 初期化に失敗しました。MODは無効のままです", t);
        }
    }

    public static void stop() {
        KeibaServer k = INSTANCE;
        INSTANCE = null;
        if (k == null)
            return;
        try {
            if (k.web != null)
                k.web.stop();
        } catch (Throwable ignored) {
        }
        try {
            if (k.director != null)
                k.director.shutdown();
        } catch (Throwable ignored) {
        }
        try {
            k.crowd.shutdown();
            k.bars.clearAll();
            k.tipsters.shutdown();
        } catch (Throwable ignored) {
        }
        try {
            if (k.data != null) {
                long n = k.now();
                k.logLeaveAll(n);
                k.data.kpi.flush(n);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (k.store != null)
                k.store.close();
        } catch (Throwable ignored) {
        }
    }

    private void init() {
        // --- 設定をコアへ反映 ---
        Training.CFG.yearMs = (long) (KeibaConfig.YEAR_HOURS.get() * 3600_000L);
        Training.baseYearMs = Training.CFG.yearMs;
        Training.CFG.cooldownMs = KeibaConfig.TRAIN_COOLDOWN_MIN.get() * 60_000L;
        Training.CFG.feedCooldownMs = KeibaConfig.FEED_COOLDOWN_MIN.get() * 60_000L;
        Training.CFG.restCooldownMs = KeibaConfig.REST_COOLDOWN_MIN.get() * 60_000L;
        Training.CFG.scale = KeibaConfig.TRAIN_SCALE.get();
        RanchService.starterFoalPrice = KeibaConfig.STARTER_FOAL_PRICE.get();
        RanchService.emeraldToG = KeibaConfig.EMERALD_TO_G.get();
        RanchService.startingG = KeibaConfig.STARTING_G.get();

        Kpi.enabled = KeibaConfig.KPI_ENABLED.get();
        Kpi.retentionDays = KeibaConfig.KPI_RETENTION_DAYS.get();
        Kpi.raceLogMax = KeibaConfig.KPI_RACE_LOG_MAX.get();

        // --- 保存先 ---
        if ("mysql".equalsIgnoreCase(KeibaConfig.STORAGE_TYPE.get())) {
            store = new JdbcStore(KeibaConfig.JDBC_URL.get(), KeibaConfig.JDBC_USER.get(),
                    KeibaConfig.JDBC_PASSWORD.get(), KeibaConfig.JDBC_TABLE.get());
            LOG.info("[keiba] 保存先: JDBC");
        } else {
            Path dir = server.getServerDirectory().resolve(KeibaConfig.JSON_DIR.get());
            store = new JsonFileStore(dir, true);
            LOG.info("[keiba] 保存先: {}", dir.toAbsolutePath());
        }
        data = new GameData(store);
        data.load();
        data.mc = new McItems(server);   // ファンレターの贈り物・請求書のアイテム(持ち物の確認と受け渡し)
        economy = new Economy(store);
        ensureDefaultVenues();

        // --- スケジューラ ---
        scheduler = new Scheduler(data, economy);
        try { gang(); } catch (Throwable t) { LOG.error("[keiba] gang init", t); }
        scheduler.yearMs = Training.CFG.yearMs;
        scheduler.forecastSims = KeibaConfig.FORECAST_SIMS.get();
        scheduler.publicMoneyPerType = KeibaConfig.PUBLIC_MONEY.get();
        scheduler.runWithoutPlayers = KeibaConfig.RUN_WITHOUT_PLAYERS.get();
        scheduler.asyncPrepare = KeibaConfig.ASYNC_PREPARE.get();
        scheduler.lookAhead = KeibaConfig.LOOK_AHEAD.get();
        Scheduler.Timing t = scheduler.timing;
        t.registration = KeibaConfig.T_REGISTRATION.get() * 1000L;
        t.prep = KeibaConfig.T_PREP.get() * 1000L;
        t.transfer = KeibaConfig.T_TRANSFER.get() * 1000L;
        t.stable = KeibaConfig.T_STABLE.get() * 1000L;
        t.paddock = KeibaConfig.T_PADDOCK.get() * 1000L;
        t.gate = KeibaConfig.T_GATE.get() * 1000L;
        t.result = KeibaConfig.T_RESULT.get() * 1000L;
        t.back = KeibaConfig.T_BACK.get() * 1000L;

        ranch = new RanchService(this);
        ui = new UiService(this);
        director = new RaceDirector(this);
        scheduler.hooks = director;
        scheduler.load(now());
        director.resume();
        autoRaces = new AutoRaces(data, economy);
        autoRaces.yearMs = Training.CFG.yearMs;
        autoRaces.notifier = (uuid, msg) -> ranch.notifyOwner(uuid, "§6[競馬] §f" + msg);
        autoRaces.load(now());
        Ops.init(data.store, now());   // 営業時間の世界時計(馬の年齢など)を使い始める時刻。初めてならいまを記録する
        opsGate = new OpsGate(this);

        if (KeibaConfig.TRADE_ENABLED.get()) {
            try {
                hub = new TradeHub(data, economy, scheduler, autoRaces);
                hub.load(now());
                hub.seedDefaults(now());
                tradeApi = new com.keiba.web.TradeApi(data, economy);
                tradeApi.setHub(hub);
                stage = new SaleStage(this);
                stage.install();
                hallBuilder = new com.keiba.mc.world.SaleHallBuilder(this);
                farmStage = new FarmStage(this);
                farmBuilder = new com.keiba.mc.world.FarmBuilder(this);
                exchange = new ExchangeService(this);
                exchangeBuilder = new com.keiba.mc.world.ExchangeBuilder(this);
                babelService = new BabelService(this);
                babelBuilder = new com.keiba.mc.world.BabelBuilder(this);
                LOG.info("[keiba] コンピューター馬主 {}人、セール会場 {}か所", hub.cpus.list().size(), hub.sales.venues().size());
            } catch (Throwable tradeError) {
                LOG.error("[keiba] 取引機能の初期化に失敗しました。取引機能は無効のままです", tradeError);
                hub = null;
                tradeApi = null;
                stage = null;
                hallBuilder = null;
                farmStage = null;
                farmBuilder = null;
                exchange = null;
                exchangeBuilder = null;
                babelService = null;
                babelBuilder = null;
            }
        }

        startWeb();
        initRanchSites();
        LOG.info("[keiba] 起動しました(競馬場 {}、レース定義 {})", data.venues.size(), data.races.size());
    }

    /** 牧場の土地まわりの設定をコアへ反映し、建築と馬の暮らしを用意する。 */
    private void initRanchSites() {
        RanchSites.moveFee = KeibaConfig.RANCH_MOVE_FEE.get();
        RanchSites.moveCooldownMs = KeibaConfig.RANCH_MOVE_COOLDOWN_H.get() * 3_600_000L;
        RanchSites.spacing = KeibaConfig.RANCH_SPACING.get();
        RanchSites.maxRings = KeibaConfig.RANCH_RINGS.get();
        try {
            BlockPos sp = server.overworld().getLevelData().getRespawnData().pos();
            RanchSites.landX = sp.getX();
            RanchSites.landZ = sp.getZ();
        } catch (RuntimeException ignored) {
        }
        // 競馬場の近く・ワールドの端は避ける
        RanchSites.blocked = (x, z) -> {
            try {
                if (com.keiba.mc.world.Protection.nearVenue(this, "minecraft:overworld", x, z, 64))
                    return true;
                net.minecraft.world.level.border.WorldBorder wb = server.overworld().getWorldBorder();
                return !wb.isWithinBounds(x - 48, z - 48) || !wb.isWithinBounds(x + 48, z + 48);
            } catch (RuntimeException e) {
                return false;
            }
        };
        life = new RanchLife(this);
        life.updateClock();
        ranchBuilder = new com.keiba.mc.world.RanchBuilder(this);
        ranchBuilder.recover();
    }

    /** 初回だけ、中央(東京)と地方(大井)の競馬場データを用意する(ワールドへの建設は /keiba venue generate)。 */
    private void ensureDefaultVenues() {
        boolean any = false;
        for (Venue v0 : data.venues.values())
            if (!com.keiba.core.Underground.isVenue(v0) && !com.keiba.core.CustomRaces.isVenue(v0))
                any = true;
        if (any) {
            com.keiba.core.Underground.ensureVenue(data);
            com.keiba.core.CustomRaces.ensureVenue(data);
            return;
        }
        String[][] defs = { { "tokyo", "tokyo", "東京競馬場" }, { "ooi", "ooi", "大井競馬場" } };
        for (String[] d : defs) {
            VenueTemplates.Template tpl = VenueTemplates.get(d[1]);
            if (tpl == null)
                continue;
            Venue v = VenueTemplates.createVenue(tpl, d[0], d[2]);
            v.rotation = DefaultRaces.defaultRotation(v, data.racesList());
            data.saveVenue(v);
        }
        com.keiba.core.Underground.ensureVenue(data);   // 地下競馬場のデータ(建設は /keiba underground build)
        com.keiba.core.CustomRaces.ensureVenue(data);   // カスタム競馬場のデータ(建設は /keiba custom build)
    }

    private void startWeb() {
        try {
            startWeb0();
        } finally {
            // 管理Webが無効・失敗でも、チャット・破壊の対策と全体通知(ゲーム側)は動かす
            try {
                abuse = new AbuseService(server, data, web);
            } catch (Throwable t) {
                LOG.warn("[keiba] 荒らし対策を起動できませんでした: {}", t.toString());
            }
        }
    }

    private void startWeb0() {
        initBackup();
        if (!KeibaConfig.WEB_ENABLED.get())
            return;
        String token = KeibaConfig.WEB_TOKEN.get();
        if (token == null || token.isBlank()) {
            byte[] b = new byte[18];
            new SecureRandom().nextBytes(b);
            token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);
            KeibaConfig.WEB_TOKEN.set(token);
            KeibaConfig.SPEC.save();
            LOG.info("[keiba] 管理Webのトークンを自動生成しました(/keiba web token で確認できます)");
        }
        try {
            web = new WebAdmin(data, scheduler, economy, token, KeibaConfig.WEB_PORT.get());
            web.setBindAddress(KeibaConfig.WEB_BIND.get());
            web.setAllowedOrigins(java.util.Arrays.asList(KeibaConfig.WEB_ORIGINS.get().split(",")));
            web.setTrustProxy(KeibaConfig.WEB_TRUST_PROXY.get());
            web.setGuardLog(server.getServerDirectory().resolve("logs").resolve("keiba-guard.log")); // fail2ban
                                                                                                     // が読む(docs/ALMALINUX.md)
            web.setLogger(LOG::info);
            web.setAutoRaces(autoRaces);
            if (backup != null)
                web.setBackup(backup);
            if (hub != null)
                web.setTradeHub(hub);
            web.start();
        } catch (Throwable t) { // jdk.httpserver が無い JRE など
            LOG.warn("[keiba] 管理Webを起動できませんでした: {}", t.toString());
            web = null;
        }
    }

    // ------------------------------------------------------------------ バックアップ

    /** ゲームのデータとワールドを世代バックアップする。zipを作る間だけワールドの保存を止め、直前に全部ディスクへ書き出す(/save-off 相当)。 */
    private void initBackup() {
        try {
            Path dataDir = server.getServerDirectory().resolve(KeibaConfig.JSON_DIR.get());
            Path world = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath()
                    .normalize();
            backup = new Backup(dataDir, server.getServerDirectory().resolve("keiba-backups"), world);
            final java.util.Map<ServerLevel, Boolean> prev = new java.util.HashMap<>();
            backup.hook = new Backup.Hook() {
                public void beforeSnapshot() {
                    onServerThread(() -> {
                        server.saveEverything(true, true, false);
                        for (ServerLevel l : server.getAllLevels()) {
                            prev.put(l, l.noSave);
                            l.noSave = true;
                        }
                    });
                }

                public void afterSnapshot() {
                    onServerThread(() -> {
                        for (java.util.Map.Entry<ServerLevel, Boolean> e : prev.entrySet())
                            e.getKey().noSave = e.getValue();
                        prev.clear();
                    });
                }
            };
            // 「復元して再起動」: 予約を書いたあとサーバーを止める。起動スクリプト(Docker)、または次の手動起動のときに復元が展開される
            backup.restartRequest = () -> {
                Thread t = new Thread(() -> {
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException ignore) {
                    }
                    server.halt(false);
                }, "keiba-restart");
                t.setDaemon(true);
                t.start();
            };
            LOG.info("[keiba] バックアップ: {} (ワールド {})", backup.backupDir, world);
        } catch (Throwable t) {
            LOG.warn("[keiba] バックアップを準備できませんでした: {}", t.toString());
            backup = null;
        }
    }

    private void onServerThread(Runnable r) {
        if (server.isSameThread()) {
            r.run();
            return;
        }
        try {
            server.submit(r).get(120, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException("サーバーの処理を待てませんでした: " + e);
        }
    }

    public Backup backup() {
        return backup;
    }

    // ------------------------------------------------------------------ 新聞スタンド

    /** この場所に一番近い競馬場(同じディメンション)。 */
    public Venue venueNear(ServerLevel lv, BlockPos pos) {
        String dim = lv.dimension().identifier().toString();
        Venue best = null;
        double bd = Double.MAX_VALUE;
        for (Venue v : data.venues.values()) {
            if (!dim.equals(v.dimension) || v.origin == null || v.origin.length < 3)
                continue;
            int[] c = v.spots.containsKey("stand") ? v.spots.get("stand") : v.origin;
            double d = Math.pow(c[0] - pos.getX(), 2) + Math.pow(c[2] - pos.getZ(), 2);
            if (d < bd) {
                bd = d;
                best = v;
            }
        }
        return best;
    }

    /** いま新聞を出せるレース(出走表が確定していて、まだ結果発表前)。無ければ null。 */
    public RaceFactory.Prepared paperRace(Venue v) {
        for (RaceInstance i : scheduler.activeOf(v.id)) {
            if (i.state.ordinal() < RaceInstance.State.PREP.ordinal()
                    || i.state.ordinal() > RaceInstance.State.RACING.ordinal())
                continue;
            RaceFactory.Prepared pr = scheduler.prepared(i.id);
            if (pr != null && pr.paper != null)
                return pr;
        }
        return null;
    }

    /** 新聞スタンドの右クリック: 今のレースの競馬新聞を無料で1部渡す(同じレースのものを持っていれば渡さない)。 */
    public void givePaper(net.minecraft.server.level.ServerPlayer sp, BlockPos pos) {
        Venue v = venueNear(sp.level(), pos);
        if (v == null) {
            sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("§e近くに競馬場が見つかりません"));
            return;
        }
        RaceFactory.Prepared pr = paperRace(v);
        if (pr == null) {
            sp.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal("§e新聞は出走表の確定後に出ます。次のレースの出走登録が終わるまでお待ちください"));
            return;
        }
        net.minecraft.world.entity.player.Inventory inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (pr.inst.id.equals(com.keiba.mc.item.ModItems.paperInst(inv.getItem(i)))) {
                sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("§eこのレースの新聞はすでにお持ちです。右クリックで広げて読めます"));
                return;
            }
        }
        java.util.Map<String, Object> face = PaperFace.build(pr, now());
        if (face == null)
            return;
        net.minecraft.world.item.ItemStack st = com.keiba.mc.item.ModItems.makePaper(face);
        if (!inv.add(st))
            sp.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
        sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("§a競馬新聞を受け取りました(無料)。右クリックで広げて読めます"));
    }

    // ------------------------------------------------------------------ tick

    /**
     * 地下競馬場を建てる(コマンド・管理タブレット共通)。データが無ければ作り、ワールドの最下層に生成する。
     * 戻りは、できないときの理由(成功なら null)。
     */
    public String buildUnderground(net.minecraft.server.level.ServerLevel lv, net.minecraft.core.BlockPos at, int rot,
            java.util.function.Consumer<String> say) {
        if (TrackBuilder.busy())
            return "別の競馬場を生成中です";
        if (!lv.dimension().equals(net.minecraft.world.level.Level.OVERWORLD))
            return "地下競馬場は、オーバーワールドでだけ建てられます(世界の最下層に掘るため)";
        com.keiba.core.Underground.createVenue(data, true);
        com.keiba.core.Venue v = data.venues.get(com.keiba.core.Underground.VENUE_ID);
        if (v == null)
            return "地下競馬場のデータを作れませんでした";
        TrackBuilder.generate(lv, v, at, rot, say, null);
        return null;
    }

    /**
     * カスタム競馬場(東京と同じ見た目・内馬場は湖)を建てる(コマンド・管理タブレット共通)。
     * 戻りは、できないときの理由(成功なら null)。
     */
    public String buildCustom(net.minecraft.server.level.ServerLevel lv, net.minecraft.core.BlockPos at, int rot,
            java.util.function.Consumer<String> say) {
        if (TrackBuilder.busy())
            return "別の競馬場を生成中です";
        com.keiba.core.CustomRaces.ensureVenue(data);
        com.keiba.core.Venue v = data.venues.get(com.keiba.core.CustomRaces.VENUE_ID);
        if (v == null)
            return "カスタム競馬場のデータを作れませんでした";
        TrackBuilder.generate(lv, v, at, rot, say, null);
        return null;
    }

    private long ugEffectAt;

    /** 地下競馬場の中にいる人に、耐火(マグマブロックで火傷しない)をつける。1秒ごと。 */
    private void tickUnderground() {
        if (server == null)
            return;
        com.keiba.core.Venue ug = null;
        for (com.keiba.core.Venue v : data.venues.values())
            if (com.keiba.core.Underground.isVenue(v) && v.origin != null && v.origin.length == 3)
                ug = v;
        if (ug == null)
            return;
        net.minecraft.server.level.ServerLevel lv = levelOf(ug);
        if (lv == null)
            return;
        int by = ug.origin[1];
        for (net.minecraft.server.level.ServerPlayer p : lv.players()) {
            if (p.getY() < by - 8 || p.getY() > by + 60)
                continue; // 世界の最下層にいる人だけ
            p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE,
                    260, 0, true, false, true));
        }
    }

    private OpsGate opsGate;

    /** 営業時間の外で、管理人以外のログインを止める(ログイン直後に呼ぶ)。キックしたら true。 */
    public boolean kickIfClosed(net.minecraft.server.level.ServerPlayer p) { return opsGate != null && opsGate.kickIfClosed(p, now()); }

    /** 建設の仕事だけを進める(営業時間の外でも止めない)。 */
    private void tickBuilds() {
        try {
            com.keiba.mc.world.Protection.tick(server);
        } catch (Throwable t) {
            LOG.error("[keiba] Protection.tick", t);
        }
        try {
            TrackBuilder.tickJobs(server);
        } catch (Throwable t) {
            LOG.error("[keiba] TrackBuilder", t);
        }
        if (KeibaConfig.RANCH_BUILD_ENABLED.get() && ranchBuilder != null) {
            try {
                ranchBuilder.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] ranchBuilder", t);
            }
        }
        if (hallBuilder != null) {
            try {
                hallBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] hallBuilder", t);
            }
        }
        if (farmBuilder != null) {
            try {
                farmBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] farmBuilder", t);
            }
        }
        if (exchangeBuilder != null) {
            try {
                exchangeBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] exchangeBuilder", t);
            }
        }
        try {
            trainBuilder().tick();
        } catch (Throwable t) {
            LOG.error("[keiba] trainBuilder", t);
        }
        try {
            bankBuilder().tick();
        } catch (Throwable t) {
            LOG.error("[keiba] bankBuilder", t);
        }
        if (babelBuilder != null) {
            try {
                babelBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] babelBuilder", t);
            }
        }
    }

    /** ServerTickEvent.Post から毎tick。 */
    public void tick() {
        tickCount++;
        if (opsGate != null && opsGate.gate(now(), tickCount)) {   // 営業時間の外は、ゲームの処理をすべて止める
            tickBuilds();   // ただし建設(競馬場・牧場・セール会場・バベルなど)は管理者の作業なので、営業時間の外でも進める
            return;
        }
        try {
            director.tick();
        } catch (Throwable t) {
            LOG.error("[keiba] director.tick", t);
        }
        try {
            com.keiba.mc.world.Protection.tick(server);
        } catch (Throwable t) {
            LOG.error("[keiba] Protection.tick", t);
        }
        try {
            TrackBuilder.tickJobs(server);
        } catch (Throwable t) {
            LOG.error("[keiba] TrackBuilder", t);
        }
        if (KeibaConfig.RANCH_BUILD_ENABLED.get() && ranchBuilder != null) {
            try {
                ranchBuilder.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] ranchBuilder", t);
            }
        }
        if (tickCount % 20 == 0) {
            try {
                tickUnderground();
            } catch (Throwable t) {
                LOG.error("[keiba] tickUnderground", t);
            }
        }
        if (tickCount % 20 == 0 && abuse != null) {
            try {
                abuse.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] abuse.tick", t);
            }
        }
        if (tickCount % 20 == 0) {
            long now = now();
            try {
                scheduler.tick(now);
            } catch (Throwable t) {
                LOG.error("[keiba] scheduler.tick", t);
            }
            try {
                synchronized (ranchLock()) {
                    autoRaces.tick(now);
                }
            } catch (Throwable t) {
                LOG.error("[keiba] autoRaces.tick", t);
            }
            try {
                synchronized (ranchLock()) {
                    ranch.tick(now);
                }
            } catch (Throwable t) {
                LOG.error("[keiba] ranch.tick", t);
            }
            if (hub != null) {
                try {
                    synchronized (ranchLock()) {
                        hub.tick(now);
                    }
                } catch (Throwable t) {
                    LOG.error("[keiba] trade.tick", t);
                }
            }
            try {
                data.kpi.tick(now);
                data.kpi.sampleOnline(now, server.getPlayerList().getPlayerCount(), 0);   // 同時接続のピーク・平均(30秒に1回まで)
            } catch (Throwable t) {
                LOG.error("[keiba] kpi.tick", t);
            }
            if (backup != null) {
                try {
                    backup.tick(now);
                } catch (Throwable t) {
                    LOG.error("[keiba] backup.tick", t);
                }
            }
            if (life != null) {
                try {
                    life.tick(now);
                } catch (Throwable t) {
                    LOG.error("[keiba] ranchLife.tick", t);
                }
            }
        }
        if (stage != null) {
            try {
                stage.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] sale stage", t);
            }
        }
        if (hallBuilder != null) {
            try {
                hallBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] hallBuilder", t);
            }
        }
        if (farmBuilder != null) {
            try {
                farmBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] farmBuilder", t);
            }
        }
        if (exchangeBuilder != null) {
            try {
                exchangeBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] exchangeBuilder", t);
            }
        }
        try {
            trainBuilder().tick();
        } catch (Throwable t) {
            LOG.error("[keiba] trainBuilder", t);
        }
        try {
            bankBuilder().tick();
        } catch (Throwable t) {
            LOG.error("[keiba] bankBuilder", t);
        }
        if (babelBuilder != null) {
            try {
                babelBuilder.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] babelBuilder", t);
            }
        }
        if (babelService != null) {
            try {
                babelService.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] babel", t);
            }
        }
        if (exchange != null) {
            try {
                exchange.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] exchange", t);
            }
        }
        if (farmStage != null) {
            try {
                farmStage.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] farmStage", t);
            }
        }
        if (tickCount % 20 == 5) {
            try {
                vision.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] vision.tick", t);
            }
        }
        if (tickCount % 20 == 9) {
            try {
                bars.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] bars.tick", t);
            }
        }
        if (tickCount % 20 == 13) {
            try {
                tipsters.tick(System.currentTimeMillis());
                black.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] tipsters.tick", t);
            }
        }
        if (tickCount % 20 == 15) {
            try {
                wild().tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] wild.tick", t);
            }
        }
        if (tickCount % 20 == 9) {
            try {
                gang().tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] gang.tick", t);
            }
        }
        if (tickCount % 20 == 11) {
            try {
                concierge().tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] concierge.tick", t);
            }
        }
        if (tickCount % 20 == 3) {   // 管理Webからの依頼(掃除)
            try {
                java.util.Map<String, Object> rq = data().store.getMap(com.keiba.core.Store.NS_META, "webreq");
                if (rq != null && !rq.isEmpty()) {
                    data().store.putMap(com.keiba.core.Store.NS_META, "webreq", new java.util.LinkedHashMap<>());
                    if (rq.containsKey("sweep"))
                        director().sweepNow();
                }
            } catch (Throwable t) {
                LOG.error("[keiba] webreq", t);
            }
        }
        if (tickCount % 20 == 7) {
            try {
                bank().tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] bank.tick", t);
            }
        }
        if (tickCount % 20 == 5) {
            try {
                paddock().tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] paddock.tick", t);
            }
        }
        if (tickCount % 10 == 5) {
            try {
                jobs().tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] jobs.tick", t);
            }
        }
        if (tickCount % 20 == 3) {
            try {
                logPusher.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] logPusher.tick", t);
            }
        }
        if (tickCount % 20 == 7) {
            try {
                ugEvents.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] ugEvents.tick", t);
            }
        }
        if (tickCount % 20 == 11) {
            try {
                worldEvents.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] worldEvents.tick", t);
            }
        }
        if (tickCount % 10 == 0) {
            try {
                crowd.tick(now());
            } catch (Throwable t) {
                LOG.error("[keiba] crowd.tick", t);
            }
        }
        if (tickCount % 200 == 0) {
            try {
                staff.tick();
            } catch (Throwable t) {
                LOG.error("[keiba] staff.tick", t);
            }
        }
    }
}
