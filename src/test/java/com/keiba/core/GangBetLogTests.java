package com.keiba.core;

import java.util.*;

/** 手下の賭けの記録・収支チャット(組員ごとのオンオフ)・手下ごとの賭け成績・スキルの段階制限・管理の組織詳細。 */
public class GangBetLogTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long T0 = 10 * 24 * 3_600_000L;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("GangBetLogTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static int notices(List<Gang.Notice> l, String uuid, String key) { int c = 0; for (Gang.Notice n : l) if (n.uuid.equals(uuid) && n.text.contains(key)) c++; return c; }

    static void run() throws Exception {
        GameData d = GangTests.fresh();
        Gang.Org o = GangTests.make(d, "a", "記録組"); GangTests.fund(d, o, 100_000_000L);
        d.gang.hire("a", 0, GangTests.T); d.gang.hire("a", 1, GangTests.T);
        long T = GangTests.T;
        final double[] odds = {1.8, 3.5, 6.0, 12.0, 40.0};
        final List<Scheduler.OpenRace> open = new ArrayList<>();
        final Map<String, long[]> res = new HashMap<>();
        d.gang.bettor = new Gang.Bettor() {
            public List<Scheduler.OpenRace> open(long t) { return open; }
            public String buy(String inst, String id, String name, Enums.BetType type, int[] picks, long amount, long t) {
                if (GangTests.eco.balance(id) < amount) return "no money";
                GangTests.eco.withdraw(id, amount); return null;
            }
            public int state(String inst, long t) { return res.containsKey(inst) ? 0 : 1; }
            public long[] result(String inst, String id) { return res.get(inst + "|" + id); }
        };
        d.gang.venueOk = v -> true;
        Gang.Npc n = o.npcs.get(0);
        open.add(GangTests.race("r1", odds, T + 200_000L, "v1"));
        check(!o.members.get("a").betChat, "賭けの報告は初期オフ");
        check(d.gang.assign("a", n.id, Gang.Task.WATCH, T).ok, "観戦を命じる");
        d.gang.tick(T + 1000);
        List<Gang.Notice> ns = d.gang.tick(T + 62_000L);
        check(o.bets.size() == 1 && o.bets.get(0).npcId.equals(n.id) && o.bets.get(0).stake > 0 && !o.bets.get(0).done, "賭けると記録が残る(結果待ち)");
        check(notices(ns, "a", "賭けた") == 0, "オフなら賭けたときのチャットは来ない");
        Map<String, Object> det = d.gang.npcDetail(o, n, T + 62_000L);
        Map<String, Object> bs = Json.obj0(det.get("betStats"));
        check(Json.l(bs, "count", 0) == 1 && Json.l(bs, "pending", 0) == 1 && Json.list(det, "betLog").size() == 1, "手下の詳細に賭けの成績と履歴");
        Map<String, Object> vo = Json.obj0(d.gang.view("a", T + 62_000L).get("org"));
        check(vo.containsKey("betTotals") && !Json.list(vo, "bets").isEmpty(), "組織の画面データに賭けの履歴");
        // オン: 次の賭けから報告が来る
        check(d.gang.setBetChat("a", true, T + 63_000L).ok && o.members.get("a").betChat, "賭けの報告をオンにできる");
        check(!d.gang.setBetChat("zzz", true, T + 63_000L).ok, "組織の外の人は切り替えられない");
        // 結果: 当たり
        Gang.BetRec br = o.bets.get(0); String pid = "gang:" + o.id + ":" + n.id;
        res.put(br.instId + "|" + pid, new long[]{br.stake, br.stake * 3, 1});
        GangTests.eco.deposit(pid, br.stake * 3);
        ns = d.gang.tick(T + 80_000L);
        check(br.done && br.payout == br.stake * 3 && br.share > 0 && br.share <= br.payout, "結果が出たら払戻と取り分が記録される");
        check(notices(ns, "a", "的中") == 1, "オンなら的中のチャットが来る");
        bs = Json.obj0(d.gang.npcDetail(o, n, T + 80_000L).get("betStats"));
        check(Json.l(bs, "hit", 0) == 1 && Json.l(bs, "pending", 0) == 0 && Json.l(bs, "payout", 0) == br.stake * 3, "成績に当たりが数えられる");
        long cnt = Json.l(Gang.betTotals(o), "count", 0);
        check(cnt == 1, "組織の合計(終わったもの)");
        // 外れ
        n.arg = ""; n.target = ""; n.arriveMs = 0; n.betRaces.clear(); n.betPicks.clear(); n.task = Gang.Task.WATCH; n.betsToday = 0;
        open.clear(); open.add(GangTests.race("r2", odds, T + 400_000L, "v1"));
        d.gang.tick(T + 100_000L); d.gang.tick(T + 170_000L);
        check(o.bets.size() == 2 && o.bets.get(0).instId.equals("r2"), "2つめの賭け(新しい順)");
        Gang.BetRec b2 = o.bets.get(0); res.put("r2|" + pid, new long[]{b2.stake, 0, 1});
        ns = d.gang.tick(T + 190_000L);
        check(b2.done && b2.payout == 0 && b2.share == 0 && notices(ns, "a", "はずれ") == 1, "外れも記録して報告する");
        // オフに戻す
        d.gang.setBetChat("a", false, T + 191_000L);
        n.arg = ""; n.target = ""; n.arriveMs = 0; n.betRaces.clear(); n.betPicks.clear(); n.task = Gang.Task.WATCH; n.betsToday = 0;
        open.clear(); open.add(GangTests.race("r3", odds, T + 600_000L, "v1"));
        d.gang.tick(T + 200_000L); ns = d.gang.tick(T + 270_000L);
        check(notices(ns, "a", "賭けた") == 0, "オフに戻すとチャットは来ない");
        // 保存と読み込み
        GameData d2 = new GameData(d.store); d2.load(); Gang.Org o2 = d2.gang.org(o.id);
        check(o2 != null && o2.bets.size() == o.bets.size() && o2.bets.get(o2.bets.size() - 1).done && !o2.members.get("a").betChat, "賭けの履歴と設定は保存される");
        // ログの上限
        TradeSettings.set("gang.bet.logMax", 20);
        check(TradeSettings.l("gang.bet.logMax") == 20, "履歴の保存件数は設定で変えられる");
        // 管理の組織詳細
        Map<String, Object> ad = d.gang.adminOrg(o.id, T + 300_000L);
        check(ad != null && Json.list(ad, "npcs").size() == 2 && Json.list(ad, "members").size() == 1 && !Json.list(ad, "bets").isEmpty() && ad.containsKey("betTotals") && Json.list(ad, "abil").size() == 5, "管理: 組員・手下ごとの能力と賭けの履歴が見られる");
        check(d.gang.adminOrg("nope", T) == null, "管理: ない組織はnull");

        skills();
        betHistory();
        System.out.println("  ok");
    }

    // ---------------------------------------------------------------- スキルの段階(覚えていないのにLv2や上の段階を選べない)
    static void skills() throws Exception {
        GameData d = GangTests.fresh(); Gang.Org o = GangTests.make(d, "a", "訓練組"); GangTests.fund(d, o, 1_000_000_000L); d.gang.hire("a", 0, GangTests.T);
        Gang.Npc n = o.npcs.get(0); n.lv = 30; Arrays.fill(n.ab, 100);
        List<Object> sl = Gang.skillList();
        String tier2 = null, tier1same = null; String cat = null;
        for (Object x : sl) { Map<String, Object> m = Json.obj0(x); if (Json.l(m, "tier", 0) >= 2) { tier2 = Json.str(m, "id", ""); cat = Json.str(m, "cat", ""); break; } }
        check(tier2 != null, "段階2以上のスキルがある");
        for (Object x : sl) { Map<String, Object> m = Json.obj0(x); if (Json.str(m, "cat", "").equals(cat) && Json.l(m, "tier", 0) == 1) { tier1same = Json.str(m, "id", ""); break; } }
        Map<String, Object> v = d.gang.npcView(n, GangTests.T);
        boolean listed = false;
        for (Object x : Json.list(v, "learn")) { Map<String, Object> m = Json.obj0(x); if (Json.str(m, "id", "").equals(tier2)) { listed = true; check(!Json.b(m, "ok", true) && !Json.str(m, "why", "").isEmpty(), "覚えていない上の段階は選べない(理由つき)"); } }
        check(listed, "学べる一覧に出る");
        Jobs.Res r = d.gang.train("a", n.id, "s:" + tier2, GangTests.T);
        check(!r.ok, "サーバーも上の段階の新規習得を断る: " + r.msg);
        if (tier1same != null) {
            n.skills.put(tier1same, 1);
            for (Object x : Json.list(d.gang.npcView(n, GangTests.T), "learn")) { Map<String, Object> m = Json.obj0(x); if (Json.str(m, "id", "").equals(tier2)) check(Json.b(m, "ok", false), "同じ系統の下の段階を覚えたら選べる"); }
        }
        // 覚えているスキルは次のレベルへ(Lv1→Lv2)。最高レベルは選べない
        n.skills.put(tier1same != null ? tier1same : tier2, Gang.maxSkillLv());
        for (Object x : Json.list(d.gang.npcView(n, GangTests.T), "learn")) { Map<String, Object> m = Json.obj0(x); if (Json.str(m, "id", "").equals(tier1same != null ? tier1same : tier2)) check(!Json.b(m, "ok", true), "最高レベルのスキルは選べない"); }
    }

    // ---------------------------------------------------------------- 馬券履歴(レースごと・券種ごと・ユーザーごと)
    static void betHistory() throws Exception {
        GameData d = GangTests.fresh();
        Betting.Ticket t1 = ticket("t1", "u1", "WIN", "i1", 1000, true, 3000), t2 = ticket("t2", "u1", "WIN", "i1", 500, true, 0), t3 = ticket("t3", "u1", "QUINELLA", "i1", 200, false, 0), t4 = ticket("t4", "u2", "WIN", "i1", 700, true, 0);
        for (Betting.Ticket t : new Betting.Ticket[]{t1, t2, t3, t4}) d.store.putMap(Store.NS_TICKETS, t.id, t.toMap());
        Map<String, Object> p = BetHistory.ofPlayer(d, "u1", 10);
        List<Object> races = Json.list(p, "races");
        check(races.size() == 1, "レースごとにまとまる");
        Map<String, Object> r = Json.obj0(races.get(0)), tt = Json.obj0(r.get("totals"));
        check(Json.l(tt, "count", 0) == 3 && Json.l(tt, "amount", 0) == 1700 && Json.l(tt, "payout", 0) == 3000 && Json.l(tt, "net", 0) == 3000 - 1500, "買った総額・払戻・収支(結果待ちは収支に入れない)");
        Map<String, Object> win = null; for (Object x : Json.list(r, "byType")) if (Json.str(Json.obj0(x), "type", "").equals(Enums.BetType.WIN.label)) win = Json.obj0(x);
        check(win != null && Json.l(win, "hitAmount", 0) == 1000 && Json.l(win, "missAmount", 0) == 500 && Json.l(win, "hitCount", 0) == 1 && Json.l(win, "missCount", 0) == 1, "当たった券と外れた券の券種ごとの金額");
        check(Json.list(BetHistory.ofPlayer(d, "nobody", 10), "races").isEmpty(), "買っていない人は空");
        Map<String, Object> rr = BetHistory.ofRace(d, null, "i1", T0);
        check(!Json.b(rr, "hidden", true) && Json.list(rr, "users").size() == 2, "管理: レースのユーザーごとの賭け");
        Map<String, Object> first = Json.obj0(Json.list(rr, "users").get(0));
        check(Json.str(first, "uuid", "").equals("u1") && Json.list(first, "tickets").size() == 3, "賭けた額の大きい順・馬券の一覧");
    }

    static Betting.Ticket ticket(String id, String player, String type, String inst, long amount, boolean settled, long payout) {
        Betting.Ticket t = new Betting.Ticket();
        t.id = id; t.playerId = player; t.playerName = player; t.raceInstanceId = inst; t.type = Enums.BetType.valueOf(type); t.picks = type.equals("WIN") ? new int[]{1} : new int[]{1, 2};
        t.amount = amount; t.settled = settled; t.payout = payout; t.createdMs = T0;
        return t;
    }
}
