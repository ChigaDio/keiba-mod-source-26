package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;
import com.keiba.core.Ranch.Res;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * コンピューター生産施設牧場の自動処理と、プレイヤーとの友好度・直接交渉。
 * 生産牧場は CpuOwner(farm 付き)で、馬の持ち主としては "cpu:f<番号>"。セール・売買・種付けの仕組みは CpuOwners/Sales/Market を共有する。
 *  - 決まった時刻: 牡馬・繁殖牝馬が最低頭数を下回っていたら自動で生成(幼駒は外部から迎える)
 *  - 一定時間ごと: 自分の繁殖牝馬に種付け(自分・ほかの牧場・コンピューター馬主・プレイヤーの牡馬、種牡馬ブックから)
 *  - 一定時間ごと: 幼駒・競走馬の訓練、売れ残りの判断、所有上限(100)の整理、定期収入
 *  - セール: 育成が済んだ幼駒は必ず出品。売買サイトにも、牧場主しだいでたまに出品
 *  - 友好度: 取引・種付けで上がり、種付け料の割引・友好度が必要な牡馬・売りに出していない馬の直接交渉(マイクラの1日に3回)につながる
 * ロックは使わない(Sales/Market から呼ばれても詰まらないように)。
 */
public final class ProducerFarms {
    public final GameData data;
    public final Economy eco;
    public final Trade trade;
    public final CpuOwners cpus;
    public Sales sales;
    public Market market;

    private long lastTick, lastMarket;
    private long lastSlot = Long.MIN_VALUE;
    private final Map<String, Map<String, Double>> friends = new ConcurrentHashMap<>();
    private final Map<String, long[]> quotes = new ConcurrentHashMap<>();   // 農場|馬|プレイヤー → {値段, マイクラの日}

    public ProducerFarms(GameData data, Economy eco, Trade trade, CpuOwners cpus) {
        this.data = data; this.eco = eco; this.trade = trade; this.cpus = cpus;
        cpus.farms = this;
        FarmRules.farms = this;
        trade.dealHook = this::onDeal;
    }

    private static long yearMs() { return Training.CFG.yearMs; }

    // ================================================================== 管理

    public void load(long now) {
        friends.clear(); quotes.clear();
        Map<String, Object> meta = data.store.getMap(Store.NS_META, "farmslot");
        lastSlot = meta == null ? Long.MIN_VALUE : Json.l(meta, "slot", Long.MIN_VALUE);
    }

    public List<CpuOwner> list() { return cpus.farmList(); }


    public CpuOwner get(String id) {
        CpuOwner o = cpus.get(id);
        return o != null && o.isFarm() ? o : null;
    }

    /** UUID が生産牧場のものならその牧場。 */
    public CpuOwner farmOfUuid(String uuid) {
        if (!CpuOwner.isCpu(uuid)) return null;
        return get(uuid.substring(CpuOwner.PREFIX.length()));
    }

    // ================================================================== 初期の馬・生成

    private Horse makeBreeder(CpuOwner o, Sex sex, double age, Rng rng, long now) {
        Horse h = cpus.makeForeignFoal(o, rng, now, age);
        h.sex = sex;
        cpus.grow(h, o, age, rng, now);
        double w = o.wealth / 100.0;
        if (sex == Sex.COLT) {
            h.wins += 2 + rng.nextInt(6); h.g1Wins += rng.chance(0.15 + 0.35 * w) ? 1 : 0; h.earnings += 2000L * h.wins;
        } else {
            h.wins += rng.nextInt(4); h.earnings += 1500L * h.wins;
        }
        Lifecycle.retire(h);
        data.saveHorse(h);
        return h;
    }

    /** 作成時の馬を用意する。 */
    public void populate(CpuOwner o, long now) {
        FarmProfile f = o.farm;
        Rng rng = new Rng(o.id.hashCode() * 131L + now);
        double w = o.wealth / 100.0;
        int cap = o.cap();
        int studs = Math.min(f.minStallions(), cap), mares = Math.min(f.minMares(), cap);
        int rest = Math.max(0, cap - studs - mares);
        int foals = Math.min(rest, (int) Math.round(6 + 10 * w)), racers = Math.min(Math.max(0, rest - foals), (int) Math.round(3 + 6 * w));
        for (int i = 0; i < studs; i++) makeBreeder(o, Sex.COLT, rng.range(5.0, 12.0), rng, now);
        for (int i = 0; i < mares; i++) makeBreeder(o, Sex.FILLY, rng.range(4.0, 14.0), rng, now);
        for (int i = 0; i < foals; i++) data.saveHorse(cpus.makeForeignFoal(o, rng, now, rng.range(0.05, Math.max(0.2, f.trainYears() + 0.4))));
        for (int i = 0; i < racers; i++) {
            double age = rng.range(2.0, 5.0);
            Horse h = cpus.makeForeignFoal(o, rng, now, age);
            cpus.grow(h, o, age, rng, now);
            data.saveHorse(h);
        }
        f.lastBreedMs = now - Math.floorMod(o.id.hashCode(), 3_600_000L);
        cpus.invalidate();
        repriceFarmStuds(o, now);
        o.addLog(now, "馬を用意しました(牡馬" + studs + "・繁殖牝馬" + mares + "・幼駒" + foals + "・競走馬" + racers + ")");
        cpus.persist(o);
    }

    /** 最低頭数を下回っている牡馬・繁殖牝馬を生成する(いますぐ)。 */
    public int topUp(CpuOwner o, long now) {
        FarmProfile f = o.farm;
        Rng rng = new Rng(cpus.localDay(now) * 7_919L ^ o.id.hashCode() ^ 0x70FFL);
        cpus.invalidate();
        int made = 0;
        int ns = cpus.count(o, Cat.STALLION, now), nm = cpus.count(o, Cat.MARE, now);
        for (int i = ns; i < f.minStallions() && cpus.total(o, now) + made < o.cap(); i++) { makeBreeder(o, Sex.COLT, rng.range(5.0, 12.0), rng, now); made++; }
        for (int i = nm; i < f.minMares() && cpus.total(o, now) + made < o.cap(); i++) { makeBreeder(o, Sex.FILLY, rng.range(4.0, 14.0), rng, now); made++; }
        if (made > 0) o.addLog(now, "最低頭数を下回っていたため、牡馬・繁殖牝馬を" + made + "頭 生成しました");
        cpus.invalidate();
        if (made > 0) repriceFarmStuds(o, now);
        return made;
    }

