package com.keiba.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** 管理データ(レース・競馬場・種牡馬・CPU馬・異名・三冠・スキル・調教師)のキャッシュ付きリポジトリ。管理画面とゲーム本体が共有する。 */
public final class GameData {
    public final Store store;
    public final SkillLibrary skills = SkillLibrary.withDefaults();
    public final Map<String, RaceDef> races = new ConcurrentHashMap<>();
    public final Map<String, Venue> venues = new ConcurrentHashMap<>();
    public final Map<String, StallionDef> stallions = new ConcurrentHashMap<>();
    public final Map<String, CpuHorseDef> cpuHorses = new ConcurrentHashMap<>();
    public final Map<String, DummyHorse> dummies = new ConcurrentHashMap<>();
    public final Map<String, Titles.TitleDef> titles = new ConcurrentHashMap<>();
    public final Map<String, Titles.CrownDef> crowns = new ConcurrentHashMap<>();
    public final Map<String, Training.Trainer> trainers = new ConcurrentHashMap<>();

    /** KPI・行動ログ。どこからでも data.kpi.log(...) で記録できる。 */
    public final Kpi kpi;

    /** 開催枠(競馬の日・ダービーなど) */
    public final Map<String, EventSlot> slots = new ConcurrentHashMap<>();
    /** ニュース・記録・一口馬主・事務所 */
    public final NewsFeed news;
    public final CustomRaces custom;
    /** ライバル(2頭の関係)とスポーツ紙の記事 */
    public final Rivals rivals;
    public final Articles articles;
    /** ランキング(デイリー・ウィークリー)と、セリ・売買・定期ニュース・ピックアップの記事 */
    public final Boards boards;
    public final Desk desk;
    public final Records records;
    public final Club club;
    public final Badges badges;
    /** キャリーオーバー付きの大型レースの積み立て */
    public final Jackpot jackpot;
    /** シンジケート(種牡馬の共同保有) */
    public final Syndicates syndicates;
    /** 日替わり・週替わりクエスト */
    public final Quests quests;
    /** ファンレター・請求書・左下ログ・Minecraftの持ち物への橋渡し(mc側が入れる。単体サーバーでは null) */
    public final FanLetters letters;
    public final Invoices invoices;
    public final Jobs jobs;
    public final JobCraft craft;
    public final JobScout scout;
    public final WildSpawn wild;
    public final TrainCenter train;
    public final ScoutPaddock paddock;
    public final Bank bank;
    public final Gang gang;
    public final JobBoard board;
    public final JobFacility fac;
    public final JobFair fair;
    public final JobDowns downs;
    public final GameLog log = new GameLog();
    public volatile McBridge mc;
    /** 闇市の裏パスポートを持っているか(請求書・手紙で闇市のアイテムを扱えるか)。 */
    public boolean passportHolder(String uuid) { return Underground.has(store, uuid); }
    /** 地下競馬のイベント(警察の手入れ・査察・ギャング・情報屋・大富豪・闇商人) */
    public final UgEvents ugEvents;
    /** 世界イベント(地下の悪魔の侵略・賞金大感謝祭・種付け強化週間・餌とアイテムの大特価) */
    public final WorldEvents world;
    /** 株(TradeHub が作ると入る)。賞金の配当のためにスケジューラーから使う */
    public volatile Stocks stocks;
    public final Teams teams;
    /** 勝負師(予想屋) */
    public final Tipsters tipsters;

    public GameData(Store store) {
        this.store = store; this.kpi = new Kpi(store);
        this.news = new NewsFeed(store); this.custom = new CustomRaces(this); this.rivals = new Rivals(store); Breeding.rivalHook = (a, b) -> RivalBonus.strength(this.rivals, a, b); this.articles = new Articles(store); this.boards = new Boards(this); this.desk = new Desk(this); this.records = new Records(this); this.club = new Club(this); this.badges = new Badges(this); this.jackpot = new Jackpot(this); this.syndicates = new Syndicates(this); this.quests = new Quests(this); this.ugEvents = new UgEvents(this); this.world = new WorldEvents(this);
        Breeding.eventHook = now -> this.world.breedBonus(now);
        Ranch.discountHook = () -> this.world.discountPct(System.currentTimeMillis()); this.letters = new FanLetters(this); this.invoices = new Invoices(this); this.jobs = new Jobs(this); this.craft = new JobCraft(this); this.wild = new WildSpawn(this); this.scout = new JobScout(this); this.train = new TrainCenter(this); this.paddock = new ScoutPaddock(this); this.bank = new Bank(this); this.gang = new Gang(this); this.board = new JobBoard(this); this.fac = new JobFacility(this); this.fair = new JobFair(this); this.downs = new JobDowns(this); this.teams = new Teams(this); this.tipsters = new Tipsters(this);
    }

