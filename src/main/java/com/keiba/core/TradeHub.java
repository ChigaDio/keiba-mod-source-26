package com.keiba.core;

/** コンピューター馬主・セール・売買サイトをまとめて作り、読み込み・時計を進める。Web と Minecraft の両方が使う。 */
public final class TradeHub {
    public final GameData data;
    public final Trade trade;
    public final CpuOwners cpus;
    public final Sales sales;
    public final Market market;
    public final ProducerFarms farms;
    public final Exchange exchange;
    public final Stocks stocks;
    /** 闇市(裏パスポート・特殊アイテム) */
    public final BlackMarket black;

    public TradeHub(GameData data, Economy eco, Scheduler scheduler, AutoRaces autos) {
        this.data = data;
        trade = new Trade(data, eco);
        cpus = new CpuOwners(data, eco, trade);
        sales = new Sales(data, eco, trade);
        market = new Market(data, eco, trade);
        farms = new ProducerFarms(data, eco, trade, cpus);
        exchange = new Exchange(data.store, eco, data.kpi);
        stocks = new Stocks(data.store, eco);
        black = new BlackMarket(data, eco, scheduler);
        data.tipsters.rankOf = black::rank;
        if (scheduler != null) { java.util.function.Consumer<RaceInstance> prev = scheduler.onResultStage; scheduler.onResultStage = i -> { if (prev != null) prev.accept(i); black.onRaceEnd(i.venueId); }; }
        data.stocks = stocks;
        stocks.valuer = this::companyValue;
        data.desk.sales = sales; sales.newsHook = data.desk::onSale; market.newsHook = data.desk::onMarket;
        sales.cpus = cpus; cpus.sales = sales; cpus.market = market; cpus.autoRaces = autos; cpus.scheduler = scheduler; farms.sales = sales; farms.market = market;
    }

    /** 会社(オーナー)の評価額と中身: {評価額, 所有馬の数, 賞金の合計, 勝ち数, G1勝ち数}。 */
    long[] companyValue(String ownerUuid) {
        long horses = 0, earn = 0, wins = 0, g1 = 0;
        for (Horse h : data.horsesOf(ownerUuid)) { horses++; earn += h.earnings; wins += h.wins; g1 += h.g1Wins; }
        double v = TradeSettings.l("list.baseValue") + (double) horses * TradeSettings.l("list.horseValue") + earn * TradeSettings.get("list.earnMult")
                + (double) wins * TradeSettings.l("list.winValue") + (double) g1 * TradeSettings.l("list.g1Value");
        return new long[]{Math.max(0, Math.round(Math.min(v, 9e15))), horses, earn, wins, g1};
    }

    public void setAutoRaces(AutoRaces a) { cpus.autoRaces = a; }

    public void load(long now) {
        TradeSettings.load(data.store);
        cpus.load(now); sales.load(now); market.load(now); farms.load(now);
        stocks.load(now);
    }

    /** 初回だけ、見本のコンピューター馬主とセール会場を作る(管理画面で自由に直せる)。 */
    public void seedDefaults(long now) {
        seedTrade(now);
        seedFarms(now);
        stocks.seedDefaults(now);
    }

    /** 見本の生産牧場(初回だけ)。 */
    private void seedFarms(long now) {
        if (data.store.getMap(Store.NS_META, "farmseeded") != null) return;
        data.store.putMap(Store.NS_META, "farmseeded", Json.map("done", true));
        if (!farms.list().isEmpty()) return;
        DefaultOwners.seed(cpus, false, true, now);
    }

    private void seedTrade(long now) {
        if (data.store.getMap(Store.NS_META, "tradeseeded") != null) return;
        data.store.putMap(Store.NS_META, "tradeseeded", Json.map("done", true));
        if (cpus.list().isEmpty()) DefaultOwners.seed(cpus, true, false, now);
        if (sales.venues().isEmpty()) {
            Object[][] v = {
                    {"foal", "ブルームーン幼駒セール", "将来のスターを探す、幼駒のセール。", new CpuOwner.Cat[]{CpuOwner.Cat.FOAL}, new Integer[]{12 * 60, 21 * 60}},
                    {"mare", "ロイヤル繁殖牝馬セール", "血統自慢の繁殖牝馬が集まるセール。", new CpuOwner.Cat[]{CpuOwner.Cat.MARE}, new Integer[]{20 * 60}},
                    {"stud", "グランド種牡馬セール", "実績のある牡馬(種牡馬)のセール。", new CpuOwner.Cat[]{CpuOwner.Cat.STALLION}, new Integer[]{18 * 60}},
                    {"racer", "サンライズ競走馬セール", "現役の競走馬が並ぶセール。", new CpuOwner.Cat[]{CpuOwner.Cat.RACER}, new Integer[]{15 * 60 + 30}}};
            for (Object[] x : v) {
                SaleVenue sv = new SaleVenue();
                sv.id = (String) x[0]; sv.name = (String) x[1]; sv.description = (String) x[2];
                for (CpuOwner.Cat c : (CpuOwner.Cat[]) x[3]) sv.cats.add(c);
                sv.startMinutes = new java.util.ArrayList<>(java.util.Arrays.asList((Integer[]) x[4]));
                sales.saveVenue(sv);
            }
        }
    }

    public void saveSettings() { TradeSettings.save(data.store); }

    /** 毎秒呼ぶ。 */
    public void tick(long now) {
        try { data.club.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
        try { cpus.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
        try { sales.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
        try { market.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
        try { stocks.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
        try { farms.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
        try { data.boards.tick(now); data.desk.tick(now); } catch (RuntimeException e) { e.printStackTrace(); }
    }

    /** プレイヤー名(表示名)からUUIDを探す。見つからなければ空。 */
    public String uuidByName(String name) {
        if (name == null || name.isBlank()) return "";
        String n = name.trim();
        for (String id : data.store.ids(Store.NS_PLAYERS)) {
            java.util.Map<String, Object> m = data.store.getMap(Store.NS_PLAYERS, id);
            if (m != null && n.equalsIgnoreCase(Json.str(m, "name", ""))) return id;
        }
        for (String id : data.store.ids(Store.NS_ACCOUNTS)) {      // マイページのアカウントにある名前
            java.util.Map<String, Object> m = data.store.getMap(Store.NS_ACCOUNTS, id);
            if (m != null && n.equalsIgnoreCase(Json.str(m, "name", ""))) return id;
        }
        return "";
    }
}