    // ================================================================== 定期処理

    public void tick(long now) {
        if (now - lastTick < 5_000L) return;
        lastTick = now;
        List<CpuOwner> fs = list();
        if (fs.isEmpty()) return;
        long slotMs = Math.max(1, TradeSettings.l("farm.slotMin")) * 60_000L;
        long zone = TradeSettings.l("cpu.zoneOffsetMin") * 60_000L;
        long idx = Math.floorDiv(Ops.worldLocal(now, zone), slotMs);
        if (lastSlot == Long.MIN_VALUE) { lastSlot = idx; saveSlot(); }
        if (idx > lastSlot) {
            long runs = Math.min(3, idx - lastSlot);
            lastSlot = idx; saveSlot();
            // 牧場が増えても一度に重くならないよう、牧場ごとに1つずつ(5秒に1牧場)処理する
            for (long i = 0; i < runs; i++) for (CpuOwner o : fs) pendingSlots.add(new Object[]{o.id, idx - runs + 1 + i});
        }
        int heavy = 0;   // この周期で重い処理(育成・生成・種付け)をするのは1回まで。残りは次の周期(5秒後)に回る
        if (!pendingSlots.isEmpty()) {
            Object[] j = pendingSlots.poll();
            CpuOwner o = get((String) j[0]);
            if (!slotBatchOpen) { cpus.invalidate(); slotBatchOpen = true; }       // 一巡の最初に馬の一覧を作り直す(牧場ごとにやると全頭を何度も読む)
            if (o != null && o.enabled) {
                try { slotFor(o, now, (Long) j[1]); } catch (RuntimeException ex) { o.addLog(now, "処理エラー: " + ex.getClass().getSimpleName()); cpus.persist(o); }
                heavy++;
            }
            if (pendingSlots.isEmpty()) { Valuation.invalidate(data); cpus.invalidate(); slotBatchOpen = false; }
        }
        for (CpuOwner o : fs) {
            if (!o.enabled || heavy >= 1) continue;
            FarmProfile f = o.farm;
            try {
                int off = Math.floorMod(o.id.hashCode(), 45);
                long genSlot = Ops.everyIndex(now, TradeSettings.l("farm.genEveryMin") * 60_000L, off * 60_000L, zone);
                if (f.lastGenDay != genSlot) {
                    boolean first = f.lastGenDay > genSlot;   // 周期の設定を変えた直後で、記録が先の番号になっているときは、補充せず周期だけ合わせる
                    f.lastGenDay = genSlot;
                    if (first) { cpus.persist(o); continue; }
                    topUp(o, now); cpus.persist(o); heavy++; continue;
                }
                if (Ops.elapsed(f.lastBreedMs, now) >= TradeSettings.l("farm.breedIntervalMin") * 60_000L) {
                    f.lastBreedMs = now; breedRun(o, now); cpus.persist(o); heavy++;
                }
            } catch (RuntimeException ex) { o.addLog(now, "処理エラー: " + ex.getClass().getSimpleName()); cpus.persist(o); }
        }
        if (now - lastMarket >= 300_000L) { lastMarket = now; try { marketTick(now); } catch (RuntimeException e) { /* 次の周期で */ } }
        if (heavy < 1 && !marketQueue.isEmpty()) marketStep(now);
    }

    private final java.util.ArrayDeque<Object[]> pendingSlots = new java.util.ArrayDeque<>();
    private boolean slotBatchOpen = false;

    private void saveSlot() { data.store.putMap(Store.NS_META, "farmslot", Json.map("slot", lastSlot)); }

    /** 確認用: すぐに育成・整理を行う。 */
    public void runSlotNow(long now) { runSlot(now, Long.MIN_VALUE + 1); }

    private void runSlot(long now, long slotIdx) {
        cpus.invalidate();
        for (CpuOwner o : list()) {
            if (!o.enabled) continue;
            try { slotFor(o, now, slotIdx); } catch (RuntimeException ex) { o.addLog(now, "処理エラー: " + ex.getClass().getSimpleName()); cpus.persist(o); }
        }
        Valuation.invalidate(data);
        cpus.invalidate();
    }

    public void slotFor(CpuOwner o, long now, long slotIdx) {
        FarmProfile f = o.farm;
        Rng rng = new Rng((slotIdx * 0x9E3779B97F4A7C15L) ^ o.id.hashCode() ^ now / 60_000L);
        long slotMs = Math.max(1, TradeSettings.l("farm.slotMin")) * 60_000L;
        long perDay = f.incomePerDay >= 0 ? f.incomePerDay : Math.round(TradeSettings.get("farm.incomeBase") + TradeSettings.get("farm.incomePerWealth") * o.wealth);
        long income = Math.round(perDay * slotMs / 86_400_000.0);
        if (income > 0) eco.deposit(o.uuid(), income);
        int trained = 0;
        for (Horse h : cpus.loadAll(o)) if (!h.retired && h.location == Location.FARM && h.saleRef.isEmpty()) { trained += cpus.trainSlot(o, h, now, slotMs, rng); data.saveHorse(h); }
        cpus.invalidate();
        int[] r = maintain(o, now, rng);
        int added = 0;
        if (cpus.count(o, Cat.FOAL, now) < TradeSettings.i("farm.maxFoals")) added = cpus.foreignFoal(o, now, rng);
        repriceFarmStuds(o, now);
        if (trained + r[0] + r[1] + r[2] + added > 0) o.addLog(now, "訓練" + trained + "回・繁殖入り" + r[0] + "頭・完全引退" + r[1] + "頭・上限整理" + r[2] + "頭・幼駒導入" + added + "頭");
        cpus.persist(o);
    }

    // ------------------------------------------------------------------ 整理(売れ残り・年齢・上限)

    static double peakAge(Horse h) { return GrowthModel.peakTo(h.growth); }

    private double keepValue(CpuOwner o, Horse h, Cat c, long now) {
        double v = Valuation.horseFair(data, h, c, now) * CpuOwners.eyeFactor(o, h);
        return v * (1.0 + 0.5 * o.attachment / 100.0 * o.taste(h));
    }

