package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;
import com.keiba.core.Ranch.Res;
import com.keiba.core.RaceInstance;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * コンピューター馬主の自動処理。
 *  - 0/6/12/18時: 成長(訓練)・引退の判断・入れ替え(いっぱいなら弱い馬を完全引退)・外部から幼駒を迎える・種牡馬の種付け料の見直し
 *  - 16時ごろ: 自動で種付け(自分の牡馬・プレイヤーや他馬主の牡馬・種牡馬ブックから、金持ち度・目利き・好み・値段の妥当さで選ぶ。選ばなければ自動)
 *  - 常時: 競走馬を開催スケジュール全てへ自動で出走登録(1レース最大2頭・出走枠の一部まで)、出産の処理
 *  - セール: 出品(強い馬・好きな馬は残す)と入札、売買サイトでの売り買い
 * ロックは使わない(Sales/Market から呼ばれても、こちらから Sales/Market を呼んでも詰まらないように)。
 */
public final class CpuOwners {
    public final GameData data;
    public final Economy eco;
    public final Trade trade;
    public Sales sales;
    public Market market;
    public AutoRaces autoRaces;
    public Scheduler scheduler;
    public ProducerFarms farms;

    private final Map<String, CpuOwner> owners = new ConcurrentHashMap<>();
    private final Random idRng = new Random();
    private long lastSlot = Long.MIN_VALUE;
    private long lastDeliver, lastBreedCheck, lastEntry, lastMarket, lastTick;
    private volatile long rosterAt;
    private volatile Map<String, Map<String, Cat>> roster = new HashMap<>();
    private static final long ROSTER_TTL = 20_000L;

    public CpuOwners(GameData data, Economy eco, Trade trade) {
        this.data = data; this.eco = eco; this.trade = trade; trade.cpus = this;
    }

    // ================================================================== 管理(作成・保存・削除)

    public void load(long now) {
        owners.clear();
        for (String id : data.store.ids(Store.NS_CPUOWNERS)) {
            Map<String, Object> m = data.store.getMap(Store.NS_CPUOWNERS, id);
            if (m != null) { CpuOwner o = CpuOwner.fromMap(m); if (!o.id.isEmpty()) owners.put(o.id, o); }
        }
        Map<String, Object> meta = data.store.getMap(Store.NS_META, "cpuslot");
        lastSlot = meta == null ? Long.MIN_VALUE : Json.l(meta, "slot", Long.MIN_VALUE);
        invalidate();
    }

    /** 普通のコンピューター馬主だけ(生産牧場は含まない)。 */
    public List<CpuOwner> list() {
        List<CpuOwner> l = new ArrayList<>();
        for (CpuOwner o : owners.values()) if (!o.isFarm()) l.add(o);
        l.sort(Comparator.comparing(o -> o.id)); return l;
    }
    /** 生産牧場だけ。 */
    public List<CpuOwner> farmList() {
        List<CpuOwner> l = new ArrayList<>();
        for (CpuOwner o : owners.values()) if (o.isFarm()) l.add(o);
        l.sort(Comparator.comparing(o -> o.id)); return l;
    }
    /** 馬主も生産牧場も全部。 */
    public List<CpuOwner> listAll() {
        List<CpuOwner> l = new ArrayList<>(owners.values()); l.sort(Comparator.comparing(o -> o.id)); return l;
    }
    public CpuOwner get(String id) { return id == null ? null : owners.get(id); }

    void persist(CpuOwner o) { data.store.putMap(Store.NS_CPUOWNERS, o.id, o.toMap()); }

    /** 作成・更新。新規(idが空)なら開始資金を入れ、seedStock なら初期の馬を用意する。 */
    public CpuOwner save(CpuOwner in, boolean seedStock, long now) {
        in.clampAll();
        in.name = in.name == null || in.name.trim().isEmpty() ? "名無しの馬主" : in.name.trim();
        if (in.name.length() > 20) in.name = in.name.substring(0, 20);
        if (in.crown.length() > 6) in.crown = in.crown.substring(0, 6);
        boolean fresh = in.id == null || in.id.isEmpty();
        if (fresh) {
            String pre = in.isFarm() ? "f" : "c";
            int n = owners.size() + 1;
            while (owners.containsKey(pre + n)) n++;
            in.id = pre + n; in.createdMs = now;
            if (in.ranchName == null || in.ranchName.isEmpty()) in.ranchName = in.name.matches(".*(牧場|ファーム|ステーブル|ランチ|農場|ステッド)$") ? in.name : in.name + "牧場";
            eco.setBalance(in.uuid(), Math.round(in.wealth * TradeSettings.get(in.isFarm() ? "farm.startFundsPerWealth" : "cpu.startFundsPerWealth")));
        } else {
            if (!in.id.matches("[A-Za-z0-9_\\-]{1,32}")) throw new IllegalArgumentException("馬主IDが不正です");
            CpuOwner old = owners.get(in.id);
            if (old != null) {
                in.createdMs = old.createdMs; in.lastBreedDay = old.lastBreedDay; in.incomeMs = old.incomeMs; if (in.log.isEmpty()) in.log = old.log;
                if (in.farm != null && old.farm != null) { in.farm.lastGenDay = old.farm.lastGenDay; in.farm.lastBreedMs = old.farm.lastBreedMs; in.farm.lastRunMs = old.farm.lastRunMs; in.farm.listed = old.farm.listed; in.farm.plan = old.farm.plan; }
            }
            else if (in.createdMs == 0) in.createdMs = now;
        }
        owners.put(in.id, in);
        persist(in);
        if (fresh && seedStock) { if (in.isFarm()) { if (farms != null) farms.populate(in, now); } else populate(in, now); }
        // 名前が変わったら馬の持ち主名も直す
        if (!fresh) for (String hid : idsOf(in.uuid())) { Horse h = data.horse(hid); if (h != null && !in.name.equals(h.ownerName)) { h.ownerName = in.name; data.saveHorse(h); } }
        invalidate();
        return in;
    }

    /** 削除。出品中の馬があるときは削除できない。馬は完全引退(持ち主なし)にする。 */
    public Res delete(String id, long now) {
        CpuOwner o = owners.get(id);
        if (o == null) return Res.fail("その馬主はいません");
        List<Horse> hs = loadAll(o);
        // 受付中の出走登録は取り消して(登録料は戻る)から削除する。走っている最中のレースは終わるまで待つ
        if (scheduler != null) for (Horse h : hs) for (RaceInstance ri : scheduler.entriesOfHorse(h.id)) scheduler.cancel(ri.id, o.uuid(), h.id);
        for (Horse h : hs) if (h.saleRef.startsWith("club:")) { data.club.cancel(eco, h.saleRef.substring(5), o.uuid(), true, now); Horse f = data.horse(h.id); if (f != null) h.saleRef = f.saleRef; }   // 一口の募集中なら取り消して出資金を返す
        for (Horse h : hs) { Horse f = data.horse(h.id); if (f != null) { h.registeredRaceId = f.registeredRaceId; } }
        for (Horse h : hs) if (!h.saleRef.isEmpty() || !h.registeredRaceId.isEmpty()) return Res.fail("セール・売買サイトへの出品中、またはレース登録中の馬がいます。休止にして、終わってから削除してください");
        for (Horse h : hs) fullRetire(h);
        owners.remove(id);
        data.store.delete(Store.NS_CPUOWNERS, id);
        invalidate();
        return Res.ok(o.name + "を削除しました(馬" + hs.size() + "頭は完全引退)");
    }

    // ================================================================== 馬の一覧

    public void invalidate() { rosterAt = 0; }