    @SuppressWarnings("unchecked")
    public synchronized void load() {
        Money.migrate(store);   // 旧バージョンのワールドの金額を、億単位の目盛りに1度だけ直す
        races.clear(); venues.clear(); stallions.clear(); cpuHorses.clear(); titles.clear(); crowns.clear();
        for (String id : store.ids(Store.NS_RACES)) races.put(id, RaceDef.fromMap(store.getMap(Store.NS_RACES, id)));
        for (String id : store.ids(Store.NS_VENUES)) venues.put(id, Venue.fromMap(store.getMap(Store.NS_VENUES, id)));
        for (String id : store.ids(Store.NS_STALLIONS)) stallions.put(id, StallionDef.fromMap(store.getMap(Store.NS_STALLIONS, id)));
        for (String id : store.ids(Store.NS_CPU)) cpuHorses.put(id, CpuHorseDef.fromMap(store.getMap(Store.NS_CPU, id)));
        dummies.clear();
        for (String id : store.ids(Store.NS_DUMMY)) { Map<String, Object> dm = store.getMap(Store.NS_DUMMY, id); if (dm != null) dummies.put(id, DummyHorse.fromMap(dm)); }
        for (String id : store.ids(Store.NS_TITLES)) titles.put(id, Titles.TitleDef.fromMap(store.getMap(Store.NS_TITLES, id)));
        for (String id : store.ids(Store.NS_CROWNS)) crowns.put(id, Titles.CrownDef.fromMap(store.getMap(Store.NS_CROWNS, id)));
        for (String id : store.ids(Store.NS_SKILLS)) {
            try { skills.register(Skill.fromMap(store.getMap(Store.NS_SKILLS, id))); } catch (RuntimeException ex) { /* 壊れたスキルは無視 */ }
        }
        if (stallions.isEmpty()) for (StallionDef s : StallionDef.defaults()) saveStallion(s);
        if (races.isEmpty()) {
            for (RaceDef r : DefaultRaces.all()) saveRace(r);
            for (Titles.CrownDef c : DefaultRaces.crowns()) saveCrown(c);
            for (Titles.TitleDef t : DefaultRaces.titles()) saveTitle(t);
        }
        slots.clear();
        for (String id : store.ids("slots")) { Map<String, Object> m = store.getMap("slots", id); if (m != null) slots.put(id, EventSlot.fromMap(m)); }
        kpi.loadSettings();
        tipsters.load();
        // クラスごとの事前のダミー馬(既存データにも1度だけ追加する)
        if (store.getMap(Store.NS_META, "dummiesSeeded") == null) {
            seedDummies(TradeSettings.i("dummy.seedPerClass"));
            store.putMap(Store.NS_META, "dummiesSeeded", Json.map("done", true));
        }
        // 「結果だけ自動処理」レースの初期セット(既存データにも1度だけ追加する)
        if (store.getMap(Store.NS_META, "autoRacesSeeded") == null) {
            for (RaceDef r : DefaultRaces.autoRaces()) if (!races.containsKey(r.id)) saveRace(r);
            store.putMap(Store.NS_META, "autoRacesSeeded", Json.map("done", true));
        }
        // 出られるレースの穴を埋める補充レース(2歳未勝利・若駒S・古馬未勝利など)。既存データにも1度だけ追加し、地方競馬場のローテーションにも入れる
        if (store.getMap(Store.NS_META, "ladderGapSeeded2") == null) {
            List<RaceDef> add = DefaultRaces.ladderGapFillers();
            boolean fresh = true;
            for (RaceDef r : add) if (!races.containsKey(r.id)) { saveRace(r); } else fresh = false;
            for (Venue v : venues.values()) {
                if (v.rotation.isEmpty()) continue;
                boolean changed = false;
                for (RaceDef r : add) if (r.venueType == v.type && !v.rotation.contains(r.id)) { v.rotation.add(r.id); changed = true; }
                if (changed) saveVenue(v);
            }
            store.putMap(Store.NS_META, "ladderGapSeeded2", Json.map("done", true));
        }
        // マイナーローカル・ローカル・地方・中央のレースと、称号・三冠の事前データ(既存データにも1度だけ追加。同じIDは上書きしない)
        if (store.getMap(Store.NS_META, "worldPackSeeded") == null) {
            List<RaceDef> add = DefaultRaces.worldPack();
            for (RaceDef r : add) if (!races.containsKey(r.id)) saveRace(r);
            for (Titles.CrownDef c : DefaultRaces.worldCrowns()) if (!crowns.containsKey(c.id)) saveCrown(c);
            for (Titles.TitleDef t : DefaultRaces.worldTitles()) if (!titles.containsKey(t.id)) saveTitle(t);
            for (Venue v : venues.values()) {
                if (v.rotation.isEmpty()) continue;
                boolean changed = false;
                for (RaceDef r : add) if (r.venueType == v.type && !v.rotation.contains(r.id)) { v.rotation.add(r.id); changed = true; }
                if (changed) saveVenue(v);
            }
            store.putMap(Store.NS_META, "worldPackSeeded", Json.map("done", true));
        }
        // レースの作り直し(中央は重賞だけ・地方に新馬〜条件戦・自動レースは新馬と未勝利だけ・実在のレース名をやめる)。既存のワールドにも1度だけ適用
        RaceRebuild.applyOnce(this);
        RaceRebuild.applyMinorOnce(this);   // 自動レースのマイナーローカル(既存のワールドにも1度だけ足す)
        // 中央=G1だけ・地方=G2/G3/ローカルだけ・自動=新馬/未勝利/マイナーローカル、に整える(既存のワールドにも1度だけ)
        if (store.getMap(Store.NS_META, "ladderRule3") == null) {
            for (RaceDef r : new ArrayList<>(races.values())) {
                if (r.venueType == RaceDef.VenueType.CENTRAL && r.grade != Enums.Grade.G1 && r.customId.isEmpty() && !r.auto) {
                    r.venueType = RaceDef.VenueType.LOCAL;
                    r.name = r.name.replace("中央記念", "湾岸記念").replace("中央マイルカップ", "湾岸マイルカップ").replace("中央ダート杯", "湾岸ダート杯");
                    saveRace(r);
                }
            }
            for (Venue v : new ArrayList<>(venues.values())) {
                if (v.rotation.isEmpty() || (v.type != RaceDef.VenueType.CENTRAL && v.type != RaceDef.VenueType.LOCAL)) continue;
                List<String> nr = new ArrayList<>(DefaultRaces.defaultRotation(v, racesList()));
                if (v.type == RaceDef.VenueType.CENTRAL && v.rotation.contains(Jackpot.RACE_ID) && !nr.contains(Jackpot.RACE_ID)) nr.add(Math.max(0, nr.size() / 2), Jackpot.RACE_ID);
                if (!nr.isEmpty()) { v.rotation = nr; saveVenue(v); }
            }
            store.putMap(Store.NS_META, "ladderRule3", Json.map("done", true));
        }
        // 異名・三冠も新しい決まりに(中央のG2・G3の異名を地方の重賞の異名にまとめる。マイナーローカル制覇は自動レース5つに)。手を入れていないものだけ
        if (store.getMap(Store.NS_META, "ladderTitles4") == null) {
            Titles.TitleDef c3 = titles.get("cent_g3_win"), c2 = titles.get("cent_g2_win");
            if (c3 != null && "中央の門番".equals(c3.name)) deleteTitle("cent_g3_win");
            if (c2 != null && "中央の実力者".equals(c2.name)) deleteTitle("cent_g2_win");
            Titles.TitleDef l3 = titles.get("local_g3_win"), l2 = titles.get("local_g2_win");
            if (l3 != null && "地方重賞の初陣".equals(l3.name)) { l3.name = "重賞の初陣"; l3.description = "G3(地方の重賞)を勝った"; for (String id : DefaultRaces.LOCAL_G3_IDS) if (!l3.targets.contains(id)) l3.targets.add(id); saveTitle(l3); }
            if (l2 != null && "地方の実力者".equals(l2.name)) { l2.description = "G2(地方の上の重賞)を勝った"; for (String id : DefaultRaces.LOCAL_G2_IDS) if (!l2.targets.contains(id)) l2.targets.add(id); saveTitle(l2); }
            Titles.CrownDef mf = crowns.get("minor_four");
            if (mf != null && "マイナーの四天王".equals(mf.titleName)) {
                mf.raceIds.clear(); mf.raceIds.addAll(DefaultRaces.MINOR_AUTO_IDS); mf.titleName = "マイナーの五天王"; mf.description = "自動レースのマイナーローカル5つの特別をすべて勝った馬。"; saveCrown(mf);
            }
            store.putMap(Store.NS_META, "ladderTitles4", Json.map("done", true));
        }
        kpi.listener = a -> {   // 行動ログ → オーナーのバッジとクエスト
            String type = (String) a[0], uuid = (String) a[1]; long amount = (Long) a[2], now = (Long) a[3];
            if (uuid == null || uuid.isEmpty() || CpuOwner.isCpu(uuid)) return;
            badges.onKpi(type, uuid, amount, now);
            quests.onKpi(type, uuid, amount, (String) a[4], now);
        };
        Jackpot.applyOnce(this);
        // 東京の大型レース(キャリーオーバー)が、開催の順番から抜けていたら戻す(1度だけ)。順番に1周2回入るようにする
        if (store.getMap(Store.NS_META, "jackpotRestore1") == null) {
            RaceDef jp = races.get(Jackpot.RACE_ID);
            if (jp == null) { jp = Jackpot.defaultRace(); saveRace(jp); }
            for (Venue v : new ArrayList<>(venues.values())) {
                if (!Jackpot.isTokyo(v) || v.rotation.isEmpty()) continue;
                int have = 0; for (String id : v.rotation) if (id.equals(Jackpot.RACE_ID)) have++;
                boolean ch = false;
                while (have < 2) { int at = have == 0 ? v.rotation.size() / 3 : (v.rotation.size() * 2) / 3; v.rotation.add(Math.min(v.rotation.size(), Math.max(0, at)), Jackpot.RACE_ID); have++; ch = true; }
                if (ch) saveVenue(v);
            }
            store.putMap(Store.NS_META, "jackpotRestore1", Json.map("done", true));
        }            // キャリーオーバー付きの大型レース(東京競馬場のローテーションにも1度だけ足す)
        Underground.applyOnce(this);        // 地下競馬(レース・異名・ダミー馬50頭)。既存のワールドにも1度だけ足す
        Underground.applyMobs(this);        // マイクラの敵モデルの見た目のダミー馬50頭を、既存のワールドにも1度だけ足す
        Underground.applyLooks(this);       // 既存のダミー馬を、見た目に合った名前と異名に1度だけ置き換える
    }

