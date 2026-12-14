package com.keiba.core;

import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** キャリーオーバー付きの大型レース(ジャックポット)の自己テスト。 */
public class JackpotTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("JackpotTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Betting.Ticket tk(String id, String pid, BetType t, int[] picks, long amt) {
        Betting.Ticket x = new Betting.Ticket(); x.id = id; x.playerId = pid; x.playerName = pid; x.type = t; x.picks = picks; x.amount = amt; return x;
    }
    static RaceInstance inst(String id) { RaceInstance i = new RaceInstance(); i.id = id; i.raceId = Jackpot.RACE_ID; i.venueId = "tokyo"; return i; }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jackpot"));
        GameData data = new GameData(store); data.load();
        RaceDef d = data.races.get(Jackpot.RACE_ID);
        check(d != null && d.jackpot, "既定のレースに大型レースが入っている");
        check(d != null && d.grade == Grade.G1 && d.venueType == RaceDef.VenueType.CENTRAL, "G1・中央");
        check(d != null && d.prize >= Money.racePrize(Grade.G1, 200_000), "賞金が大きい");
        int inRot = 0;
        for (Venue v : data.venues.values()) if (v.rotation.contains(Jackpot.RACE_ID)) { inRot++; check(Jackpot.isTokyo(v), "東京競馬場のローテーションだけに入る"); }
        check(inRot >= 1 || data.venues.values().stream().noneMatch(Jackpot::isTokyo), "東京のローテーションに組み込まれる");
        // 東京の初期のローテーションに、大型レースが1周に2回入る(大井には入らない)。持越しの積み立ても東京のレースに付く
        {
            Venue tk = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場"), oi = VenueTemplates.createVenue(VenueTemplates.get("ooi"), "ooi", "大井競馬場");
            List<String> rt = DefaultRaces.defaultRotation(tk, data.racesList()), ro = DefaultRaces.defaultRotation(oi, data.racesList());
            check(Collections.frequency(rt, Jackpot.RACE_ID) == 2 && !ro.contains(Jackpot.RACE_ID), "東京の順番に大型レースが2回・大井には入らない");
            check(data.jackpot.info(data.races.get(Jackpot.RACE_ID)) != null && data.jackpot.pot(data.races.get(Jackpot.RACE_ID)) >= 3_000_000_000L, "持越しの積み立て(元手つき)が見える");
            // 順番から外れてしまった既存のワールドでも、1度だけ戻る
            Store st2 = new JsonFileStore(Files.createTempDirectory("keiba-jackpot2"));
            GameData d2 = new GameData(st2); d2.load();
            Venue t2 = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
            t2.rotation = new ArrayList<>(List.of("tenku_sho", "jooh_hai", "mile_champ", "year_grand"));
            d2.saveVenue(t2);
            st2.delete(Store.NS_META, "jackpotRestore1");
            GameData d3 = new GameData(st2); d3.load();
            check(Collections.frequency(d3.venues.get("tokyo").rotation, Jackpot.RACE_ID) == 2, "抜けていた大型レースが東京の順番に戻る");
        }
        // 保存→読み込みで項目が残る
        RaceDef r2 = RaceDef.fromMap(d.toMap());
        check(r2.jackpot && r2.jackpotSeed == d.jackpotSeed && r2.jackpotType == BetType.TRIFECTA, "保存と読み込みで残る");
        // 他の競馬場の既定には入らない
        for (VenueTemplates.Template t : VenueTemplates.all().values()) {
            Venue v = new Venue(); v.id = t.id; v.templateId = t.id; v.type = t.type;
            List<String> rot = DefaultRaces.defaultRotation(v, data.racesList());
            check(rot.contains(Jackpot.RACE_ID) == "tokyo".equals(t.id), "既定の順番: " + t.id);
        }

        // ---- 的中者なし → 持ち越し
        long now = 1_000_000L;
        long seed = d.jackpotSeed;
        int[] order = {3, 5, 7, 1, 2, 4, 6, 8};
        List<Betting.Ticket> ts = new ArrayList<>();
        ts.add(tk("a", "u1", BetType.TRIFECTA, new int[]{1, 2, 3}, 1000));
        ts.add(tk("b", "u2", BetType.WIN, new int[]{3}, 5000));    // 別の券種は対象外
        List<String> msgs = new ArrayList<>();
        List<Settlement.Payment> pays = data.jackpot.settle(inst("i1"), d, ts, order, 8, msgs, now);
        check(pays.isEmpty(), "的中なしは支払いなし");
        long f1 = data.jackpot.fund(d.id);
        long exp = seed + Math.round(1000 * TradeSettings.get("jp.takePct") / 100.0);
        check(f1 == exp, "持ち越し額=元手+売上の割合 (" + f1 + " vs " + exp + ")");
        check(!msgs.isEmpty() && msgs.get(0).contains("持ち越し"), "持ち越しの知らせ");
        // 同じレースを2度精算しても増えない
        data.jackpot.settle(inst("i1"), d, ts, order, 8, new ArrayList<>(), now);
        check(data.jackpot.fund(d.id) == f1, "二重に精算しない");
        // 2回目も外れ → さらに増える
        data.jackpot.settle(inst("i2"), d, new ArrayList<>(), order, 8, new ArrayList<>(), now);
        long f2 = data.jackpot.fund(d.id);
        check(f2 == f1 + seed, "売上なしでも元手が積み上がる");
        check(Json.i(data.jackpot.info(d), "carried", 0) == 2, "持ち越し回数");
        check(data.jackpot.pot(d) == f2 + seed, "次回の見込み額");

        // ---- 的中 → 山分け
        List<Betting.Ticket> t3 = new ArrayList<>();
        t3.add(tk("c", "u1", BetType.TRIFECTA, new int[]{3, 5, 7}, 3000));
        t3.add(tk("d", "u2", BetType.TRIFECTA, new int[]{3, 5, 7}, 1000));
        t3.add(tk("e", "u3", BetType.TRIFECTA, new int[]{7, 5, 3}, 9000));   // 着順が違う
        t3.add(tk("f", "viewer:v1", BetType.TRIFECTA, new int[]{3, 5, 7}, 1000));
        List<String> m3 = new ArrayList<>();
        List<Settlement.Payment> p3 = data.jackpot.settle(inst("i3"), d, t3, order, 8, m3, now);
        long total = 0; for (Settlement.Payment p : p3) total += p.amount;
        long stake = 3000 + 1000 + 9000 + 1000;
        long pot = f2 + seed + Math.round(stake * TradeSettings.get("jp.takePct") / 100.0);
        check(total == pot, "積み立て全体を分配 (" + total + " vs " + pot + ")");
        Map<String, Long> by = new HashMap<>(); for (Settlement.Payment p : p3) by.merge(p.playerId, p.amount, Long::sum);
        check(!by.containsKey("u3"), "外れた人には払わない");
        check(by.getOrDefault("u1", 0L) > by.getOrDefault("u2", 0L) * 2.9 && by.getOrDefault("u1", 0L) < by.getOrDefault("u2", 0L) * 3.1, "賭け金に応じて山分け");
        check(by.containsKey("viewer:v1"), "視聴者も受け取れる");
        check(data.jackpot.fund(d.id) == 0, "分配後は積み立てが空になる");
        check(Json.l(data.jackpot.info(d), "lastHitAmount", 0) == pot && Json.i(data.jackpot.info(d), "hits", 0) == 1, "直近の的中の記録");
        check(m3.get(0).contains("分け合いました"), "的中の知らせ");

        // ---- 上限・持ち越し割合
        TradeSettings.set("jp.cap", 5_000_000_000.0);
        data.jackpot.settle(inst("i4"), d, new ArrayList<>(), order, 8, new ArrayList<>(), now);
        data.jackpot.settle(inst("i5"), d, new ArrayList<>(), order, 8, new ArrayList<>(), now);
        check(data.jackpot.fund(d.id) <= 5_000_000_000L, "上限を超えない");
        TradeSettings.reset();
        TradeSettings.set("jp.carryPct", 50);
        long before = data.jackpot.fund(d.id);
        data.jackpot.settle(inst("i6"), d, new ArrayList<>(), order, 8, new ArrayList<>(), now);
        check(data.jackpot.fund(d.id) == Math.round((before + seed) * 0.5), "持ち越し割合を下げると目減りする");
        TradeSettings.reset();

        // ---- ふつうのレースは何もしない
        RaceDef plain = new RaceDef(); plain.id = "x"; plain.name = "x";
        check(data.jackpot.settle(inst("i7"), plain, t3, order, 8, new ArrayList<>(), now).isEmpty(), "大型でないレースは対象外");
        check(data.jackpot.info(plain) == null && data.jackpot.infoOr(plain).isEmpty(), "大型でないレースの表示情報は空");

        // ---- 再起動しても積み立てが残る
        data.jackpot.settle(inst("i8"), d, new ArrayList<>(), order, 8, new ArrayList<>(), now);
        long keep = data.jackpot.fund(d.id);
        GameData d2 = new GameData(store); d2.load();
        check(d2.jackpot.fund(d.id) == keep && keep > 0, "再起動しても積み立てが残る");
        check(d2.venues.values().stream().filter(Jackpot::isTokyo).allMatch(v -> v.rotation.stream().filter(Jackpot.RACE_ID::equals).count() <= 1), "ローテーションに二重に入らない");
    }
}