    /** 売れ残りの判断と上限の整理。戻り値: {繁殖入り, 完全引退, 上限で整理}。 */
    int[] maintain(CpuOwner o, long now, Rng rng) {
        FarmProfile f = o.farm;
        int toBreeding = 0, gone = 0, culled = 0;
        double margin = TradeSettings.get("farm.growthMargin");
        List<Horse> hs = cpus.loadAll(o);
        Set<String> alive = new HashSet<>();
        for (Horse h : hs) alive.add(h.id);
        f.listed.keySet().retainAll(alive); f.plan.keySet().retainAll(alive);
        for (Horse h : hs) {
            if (!h.saleRef.isEmpty() || h.location != Location.FARM || h.pregnantUntilMs > 0 || !h.registeredRaceId.isEmpty()) continue;
            double age = h.ageYears(now, yearMs());
            Cat c = CpuOwner.catOf(h, now, yearMs());
            if (c == null) { if (h.retired) { cpus.fullRetire(h); gone++; } else if (age >= 2.0) { cpus.fullRetire(h); gone++; } continue; }
            // 引退した牡馬・繁殖牝馬が繁殖できる年齢を過ぎた
            if ((c == Cat.STALLION || c == Cat.MARE) && age > Lifecycle.MAX_BREED_AGE) { cpus.fullRetire(h); gone++; continue; }
            if (h.retired) continue;
            // 成長型の山を越えても売れ残った馬
            int listed = f.listed.getOrDefault(h.id, 0);
            boolean past = age > peakAge(h) + margin;
            if (past && (listed >= 1 || age > peakAge(h) + margin + 1.5)) {
                double fair = Valuation.horseFair(data, h, h.sex == Sex.COLT ? Cat.STALLION : Cat.MARE, now) * CpuOwners.eyeFactor(o, h);
                double need = TradeSettings.get("farm.keepFair") * (1.3 - 0.6 * o.taste(h));
                if ((h.sex == Sex.COLT || h.sex == Sex.FILLY) && fair >= need) {
                    Lifecycle.retire(h); data.saveHorse(h); f.listed.remove(h.id); f.plan.remove(h.id); toBreeding++;
                    o.addLog(now, h.name + "は売れ残ったが血統が優れているため" + (h.sex == Sex.COLT ? "牡馬" : "繁殖牝馬") + "に入れました");
                } else {
                    o.addLog(now, h.name + "は売れ残ったため完全引退させました");
                    cpus.fullRetire(h); f.listed.remove(h.id); f.plan.remove(h.id); gone++;
                }
                cpus.invalidate();
            }
        }
        // 所有上限(合計)を超えたら、好みと能力で不要な馬を完全引退
        cpus.invalidate();
        for (int guard = 0; guard < 120 && cpus.total(o, now) > o.cap(); guard++) {
            Horse worst = null; double wv = Double.MAX_VALUE;
            int ns = cpus.count(o, Cat.STALLION, now), nm = cpus.count(o, Cat.MARE, now);
            for (Horse x : cpus.loadAll(o)) {
                Cat c = CpuOwner.catOf(x, now, yearMs());
                if (c == null || !x.saleRef.isEmpty() || x.pregnantUntilMs > 0 || !x.registeredRaceId.isEmpty()) continue;
                double v = keepValue(o, x, c, now);
                if (c == Cat.STALLION && ns <= f.minStallions()) v *= 50;      // 最低頭数の牡馬・繁殖牝馬は守る
                if (c == Cat.MARE && nm <= f.minMares()) v *= 50;
                if (c == Cat.FOAL) v *= 0.8;                                    // 幼駒・競走馬は売れるが、上限を超えたら先に手放す
                if (v < wv) { wv = v; worst = x; }
            }
            if (worst == null) break;
            o.addLog(now, "所有上限のため " + worst.name + " を完全引退させました");
            cpus.fullRetire(worst); f.listed.remove(worst.id); f.plan.remove(worst.id); culled++;
            cpus.invalidate();
        }
        return new int[]{toBreeding, gone, culled};
    }

    // ------------------------------------------------------------------ 種牡馬の値付け

    /** 牡馬の種付け料を決める。友好度が必要な牡馬(適正額が高い)は、友好度の高い人にだけ使わせる(使えるかは studDeny で判断)。 */
    public void repriceFarmStuds(CpuOwner o, long now) {
        for (Horse h : cpus.loadAll(o)) {
            if (CpuOwner.catOf(h, now, yearMs()) != Cat.STALLION) continue;
            boolean old = h.ageYears(now, yearMs()) >= Lifecycle.MAX_BREED_AGE + 1;
            long fair = Valuation.studFair(data, h, now);
            double perceived = fair * CpuOwners.eyeFactor(o, h);
            long fee = Money.roundPrice(perceived * (0.85 + 0.4 * o.trade / 100.0));
            boolean avail = !old && h.saleRef.isEmpty();
            if (h.studAvailable != avail || h.studFee != fee) { h.studAvailable = avail; h.studFee = fee; data.saveHorse(h); }
        }
    }

    // ================================================================== 種付け

    public int breedNow(String id, long now) {
        CpuOwner o = get(id);
        if (o == null) return 0;
        cpus.invalidate();
        int n = breedRun(o, now);
        o.farm.lastBreedMs = now;
        cpus.persist(o);
        return n;
    }

    private int breedRun(CpuOwner o, long now) {
        FarmProfile f = o.farm;
        Rng rng = new Rng(now / 60_000L * 1_000_003L ^ o.id.hashCode());
        cpus.invalidate();
        List<Horse> mares = new ArrayList<>();
        int foals = 0, pregnant = 0;
        for (Horse h : cpus.loadAll(o)) {
            Cat c = CpuOwner.catOf(h, now, yearMs());
            if (c == Cat.FOAL) foals++;
            if (c != Cat.MARE) continue;
            if (h.pregnantUntilMs > 0) { pregnant++; continue; }
            if (!h.saleRef.isEmpty() || h.location != Location.FARM) continue;
            mares.add(h);
        }
        int room = Math.min(o.cap() - cpus.total(o, now) - pregnant, TradeSettings.i("farm.maxFoals") - foals - pregnant);
        int n = Math.min(Math.min(room, TradeSettings.i("farm.breedPerRun")), mares.size());
        if (n <= 0) return 0;
        // 値打ちのある牝馬から(目利きでぶれる)
        mares.sort(Comparator.comparingDouble((Horse m) -> -Valuation.horseFair(data, m, Cat.MARE, now) * CpuOwners.eyeFactor(o, m)));
        List<CpuOwners.Cand> pool = cpus.studPool(o, now);
        int done = 0;
        for (Horse mare : mares) {
            if (done >= n) break;
            CpuOwners.Cand c = cpus.choose(o, mare, pool, now, rng);
            boolean auto = false;
            if (c == null) {
                CpuOwners.Cand a = new CpuOwners.Cand();
                a.stud = CpuOwners.wild("auto" + rng.nextLong(), Sex.COLT, rng, CpuOwners.foalLevel(o, rng) + 20); a.stud.name = "自家の種牡馬"; a.stud.id = "stallion:auto";
                a.stud.lineage = o.crown.isEmpty() ? "自家" : o.crown; a.stud.ped[1] = a.stud.id + "|" + a.stud.name;
                a.template = true; a.fee = 0; c = a; auto = true;
            }
            if (cpus.breedOne(o, mare, c, auto, now, rng)) done++;
        }
        if (done > 0) o.addLog(now, "種付け" + done + "頭");
        cpus.invalidate();
        return done;
    }

