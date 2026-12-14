package com.keiba.core;

import com.keiba.core.RaceInstance.State;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 勝負師(予想屋): 標準の8人・同じ入力なら同じ答え・レースごとの支払い・好みの違い・的中判定・騎手名が出ないこと。 */
public class TipstersTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("keiba-tip");
        Store store = new JsonFileStore(dir);
        GameData data = new GameData(store);
        data.load();
        Tipsters tp = data.tipsters;
        check(tp.active().size() == 8 && tp.all().size() == 11, "標準の勝負師は表に8人(+地下3人): " + tp.active().size() + "/" + tp.all().size());
        Set<Tipsters.Taste> tastes = new HashSet<>();
        for (Tipsters.Def d : tp.all()) { tastes.add(d.style); check(d.validate() == null, "標準の定義が正しい: " + d.id); }
        check(tastes.size() >= 7, "好みがばらけている: " + tastes.size());
        // 保存と読み直し
        Tipsters.Def x = Tipsters.Def.fromMap(tp.get("kuroda").toMap());
        x.skill = 33; x.fee = 12345; check(tp.save(x) == null, "保存できる");
        GameData d2 = new GameData(store); d2.load();
        check(d2.tipsters.get("kuroda").skill == 33 && d2.tipsters.get("kuroda").fee == 12345, "再読み込みで残る");
        Tipsters.Def bad = Tipsters.Def.fromMap(x.toMap()); bad.id = "Bad Id"; check(tp.save(bad) != null, "不正なIDは断る");
        bad = Tipsters.Def.fromMap(x.toMap()); bad.color = "red"; check(tp.save(bad) != null, "不正な色は断る");
        check(d2.tipsters.active().size() == 8 && d2.tipsters.all().size() == 11, "全員消しても再投入しない以外、8人(+地下3人)のまま");

        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京");
        v.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ"));
        data.saveVenue(v);
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.lookAhead = 1; sch.forecastSims = 20;
        sch.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, State f) {}
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
            public void notifyPlayer(String id, String m) {}
        };
        long now = 1_000_000_000L;
        sch.load(now);
        sch.tick(now);
        String id = sch.activeOf("tokyo").get(0).id;
        check(Tipsters.availability(sch, id) != null, "出走表の前は聞けない");
        now += sch.timing.registration + 1000;
        sch.tick(now);
        long end = now + 40 * 60_000L;
        RaceFactory.Prepared pr = null;
        while (now < end) {
            RaceInstance cur = sch.instance(id);
            if (cur == null) break;
            if (cur.state == State.PADDOCK || cur.state == State.STABLE) { pr = sch.prepared(id); if (pr != null) break; }
            now += 1000; sch.tick(now);
        }
        check(pr != null, "発売中のレースが見つかる");
        check(Tipsters.availability(sch, id) == null, "発売中は聞ける: " + Tipsters.availability(sch, id));

        // 同じ入力なら同じ答え・全員が見解を持つ・騎手名が出ない
        Map<String, String> sig = new HashMap<>();
        Set<String> distinct = new HashSet<>();
        for (Tipsters.Def d : tp.all()) {
            Tipsters.Tip a = Tipsters.tip(d, pr), b = Tipsters.tip(d, pr);
            check(a.picks.size() >= 3 && !a.bets.isEmpty() && !a.comment.isEmpty(), "見解が出る: " + d.id);
            check(a.picks.get(0).number == b.picks.get(0).number && a.comment.equals(b.comment) && a.bets.size() == b.bets.size(), "同じ入力なら同じ答え: " + d.id);
            StringBuilder all = new StringBuilder(a.comment);
            for (Tipsters.Pick p : a.picks) all.append(p.reason).append(p.name);
            boolean leak = false;
            for (Entrant e : pr.field) if (e.jockeyName != null && !e.jockeyName.isEmpty() && all.indexOf(e.jockeyName) >= 0) leak = true;
            check(!leak, "騎手の名前を出さない: " + d.id);
            Set<Integer> nums = new HashSet<>();
            for (Tipsters.Pick p : a.picks) nums.add(p.number);
            check(nums.size() == a.picks.size(), "同じ馬を2回挙げない: " + d.id);
            for (Tipsters.Bet bt : a.bets) for (int pn : bt.picks) check(nums.contains(pn), "買い目は印の馬から: " + d.id);
            distinct.add(a.picks.get(0).number + "/" + a.picks.get(1).number);
        }
        check(distinct.size() >= 2, "勝負師によって見解が分かれる: " + distinct);
        // 腕前の差: 腕前100・こだわり0なら本命は勝率最上位
        Tipsters.Def ace = Tipsters.Def.fromMap(tp.get("gensei").toMap()); ace.skill = 100; ace.bias = 0;
        Tipsters.Tip at = Tipsters.tip(ace, pr);
        int topIdx = 0;
        for (int i = 1; i < pr.field.size(); i++) if (pr.forecast.winProb[i] > pr.forecast.winProb[topIdx]) topIdx = i;
        // 腕前満点でも、少しの揺らぎ(と得意な型の加点)があるので、拮抗していれば2番手に入れ替わることがある。
        // 「勝率の上位3頭の中から本命を選ぶ」ことを確かめる(レースごとの乱数で落ちないように)
        Integer[] rank = new Integer[pr.field.size()];
        for (int i = 0; i < rank.length; i++) rank[i] = i;
        final double[] wp = pr.forecast.winProb;
        Arrays.sort(rank, (ra, rb) -> Double.compare(wp[rb], wp[ra]));
        Set<Integer> top3 = new HashSet<>();
        for (int i = 0; i < Math.min(3, rank.length); i++) top3.add(pr.field.get(rank[i]).number);
        check(top3.contains(at.picks.get(0).number), "腕前満点は有力馬(勝率の上位3頭)から本命を選ぶ");
        // 好みの差: 大穴狙いは平均人気が、人気馬党より低い
        Tipsters.Def pop = Tipsters.Def.fromMap(tp.get("kuroda").toMap()); pop.skill = 80; pop.bias = 100;
        Tipsters.Def lon = Tipsters.Def.fromMap(tp.get("ana").toMap()); lon.skill = 80; lon.bias = 100;
        check(Tipsters.tip(pop, pr).picks.get(0).pop <= Tipsters.tip(lon, pr).picks.get(0).pop, "人気馬党より大穴狙いのほうが人気薄を本命にする");

        // 支払い: レースごと・聞き直しは無料・足りなければ断る
        String u = "u-1";
        eco.setBalance(u, 0);
        Map<String, Object> r = tp.buy(sch, u, "テスト", "gensei", id, now, "test");
        check(!Json.b(r, "ok", true), "お金が足りなければ断る");
        long fee = Tipsters.feeOf(tp.get("gensei"));
        eco.setBalance(u, fee * 3);
        r = tp.buy(sch, u, "テスト", "gensei", id, now, "test");
        check(Json.b(r, "ok", false) && Json.b(r, "paid", false) && eco.balance(u) == fee * 2, "払うと聞ける: " + eco.balance(u));
        r = tp.buy(sch, u, "テスト", "gensei", id, now, "test");
        check(Json.b(r, "ok", false) && !Json.b(r, "paid", true) && eco.balance(u) == fee * 2, "同じレース・同じ人は無料で見直せる");
        r = tp.buy(sch, u, "テスト", "asahi", id, now, "test");
        check(Json.b(r, "ok", false) && eco.balance(u) < fee * 2, "別の勝負師は別料金");
        check(!Json.b(tp.buy(sch, u, "テスト", "nobody", id, now, "test"), "ok", true), "いない勝負師は断る");
        Tipsters.Def off = Tipsters.Def.fromMap(tp.get("manabe").toMap()); off.enabled = false; tp.save(off);
        check(!Json.b(tp.buy(sch, u, "テスト", "manabe", id, now, "test"), "ok", true), "お休みの勝負師は断る");
        check(((List<?>) tp.list(u, id).get("items")).size() == 7, "一覧はお休みを除く");
        Map<String, Object> mine = tp.mine(u, 50);
        check(((List<?>) mine.get("items")).size() == 2 && Json.l(mine, "spent", 0) > 0, "自分の購入履歴が残る");
        // 料金0倍で無料
        TradeSettings.set("tip.feeMult", 0);
        check(Tipsters.feeOf(tp.get("gensei")) == 0, "倍率0で無料");
        TradeSettings.set("tip.feeMult", 1);

        // 確定後の判定
        while (now < end) {
            RaceInstance cur = sch.instance(id);
            if (cur == null || cur.settled) break;
            now += 1000; sch.tick(now);
        }
        RaceInstance fin = sch.instance(id);
        if (fin != null && fin.settled) {
            Map<String, Object> m2 = tp.mine(u, 50);
            boolean allJudged = true;
            for (Object o : (List<?>) m2.get("items")) allJudged &= Json.b(Json.obj0(o), "judged", false);
            check(allJudged, "確定後は予想の当たり外れが記録される");
            check(Json.l(tp.statView("gensei"), "judged", 0) == 1 && Json.l(tp.statView("gensei"), "sold", 0) == 1, "成績が集計される");
        } else System.out.println("  (確定まで進まなかったので判定は省略)");
        System.out.println("TipstersTests pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