    public synchronized void saveRace(RaceDef r) {
        String e = r.validate();
        if (e != null) throw new IllegalArgumentException(e);
        races.put(r.id, r); store.putMap(Store.NS_RACES, r.id, r.toMap());
    }
    public synchronized void deleteRace(String id) { races.remove(id); store.delete(Store.NS_RACES, id); }

    public synchronized void saveVenue(Venue v) { venues.put(v.id, v); store.putMap(Store.NS_VENUES, v.id, v.toMap()); }
    public synchronized void deleteVenue(String id) { venues.remove(id); store.delete(Store.NS_VENUES, id); }

    public synchronized void saveStallion(StallionDef s) { stallions.put(s.id, s); store.putMap(Store.NS_STALLIONS, s.id, s.toMap()); }
    public synchronized void deleteStallion(String id) { stallions.remove(id); store.delete(Store.NS_STALLIONS, id); }

    public synchronized void saveCpu(CpuHorseDef c) { cpuHorses.put(c.id, c); store.putMap(Store.NS_CPU, c.id, c.toMap()); }
    public synchronized void saveDummy(DummyHorse d) { dummies.put(d.id, d); store.putMap(Store.NS_DUMMY, d.id, d.toMap()); }
    /** 登録された勝負服。無ければ null。 */
    public Livery.Silks silksOf(String ownerUuid) {
        if (ownerUuid == null || ownerUuid.isEmpty()) return null;
        Map<String, Object> m = store.getMap(Store.NS_LIVERY, ownerUuid);
        return m == null ? null : Livery.Silks.fromMap(m);
    }
    public synchronized void saveSilks(String ownerUuid, Livery.Silks s) { store.putMap(Store.NS_LIVERY, ownerUuid, s.toMap()); }
    public synchronized void deleteSilks(String ownerUuid) { store.delete(Store.NS_LIVERY, ownerUuid); }