    // ================================================================== セール・売買サイトへの出品

    private double marketProb(CpuOwner o) {
        return Math.max(0, Math.min(1.0, o.farm.marketPct() / 100.0 * (0.5 + o.trade / 100.0)));
    }

    /** 売りに出してよい馬か(幼駒は育成が済んだら必ず・競走馬は常に・牡馬/繁殖牝馬は最低頭数を超えた分だけ)。 */
    private boolean sellable(CpuOwner o, Horse h, Cat c, Map<Cat, Integer> remain, long now, Rng rng) {
        FarmProfile f = o.farm;
        if (h.pregnantUntilMs > 0 || h.location != Location.FARM || !h.saleRef.isEmpty() || !h.registeredRaceId.isEmpty() || h.deceased) return false;
        switch (c) {
            case FOAL: return h.ageYears(now, yearMs()) >= f.trainYears();
            case RACER: return true;
            case STALLION: return remain.getOrDefault(c, 0) > f.minStallions() && rng.chance(cpus.sellChance(o, h, now));
            default: return remain.getOrDefault(c, 0) > f.minMares() && rng.chance(cpus.sellChance(o, h, now));
        }
    }

    private String channel(CpuOwner o, Horse h, Rng rng) {
        String ch = o.farm.plan.get(h.id);
        if (ch == null) { ch = rng.chance(marketProb(o)) ? "market" : "sale"; o.farm.plan.put(h.id, ch); }
        return ch;
    }

    private Map<Cat, Integer> remain(CpuOwner o, long now) {
        Map<Cat, Integer> m = new EnumMap<>(Cat.class);
        for (Horse h : cpus.loadAll(o)) { Cat c = CpuOwner.catOf(h, now, yearMs()); if (c != null) m.merge(c, 1, Integer::sum); }
        return m;
    }

    private boolean isFarmUuid(String uuid) { return farmOfUuid(uuid) != null; }

    /** セールの受付が始まったとき: 生産牧場が馬を出す。育成の済んだ幼駒は必ず出す(売買サイト行きと決めた馬を除く)。 */
    public void onSaleOpen(Sales.Event e, SaleVenue v, long now) {
        Rng rng = new Rng(e.seed ^ 0xFA21L);
        List<CpuOwner> order = new ArrayList<>();
        for (CpuOwner o : list()) if (o.enabled) order.add(o);
        Collections.shuffle(order, new Random(e.seed ^ 31));
        int share = (int) Math.floor(v.maxLots * TradeSettings.get("farm.saleShare"));
        cpus.invalidate();
        for (CpuOwner o : order) {
            int farmLots = 0;
            for (Sales.Lot l : e.lots) if (isFarmUuid(l.sellerUuid)) farmLots++;
            if (farmLots >= share) break;
            FarmProfile f = o.farm;
            Map<Cat, Integer> remain = remain(o, now);
            List<Horse> hs = cpus.loadAll(o);
            // 売れ残りが多い馬(何度も出した馬)を先に、次に値打ちの高い順
            hs.sort(Comparator.comparingDouble((Horse h) -> -(f.listed.getOrDefault(h.id, 0) * 1e9 + Valuation.horseFair(data, h, now))));
            int listed = 0, per = TradeSettings.i("farm.salePerSeller");
            for (Horse h : hs) {
                if (listed >= per || farmLots >= share) break;
                Cat c = CpuOwner.catOf(h, now, yearMs());
                if (c == null || v.accepts(h, now) != null) continue;
                if (!sellable(o, h, c, remain, now, rng)) continue;
                if (channel(o, h, rng).equals("market")) continue;
                // 売れ残るたびに最低価格を下げていく(最大で45%引き)
                double markdown = Math.max(0.55, 1.0 - 0.15 * f.listed.getOrDefault(h.id, 0));
                long reserve = Math.max(Math.max(Money.MIN_PRICE, v.minReserve), Money.roundPrice(Valuation.horseFair(data, h, c, now) * CpuOwners.bidEye(o, h) * (0.7 + 0.5 * o.trade / 100.0) * markdown));
                Res r = sales.list(e.id, o.uuid(), o.name, h.id, reserve, now);
                if (r.ok) {
                    listed++; farmLots++; remain.merge(c, -1, Integer::sum);
                    f.listed.merge(h.id, 1, Integer::sum); f.plan.remove(h.id);
                    o.addLog(now, h.name + "を" + e.venueName + "のセールに出品(" + Money.fmt(reserve) + "〜)");
                }
            }
            if (listed > 0) cpus.persist(o);
        }
        cpus.invalidate();
    }

    /** 競りでの入札上限。牡馬・繁殖牝馬が最低頭数に足りないときは欲しがる。幼駒・競走馬は好みの掘り出し物だけ。 */
    public long maxBid(CpuOwner o, Horse h, Sales.Lot lot, long now) {
        FarmProfile f = o.farm;
        Rng r = new Rng(((long) o.id.hashCode() << 32) ^ lot.horseId.hashCode() ^ 0xFB1DL);
        double taste = o.taste(h);
        boolean need = lot.cat == Cat.STALLION && cpus.count(o, Cat.STALLION, now) < f.minStallions()
                || lot.cat == Cat.MARE && cpus.count(o, Cat.MARE, now) < f.minMares();
        double interest = (need ? 0.6 : 0.12) + 0.3 * o.activity / 100.0 + 0.4 * taste;
        if (!r.chance(Math.min(0.97, interest))) return 0;
        double perceived = Valuation.horseFair(data, h, lot.cat, now) * CpuOwners.bidEye(o, h);
        double v = perceived * (need ? 1.1 : 0.85) * (0.85 + 0.3 * taste) * (0.9 + 0.2 * o.risk / 100.0) * (1.0 - 0.10 * o.trade / 100.0)
                * TradeSettings.get("sales.cpuCapPct") / 100.0;
        double budget = eco.balance(o.uuid()) * (0.35 + 0.4 * o.risk / 100.0);
        return Math.max(0, Math.round(Math.min(v, budget)));
    }