    /** 区分ごとの頭数などのため、持ち主ごとの馬ID→区分を20秒だけ使い回す。 */
    private Map<String, Map<String, Cat>> roster(long now) {
        if (now - rosterAt < ROSTER_TTL && now >= rosterAt) return roster;
        Map<String, Map<String, Cat>> r = new HashMap<>();
        final long ym = Training.CFG.yearMs;
        data.eachRaw((id, m) -> {      // Horse を作らずに項目だけ読む(何千頭いても軽い)
            String owner = Json.str(m, "ownerUuid", "");
            if (!CpuOwner.isCpu(owner)) return;
            Cat c = CpuOwner.catOfRaw(m, now, ym);
            if (c == null) return;
            r.computeIfAbsent(owner, k -> new LinkedHashMap<>()).put(id, c);
        });
        roster = r; rosterAt = now;
        return r;
    }

    private List<String> idsOf(String uuid) {
        List<String> l = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) l.add(h.id);
        return l;
    }

    /** その馬主の馬を最新の状態で読み込む(亡くなった馬は除く)。 */
    public List<Horse> loadAll(CpuOwner o) {
        List<Horse> l = new ArrayList<>();
        for (Horse h : data.horsesOf(o.uuid())) if (!h.deceased) l.add(h);
        l.sort(Comparator.comparing(h -> h.id));
        return l;
    }

    public int count(CpuOwner o, Cat c, long now) {
        Map<String, Cat> m = roster(now).get(o.uuid());
        if (m == null) return 0;
        int n = 0; for (Cat x : m.values()) if (x == c) n++;
        return n;
    }

    /** 生産牧場の所有の合計(幼駒・競走馬・牡馬・繁殖牝馬)。 */
    public int total(CpuOwner o, long now) {
        Map<String, Cat> m = roster(now).get(o.uuid());
        return m == null ? 0 : m.size();
    }

    public Map<String, Object> counts(CpuOwner o, long now) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Cat c : Cat.values()) m.put(c.name(), count(o, c, now));
        return m;
    }

    // ================================================================== 目利き・好み

    /** この馬主から見た馬の値打ちの誤差(目利きが低いほど大きくぶれる。同じ馬には同じ誤差)。 */
    public static double eyeFactor(CpuOwner o, Horse h) {
        Rng r = new Rng(((long) o.id.hashCode() << 32) ^ (h.id.hashCode() & 0xFFFFFFFFL) ^ 0x5EEDL);
        double sigma = (100 - o.eye) / 100.0 * 0.35;
        return Math.max(0.5, Math.min(1.8, 1.0 + r.gaussian() * sigma));
    }

    private static int minKeep(Cat c) {
        switch (c) {
            case FOAL: return TradeSettings.i("cpu.minKeepFoal");
            case STALLION: return TradeSettings.i("cpu.minKeepStallion");
            case MARE: return TradeSettings.i("cpu.minKeepMare");
            default: return TradeSettings.i("cpu.minKeepRacer");
        }
    }

    static double strength(Horse h, long now) {
        double ab = Valuation.ability(h, now, Training.CFG.yearMs);
        double pot = h.potential.total() / 5.0;
        double x = (0.5 * ab + 0.5 * pot) / 800.0 + Math.min(0.5, Valuation.raceScore(h) / 40.0);
        return Math.max(0, Math.min(1.0, x));
    }

    // ================================================================== 完全引退

    public void fullRetire(Horse h) {
        h.ownerUuid = ""; h.ownerName = ""; h.studAvailable = false; h.saleRef = ""; h.registeredRaceId = "";
        h.location = Location.FARM; h.farmPos = "";
        data.saveHorse(h);
        Valuation.invalidate(data);
    }

    // ================================================================== 初期の馬

    static Horse wild(String tag, Sex sex, Rng rng, double level) {
        Horse h = new Horse();
        h.id = "wild:" + tag; h.name = "野生の" + (sex == Sex.COLT ? "牡馬" : "牝馬"); h.sex = sex; h.wild = true; h.retired = true;
        for (int i = 0; i < 5; i++) {
            int v = (int) Math.round(level + rng.gaussian() * 45);
            h.potential.set(i, Math.max(150, Math.min(1100, v))); h.stats.set(i, (int) (h.potential.get(i) * 0.85));
        }
        h.apt = Aptitudes.all(Apt.C);
        h.apt.turf = Apt.B; h.apt.dirt = Apt.C;
        Apt[] d = {Apt.C, Apt.B, Apt.B, Apt.C};
        h.apt.sprint = d[rng.nextInt(4)]; h.apt.mile = d[rng.nextInt(4)]; h.apt.middle = d[rng.nextInt(4)]; h.apt.longD = d[rng.nextInt(4)];
        h.apt.nige = Apt.C; h.apt.senko = Apt.B; h.apt.sashi = Apt.B; h.apt.oikomi = Apt.C;
        h.coat = Coat.random(rng);
        Arrays.fill(h.ped, "");
        h.ped[1] = h.id + "|" + h.name;
        return h;
    }

    static double foalLevel(CpuOwner o, Rng rng) {
        return 430 + 0.9 * o.breed + 0.5 * o.wealth + 20 * o.ranchLevel + rng.gaussian() * 35;
    }

    /** 好みと予算で、種牡馬ブックから父を選ぶ(なければ null=野生の父)。 */
    private Horse pickBookSire(CpuOwner o, Rng rng, double budget) {
        List<StallionDef> c = new ArrayList<>();
        for (StallionDef s : data.stallions.values()) if (s.fee <= budget) c.add(s);
        if (c.isEmpty()) return null;
        StallionDef best = null; double bs = -1;
        for (StallionDef s : c) {
            Horse sh = s.toHorse();
            double sc = 1.2 * o.taste(sh) + (0.3 + 0.7 * o.breed / 100.0) * Math.min(1.5, Valuation.ability(sh, 0, Training.CFG.yearMs) / 700.0) + rng.nextDouble() * 0.5;
            if (sc > bs) { bs = sc; best = s; }
        }
        return best == null || rng.chance(0.25) ? null : best.toHorse();
    }

    String newId(Rng rng) { return "h-" + Long.toHexString(rng.nextLong() & 0xFFFFFFFFFFFFL); }

    private String nameFor(CpuOwner o, Rng rng) {
        String base = "";
        for (int i = 0; i < 12; i++) {
            base = ComHorses.name(rng, null);
            if (o.crown.length() + base.length() <= 12) break;
        }
        String n = o.crown + base;
        if (n.length() > 12) n = n.substring(0, 12);
        return n;
    }

    /** 外部から迎える幼駒(能力は馬主の能力・好み・金持ち度で変わる)。birthAgeYears=年齢。 */
    public Horse makeForeignFoal(CpuOwner o, Rng rng, long now, double ageYears) {
        double level = foalLevel(o, rng);
        Horse dam = wild("d" + rng.nextLong(), Sex.FILLY, rng, level);
        Horse sire = pickBookSire(o, rng, (o.wealth * 25.0 + 300) * Money.K);
        if (sire == null) sire = wild("s" + rng.nextLong(), Sex.COLT, rng, level + 15);
        long birth = now - Math.round(ageYears * Training.CFG.yearMs);
        Horse f = Genetics.breed(sire, dam, rng.nextLong(), birth, newId(rng), data.skills, Genetics.luck(o.ranchLevel, o.breed));
        f.name = nameFor(o, rng);
        if (sire.id.startsWith("wild:")) { f.sireName = ""; f.sireId = ""; }
        f.damName = ""; f.damId = "";
        f.ped = rebuildPed(f, sire);
        f.ownerUuid = o.uuid(); f.ownerName = o.name; f.renamed = true;
        f.breederUuid = o.uuid(); f.breederName = o.ranchName == null || o.ranchName.isEmpty() ? o.name : o.ranchName;
        return f;
    }

    private String[] rebuildPed(Horse f, Horse sire) {
        String[] p = f.ped.clone();
        for (int i = 0; i < p.length; i++) if (p[i] != null && (p[i].startsWith("wild:"))) p[i] = "";
        p[1] = f.id + "|" + f.name;
        return p;
    }

    /** 作成時の馬を用意する。 */
    public void populate(CpuOwner o, long now) {
        Rng rng = new Rng(o.id.hashCode() * 31L + now);
        double w = o.wealth / 100.0; int cap = o.cap();
        int foals = Math.min(cap, Math.max(1, (int) Math.round(cap * (0.2 + 0.3 * w))));
        int racers = Math.min(cap, Math.max(1, (int) Math.round(cap * (0.2 + 0.3 * w))));
        int mares = Math.min(cap, Math.max(1, (int) Math.round(cap * (0.2 + 0.25 * w))));
        int studs = Math.min(cap, Math.max(1, (int) Math.round(cap * (0.05 + 0.1 * w))));
        double year = Training.CFG.yearMs;
        for (int i = 0; i < foals; i++) data.saveHorse(makeForeignFoal(o, rng, now, rng.range(0.05, 1.9)));
        for (int i = 0; i < racers; i++) {
            double age = rng.range(2.0, 6.5);
            Horse h = makeForeignFoal(o, rng, now, age);
            grow(h, o, age, rng, now);
            data.saveHorse(h);
        }
        for (int i = 0; i < mares; i++) {
            double age = rng.range(4.0, 14.0);
            Horse h = makeForeignFoal(o, rng, now, age); h.sex = Sex.FILLY;
            grow(h, o, age, rng, now); Lifecycle.retire(h); data.saveHorse(h);
        }
        for (int i = 0; i < studs; i++) {
            double age = rng.range(5.0, 14.0);
            Horse h = makeForeignFoal(o, rng, now, age); h.sex = Sex.COLT;
            grow(h, o, age, rng, now);
            h.wins += 2 + rng.nextInt(6); h.g1Wins += rng.chance(0.25 + 0.4 * w) ? 1 : 0; h.earnings += 2000L * Money.K * h.wins;
            Lifecycle.retire(h); data.saveHorse(h);
        }
        invalidate();
        repriceStuds(o, now);
        o.addLog(now, "馬を用意しました(幼駒" + foals + "・競走馬" + racers + "・繁殖牝馬" + mares + "・牡馬" + studs + ")");
        persist(o);
    }

    /** 作成時の年齢相応の能力・戦績に整える。 */
    void grow(Horse h, CpuOwner o, double age, Rng rng, long now) {
        double cap = Training.growthCap(age, h.growth) * Farm.capFor(o.ranchLevel);
        for (int i = 0; i < 5; i++) h.stats.set(i, (int) Math.round(h.potential.get(i) * Math.min(1.0, cap) * rng.range(0.72, 0.95)));
        int runs = (int) Math.round((age - 2.0) * rng.range(2, 5));
        double ab = h.stats.total() / 5.0;
        double winP = Math.max(0.02, Math.min(0.4, (ab - 330) / 700.0));
        h.runs = Math.max(0, runs);
        for (int i = 0; i < h.runs; i++) if (rng.chance(winP)) { h.wins++; h.earnings += (500 + rng.nextInt(1500)) * Money.K; }
        h.fatigue = rng.nextInt(20);
    }

    // ================================================================== 定期処理

    /** 毎秒呼ぶ(内部で間引く)。 */
    public void tick(long now) {
        if (now - lastTick < 5_000L) return;
        lastTick = now;
        if (owners.isEmpty()) return;
        long slotMs = Math.max(1, TradeSettings.l("cpu.slotMin")) * 60_000L;
        long zone = TradeSettings.l("cpu.zoneOffsetMin") * 60_000L;
        long idx = Math.floorDiv(Ops.worldLocal(now, zone), slotMs);
        if (lastSlot == Long.MIN_VALUE) { lastSlot = idx; saveSlot(); }
        if (idx > lastSlot) {
            long runs = Math.min(4, idx - lastSlot);
            lastSlot = idx; saveSlot();
            for (long i = 0; i < runs; i++) runSlot(now, idx - runs + 1 + i);
        }
        if (now - lastDeliver >= 10_000L) { lastDeliver = now; try { deliverFoals(now); } catch (RuntimeException e) { /* 次の周期で */ } }
        if (now - lastBreedCheck >= 30_000L) { lastBreedCheck = now; try { breedCheck(now); } catch (RuntimeException e) { /* 次の周期で */ } }
        if (now - lastEntry >= 20_000L) { lastEntry = now; try { enterRaces(now); } catch (RuntimeException e) { /* 次の周期で */ } }
        if (now - lastMarket >= 300_000L) { lastMarket = now; try { marketTick(now); } catch (RuntimeException e) { /* 次の周期で */ } }
    }

    private void saveSlot() { data.store.putMap(Store.NS_META, "cpuslot", Json.map("slot", lastSlot)); }

    /** 管理画面などから、いますぐ成長・引退の判断を行う(確認用)。 */
    public void runSlotNow(long now) { runSlot(now, Long.MIN_VALUE + 1); }

    private void runSlot(long now, long slotIdx) {
        invalidate();
        for (CpuOwner o : list()) {
            if (!o.enabled) continue;
            try { slotFor(o, now, slotIdx); } catch (RuntimeException ex) { o.addLog(now, "処理エラー: " + ex.getClass().getSimpleName()); persist(o); }
        }
        Valuation.invalidate(data);
        invalidate();
    }

    private void slotFor(CpuOwner o, long now, long slotIdx) {
        Rng rng = new Rng((slotIdx * 0x9E3779B97F4A7C15L) ^ o.id.hashCode() ^ now / 60_000L);
        long slotMs = Math.max(1, TradeSettings.l("cpu.slotMin")) * 60_000L;
        // 収入
        long income = Math.round((TradeSettings.get("cpu.incomeBase") + TradeSettings.get("cpu.incomePerWealth") * o.wealth) * slotMs / 86_400_000.0);
        if (income > 0) eco.deposit(o.uuid(), income);
        List<Horse> hs = loadAll(o);
        // 成長
        int trained = 0;
        for (Horse h : hs) if (!h.retired && h.location == Location.FARM && h.saleRef.isEmpty()) { trained += trainSlot(o, h, now, slotMs, rng); data.saveHorse(h); }
        // 引退の判断
        int retired = 0;
        for (Horse h : hs) {
            if (h.retired || h.location != Location.FARM || !h.saleRef.isEmpty() || !h.registeredRaceId.isEmpty() || h.deceased) continue;
            if (shouldRetire(o, h, now, rng)) { retireAndPlace(o, h, now, rng); retired++; }
        }
        // 上限の見直し(競走馬があふれていたら最も弱い馬を引退させる)
        invalidate();
        enforceRacerCap(o, now, rng);
        // 外部から幼駒を迎える
        int added = foreignFoal(o, now, rng);
        // 種牡馬の種付け料
        repriceStuds(o, now);
        data.club.cpuOffer(o, rng, now);
        if (trained + retired + added > 0) o.addLog(now, "成長" + trained + "回・引退" + retired + "頭・幼駒導入" + added + "頭");
        persist(o);
    }

    // ------------------------------------------------------------------ 成長

    int trainSlot(CpuOwner o, Horse h, long now, long slotMs, Rng rng) {
        double age = h.ageYears(now, Training.CFG.yearMs);
        Training.tick(h, now, now - slotMs);
        if (age < 0.25 || h.isInjured(now) || h.pregnantUntilMs > 0) return 0;
        int n = (int) Math.round(TradeSettings.get("cpu.sessionsPerSlot") * (0.6 + 0.1 * o.ranchLevel + o.judge / 250.0));
        n = Math.max(0, Math.min(8, n));
        int done = 0;
        for (int s = 0; s < n; s++) {
            Training.Kind k;
            if (h.fatigue >= 60) k = Training.Kind.REST;
            else {
                int pick = -1; double best = -1;
                for (int i = 0; i < 5; i++) {
                    if (age < 1.0 && (i == 1 || i == 2)) continue;
                    double room = 1.0 - h.stats.get(i) / Math.max(1.0, (double) h.potential.get(i));
                    if (room > best) { best = room; pick = i; }
                }
                if (pick < 0 || !rng.chance(0.4 + 0.6 * o.judge / 100.0)) {
                    do { pick = rng.nextInt(5); } while (age < 1.0 && (pick == 1 || pick == 2));
                }
                k = Training.Kind.values()[pick];
            }
            h.lastTrainMs = 0; h.lastRestMs = 0;
            Training.Result r = Training.train(h, k, o.ranchLevel, null, now, rng);
            if (r.ok) done++;
        }
        h.lastTrainMs = now - 1;
        return done;
    }

    // ------------------------------------------------------------------ 引退

    /** 引退するか(0〜1の目安が1以上で引退)。成長型・年齢・成績・故障・種牡馬/繁殖の値打ちから。判断力が低いと見誤る。 */
    public double retireScore(CpuOwner o, Horse h, long now) {
        double age = h.ageYears(now, Training.CFG.yearMs);
        double peak = GrowthModel.peakTo(h.growth);
        double s = 0.30 * Math.max(0, age - peak);
        if (h.runs >= 4 && h.wins == 0) s += 0.25 * (1 + (h.runs - 4) / 4.0);
        if (h.runs >= 8 && Valuation.raceScore(h) / h.runs < 0.15) s += 0.25;
        if (h.health < 40) s += 0.5;
        if (age >= 3.0 && h.stats.total() >= 0.97 * h.potential.total() * Math.min(1.0, Training.growthCap(age, h.growth))) s += 0.2;
        if (h.sex == Sex.COLT && age >= 3.5) {
            double fair = Valuation.studFair(data, h, now);
            if (fair >= 600.0 * Money.K) s += Math.min(1.0, 0.25 + fair / (6000.0 * Money.K)) * (h.g1Wins > 0 ? 1.5 : 1.0);
        }
        if (h.sex == Sex.FILLY && age >= 4.0 && Valuation.raceScore(h) >= 3.0) s += 0.35;
        if (h.sex == Sex.GELDING) s *= 0.8;
        // 判断の上手さ: 低いほど見誤る(同じ馬・同じ時期には同じ誤差)
        Rng r = new Rng(((long) o.id.hashCode() << 32) ^ h.id.hashCode() ^ (long) age * 7919L);
        s += r.gaussian() * (100 - o.judge) / 100.0 * 0.45;
        return s;
    }

    public boolean shouldRetire(CpuOwner o, Horse h, long now, Rng rng) {
        if (h.ageYears(now, Training.CFG.yearMs) < 2.5) return false;
        return retireScore(o, h, now) >= 1.0;
    }

    /** 引退させ、牡馬・繁殖牝馬の枠に入れる。いっぱいなら最も値打ちの低い馬と入れ替えて、入れ替えた馬は完全引退。 */
    public void retireAndPlace(CpuOwner o, Horse h, long now, Rng rng) {
        Lifecycle.retire(h);
        Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
        if (c == null) { o.addLog(now, h.name + "は引退(セン馬のため完全引退)"); fullRetire(h); invalidate(); return; }
        data.saveHorse(h);
        invalidate();
        if (count(o, c, now) > o.cap()) {
            Horse victim = pickVictim(o, c, now);
            if (victim == null) victim = h;
            o.addLog(now, h.name + "が引退(" + c.label + "枠入り)。枠がいっぱいのため " + (victim == h ? "自身" : victim.name) + " を完全引退");
            Horse v = data.horse(victim.id);
            if (v != null) fullRetire(v);
            invalidate();
        } else o.addLog(now, h.name + "が引退(" + c.label + "枠入り)");
    }

    /** 入れ替えで手放す馬: 値打ち(目利きでぶれる)が最も低い馬。妊娠中・出品中は除く。 */
    private Horse pickVictim(CpuOwner o, Cat c, long now) {
        Horse worst = null; double wv = Double.MAX_VALUE;
        for (Horse x : loadAll(o)) {
            if (CpuOwner.catOf(x, now, Training.CFG.yearMs) != c) continue;
            if (x.pregnantUntilMs > 0 || !x.saleRef.isEmpty()) continue;
            double v = Valuation.horseFair(data, x, c, now) * eyeFactor(o, x);
            if (c == Cat.STALLION || c == Cat.MARE) v *= Math.max(0.3, 1.0 - 0.08 * Math.max(0, x.ageYears(now, Training.CFG.yearMs) - 12));
            v *= 1.0 + 0.5 * o.attachment / 100.0 * o.taste(x);   // 好みの馬は手放しにくい
            if (v < wv) { wv = v; worst = x; }
        }
        return worst;
    }

    private void enforceRacerCap(CpuOwner o, long now, Rng rng) {
        for (int guard = 0; guard < 10 && count(o, Cat.RACER, now) > o.cap(); guard++) {
            Horse worst = null; double wv = Double.MAX_VALUE;
            for (Horse x : loadAll(o)) {
                if (CpuOwner.catOf(x, now, Training.CFG.yearMs) != Cat.RACER || !x.saleRef.isEmpty() || !x.registeredRaceId.isEmpty()) continue;
                double v = Valuation.horseFair(data, x, Cat.RACER, now) * eyeFactor(o, x);
                if (v < wv) { wv = v; worst = x; }
            }
            if (worst == null) return;
            retireAndPlace(o, worst, now, rng);
        }
    }

    // ------------------------------------------------------------------ 外部から幼駒

    int foreignFoal(CpuOwner o, long now, Rng rng) {
        if (o.isFarm() ? total(o, now) >= o.cap() : count(o, Cat.FOAL, now) >= o.cap()) return 0;
        double p = TradeSettings.get(o.isFarm() ? "farm.foreignFoalChance" : "cpu.foreignFoalChance") * (0.25 + 0.75 * o.wealth / 100.0) * (0.5 + o.activity / 100.0);
        if (!rng.chance(Math.min(1.0, p))) return 0;
        Horse f = makeForeignFoal(o, rng, now, rng.range(0.05, 0.9));
        long cost = Math.round(Valuation.horseFair(data, f, Cat.FOAL, now) * TradeSettings.get("cpu.foreignCostRatio"));
        if (!eco.withdraw(o.uuid(), cost)) return 0;
        data.saveHorse(f);
        o.addLog(now, "外部から幼駒「" + f.name + "」を迎えました(" + Money.fmt(cost) + ")");
        invalidate();
        return 1;
    }

    // ------------------------------------------------------------------ 種牡馬の値付け

    public void repriceStuds(CpuOwner o, long now) {
        for (Horse h : loadAll(o)) {
            if (CpuOwner.catOf(h, now, Training.CFG.yearMs) != Cat.STALLION) continue;
            boolean old = h.ageYears(now, Training.CFG.yearMs) >= Lifecycle.MAX_BREED_AGE + 1;
            long fair = Valuation.studFair(data, h, now);
            double perceived = fair * eyeFactor(o, h);
            double mult = 0.85 + 0.4 * o.trade / 100.0;
            long fee = Money.roundPrice(perceived * mult);
            boolean avail = !old && h.saleRef.isEmpty();
            if (h.studAvailable != avail || h.studFee != fee) { h.studAvailable = avail; h.studFee = fee; data.saveHorse(h); }
        }
    }

    // ================================================================== 出産

    private void deliverFoals(long now) {
        for (CpuOwner o : listAll()) {
            Map<String, Cat> r = roster(now).get(o.uuid());
            if (r == null) continue;
            for (Map.Entry<String, Cat> e : new ArrayList<>(r.entrySet())) {
                if (e.getValue() != Cat.MARE) continue;
                Map<String, Object> raw = data.raw(e.getKey());       // 妊娠していない牝馬は Horse を作らずに飛ばす(毎10秒・全牝馬を見るため)
                if (raw == null || Json.l(raw, "pregnantUntil", 0) <= 0 || now < Json.l(raw, "pregnantUntil", 0)) continue;
                Horse m = data.horse(e.getKey());
                if (m == null || m.pregnantUntilMs <= 0 || now < m.pregnantUntilMs || !o.uuid().equals(m.ownerUuid)) continue;
                Rng rng = new Rng(m.pregnancySeed ^ 0xF0A1L);
                Horse foal = Breeding.deliverIfDue(m, now, data.skills, newId(rng));
                if (foal == null) continue;
                foal.name = nameFor(o, rng); foal.renamed = true;
                foal.ownerUuid = o.uuid(); foal.ownerName = o.name;
                foal.breederUuid = o.uuid(); foal.breederName = o.ranchName == null || o.ranchName.isEmpty() ? o.name : o.ranchName;
                data.saveHorse(foal); data.saveHorse(m);
                o.addLog(now, m.name + "が仔馬「" + foal.name + "」を産みました");
                persist(o);
                invalidate();
            }
        }
    }

    // ================================================================== 種付け(毎日16時ごろ)

    long localDay(long now) { return Math.floorDiv(Ops.worldLocal(now, TradeSettings.l("cpu.zoneOffsetMin") * 60_000L), 86_400_000L); }
    long localMinuteOfDay(long now) { return Math.floorMod(Ops.worldLocal(now, TradeSettings.l("cpu.zoneOffsetMin") * 60_000L), 86_400_000L) / 60_000L; }

    /** この馬主の種付けの周期のずれ(分)。馬主ごとに、間隔の中でずらす。 */
    public long breedMinute(CpuOwner o) {
        int spread = Math.min(TradeSettings.i("cpu.breedSpreadMin"), Math.max(0, TradeSettings.i("cpu.breedEveryMin") - 1));
        return spread <= 0 ? 0 : Math.floorMod(o.id.hashCode() * 31 + 7, spread + 1);
    }

    private void breedCheck(long now) {
        long everyMs = Math.max(1, TradeSettings.l("cpu.breedEveryMin")) * 60_000L;
        long zone = TradeSettings.l("cpu.zoneOffsetMin") * 60_000L;
        for (CpuOwner o : list()) {
            if (!o.enabled) continue;
            // 営業時間のなかで、間隔(分)ごとに1回。馬主ごとに周期の始まりをずらす
            long slot = Ops.everyIndex(now, everyMs, breedMinute(o) * 60_000L, zone);
            if (o.lastBreedDay == slot) continue;
            o.lastBreedDay = slot;
            try { autoBreed(o, now, perRunMax()); } catch (RuntimeException ex) { o.addLog(now, "種付けでエラー: " + ex.getClass().getSimpleName()); }
            persist(o);
        }
    }

    /** いますぐ種付けを行う(確認用。何度でも)。 */
    public int breedNow(String ownerId, long now) {
        CpuOwner o = owners.get(ownerId);
        if (o == null) return 0;
        invalidate();
        int n = autoBreed(o, now, TradeSettings.i("cpu.breedMaxPerDay"));
        persist(o);
        return n;
    }

    static final class Cand {
        Horse stud; boolean template, cpu; long fee; double score; String ownerUuid = "";
    }

    /** 種付けの相手を選ぶ。スコア: 質(目利き・配合知識でぶれる)+好み+血の相性+割安さ+プレイヤー馬の補正。高すぎる料金・買えない料金は除く。 */
    Cand choose(CpuOwner o, Horse mare, List<Cand> pool, long now, Rng rng) {
        double bal = eco.balance(o.uuid());
        double tol = TradeSettings.get("cpu.studFeeTolerance") + o.wealth / 200.0 + o.risk / 250.0;
        double bk = o.breed / 100.0;
        Cand best = null;
        for (Cand c : pool) {
            Horse st = c.stud;
            String why = Breeding.validate(mare, st, now, c.template);
            if (why != null) continue;
            long fair = Valuation.studFair(data, st, now);
            double perceived = fair * eyeFactor(o, st);
            if (c.fee > 0 && (c.fee > perceived * tol || c.fee > bal * 0.6)) continue;     // 高すぎる/払えない
            Genetics.PairReport pr = Genetics.pairReport(st, mare);
            if (pr.banned) continue;
            double quality = Math.min(1.6, Math.sqrt(Math.max(1, perceived) / 800.0));
            double ratio = c.fee <= 0 ? 1.2 : Math.max(0.3, Math.min(2.0, perceived / c.fee));
            double sc = (0.9 + 0.6 * bk) * quality + 0.8 * o.taste(st) + (0.3 + 0.5 * bk) * pr.nick
                    + 0.5 * ratio * (1.0 - o.wealth / 150.0) - 1.5 * Math.max(0, pr.inbreedF - 0.03)
                    + (!c.template && !c.cpu && !o.uuid().equals(st.ownerUuid) ? TradeSettings.get("cpu.playerStudBonus") : 0)
                    + rng.gaussian() * (1.0 - bk) * 0.35;
            c.score = sc;
            if (best == null || sc > best.score) best = c;
        }
        return best;
    }

    List<Cand> studPool(CpuOwner o, long now) {
        List<Cand> pool = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        data.eachRaw((id, m) -> {      // 候補になりうる馬(引退した牡馬)だけ Horse にする
            if (!Json.b(m, "deceased", false) && Json.b(m, "retired", false) && Sex.COLT.name().equals(Json.str(m, "sex", "")) && Json.str(m, "saleRef", "").isEmpty()) ids.add(id);
        });
        for (String sid : ids) {
            Horse h = data.horse(sid);
            if (h == null || h.deceased || h.sex != Sex.COLT || !h.retired || !h.saleRef.isEmpty()) continue;
            boolean mine = o.uuid().equals(h.ownerUuid);
            if (!mine && !h.studAvailable) continue;
            if (!mine && h.ownerUuid.isEmpty()) continue;
            Cand c = new Cand();
            c.stud = h; c.template = false; c.cpu = CpuOwner.isCpu(h.ownerUuid); c.fee = mine ? 0 : h.studFee; c.ownerUuid = h.ownerUuid;
            pool.add(c);
        }
        for (StallionDef s : data.stallions.values()) {
            Cand c = new Cand(); c.stud = s.toHorse(); c.template = true; c.fee = s.fee; pool.add(c);
        }
        return pool;
    }

    /** 1回の種付けで種付けする牝馬の数(1日の最大を、1日の回数で分けたもの)。 */
    static int perRunMax() {
        return (int) Math.ceil(TradeSettings.i("cpu.breedMaxPerDay") / Math.max(1.0, 1440.0 / Math.max(1, TradeSettings.i("cpu.breedEveryMin"))));
    }

    private int autoBreed(CpuOwner o, long now, int limit) {
        Rng rng = new Rng(localDay(now) * 1_000_003L ^ o.id.hashCode());
        List<Horse> mares = new ArrayList<>();
        int foals = 0, pregnant = 0;
        for (Horse h : loadAll(o)) {
            Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
            if (c == Cat.FOAL) foals++;
            if (c != Cat.MARE) continue;
            if (h.pregnantUntilMs > 0) { pregnant++; continue; }
            if (!h.saleRef.isEmpty() || h.location != Location.FARM) continue;
            mares.add(h);
        }
        int room = o.cap() - foals - pregnant;
        int n = Math.min(Math.min(room, limit), mares.size());
        if (n <= 0) return 0;
        mares.sort(Comparator.comparingDouble((Horse m) -> -Valuation.horseFair(data, m, Cat.MARE, now) * eyeFactor(o, m)));
        List<Cand> pool = studPool(o, now);
        int done = 0, tried = 0;
        for (Horse mare : mares) {
            if (done >= n) break;
            tried++;
            Cand c = choose(o, mare, pool, now, rng);
            boolean auto = false;
            if (c == null) {   // 選ばなかったら自動: 自動で用意した種牡馬と(種付け料なし)
                Cand a = new Cand();
                a.stud = wild("auto" + rng.nextLong(), Sex.COLT, rng, foalLevel(o, rng) + 20); a.stud.name = "自家の種牡馬"; a.stud.id = "stallion:auto"; a.stud.lineage = o.crown.isEmpty() ? "自家" : o.crown;
                a.stud.ped[1] = a.stud.id + "|" + a.stud.name;
                a.template = true; a.fee = 0; c = a; auto = true;
            }
            if (breedOne(o, mare, c, auto, now, rng)) done++;
        }
        if (done > 0) o.addLog(now, "種付け" + done + "頭");
        invalidate();
        return done;
    }

    boolean breedOne(CpuOwner o, Horse mare0, Cand c, boolean auto, long now, Rng rng) {
        Horse mare = data.horse(mare0.id);
        Horse stud = c.template ? c.stud : data.horse(c.stud.id);
        if (mare == null || stud == null) return false;
        if (!c.template && !stud.saleRef.isEmpty()) return false;
        long fee = c.fee;
        if (fee > 0 && !eco.withdraw(o.uuid(), fee)) return false;
        Breeding.Result r = Breeding.breed(mare, stud, c.template, fee, now, rng.nextLong(), Genetics.luck(o.ranchLevel, o.breed));
        if (!r.ok) { if (fee > 0) eco.deposit(o.uuid(), fee); return false; }
        data.saveHorse(mare);
        if (!c.template) {
            data.saveHorse(stud);
            if (fee > 0 && !stud.ownerUuid.isEmpty()) {
                eco.deposit(stud.ownerUuid, fee);
                trade.tell(stud.ownerUuid, "info", "コンピューター馬主「" + o.name + "」の" + mare.name + "が、あなたの" + stud.name + "と種付けしました(種付け料 +" + Money.fmt(fee) + (r.conceived ? "・受胎" : "・不受胎") + ")", now);
            }
        }
        o.addLog(now, "種付け: " + mare.name + " × " + (auto ? "自動(自家の種牡馬)" : stud.name) + (fee > 0 ? "(" + Money.fmt(fee) + ")" : "") + (r.conceived ? " 受胎" : " 不受胎"));
        data.kpi.log("cpu_breed", o.uuid(), o.name, mare.id, fee, mare.name + " x " + stud.name + (r.conceived ? " 受胎" : " 不受胎"), "sys", now);
        return true;
    }

    // ================================================================== 自動出走

    private static double gradeNeed(Grade g) {
        switch (g) {
            case G1: return 700; case G2: return 620; case G3: return 560; case OPEN: return 500;
            case LOCAL: return 440; case MINOR_LOCAL: return 400; case COND: return 380; default: return 300;
        }
    }

    /** この馬がそのレースに向いている度合い(0〜1.5)。適性と、グレードに対する能力。 */
    public double raceFit(CpuOwner o, Horse h, RaceDef d, long now) {
        double ab = Valuation.ability(h, now, Training.CFG.yearMs) * eyeFactor(o, h);
        double ratio = Math.min(1.3, ab / gradeNeed(d.grade));
        DistanceType dt = d.distance <= 1400 ? DistanceType.SPRINT : d.distance <= 1800 ? DistanceType.MILE : d.distance <= 2400 ? DistanceType.MIDDLE : DistanceType.LONG;
        double apt = 0.5 * h.apt.surface(d.surface).surfaceMul() + 0.5 * h.apt.distance(dt).distSpeedMul();
        return apt * ratio;
    }

    private void enterRaces(long now) {
        double ratio = TradeSettings.get("cpu.entryAfterRatio");
        int perOwner = TradeSettings.i("cpu.maxPerRace");
        List<CpuOwner> active = new ArrayList<>();
        for (CpuOwner o : list()) if (o.enabled) active.add(o);
        if (active.isEmpty()) return;
        if (autoRaces != null) {
            for (RaceInstance inst : autoRaces.openInstances()) {
                long span = Math.max(1, inst.closeMs - inst.openMs);
                if (now < inst.openMs + Math.round(span * ratio) || now >= inst.closeMs - 5_000L) continue;
                RaceDef d = data.races.get(inst.raceId);
                if (d != null) fill(inst, d, active, perOwner, now, true);
            }
        }
        if (scheduler != null) {
            for (RaceInstance inst : scheduler.all()) {
                if (inst.state != RaceInstance.State.REGISTRATION) continue;
                long span = Math.max(1, scheduler.timing.registration);
                if (now < inst.stateStartMs + Math.round(span * ratio)) continue;
                RaceDef d = data.races.get(inst.raceId);
                if (d != null) fill(inst, d, active, perOwner, now, false);
            }
        }
    }

    private void fill(RaceInstance inst, RaceDef d, List<CpuOwner> active, int perOwner, long now, boolean auto) {
        int limit = Math.max(1, (int) Math.floor(d.maxField * TradeSettings.get("cpu.fieldShare")));
        int cpuIn = 0;
        for (RaceInstance.Entry e : inst.entries) if (CpuOwner.isCpu(e.ownerUuid)) cpuIn++;
        if (cpuIn >= limit) return;
        List<CpuOwner> order = new ArrayList<>(active);
        Collections.shuffle(order, new Random(inst.seed ^ now / 20_000L));
        for (CpuOwner o : order) {
            if (cpuIn >= limit) return;
            int mine = 0; for (RaceInstance.Entry e : inst.entries) if (o.uuid().equals(e.ownerUuid)) mine++;
            if (mine >= perOwner) continue;
            Map<String, Cat> r = roster(now).get(o.uuid());
            if (r == null) continue;
            List<Horse> cands = new ArrayList<>();
            for (Map.Entry<String, Cat> e : r.entrySet()) {
                if (e.getValue() != Cat.RACER) continue;
                Horse h = data.horse(e.getKey());
                if (h == null || !o.uuid().equals(h.ownerUuid) || !h.registeredRaceId.isEmpty() || !h.saleRef.isEmpty() || h.location != Location.FARM) continue;
                Training.tick(h, now, Math.max(h.lastRaceMs, Math.max(h.lastTrainMs, h.lastFeedMs)));
                if (h.fatigue > TradeSettings.i("cpu.entryMaxFatigue") || h.isInjured(now)) continue;
                if (Eligibility.check(h, d, now, Training.CFG.yearMs) != null) continue;
                cands.add(h);
            }
            if (cands.isEmpty()) continue;
            cands.sort(Comparator.comparingDouble((Horse h) -> -raceFit(o, h, d, now)));
            double need = 0.55 - 0.15 * o.risk / 100.0 + 0.2 * (1.0 - o.judge / 100.0) * (o.id.hashCode() % 2 == 0 ? 1 : -1);
            for (Horse h : cands) {
                if (mine >= perOwner || cpuIn >= limit) break;
                if (raceFit(o, h, d, now) < need) break;
                Style st = h.apt.bestStyle();
                String res = auto ? autoRaces.register(inst.id, o.uuid(), o.name, h, st, now) : scheduler.register(inst.id, o.uuid(), o.name, h, st, now);
                if (res == null) { mine++; cpuIn++; data.saveHorse(h); }
            }
        }
    }

    // ================================================================== セール

    /** 出品の確率。強い馬ほど出しにくく、好きな馬・愛着が強いほど残す。目利きが低いと強さを見誤って手放すことがある。 */
    public double sellChance(CpuOwner o, Horse h, long now) {
        double str = strength(h, now);
        str = Math.max(0, Math.min(1.0, str + (eyeFactor(o, h) - 1.0) * 0.8));
        double p = TradeSettings.get("cpu.sellBase") * (0.4 + 1.2 * o.seller / 100.0) * (1.0 - 0.65 * o.attachment / 100.0 * 0.8)
                * (1.0 - 0.8 * str) * (1.0 - 0.7 * o.taste(h));
        return Math.max(TradeSettings.get("cpu.sellFloor"), Math.min(0.95, p));
    }

    private long reserveFor(CpuOwner o, Horse h, Cat c, long now, SaleVenue v) {
        double perceived = Valuation.horseFair(data, h, c, now) * bidEye(o, h);
        long r = Money.roundPrice(perceived * (0.7 + 0.5 * o.trade / 100.0));
        return Math.max(Math.max(Money.MIN_PRICE, v.minReserve), r);
    }

    /** セールの受付が始まったとき: コンピューター馬主が馬を出す。 */
    public void onSaleOpen(Sales.Event e, SaleVenue v, long now) {
        Rng rng = new Rng(e.seed ^ 0xC0FFEE);
        List<CpuOwner> order = new ArrayList<>();
        for (CpuOwner o : list()) if (o.enabled) order.add(o);
        Collections.shuffle(order, new Random(e.seed));
        int cpuCap = Math.max(0, (int) Math.floor(v.maxLots * 0.6));
        int cpuLots = 0;
        invalidate();
        for (CpuOwner o : order) {
            if (cpuLots >= cpuCap) break;
            if (!rng.chance(0.25 + 0.7 * o.activity / 100.0)) continue;
            int listed = 0, per = Math.min(TradeSettings.i("sales.cpuListMax"), TradeSettings.i("sales.maxPerSeller"));
            if (per <= 0) continue;
            List<Horse> hs = loadAll(o);
            Map<Cat, Integer> remain = new EnumMap<>(Cat.class);
            for (Horse h : hs) { Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs); if (c != null) remain.merge(c, 1, Integer::sum); }
            Collections.shuffle(hs, new Random(rng.nextLong()));
            for (Horse h : hs) {
                if (listed >= per || cpuLots >= cpuCap) break;
                Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
                if (c == null || !h.saleRef.isEmpty() || h.location != Location.FARM || !h.registeredRaceId.isEmpty()) continue;
                if (v.accepts(h, now) != null) continue;
                if (remain.getOrDefault(c, 0) < minKeep(c)) continue;      // 手持ちが少ない区分は出さない
                if (h.pregnantUntilMs > 0) continue;
                if (!rng.chance(sellChance(o, h, now))) continue;
                Res r = sales.list(e.id, o.uuid(), o.name, h.id, reserveFor(o, h, c, now, v), now);
                if (r.ok) { listed++; cpuLots++; remain.merge(c, -1, Integer::sum); o.addLog(now, h.name + "を" + e.venueName + "のセールに出品"); }
            }
            if (listed > 0) persist(o);
        }
        invalidate();
        if (farms != null) { try { farms.onSaleOpen(e, v, now); } catch (RuntimeException ex) { /* 生産牧場の出品に失敗しても開催は続ける */ } }
    }

    /** 競りの開始時、会場に来る馬主を決める(最大 sales.cpuAttendMax 人)。出品した馬主は来る。 */
    public List<String> pickAttendees(Sales.Event e, long now) {
        Rng rng = new Rng(e.seed ^ 0xA77E4D);
        Set<String> sellers = new HashSet<>();
        for (Sales.Lot l : e.lots) sellers.add(l.sellerUuid);
        List<CpuOwner> all = new ArrayList<>();
        for (CpuOwner o : listAll()) if (o.enabled) all.add(o);
        Collections.shuffle(all, new Random(e.seed ^ 77));
        List<String> out = new ArrayList<>();
        int max = TradeSettings.i("sales.cpuAttendMax");
        for (CpuOwner o : all) {
            if (out.size() >= max) break;
            if (sellers.contains(o.uuid()) || rng.chance(0.25 + 0.5 * o.activity / 100.0 + 0.15 * o.wealth / 100.0)) out.add(o.id);
        }
        return out;
    }

    /** この馬主がこの出品にいくらまで出すか(0=買わない)。馬の値打ち×好み×冒険心×必要度。目利きが低いと見誤る。 */
    /** 競りで馬の価値を見積もるときの目利き。見誤りは±25%までにとどめる(極端に高く見積もって、相場の2〜3倍で買わないように)。 */
    public static double bidEye(CpuOwner o, Horse h) {
        return Math.max(0.75, Math.min(1.25, eyeFactor(o, h)));
    }

    /** 入札上限(この馬に、この馬主が出してもよい最高額)。目星をつける前の「評価」で、実際に競るのは planSale で選んだ馬だけ。 */
    public long maxBid(CpuOwner o, Horse h, Sales.Lot lot, long now) {
        if (trade.canHold(o.uuid(), h, now) != null) return 0;
        if (o.isFarm()) return farms == null ? 0 : farms.maxBid(o, h, lot, now);
        Rng r = new Rng(((long) o.id.hashCode() << 32) ^ lot.horseId.hashCode() ^ 0xB1DL);
        double taste = o.taste(h);
        double interest = 0.3 + 0.5 * o.activity / 100.0 + 0.4 * taste;
        if (!r.chance(Math.min(0.97, interest))) return 0;
        double perceived = Valuation.horseFair(data, h, lot.cat, now) * bidEye(o, h);
        double need = count(o, lot.cat, now) < minKeep(lot.cat) ? 1.1 : 1.0;
        double v = perceived * need * (0.85 + 0.3 * taste) * (0.9 + 0.2 * o.risk / 100.0) * (1.0 - 0.10 * o.trade / 100.0)
                * TradeSettings.get("sales.cpuCapPct") / 100.0;
        double budget = eco.balance(o.uuid()) * (0.35 + 0.4 * o.risk / 100.0);
        return Math.max(0, Math.round(Math.min(v, budget)));
    }

    /** 事前に目星をつけたセール(再起動後に競りの途中から始まったときだけ、その場で立てる) */
    private final transient Set<String> planned = new HashSet<>();

    /**
     * 競りが始まる前に、会場に来る馬主ごとに「狙う馬」を決める。全頭を片っ端から判定して全部に入札する、ということがないよう、
     * 好み・予想より安く買えそうか・予算の範囲で、数頭(sales.cpuTargets × 活動度)だけに絞る。狙わなかった馬の上限は 0。
     * 予算は、所持金の sales.cpuBudgetPct% (強気な馬主ほど多く)。狙う馬の上限額の合計がそれをおおきく超えないようにする。
     */
    public void planSale(Sales.Event e, long now) {
        planned.add(e.id);
        int maxT = TradeSettings.i("sales.cpuTargets");
        for (String id : e.attendees) {
            CpuOwner o = owners.get(id);
            if (o == null || !o.enabled) continue;
            Rng rng = new Rng(e.seed ^ ((long) id.hashCode() * 131L) ^ 0x7A6E7L);
            List<Object[]> cand = new ArrayList<>(); // {Lot, 上限額, 点数}
            for (Sales.Lot l : e.lots) {
                if (l.status != Sales.LotStatus.LISTED || l.sellerUuid.equals(o.uuid())) continue;
                Horse h = data.horse(l.horseId);
                if (h == null) continue;
                long cap = maxBid(o, h, l, now);
                if (cap < l.reserve) continue; // 最低価格に届かない馬は、競っても落札できないので狙わない
                double score = o.taste(h) + 0.3 * Math.min(2.0, (double) cap / Math.max(1, l.reserve)) + rng.nextDouble() * 0.3;
                cand.add(new Object[] { l, cap, score });
            }
            cand.sort((a, b) -> Double.compare((Double) b[2], (Double) a[2]));
            int k = maxT <= 0 ? 0 : Math.max(1, (int) Math.round(maxT * (0.4 + 0.6 * o.activity / 100.0)));
            double budget = eco.balance(o.uuid()) * TradeSettings.get("sales.cpuBudgetPct") / 100.0 * (0.6 + 0.4 * o.risk / 100.0);
            double sum = 0;
            int chosen = 0;
            for (Sales.Lot l : e.lots) l.cpuMax.put(id, 0L);
            for (Object[] c : cand) {
                if (chosen >= k) break;
                Sales.Lot l = (Sales.Lot) c[0];
                long cap = Math.min((Long) c[1], Math.round(budget));
                if (cap < l.reserve) continue; // 予算が足りない
                if (chosen > 0 && sum + cap > budget * 1.6) continue;
                l.cpuMax.put(id, cap);
                sum += cap;
                chosen++;
            }
        }
    }

    /** 競り中(1秒ごと): 会場にいるコンピューター馬主が、間隔をあけて入札する。 */
    public void bidTick(Sales.Event e, Sales.Lot lot, long now) {
        Rng rng = new Rng(e.seed ^ lot.no * 31L ^ now / 1000L);
        long minMs = Math.round(TradeSettings.get("sales.cpuReactMinSec") * 1000), maxMs = Math.max(minMs + 1, Math.round(TradeSettings.get("sales.cpuReactMaxSec") * 1000));
        Horse h = null;
        for (String id : e.attendees) {
            CpuOwner o = owners.get(id);
            if (o == null || !o.enabled || o.uuid().equals(lot.sellerUuid) || o.uuid().equals(lot.bidderUuid)) continue;
            Long at = lot.react.get(id);
            if (at == null) { lot.react.put(id, now + minMs + (long) (rng.nextDouble() * (maxMs - minMs))); continue; }
            if (at == Long.MAX_VALUE || now < at) continue;
            if (h == null) h = data.horse(lot.horseId);
            if (h == null) return;
            if (!planned.contains(e.id)) planSale(e, now);
            Long cap = lot.cpuMax.get(id);
            if (cap == null) cap = 0L;
            long next = Sales.minNextBid(lot);
            cap = Math.min(cap, eco.balance(o.uuid())); // 先に落札した分で所持金が減っていたら、その範囲でしか競らない
            if (next > cap) { lot.react.put(id, Long.MAX_VALUE); continue; }
            long amount = next;
            if (o.risk > 60 && rng.chance(0.2)) amount = Math.min(cap, next + Math.max(1, Math.round(next * 0.05)));
            Res r = sales.bid(e.id, o.uuid(), o.name, amount, now);
            lot.react.put(id, r.ok ? now + minMs + (long) (rng.nextDouble() * (maxMs - minMs)) : now + 3000);
        }
    }

    // ================================================================== 売買サイト

    private void marketTick(long now) {
        if (market == null) return;
        Rng rng = new Rng(now / 300_000L * 7919L);
        List<CpuOwner> order = new ArrayList<>();
        for (CpuOwner o : list()) if (o.enabled) order.add(o);
        Collections.shuffle(order, new Random(rng.nextLong()));
        invalidate();
        for (CpuOwner o : order) {
            // 買う: 掘り出し物
            if (rng.chance(TradeSettings.get("market.cpuBuyChance") * (0.3 + o.activity / 100.0))) {
                for (Market.Listing l : market.open()) {
                    if (l.restricted() || CpuOwner.isCpu(l.sellerUuid) && l.sellerUuid.equals(o.uuid())) continue;
                    Horse h = data.horse(l.horseId);
                    if (h == null) continue;
                    Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
                    if (c == null) continue;
                    double perceived = Valuation.horseFair(data, h, c, now) * eyeFactor(o, h);
                    double want = 0.75 + 0.6 * o.taste(h) + (count(o, c, now) < minKeep(c) ? 0.15 : 0);
                    if (l.price <= perceived * 0.9 * want && l.price <= eco.balance(o.uuid()) * 0.5) {
                        Res r = market.buy(l.id, o.uuid(), o.name, now);
                        if (r.ok) { o.addLog(now, "売買サイトで" + h.name + "を" + Money.fmt(l.price) + "で購入"); persist(o); break; }
                    }
                }
            }
            // 売る: たまに出品
            int mine = 0; for (Market.Listing l : market.open()) if (l.sellerUuid.equals(o.uuid())) mine++;
            if (mine < 2 && rng.chance(0.06 * (0.3 + o.seller / 100.0))) {
                List<Horse> hs = loadAll(o);
                Map<Cat, Integer> remain = new EnumMap<>(Cat.class);
                for (Horse h : hs) { Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs); if (c != null) remain.merge(c, 1, Integer::sum); }
                Collections.shuffle(hs, new Random(rng.nextLong()));
                for (Horse h : hs) {
                    Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
                    if (c == null || !h.saleRef.isEmpty() || h.location != Location.FARM || !h.registeredRaceId.isEmpty() || h.pregnantUntilMs > 0) continue;
                    if (remain.getOrDefault(c, 0) < minKeep(c) || !rng.chance(sellChance(o, h, now))) continue;
                    long price = Money.roundPrice(Valuation.horseFair(data, h, c, now) * eyeFactor(o, h) * (0.95 + 0.4 * o.trade / 100.0));
                    Res r = market.list(o.uuid(), o.name, h.id, price, null, null, 0, now);
                    if (r.ok) { o.addLog(now, h.name + "を売買サイトに出品(" + Money.fmt(price) + ")"); persist(o); }
                    break;
                }
            }
        }
        invalidate();
    }

    // ================================================================== 画面用

    public Map<String, Object> view(CpuOwner o, long now) {
        Map<String, Object> m = new LinkedHashMap<>(o.toMap());
        m.put("uuid", o.uuid()); m.put("cap", o.cap()); m.put("balance", eco.balance(o.uuid()));
        m.put("counts", counts(o, now)); m.put("summary", o.summary());
        m.put("breedMinute", breedMinute(o));
        if (o.isFarm()) { m.put("total", total(o, now)); m.put("friends", farms == null ? 0 : farms.friendCount(o.id)); }
        return m;
    }
}