    /**
     * 出走馬の勝負服を確定する(受付締め切り後に呼ぶ)。馬主が登録していればそれ、無ければ名前から決まる自動の柄。
     * 自動の柄は名前だけで決まるので、同じ馬主・同じ馬は毎回同じ見た目になり、乱数列は使わない。
     */
    public void applyLiveries(List<Entrant> field) {
        if (field == null) return;
        for (Entrant e : field) {
            if (e.silkDesign == null) {
                Livery.Silks d = e.player ? silksOf(e.silkOwner) : null;
                if (d == null) d = e.player ? Livery.auto(e.ownerName == null || e.ownerName.isEmpty() ? e.silkOwner : e.ownerName, 0) : Livery.auto(e.name, e.silks);
                e.silkDesign = d;
            }
            e.silks = e.silkDesign.primary();
        }
    }

    public synchronized void deleteDummy(String id) { dummies.remove(id); store.delete(Store.NS_DUMMY, id); }
    /** 事前に作ったダミー馬を入れる(同じIDは上書きしない)。入れた数を返す。 */
    public synchronized int seedDummies(int perClass) {
        int n = 0;
        for (DummyHorse d : Dummies.defaults(perClass, skills)) if (!dummies.containsKey(d.id)) { saveDummy(d); n++; }
        return n;
    }
    public synchronized void deleteCpu(String id) { cpuHorses.remove(id); store.delete(Store.NS_CPU, id); }