    /** 売買サイトの売り買いは、牧場が増えても一度に重くならないよう、5秒に1牧場ずつ回す(一巡は5分ごとに始まる)。 */
    private final java.util.ArrayDeque<String> marketQueue = new java.util.ArrayDeque<>();
    private Rng marketRng;
    private boolean marketBatchOpen = false;

    private void marketTick(long now) {
        if (market == null) return;
        if (!marketQueue.isEmpty()) return;          // 前の一巡が終わっていなければ重ねない
        Rng rng = new Rng(now / 300_000L * 6151L);
        List<CpuOwner> order = new ArrayList<>();
        for (CpuOwner o : list()) if (o.enabled) order.add(o);
        Collections.shuffle(order, new Random(rng.nextLong()));
        for (CpuOwner o : order) marketQueue.add(o.id);
        marketRng = rng;
        marketBatchOpen = false;
    }

    private void marketStep(long now) {
        String id = marketQueue.poll();
        if (id == null || market == null) return;
        if (!marketBatchOpen) { cpus.invalidate(); marketBatchOpen = true; }
        CpuOwner o = get(id);
        if (o != null && o.enabled) {
            try { marketOne(o, now, marketRng); } catch (RuntimeException e) { /* 次の周期で */ }
        }
        if (marketQueue.isEmpty()) { cpus.invalidate(); marketBatchOpen = false; }
    }

    private void marketOne(CpuOwner o, long now, Rng rng) {
        {
            FarmProfile f = o.farm;
            // 買う: 足りない牡馬・繁殖牝馬と、好みの掘り出し物
            if (rng.chance(TradeSettings.get("market.cpuBuyChance") * (0.3 + o.activity / 100.0) * 2)) {
                for (Market.Listing l : market.open()) {
                    if (l.restricted() || l.sellerUuid.equals(o.uuid())) continue;
                    Horse h = data.horse(l.horseId);
                    if (h == null) continue;
                    Cat c = CpuOwner.catOf(h, now, yearMs());
                    if (c == null) continue;
                    boolean need = c == Cat.STALLION && cpus.count(o, c, now) < f.minStallions() || c == Cat.MARE && cpus.count(o, c, now) < f.minMares();
                    double perceived = Valuation.horseFair(data, h, c, now) * CpuOwners.eyeFactor(o, h);
                    double want = (need ? 1.15 : 0.7) + 0.5 * o.taste(h);
                    if (l.price <= perceived * 0.9 * want && l.price <= eco.balance(o.uuid()) * 0.5 && trade.canHold(o.uuid(), h, now) == null) {
                        Res r = market.buy(l.id, o.uuid(), o.name, now);
                        if (r.ok) { o.addLog(now, "売買サイトで" + h.name + "を" + Money.fmt(l.price) + "で購入"); cpus.persist(o); break; }
                    }
                }
            }
            // 売る: 売買サイト行きと決めた馬
            int open = 0; for (Market.Listing l : market.open()) if (l.sellerUuid.equals(o.uuid())) open++;
            int max = Math.min(TradeSettings.i("farm.marketMax"), TradeSettings.i("market.maxListings"));
            if (open >= max) return;
            Map<Cat, Integer> remain = remain(o, now);
            for (Horse h : cpus.loadAll(o)) {
                if (open >= max) break;
                Cat c = CpuOwner.catOf(h, now, yearMs());
                if (c == null || !sellable(o, h, c, remain, now, rng)) continue;
                if (!channel(o, h, rng).equals("market")) continue;
                double markdown = Math.max(0.55, 1.0 - 0.15 * f.listed.getOrDefault(h.id, 0));
                long price = Money.roundPrice(Valuation.horseFair(data, h, c, now) * CpuOwners.eyeFactor(o, h) * (0.95 + 0.4 * o.trade / 100.0) * markdown);
                Res r = market.list(o.uuid(), o.name, h.id, price, null, null, 0, now);
                if (r.ok) {
                    open++; remain.merge(c, -1, Integer::sum);
                    f.listed.merge(h.id, 1, Integer::sum); f.plan.remove(h.id);
                    o.addLog(now, h.name + "を売買サイトに出品(" + Money.fmt(price) + ")");
                }
            }
            cpus.persist(o);
        }
    }

    // ================================================================== 友好度

    private Map<String, Double> fmap(String farmId) {
        return friends.computeIfAbsent(farmId, id -> {
            Map<String, Double> m = new ConcurrentHashMap<>();
            Map<String, Object> raw = data.store.getMap(Store.NS_META, "farmfriend:" + id);
            if (raw != null) for (Map.Entry<String, Object> e : raw.entrySet()) if (e.getValue() instanceof Number) m.put(e.getKey(), ((Number) e.getValue()).doubleValue());
            return m;
        });
    }

    public double points(String uuid, String farmId) { Double d = fmap(farmId).get(uuid); return d == null ? 0 : d; }

    public static int levelOf(double pts) {
        int lv = 0;
        for (int i = 1; i <= 5; i++) if (pts >= TradeSettings.get("farm.friendLv" + i)) lv = i;
        return lv;
    }

    public int level(String uuid, String farmId) { return levelOf(points(uuid, farmId)); }

    public static String levelLabel(int lv) { return new String[]{"初対面", "顔なじみ", "常連", "お得意様", "親友", "盟友"}[Math.max(0, Math.min(5, lv))]; }

    /** 次のレベルに必要な友好度(最大なら -1)。 */
    public static double nextAt(int lv) { return lv >= 5 ? -1 : TradeSettings.get("farm.friendLv" + (lv + 1)); }

    public void addPoints(String uuid, String farmId, double delta, long now) {
        if (uuid == null || uuid.isEmpty() || CpuOwner.isCpu(uuid)) return;
        Map<String, Double> m = fmap(farmId);
        double v = Math.max(0, Math.min(1_000_000, points(uuid, farmId) + delta));
        m.put(uuid, v);
        data.store.putMap(Store.NS_META, "farmfriend:" + farmId, new LinkedHashMap<String, Object>(m));
    }

    public int friendCount(String farmId) { return fmap(farmId).size(); }

    public Map<String, Double> friendPoints(String farmId) { return new LinkedHashMap<>(fmap(farmId)); }

