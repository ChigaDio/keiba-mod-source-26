package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/** お金の目盛り(億単位): 表示・賞金の水準・値付け・旧ワールドの自動換算・設定の既定値。 */
public class MoneyTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static java.nio.file.Path tmp() throws Exception { return java.nio.file.Files.createTempDirectory("keiba-money"); }

    public static void main(String[] args) throws Exception {
        // ---------- 表示
        check(Money.fmt(0).equals("0G"), "0G");
        check(Money.fmt(9_999).equals("9,999G"), "1万未満はそのまま");
        check(Money.fmt(12_345).equals("1万2,345G"), "1万2,345G: " + Money.fmt(12_345));
        check(Money.fmt(10_000).equals("1万G"), "1万G");
        check(Money.fmt(56_000_000L).equals("5,600万G"), "5,600万G: " + Money.fmt(56_000_000L));
        check(Money.fmt(100_000_000L).equals("1億G"), "1億G");
        check(Money.fmt(1_234_567_890L).equals("12億3,456万G"), "12億3,456万G: " + Money.fmt(1_234_567_890L));
        check(Money.fmt(150_005_000L).equals("1億5,000万G"), "1億以上は万未満の端数を省く: " + Money.fmt(150_005_000L));
        check(Money.fmt(-2_500_000L).equals("-250万G"), "マイナス: " + Money.fmt(-2_500_000L));
        check(Money.fmt((Object) Long.valueOf(30_000_000L)).equals("3,000万G") && Money.fmt((Object) "abc").equals("abc"), "Object版");
        check(Money.num(30_000_000L).equals("3,000万"), "単位なし");

        // ---------- 丸め・倍率
        check(Money.roundPrice(0) == Money.MIN_PRICE && Money.roundPrice(-5) == Money.MIN_PRICE, "値段の下限は1万G");
        check(Money.roundPrice(12_345_678) == 12_350_000L, "1万G刻み: " + Money.roundPrice(12_345_678));
        check(Money.mul(Long.MAX_VALUE / 2, 10) == Long.MAX_VALUE, "掛け算は上限で止まる");

        // ---------- レースの賞金の水準(実際のJRAに近い)
        Map<Grade, long[]> range = new EnumMap<>(Grade.class);
        List<RaceDef> all = new ArrayList<>(DefaultRaces.all()); all.addAll(DefaultRaces.worldPack()); all.addAll(DefaultRaces.autoRaces()); all.addAll(DefaultRaces.ladderGapFillers());
        for (RaceDef r : all) {
            if (r.id.equals(Jackpot.RACE_ID)) { check(r.prize % 100_000L == 0 && r.prize > 0, r.id + ": 賞金は10万G単位 " + r.prize); continue; }   // 黄金の大祭典(ジャックポット)は別格
            long[] lh = range.computeIfAbsent(r.grade, k -> new long[]{Long.MAX_VALUE, 0});
            lh[0] = Math.min(lh[0], r.prize); lh[1] = Math.max(lh[1], r.prize);
            check(r.prize % 100_000L == 0 && r.prize > 0, r.id + ": 賞金は10万G単位 " + r.prize);
        }
        check(range.get(Grade.G1)[0] >= 100_000_000L && range.get(Grade.G1)[1] <= 500_000_000L, "G1の1着賞金は1億〜5億G: " + Money.fmt(range.get(Grade.G1)[0]) + "〜" + Money.fmt(range.get(Grade.G1)[1]));
        check(range.get(Grade.G2)[0] >= 30_000_000L && range.get(Grade.G2)[1] <= 100_000_000L, "G2は3,000万〜1億G: " + Money.fmt(range.get(Grade.G2)[0]) + "〜" + Money.fmt(range.get(Grade.G2)[1]));
        check(range.get(Grade.G3)[0] >= 20_000_000L && range.get(Grade.G3)[1] <= 60_000_000L, "G3は2,000万〜6,000万G: " + Money.fmt(range.get(Grade.G3)[0]) + "〜" + Money.fmt(range.get(Grade.G3)[1]));
        check(range.get(Grade.MAIDEN)[0] >= 3_000_000L, "未勝利・新馬でも300万G以上: " + Money.fmt(range.get(Grade.MAIDEN)[0]));
        long prev = 0; boolean ladder = true;
        for (Grade g : new Grade[]{Grade.MAIDEN, Grade.MINOR_LOCAL, Grade.OPEN, Grade.G3, Grade.G2, Grade.G1}) { long m = range.get(g)[1]; if (m < prev) ladder = false; prev = m; }
        check(ladder, "上のクラスほど賞金が大きい");
        check(Money.racePrize(Grade.G1, 30000) == 150_000_000L && Money.racePrize(Grade.MAIDEN, 1500) == 4_500_000L, "賞金の換算(G1 3万→1.5億・未勝利1,500→450万)");
        check(new RaceDef().prize >= 1_000_000L, "新規レースの既定賞金も万単位");

        // 称号・三冠・種牡馬名鑑
        boolean titleOk = true; for (Titles.TitleDef t : DefaultRaces.titles()) if (t.kind == Titles.TitleDef.Kind.EARNINGS && t.threshold < 100_000_000L) titleOk = false;
        check(titleOk, "獲得賞金の称号は億単位から");
        check(DefaultRaces.crowns().stream().allMatch(c -> c.rewardG >= 10_000_000L), "三冠などの報酬は1,000万G以上");
        check(StallionDef.defaults().stream().allMatch(s -> s.fee >= 500_000L && s.fee <= 50_000_000L), "名鑑の種牡馬の種付け料は50万〜5,000万G");

        // ---------- 値付け: 馬の適正価格・種付け料が、実際の競馬のような桁になる
        Path0 d0 = new Path0();
        Store st = new JsonFileStore(d0.dir);
        GameData data = new GameData(st); data.load();
        long now = System.currentTimeMillis(), yearMs = Training.CFG.yearMs;
        Horse foal = RivalPaperTests.horse("f1", "テスト幼駒", "u1", "A");
        foal.stats = new Stats(300, 300, 300, 300, 300); foal.potential = new Stats(650, 650, 650, 650, 650);
        foal.birthMs = now - yearMs / 2;
        long fair = Valuation.horseFair(data, foal, CpuOwner.Cat.FOAL, now);
        check(fair >= 1_000_000L && fair <= 300_000_000L && fair % Money.PRICE_UNIT == 0, "幼駒の適正価格は数百万〜数億G・1万G刻み: " + Money.fmt(fair));
        Horse star = RivalPaperTests.horse("s1", "テスト種牡馬", "u1", "A");
        star.stats = new Stats(950, 900, 900, 880, 900); star.potential = new Stats(950, 900, 900, 880, 900); star.birthMs = now - 6 * yearMs;
        star.wins = 12; star.g1Wins = 5; star.earnings = 1_500_000_000L; star.sex = Sex.COLT;
        long stud = Valuation.studFair(data, star, now);
        check(stud >= 5_000_000L && stud <= 500_000_000L, "実績のある種牡馬の種付け料は数百万〜数億G: " + Money.fmt(stud));
        long fairStar = Valuation.horseFair(data, star, CpuOwner.Cat.STALLION, now);
        check(fairStar >= 10_000_000L, "種牡馬の価格は数千万G以上: " + Money.fmt(fairStar));
        check(Genetics.suggestedStudFee(star) >= Money.MIN_PRICE, "種付け料の目安も万単位: " + Money.fmt(Genetics.suggestedStudFee(star)));

        // ---------- 設定の既定値
        TradeSettings.reset();
        check(TradeSettings.l("exchange.diamond") >= 100_000L, "ダイヤの換金レートが十万G級: " + Money.fmt(TradeSettings.l("exchange.diamond")));
        check(TradeSettings.l("ranch.upgrade2") >= 1_000_000L, "施設強化の費用が百万G級");
        check(TradeSettings.l("sales.minIncrement") >= 10_000L, "セールの最低上げ幅");
        check(TradeSettings.l("bet.unit") == 100L, "馬券の購入単位は実際の馬券と同じ100G");
        check(TradeSettings.l("viewer.startG") > 3000L && TradeSettings.l("viewer.startG") <= 3_000_000L, "視聴者の初期残金は増えるが馬の経済ほど大きくない: " + Money.fmt(TradeSettings.l("viewer.startG")));
        check(Ranch.feedPrice("minecraft:carrot") >= 10_000L, "エサ代: " + Money.fmt(Ranch.feedPrice("minecraft:carrot")));
        check(TradeSettings.moneyFactors().size() >= 30, "金額の設定の倍率の一覧(旧ワールドの換算用)");
        for (Object o : TradeSettings.describe()) {
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
            String key = (String) m.get("key");
            if (TradeSettings.moneyFactors().containsKey(key))
                check(((Number) m.get("def")).doubleValue() >= ((Number) m.get("min")).doubleValue() && ((Number) m.get("def")).doubleValue() <= ((Number) m.get("max")).doubleValue(), key + ": 既定値が範囲の中");
        }

        // ---------- 旧ワールドの自動換算
        Store old = new JsonFileStore(tmp());
        old.putMap(Store.NS_WALLETS, "player-1", Json.map("balance", 1200L, "updated", 1L));
        old.putMap(Store.NS_WALLETS, "viewer:abc", Json.map("balance", 3000L, "updated", 1L));
        old.putMap(Store.NS_RACES, "g1x", Json.map("id", "g1x", "name", "旧G1", "grade", "G1", "prize", 30000L, "entryFee", 100L, "minEarnings", 50L));
        old.putMap(Store.NS_RACES, "mdn", Json.map("id", "mdn", "name", "旧未勝利", "grade", "MAIDEN", "prize", 1500L));
        old.putMap(Store.NS_HORSES, "h1", Json.map("id", "h1", "earnings", 5000L, "studFee", 300L, "wins", 3L));
        old.putMap(Store.NS_STALLIONS, "sx", Json.map("id", "sx", "fee", 500L));
        old.putMap(Store.NS_LISTINGS, "l1", Json.map("id", "l1", "price", 800L, "soldPrice", 0L));
        old.putMap(Store.NS_SALEVENUES, "v1", Json.map("id", "v1", "minReserve", 10L));
        old.putMap(Store.NS_TITLES, "t_e", Json.map("id", "t_e", "kind", "EARNINGS", "threshold", 100000L, "rewardG", 10000L));
        old.putMap(Store.NS_TITLES, "t_w", Json.map("id", "t_w", "kind", "WINS", "threshold", 5L, "rewardG", 2000L));
        old.putMap(Store.NS_CROWNS, "c1", Json.map("id", "c1", "rewardG", 100000L));
        old.putMap(Store.NS_SALES, "e1", Json.map("id", "e1", "lots", List.of(Json.map("no", 1L, "reserve", 600L, "startPrice", 300L, "bid", 700L, "bids", 3L, "soldPrice", 0L)), "soldTotal", 900L));
        old.putMap(Store.NS_CPUOWNERS, "o1", Json.map("id", "o1", "farm", Json.map("incomePerDay", 500L, "greed", 50L)));
        old.putMap(Store.NS_META, TradeSettings.META_ID, Json.map("cpu.incomeBase", 200.0, "bet.unit", 100.0, "exchange.diamond", 250.0));
        check(Money.versionOf(old) == 1, "印のないワールドは旧目盛り");
        int n = Money.migrate(old);
        check(n > 0 && Money.versionOf(old) == Money.VERSION, "換算して印が付く: " + n);
        check(Json.l(old.getMap(Store.NS_WALLETS, "player-1"), "balance", 0) == 1200L * Money.K, "プレイヤーの残高 ×3000");
        check(Json.l(old.getMap(Store.NS_WALLETS, "viewer:abc"), "balance", 0) == 3000L * Money.KV, "視聴者の残高 ×300");
        check(Json.l(old.getMap(Store.NS_RACES, "g1x"), "prize", 0) == 150_000_000L, "G1の賞金 1.5億");
        check(Json.l(old.getMap(Store.NS_RACES, "g1x"), "entryFee", 0) == 100L * Money.K && Json.l(old.getMap(Store.NS_RACES, "g1x"), "minEarnings", 0) == 50L * Money.K, "登録料・出走に必要な賞金");
        check(Json.l(old.getMap(Store.NS_RACES, "mdn"), "prize", 0) == 4_500_000L, "未勝利の賞金 450万");
        check(Json.l(old.getMap(Store.NS_HORSES, "h1"), "earnings", 0) == 5000L * Money.K && Json.l(old.getMap(Store.NS_HORSES, "h1"), "studFee", 0) == 300L * Money.K && Json.l(old.getMap(Store.NS_HORSES, "h1"), "wins", 0) == 3L, "馬の賞金・種付け料(勝ち数はそのまま)");
        check(Json.l(old.getMap(Store.NS_STALLIONS, "sx"), "fee", 0) == 500L * Money.K, "名鑑の種付け料");
        check(Json.l(old.getMap(Store.NS_LISTINGS, "l1"), "price", 0) == 800L * Money.K, "売買の出品価格");
        check(Json.l(old.getMap(Store.NS_SALEVENUES, "v1"), "minReserve", 0) == 10L * Money.K, "セール会場の最低価格");
        check(Json.l(old.getMap(Store.NS_TITLES, "t_e"), "threshold", 0) == 100000L * Money.K && Json.l(old.getMap(Store.NS_TITLES, "t_e"), "rewardG", 0) == 10000L * Money.K, "賞金の称号は条件も報酬も");
        check(Json.l(old.getMap(Store.NS_TITLES, "t_w"), "threshold", 0) == 5L && Json.l(old.getMap(Store.NS_TITLES, "t_w"), "rewardG", 0) == 2000L * Money.K, "勝ち数の称号は条件(勝ち数)はそのまま・報酬だけ");
        check(Json.l(old.getMap(Store.NS_CROWNS, "c1"), "rewardG", 0) == 100000L * Money.K, "三冠の報酬");
        @SuppressWarnings("unchecked") Map<String, Object> lot = (Map<String, Object>) ((List<Object>) old.getMap(Store.NS_SALES, "e1").get("lots")).get(0);
        check(Json.l(lot, "reserve", 0) == 600L * Money.K && Json.l(lot, "bid", 0) == 700L * Money.K && Json.l(lot, "bids", 0) == 3L, "セールの競り(入札回数はそのまま)");
        check(Json.l(old.getMap(Store.NS_SALES, "e1"), "soldTotal", 0) == 900L * Money.K, "セールの落札総額");
        @SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) old.getMap(Store.NS_CPUOWNERS, "o1").get("farm");
        check(Json.l(fm, "incomePerDay", 0) == 500L * Money.K && Json.l(fm, "greed", 0) == 50L, "牧場の定期収入(性格はそのまま)");
        Map<String, Object> ts = old.getMap(Store.NS_META, TradeSettings.META_ID);
        check(Math.abs(((Number) ts.get("cpu.incomeBase")).doubleValue() - 200.0 * Money.K) < 1e-6, "管理画面で変えた金額の設定も換算");
        check(Math.abs(((Number) ts.get("exchange.diamond")).doubleValue() - 250.0 * Money.K) < 1e-6, "換金レートの設定も換算");
        check(((Number) ts.get("bet.unit")).doubleValue() == 100.0, "馬券の単位は換算しない");
        // 2回目は何もしない
        check(Money.migrate(old) == 0 && Json.l(old.getMap(Store.NS_WALLETS, "player-1"), "balance", 0) == 1200L * Money.K, "2回目は換算しない(二重に掛けない)");
        // GameData.load でも、旧ワールドは1度だけ
        Store old2 = new JsonFileStore(tmp());
        old2.putMap(Store.NS_WALLETS, "p", Json.map("balance", 10L, "updated", 1L));
        old2.putMap(Store.NS_RACES, "x", Json.map("id", "x", "name", "旧", "grade", "G3", "prize", 7500L, "ageRule", "THREE_UP", "distance", 1600L, "surface", "TURF", "venueType", "CENTRAL"));
        GameData g2 = new GameData(old2); g2.load();
        check(new Economy(old2).balance("p") == 10L * Money.K, "load で残高が換算される");
        check(g2.races.get("x") != null && g2.races.get("x").prize == 37_500_000L, "load で賞金が換算される: " + (g2.races.get("x") == null ? "なし" : g2.races.get("x").prize));
        GameData g3 = new GameData(old2); g3.load();
        check(new Economy(old2).balance("p") == 10L * Money.K, "再起動しても二重に換算されない");
        // まっさらなワールドは換算しない(最初から新しい目盛り)
        Store fresh = new JsonFileStore(tmp());
        GameData g4 = new GameData(fresh); g4.load();
        long g1prize = g4.racesList().stream().filter(r -> r.grade == Grade.G1 && !r.id.equals(Jackpot.RACE_ID) && !r.id.startsWith("ug_")).mapToLong(r -> r.prize).max().orElse(0);
        check(Money.versionOf(fresh) == Money.VERSION && g1prize >= 100_000_000L && g1prize <= 500_000_000L, "新しいワールドは最初から億単位: " + Money.fmt(g1prize));
        Economy ef = new Economy(fresh); ef.deposit("p", 1000);
        new GameData(fresh).load();
        check(ef.balance("p") == 1000L, "新しいワールドの2回目の起動で残高が増えない");

        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }

    static final class Path0 { final java.nio.file.Path dir; Path0() throws Exception { dir = tmp(); } }
}