    public synchronized void saveTitle(Titles.TitleDef t) { titles.put(t.id, t); store.putMap(Store.NS_TITLES, t.id, t.toMap()); }
    public synchronized void deleteTitle(String id) { titles.remove(id); store.delete(Store.NS_TITLES, id); }

    public synchronized void saveCrown(Titles.CrownDef c) { crowns.put(c.id, c); store.putMap(Store.NS_CROWNS, c.id, c.toMap()); }
    public synchronized void deleteCrown(String id) { crowns.remove(id); store.delete(Store.NS_CROWNS, id); }

    public synchronized void saveSkill(Skill s) {
        s.validate();
        skills.register(s);
        store.putMap(Store.NS_SKILLS, s.id, s.toMap());
    }
    public synchronized void deleteSkill(String id) { skills.remove(id); store.delete(Store.NS_SKILLS, id); }

    // ---- 馬 ----
    /**
     * 馬のJSONを読んだ結果(Map)の控え。馬は何百頭もあり、牧場・セール・Webが毎秒のように読み直すので、毎回JSONの字句解析をするととても重い。
     * 控えるのは「JSON文字列と、それを解析したMap」だけ(Horse 自体は毎回 fromMap で新しく作るので、呼び出し側が書き換えても控えは汚れない)。
     * 保存された文字列が変わっていれば(equals で判定。同じ文字列なら参照が同じなので一瞬)、解析し直す。
     */
    private static final int HORSE_CACHE_MAX = 8000;
    private static final class Parsed { final String json; final Map<String, Object> map; Parsed(String j, Map<String, Object> m) { json = j; map = m; } }
    private final Map<String, Parsed> horseCache = new LinkedHashMap<String, Parsed>(1024, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Parsed> e) { return size() > HORSE_CACHE_MAX; }
    };

    private Parsed parsed(String id) {
        String s = store.get(Store.NS_HORSES, id);
        if (s == null) return null;
        Parsed p;
        synchronized (horseCache) { p = horseCache.get(id); }
        if (p == null || !p.json.equals(s)) {
            p = new Parsed(s, Json.parseObject(s));
            synchronized (horseCache) { horseCache.put(id, p); }
        }
        return p;
    }

    /** 馬の項目を読むだけ(Horse を作らない)用の控え。返ったMapは書き換えないこと。何百頭も見て「条件に合う馬だけ」読み込みたいときに使う。 */
    public Map<String, Object> raw(String id) {
        Parsed p = parsed(id);
        return p == null ? null : p.map;
    }

    public Horse horse(String id) {
        Parsed p = parsed(id);
        return p == null ? null : Horse.fromMap(p.map);
    }
    public void saveHorse(Horse h) {
        // 引退した瞬間(保存済みは現役→今回は引退)を見つけて、引退式を行う
        boolean justRetired = false;
        if (h.retired) { Parsed old = parsed(h.id); justRetired = old != null && !Json.b(old.map, "retired", false); }
        store.put(Store.NS_HORSES, h.id, h.toJson());
        if (justRetired) { try { records.onRetire(h, System.currentTimeMillis()); } catch (RuntimeException ex) { /* 演出の失敗でゲームを止めない */ } }
    }

    public synchronized void saveSlot(EventSlot s) {
        String e = s.validate();
        if (e != null) throw new IllegalArgumentException(e);
        slots.put(s.id, s); store.putMap("slots", s.id, s.toMap());
    }
    public synchronized void deleteSlot(String id) { slots.remove(id); store.delete("slots", id); }
    /** その持ち主の馬。持ち主が違う馬は Horse を作らずに飛ばす(全頭を作り直すより速い)。 */
    public List<Horse> horsesOf(String ownerUuid) {
        List<Horse> l = new ArrayList<>();
        for (String id : store.ids(Store.NS_HORSES)) {
            Parsed p = parsed(id);
            if (p != null && ownerUuid.equals(Json.str(p.map, "ownerUuid", ""))) l.add(Horse.fromMap(p.map));
        }
        return l;
    }
    /** 全馬の「持ち主UUID → 頭数」。Horse を作らずに数える。 */
    public Map<String, Integer> horseCountByOwner() {
        Map<String, Integer> m = new HashMap<>();
        for (String id : store.ids(Store.NS_HORSES)) {
            Parsed p = parsed(id);
            if (p != null) m.merge(Json.str(p.map, "ownerUuid", ""), 1, Integer::sum);
        }
        return m;
    }
    /** その持ち主の馬の名前(最初に見つかったもの)。無ければ null。 */
    public String ownerNameOf(String ownerUuid) {
        for (String id : store.ids(Store.NS_HORSES)) {
            Parsed p = parsed(id);
            if (p == null || !ownerUuid.equals(Json.str(p.map, "ownerUuid", ""))) continue;
            String n = Json.str(p.map, "ownerName", "");
            if (!n.isEmpty()) return n;
        }
        return null;
    }
    /** 全馬を、Horse を作らずに走査する(項目を読むだけ)。条件に合う馬だけ horse(id) で読み込むこと。Mapは書き換えない。 */
    public void eachRaw(java.util.function.BiConsumer<String, Map<String, Object>> f) {
        for (String id : store.ids(Store.NS_HORSES)) {
            Parsed p = parsed(id);
            if (p != null) f.accept(id, p.map);
        }
    }

    /** 馬を削除する(控えも消す)。 */
    public void deleteHorse(String id) {
        store.delete(Store.NS_HORSES, id);
        synchronized (horseCache) { horseCache.remove(id); }
        if (paddock != null) paddock.forget(id);
    }

    public List<Horse> allHorses() {
        List<Horse> l = new ArrayList<>();
        for (String id : store.ids(Store.NS_HORSES)) { Horse h = horse(id); if (h != null) l.add(h); }
        return l;
    }

    /** 種付け用に公開されている種牡馬(プレイヤー馬)。 */
    public List<Horse> publicStuds() {
        List<Horse> l = new ArrayList<>();
        for (String id : store.ids(Store.NS_HORSES)) {
            Parsed pr = parsed(id);
            if (pr == null || !Json.b(pr.map, "studAvailable", false) || !Json.b(pr.map, "retired", false)) continue;   // 条件に合わない馬は Horse を作らない
            Horse h = Horse.fromMap(pr.map);
            if (h.studAvailable && h.retired && !h.deceased && h.sex == Enums.Sex.COLT && h.ageYears(System.currentTimeMillis(), Training.CFG.yearMs) < Lifecycle.MAX_BREED_AGE + 1) l.add(h);
        }
        return l;
    }

    public Venue defaultVenueFor(RaceDef.VenueType type) {
        for (Venue v : venues.values()) if (v.type == type) return v;
        return null;
    }

    public List<RaceDef> racesList() {
        List<RaceDef> l = new ArrayList<>(races.values());
        l.sort(Comparator.comparing(r -> r.id));
        return l;
    }
}