    private void onDeal(String seller, String buyer, Horse h, long price, String kind, long now) {
        CpuOwner sf = farmOfUuid(seller), bf = farmOfUuid(buyer);
        if (sf != null && !CpuOwner.isCpu(buyer)) addPoints(buyer, sf.id, TradeSettings.get("farm.friendPerDeal") * (0.5 + sf.farm.friendliness / 100.0), now);
        if (bf != null && !CpuOwner.isCpu(seller)) addPoints(seller, bf.id, TradeSettings.get("farm.friendPerDeal") * (0.5 + bf.farm.friendliness / 100.0), now);
    }

    // ------------------------------------------------------------------ 種付け(プレイヤー)

    /** この牡馬が友好度が必要な牡馬か(生産牧場の、適正額が高い牡馬)。 */
    public boolean isVip(Horse stud, long now) {
        CpuOwner f = farmOfUuid(stud.ownerUuid);
        if (f == null || !stud.retired || stud.sex != Sex.COLT || stud.deceased || !stud.saleRef.isEmpty()) return false;
        if (stud.ageYears(now, yearMs()) >= Lifecycle.MAX_BREED_AGE + 1) return false;
        return Valuation.studFair(data, stud, now) >= TradeSettings.l("farm.vipFair");
    }

    /** プレイヤーがこの牡馬を使えるか。使えなければ理由。 */
    public String studDeny(String uuid, Horse stud, long now) {
        CpuOwner f = farmOfUuid(stud.ownerUuid);
        if (f == null) return null;
        if (isVip(stud, now)) {
            int need = TradeSettings.i("farm.vipLevel");
            if (level(uuid, f.id) < need) return "「" + f.name + "」の看板種牡馬です。友好度が「" + levelLabel(need) + "」以上の人にだけ使わせてくれます";
        }
        return null;
    }

    /** 友好度による割引後の種付け料。 */
    public long studFee(String uuid, Horse stud) {
        CpuOwner f = farmOfUuid(stud.ownerUuid);
        long base = stud.studFee;
        if (f == null || base <= 0) return base;
        int lv = level(uuid, f.id);
        double disc = TradeSettings.get("farm.friendDiscountMax") / 100.0 * lv / 5.0 * (0.7 + 0.6 * f.farm.friendliness / 100.0);
        return Money.roundPrice(base * (1.0 - Math.min(0.9, disc)));
    }

    public void onStud(String uuid, Horse stud, long fee, long now) {
        CpuOwner f = farmOfUuid(stud.ownerUuid);
        if (f == null) return;
        addPoints(uuid, f.id, TradeSettings.get("farm.friendPerStud") * (0.5 + f.farm.friendliness / 100.0), now);
        f.addLog(now, "種付け(プレイヤー): " + stud.name + " " + Money.fmt(fee));
        cpus.persist(f);
    }

    // ================================================================== 直接交渉

    private long mcDay(long now) { return Math.floorDiv(now, Math.max(1, TradeSettings.l("farm.mcDayMinutes")) * 60_000L); }

    private Map<String, Object> negoMeta() {
        Map<String, Object> m = data.store.getMap(Store.NS_META, "farmnego");
        return m == null ? new LinkedHashMap<>() : new LinkedHashMap<>(m);
    }

    /** 今日(マイクラの1日)あとどれだけ交渉できるか。 */
    public int negoLeft(String uuid, long now) {
        Map<String, Object> e = Json.obj(negoMeta(), uuid);
        long day = mcDay(now);
        int used = Json.l(e, "day", -1) == day ? Json.i(e, "n", 0) : 0;
        return Math.max(0, TradeSettings.i("farm.negoPerDay") - used);
    }

    /** 次に回数が戻るまでの時間(ミリ秒)。 */
    public long negoResetMs(long now) {
        long len = Math.max(1, TradeSettings.l("farm.mcDayMinutes")) * 60_000L;
        return (mcDay(now) + 1) * len - now;
    }

    private void negoUse(String uuid, long now) {
        Map<String, Object> m = negoMeta();
        long day = mcDay(now);
        Map<String, Object> e = Json.obj(m, uuid);
        int used = Json.l(e, "day", -1) == day ? Json.i(e, "n", 0) : 0;
        m.put(uuid, Json.map("day", day, "n", used + 1));
        for (Iterator<Map.Entry<String, Object>> it = m.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Object> en = it.next();
            if (en.getValue() instanceof Map && Json.l(Json.obj(m, en.getKey()), "day", -1) < day - 2) it.remove();
        }
        data.store.putMap(Store.NS_META, "farmnego", m);
    }

    /** その馬を譲ってもらうのに必要な友好度レベル。強い馬・好きな馬・愛着のある牧場主ほど高い。 */
    public int needLevel(CpuOwner f, Horse h, long now) {
        double str = CpuOwners.strength(h, now);
        int extra = (int) Math.round(3.0 * str * (0.4 + 0.6 * f.attachment / 100.0) * (0.5 + f.taste(h)));
        return Math.min(5, TradeSettings.i("farm.negoMinLevel") + extra);
    }

    /** 牧場主の言い値。目利きが低いと見誤る。 */
    public long askPrice(CpuOwner f, Horse h, Cat c, int level, long now) {
        double mk = Math.max(0.8, TradeSettings.get("farm.negoMarkup") - TradeSettings.get("farm.negoStepDown") * level);
        double v = Valuation.horseFair(data, h, c, now) * CpuOwners.eyeFactor(f, h) * mk * (0.85 + 0.3 * f.farm.greed / 100.0);
        return Money.roundPrice(v);
    }

    /** 直接交渉に出せる馬(売りに出していない・動ける馬)。 */
    public List<Horse> negotiable(CpuOwner f, long now) {
        List<Horse> out = new ArrayList<>();
        for (Horse h : cpus.loadAll(f)) {
            if (!h.saleRef.isEmpty() || h.location != Location.FARM || h.pregnantUntilMs > 0 || !h.registeredRaceId.isEmpty()) continue;
            if (CpuOwner.catOf(h, now, yearMs()) == null) continue;
            out.add(h);
        }
        return out;
    }

    private static String qkey(String farm, String horse, String uuid) { return farm + "|" + horse + "|" + uuid; }

    /** 提示中の値段(あれば)。 */
    public long quoteFor(String uuid, String farmId, String horseId, long now) {
        long[] q = quotes.get(qkey(farmId, horseId, uuid));
        return q != null && q[1] == mcDay(now) ? q[0] : 0;
    }

    /**
     * 頼み込んで馬を買う。戻り値: ok・outcome(SOLD/COUNTER/REFUSED/INSULT)・message・ask(提示額)・left(今日の残り回数)。
     * 回数は成否にかかわらず1回使う(提示された値段で買うときは使わない)。引数の誤りは例外(回数は使わない)。
     */
    public Map<String, Object> negotiate(String uuid, String name, String farmId, String horseId, long offer, long now) {
        CpuOwner f = get(farmId);
        if (f == null || !f.enabled) throw new IllegalArgumentException("その牧場はありません");
        Horse h = data.horse(horseId);
        if (h == null || !f.uuid().equals(h.ownerUuid) || h.deceased) throw new IllegalArgumentException("その馬はこの牧場にいません");
        if (!h.saleRef.isEmpty()) throw new IllegalArgumentException("その馬はセール・売買サイトに出されています。そちらから買ってください");
        if (h.location != Location.FARM || h.pregnantUntilMs > 0 || !h.registeredRaceId.isEmpty()) throw new IllegalArgumentException("その馬はいま譲れません(移動中・出産前など)");
        Cat c = Trade.catOf(h, now);
        if (c == null) throw new IllegalArgumentException("この馬は取引できません");
        if (offer < Money.MIN_PRICE || offer > Money.MAX_PRICE) throw new IllegalArgumentException("金額が不正です");
        String cap = trade.canHold(uuid, h, now);
        if (cap != null) throw new IllegalArgumentException(cap);
        if (eco.balance(uuid) < offer) throw new IllegalArgumentException("所持金が足りません(" + Money.fmt(offer) + ")");
        int L = level(uuid, f.id);
        long quoted = quoteFor(uuid, f.id, h.id, now);
        boolean hit = quoted > 0 && offer >= quoted;
        if (!hit && negoLeft(uuid, now) <= 0) throw new IllegalArgumentException("今日はもう頼み込めません(マイクラの1日に" + TradeSettings.i("farm.negoPerDay") + "回まで)。あと " + (negoResetMs(now) / 60000 + 1) + "分で戻ります");
        if (!hit) negoUse(uuid, now);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("farm", f.name); res.put("horse", h.name);
        int need = needLevel(f, h, now);
        if (!hit && L < need) {
            res.put("ok", false); res.put("outcome", "REFUSED");
            res.put("message", f.name + "の牧場主「" + (need - L >= 2 ? "この馬は大事な馬でね。まだ譲れないよ。もっと付き合いを深めてからだ。" : "うーん、もう少し親しくなったら考えよう。") + "」");
            res.put("left", negoLeft(uuid, now)); res.put("needLevel", need); res.put("level", L);
            data.kpi.log("farm_nego", uuid, name, h.id, offer, "断られた:" + f.name, "sys", now);
            return res;
        }
        long ask = askPrice(f, h, c, L, now);
        // 親しい人には少しまけてくれる(同じ日・同じ相手・同じ馬なら結果は変わらない)
        Rng rng = new Rng((long) f.id.hashCode() * 31 + h.id.hashCode() ^ uuid.hashCode() ^ mcDay(now) * 977L);
        boolean soften = L >= 2 && offer >= ask * (0.97 - 0.03 * L) && rng.chance(0.4 + 0.5 * f.farm.friendliness / 100.0);
        if (hit || offer >= ask || soften) {
            long price = hit ? Math.min(offer, quoted) : Math.min(offer, ask);
            if (!eco.withdraw(uuid, price)) throw new IllegalArgumentException("所持金が足りません(" + Money.fmt(price) + ")");
            eco.deposit(f.uuid(), price);
            trade.transfer(h, uuid, name, now);
            f.farm.listed.remove(h.id); f.farm.plan.remove(h.id);
            quotes.remove(qkey(f.id, h.id, uuid));
            addPoints(uuid, f.id, TradeSettings.get("farm.friendPerDeal") * (0.5 + f.farm.friendliness / 100.0) + 2, now);
            f.addLog(now, h.name + "を" + name + "さんに" + Money.fmt(price) + "で譲りました(直接交渉)");
            cpus.persist(f); cpus.invalidate();
            trade.tell(uuid, "result", "【" + f.name + "】" + h.name + "を" + Money.fmt(price) + "で譲ってもらいました!あなたの牧場に迎えます", now);
            data.kpi.log("farm_nego", uuid, name, h.id, price, "成立:" + f.name, "sys", now);
            res.put("ok", true); res.put("outcome", "SOLD"); res.put("price", price);
            res.put("message", h.name + "を" + Money.fmt(price) + "で譲ってもらいました!「大事にしてやってくれ」");
            res.put("left", negoLeft(uuid, now)); res.put("level", level(uuid, f.id));
            return res;
        }
        if (offer >= ask * 0.6) {
            quotes.put(qkey(f.id, h.id, uuid), new long[]{ask, mcDay(now)});
            res.put("ok", false); res.put("outcome", "COUNTER"); res.put("ask", ask);
            res.put("message", "「それじゃ足りないな。" + Money.fmt(ask) + "なら譲ってもいいよ」(今日中にその金額を出せば、回数を使わずに買えます)");
        } else {
            res.put("ok", false); res.put("outcome", "INSULT");
            res.put("message", "「冗談だろう? それじゃ話にならない」");
            addPoints(uuid, f.id, -Math.min(1.0, points(uuid, f.id)), now);
        }
        res.put("left", negoLeft(uuid, now)); res.put("level", L);
        data.kpi.log("farm_nego", uuid, name, h.id, offer, res.get("outcome") + ":" + f.name, "sys", now);
        return res;
    }

    // ================================================================== 表示用

    /** 牧場主の好み(プレイヤーに見せる文章)。 */
    public List<String> likes(CpuOwner o) {
        List<String> l = new ArrayList<>();
        if (!o.favLines.isEmpty()) l.add("血統: " + String.join("・", o.favLines));
        if (!o.favStyles.isEmpty()) { List<String> n = new ArrayList<>(); for (Style st : o.favStyles) n.add(st.label); l.add("脚質: " + String.join("・", n)); }
        if (o.favSurface != null) l.add("馬場: " + o.favSurface.label);
        if (o.favDistance != null) l.add("距離: " + o.favDistance.label);
        if (o.favGrowth != null) l.add("成長: " + o.favGrowth.label);
        if (!o.favCoat.isEmpty()) l.add("毛色: " + o.favCoat);
        if (!o.favSkills.isEmpty()) {
            List<String> n = new ArrayList<>();
            for (String k : o.favSkills) { Skill sk = data.skills.get(k); n.add(sk == null ? k : sk.name); }
            l.add("スキル: " + String.join("・", n));
        }
        return l;
    }

    /** プレイヤー向けの牧場の紹介。 */
    public Map<String, Object> publicView(CpuOwner o, String uuid, long now) { return publicView(o, uuid, now, true); }

    /** fresh=false なら名簿の控えを使い回す(一覧で何牧場も続けて作るとき、最初の1回だけ作り直す)。 */
    public Map<String, Object> publicView(CpuOwner o, String uuid, long now, boolean fresh) {
        FarmProfile f = o.farm;
        if (fresh) cpus.invalidate();
        int lv = level(uuid, o.id);
        double pts = points(uuid, o.id);
        Map<String, Object> m = Json.map("id", o.id, "name", o.name, "crown", o.crown, "ranchName", o.ranchName, "ranchLevel", o.ranchLevel,
                "counts", cpus.counts(o, now), "total", cpus.total(o, now), "cap", o.cap(), "likes", likes(o),
                "level", lv, "levelLabel", levelLabel(lv), "points", Math.round(pts * 10) / 10.0, "nextAt", nextAt(lv),
                "negoLeft", negoLeft(uuid, now), "negoPerDay", TradeSettings.i("farm.negoPerDay"), "negoResetMs", negoResetMs(now),
                "discountPct", Math.round(TradeSettings.get("farm.friendDiscountMax") * lv / 5.0 * (0.7 + 0.6 * f.friendliness / 100.0)),
                "vipLevel", TradeSettings.i("farm.vipLevel"),
                "site", f.placed ? Json.map("dim", f.dim, "x", f.x, "y", f.y, "z", f.z, "built", f.built) : null,
                "wealthLabel", o.wealth >= 80 ? "大富豪" : o.wealth >= 55 ? "裕福" : o.wealth >= 30 ? "ふつう" : "つつましい",
                "eyeLabel", o.eye >= 80 ? "目利きで有名" : o.eye >= 50 ? "それなりに目が利く" : "目利きは自信なさそう");
        return m;
    }

    /** プレイヤーが見る、牧場の馬の一覧(能力は見えず、牧場レベルに応じたコメントだけ)。 */
    public List<Object> horsesFor(CpuOwner o, String uuid, long now) {
        List<Object> out = new ArrayList<>();
        int L = level(uuid, o.id);
        List<Horse> hs = cpus.loadAll(o);
        hs.sort(Comparator.comparingDouble((Horse h) -> -Valuation.horseFair(data, h, now)));
        for (Horse h : hs) {
            Cat c = CpuOwner.catOf(h, now, yearMs());
            if (c == null) continue;
            String status;
            if (h.saleRef.startsWith("sale:")) status = "セール出品中";
            else if (h.saleRef.startsWith("market:")) status = "売買サイト出品中";
            else if (h.pregnantUntilMs > 0) status = "妊娠中";
            else if (h.location != Location.FARM) status = "移動中";
            else status = "交渉できる";
            int need = needLevel(o, h, now);
            Map<String, Object> m = new LinkedHashMap<>(Appraisal.view(data, h, uuid, now));
            m.put("id", h.id); m.put("cat", c.name()); m.put("catLabel", c.label); m.put("status", status);
            m.put("needLevel", need); m.put("needLabel", levelLabel(need)); m.put("canAsk", status.equals("交渉できる") && L >= need);
            m.put("fair", Valuation.horseFair(data, h, c, now));
            m.put("vip", c == Cat.STALLION && isVip(h, now));
            if (c == Cat.STALLION && h.retired) {
                m.put("studFee", studFee(uuid, h)); m.put("studFeeBase", h.studFee); m.put("studNote", FarmRules.studNote(uuid, h, now));
            }
            long q = quoteFor(uuid, o.id, h.id, now);
            if (q > 0) m.put("quote", q);
            out.add(m);
        }
        return out;
    }

    // ================================================================== 建築の依頼(コマンド・Web → Minecraft)

    public Res placeSite(String id, String dim, int x, int y, int z, int rot, boolean build) {
        CpuOwner o = get(id);
        if (o == null) return Res.fail("その牧場はありません");
        FarmProfile f = o.farm;
        f.placed = true; f.dim = dim == null || dim.isEmpty() ? "minecraft:overworld" : dim; f.x = x; f.y = y; f.z = z; f.rot = Math.floorMod(rot, 4);
        f.built = false; f.buildRequested = build;
        cpus.persist(o);
        return Res.ok(o.name + "の場所を(" + x + "," + y + "," + z + ")に決めました" + (build ? "。建築を依頼しました(ゲームが動いていれば自動で建ちます)" : ""));
    }

    public Res requestBuild(String id) {
        CpuOwner o = get(id);
        if (o == null) return Res.fail("その牧場はありません");
        if (!o.farm.placed) return Res.fail("先に場所を決めてください");
        o.farm.buildRequested = true; o.farm.built = false;
        cpus.persist(o);
        return Res.ok("建築を依頼しました(ゲームが動いていれば自動で建ちます)");
    }

    public Res unplaceSite(String id) {
        CpuOwner o = get(id);
        if (o == null) return Res.fail("その牧場はありません");
        o.farm.placed = false; o.farm.built = false; o.farm.buildRequested = false;
        cpus.persist(o);
        return Res.ok("場所の設定を外しました(建物は残ります)");
    }

    public void markBuilt(String id, boolean ok) {
        CpuOwner o = get(id);
        if (o == null) return;
        o.farm.buildRequested = false; o.farm.built = ok;
        cpus.persist(o);
    }

    public List<CpuOwner> pendingBuilds() {
        List<CpuOwner> l = new ArrayList<>();
        for (CpuOwner o : list()) if (o.farm.placed && o.farm.buildRequested && !o.farm.built) l.add(o);
        return l;
    }

    // ================================================================== 削除・確認用

    public Res delete(String id, long now) {
        CpuOwner o = get(id);
        if (o == null) return Res.fail("その牧場はありません");
        Res r = cpus.delete(id, now);
        if (r.ok) { data.store.delete(Store.NS_META, "farmfriend:" + id); friends.remove(id); }
        return r;
    }

    public int generateNow(String id, long now) {
        CpuOwner o = get(id);
        if (o == null) return 0;
        int n = topUp(o, now);
        cpus.persist(o);
        return n;
    }
}
