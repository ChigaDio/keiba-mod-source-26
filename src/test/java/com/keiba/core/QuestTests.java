package com.keiba.core;

import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** 日替わり・週替わりクエストと、オーナーのバッジ・プロフィールカードの自己テスト。 */
public class QuestTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long DAY = 86_400_000L;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("QuestTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> L(Map<String, Object> m, String k) { return (List<Map<String, Object>>) (List<?>) m.get(k); }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-quest"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store); data.quests.eco = eco;
        long now = java.time.LocalDate.of(2026, 12, 14).atTime(10, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();   // 月曜

        // ---- 定義
        check(Quests.DAILY.size() == 500 && Quests.WEEKLY.size() == 500, "日替わり500種・週替わり500種");
        Set<String> ids = new HashSet<>(), titles = new HashSet<>();
        for (Quests.Def d : Quests.DAILY) { ids.add(d.id); titles.add(d.title); }
        for (Quests.Def d : Quests.WEEKLY) { ids.add(d.id); titles.add(d.title); }
        check(ids.size() == 1000, "IDは重複しない");
        check(titles.size() == 1000, "名前も重複しない");
        check(Quests.METRICS.size() == 25, "行動は25種類");
        boolean mono = true;
        for (Quests.Metric m : Quests.METRICS) for (int i = 1; i < 5; i++) if (m.daily[i] <= m.daily[i - 1] || m.weekly[i] <= m.weekly[i - 1]) mono = false;
        check(mono, "難しさの段階ごとに目標が大きくなる");
        boolean weeklyBigger = true;
        for (Quests.Metric m : Quests.METRICS) for (int i = 0; i < 5; i++) if (m.weekly[i] <= m.daily[i]) weeklyBigger = false;
        check(weeklyBigger, "週替わりは日替わりより目標が大きい");

        // ---- 選ばれ方(視聴者・オーナー)
        String viewer = "viewer:v1", owner = "own-1", owner2 = "own-2";
        Map<String, Object> mv = data.quests.mine(viewer, now);
        check(L(mv, "daily").size() == 3 && L(mv, "weekly").size() == 3, "日替わり3・週替わり3");
        Set<String> vm = new HashSet<>();
        for (Map<String, Object> q : L(mv, "daily")) vm.add(Json.str(q, "metric", ""));
        for (Map<String, Object> q : L(mv, "weekly")) vm.add(Json.str(q, "metric", ""));
        boolean viewerOk = true;
        for (String m : vm) if (!Quests.metric(m).viewer) viewerOk = false;
        check(viewerOk, "視聴者には視聴者ができるクエストだけ");
        Map<String, Object> mo = data.quests.mine(owner, now);
        boolean noHorse = true;
        for (Map<String, Object> q : L(mo, "daily")) if (!Quests.metric(Json.str(q, "metric", "")).need.isEmpty()) noHorse = false;
        for (Map<String, Object> q : L(mo, "weekly")) if (!Quests.metric(Json.str(q, "metric", "")).need.isEmpty()) noHorse = false;
        check(noHorse, "馬がいない人には、馬が要るクエストは出ない");
        Set<String> d1 = new HashSet<>(), d2 = new HashSet<>();
        for (Map<String, Object> q : L(data.quests.mine(owner, now), "daily")) d1.add(Json.str(q, "id", ""));
        // 同じ日に何度見ても同じ
        GameData g2 = new GameData(store); g2.load();
        for (Map<String, Object> q : L(g2.quests.mine(owner, now), "daily")) d2.add(Json.str(q, "id", ""));
        check(d1.equals(d2) && d1.size() == 3, "同じ日は何度見ても同じクエスト(再起動しても)");
        // 人によって違う
        int diff = 0;
        for (int i = 0; i < 20; i++) {
            Set<String> a1 = new HashSet<>(), a2 = new HashSet<>();
            for (Map<String, Object> q : L(data.quests.mine("u-a" + i, now), "daily")) a1.add(Json.str(q, "id", ""));
            for (Map<String, Object> q : L(data.quests.mine("u-b" + i, now), "daily")) a2.add(Json.str(q, "id", ""));
            if (!a1.equals(a2)) diff++;
        }
        check(diff >= 15, "人によって選ばれるクエストが違う(" + diff + "/20)");
        // 日が変わると入れ替わる
        Set<String> nextDay = new HashSet<>();
        for (Map<String, Object> q : L(data.quests.mine(owner, now + DAY), "daily")) nextDay.add(Json.str(q, "id", ""));
        check(!nextDay.equals(d1), "翌日は別のクエスト");
        // 週は同じ週なら同じ
        Set<String> w1 = new HashSet<>(), w2 = new HashSet<>();
        for (Map<String, Object> q : L(data.quests.mine("wk", now), "weekly")) w1.add(Json.str(q, "id", ""));
        for (Map<String, Object> q : L(data.quests.mine("wk", now + 3 * DAY), "weekly")) w2.add(Json.str(q, "id", ""));
        check(w1.equals(w2), "同じ週は週替わりが同じ");
        Set<String> w3 = new HashSet<>();
        for (Map<String, Object> q : L(data.quests.mine("wk", now + 7 * DAY), "weekly")) w3.add(Json.str(q, "id", ""));
        check(!w1.equals(w3), "翌週は別の週替わり");
        check(Quests.dayResetIn(now) > 0 && Quests.dayResetIn(now) <= DAY && Quests.weekResetIn(now) > DAY && Quests.weekResetIn(now) <= 7 * DAY, "次の入れ替わりまでの時間");

        // ---- 馬を持つ人には馬のクエストも出る
        Horse mare = StarterHorses.foal(777, Sex.FILLY, now - 5 * Training.CFG.yearMs, "q-mare", data.skills); mare.ownerUuid = "horsey"; mare.ownerName = "H"; data.saveHorse(mare);
        boolean sawHorse = false;
        for (int day = 0; day < 12 && !sawHorse; day++)
            for (Map<String, Object> q : L(data.quests.mine("horsey", now + day * DAY), "daily")) if (!Quests.metric(Json.str(q, "metric", "")).need.isEmpty()) sawHorse = true;
        check(sawHorse, "馬を持つ人には馬のクエストも出る");

        // ---- 数える・達成・報酬
        // 達成させやすいクエスト(オーナー)を固定で作る
        String u = "own-q";
        Map<String, Object> m1 = data.quests.mine(u, now);
        List<Map<String, Object>> dq = L(m1, "daily");
        long bal0 = eco.balance(u);
        Map<String, Object> first = dq.get(0);
        String metric = Json.str(first, "metric", "");
        long target = Json.l(first, "target", 1), reward = Json.l(first, "reward", 0);
        data.quests.add(u, metric, target - 1, now);
        check(Json.l(L(data.quests.mine(u, now), "daily").get(0), "progress", 0) == target - 1, "進み具合が増える");
        check(eco.balance(u) == bal0, "達成するまで報酬は出ない");
        data.quests.add(u, metric, 1, now);
        Map<String, Object> afterOne = L(data.quests.mine(u, now), "daily").get(0);
        check(Json.b(afterOne, "done", false) && eco.balance(u) >= bal0 + reward, "達成すると報酬が入る");
        long balDone = eco.balance(u);
        data.quests.add(u, metric, 5, now);
        check(eco.balance(u) == balDone, "達成済みは二重に払わない");
        check(!Notices.list(store, u, 20).isEmpty(), "達成を知らせる");
        check(data.badges.count(u, "questDone") >= 1, "クエスト達成のバッジの数え上げ");
        // 全部達成 → ボーナス(1度だけ)、連続日数
        Map<String, Object> m2 = data.quests.mine(u, now);
        for (Map<String, Object> q : L(m2, "daily")) data.quests.add(u, Json.str(q, "metric", ""), Json.l(q, "target", 1), now);
        Map<String, Object> m3 = data.quests.mine(u, now);
        check(Json.i(m3, "dailyDone", 0) == 3, "日替わりを全部達成");
        long balAll = eco.balance(u);
        long expect = 0; for (Map<String, Object> q : L(m3, "daily")) expect += Json.l(q, "reward", 0);
        check(balAll >= bal0 + expect + TradeSettings.l("quest.dailyAllBonus"), "全部達成のボーナスが入る (" + (balAll - bal0) + " >= " + (expect + TradeSettings.l("quest.dailyAllBonus")) + ")");
        check(Json.i(m3, "streak", 0) == 1 && data.badges.count(u, "questDays") == 1, "連続1日");
        data.quests.add(u, metric, 3, now);
        check(eco.balance(u) == balAll, "ボーナスも二重に払わない");
        // 翌日も全部達成 → 連続2日
        Map<String, Object> n1 = data.quests.mine(u, now + DAY);
        for (Map<String, Object> q : L(n1, "daily")) data.quests.add(u, Json.str(q, "metric", ""), Json.l(q, "target", 1), now + DAY);
        check(Json.i(data.quests.mine(u, now + DAY), "streak", 0) == 2, "2日連続の全達成");
        // 1日あいたら連続が切れる
        check(Json.i(data.quests.mine(u, now + 4 * DAY), "streak", 0) == 0, "あくと連続が切れる");

        // ---- 行動ログ(Kpi)から数える
        String k = "own-kpi";
        // 馬が要るクエストが出るまで日を進める必要があるので、馬を持たせて「train」を狙う
        Horse hk = StarterHorses.foal(888, Sex.COLT, now - 3 * Training.CFG.yearMs, "q-k", data.skills); hk.ownerUuid = k; hk.ownerName = "K"; data.saveHorse(hk);
        long when = now; String trainQ = null; long trainTarget = 0;
        for (int day = 0; day < 40 && trainQ == null; day++) {
            when = now + day * DAY;
            for (Map<String, Object> q : L(data.quests.mine(k, when), "daily")) if (Json.str(q, "metric", "").equals("train")) { trainQ = Json.str(q, "id", ""); trainTarget = Json.l(q, "target", 1); }
        }
        check(trainQ != null, "調教のクエストが(馬を持つ人に)出る");
        if (trainQ != null) {
            for (int i = 0; i < trainTarget; i++) data.kpi.log("train", k, "K", hk.id, 0, "SPEED", "web", when);
            boolean done = false;
            for (Map<String, Object> q : L(data.quests.mine(k, when), "daily")) if (Json.str(q, "id", "").equals(trainQ)) done = Json.b(q, "done", false);
            check(done, "行動ログの調教が数えられる");
            check(data.badges.count(k, "trains") == trainTarget, "オーナーのバッジも数える(調教)");
        }
        // CPU馬主は数えない
        data.kpi.log("train", CpuOwner.PREFIX + "x", "cpu", null, 0, "", "sys", now);
        check(data.badges.count(CpuOwner.PREFIX + "x", "trains") == 0, "コンピューター馬主はバッジ・クエストの対象外");

        // ---- 視聴者の金額の目標・報酬は小さい
        Quests.Def big = null;
        for (Quests.Def d : Quests.DAILY) if (d.metric.equals("bet_amount") && d.tier == 2 && d.flavor == 0) big = d;
        check(big != null && big.target == 300 * 10_000L, "金額の目標の定義");
        TradeSettings.set("quest.viewerPct", 10);
        boolean scaled = true;
        for (int day = 0; day < 60; day++) for (Map<String, Object> q : L(data.quests.mine("viewer:s" + day, now + day * DAY), "daily")) {
            Quests.Def d = Quests.def(Json.str(q, "id", ""));
            if (d.metric.equals("bet_amount") && Json.l(q, "target", 0) > d.target / 5) scaled = false;
            if (Json.l(q, "reward", 0) > Math.round(TradeSettings.get("quest.dailyBase") * 16 * 1.2 * 0.1) + 10_000) scaled = false;
        }
        check(scaled, "視聴者の金額目標と報酬は縮む");
        TradeSettings.reset();

        // ---- 無効
        TradeSettings.set("quest.enabled", 0);
        check(!Json.b(data.quests.mine("x1", now), "enabled", true), "無効にすると出ない");
        data.quests.add("x1", "bet", 1, now);
        TradeSettings.reset();

        // ---- バッジ(オーナー)とプロフィールカード
        check(Badges.DEFS.size() > 116 + 40, "バッジが増えた(" + Badges.DEFS.size() + ")");
        Set<String> bids = new HashSet<>(); for (Badges.Def d : Badges.DEFS) bids.add(d.id);
        check(bids.size() == Badges.DEFS.size(), "バッジIDは重複しない");
        String o = "own-badge";
        Betting.Ticket t = new Betting.Ticket(); t.id = "t1"; t.playerId = o; t.playerName = "Steve"; t.type = BetType.WIN; t.picks = new int[]{1}; t.amount = 1000; t.createdMs = now;
        data.badges.onBet(t, false, now);
        check(data.badges.count(o, "bets") == 1, "オーナーの馬券も数える");
        data.badges.onLogin(o, now, 5_000_000);
        check(data.badges.count(o, "loginDays") == 1, "オーナーのログインも数える");
        data.badges.onPrize(o, 120_000_000L, now);
        check(data.badges.count(o, "prizes") == 1 && data.badges.count(o, "prizeSum") == 120_000_000L, "賞金を数える");
        data.badges.onJackpot(o, 500_000_000L, now);
        data.badges.onSyndicateBuy(o, 3, now);
        Map<String, Object> mine = data.badges.mine(o, now);
        check("owner".equals(mine.get("kind")), "本人用データにオーナーの印");
        boolean hasOwnerGroup = false; for (Object g : (List<?>) mine.get("groups")) if ("オーナー".equals(g)) hasOwnerGroup = true;
        check(hasOwnerGroup, "グループにオーナーがある");
        check(data.badges.publicProfile("Steve", now) == null, "公開するまでは見えない");
        check(data.badges.setProfile(o, "Steve", "牧場を育てています", true, null, now) == null, "プロフィールを公開");
        Map<String, Object> pp = data.badges.publicProfile("steve", now);
        check(pp != null && "owner".equals(pp.get("kind")) && "Steve".equals(pp.get("name")) && "牧場を育てています".equals(pp.get("bio")), "名前(大文字小文字を区別しない)で公開プロフィール");
        String svg = data.badges.cardSvg(pp);
        check(svg != null && svg.contains("オーナープロフィール") && svg.contains("Steve") && svg.contains("出走"), "オーナーのカード");
        check(data.badges.setProfile(o, "Steve", null, false, null, now) == null && data.badges.publicProfile("Steve", now) == null, "非公開に戻せる");
        // 視聴者のカードは従来のまま
        Viewers vs = null;
        String vu = Viewers.uuidFor("Viewer1");
        data.badges.onBet(tk(vu), false, now);
        check(data.badges.setProfile(vu, "Viewer1", "こんにちは", true, null, now) == null, "視聴者も公開できる");
        Map<String, Object> vp = data.badges.publicProfile("Viewer1", now);
        check(vp != null && "viewer".equals(vp.get("kind")) && data.badges.cardSvg(vp).contains("視聴者プロフィール"), "視聴者のカード");
        check(data.badges.setProfile("", "x", "x", true, null, now) != null, "空のIDは不可");
    }

    static Betting.Ticket tk(String pid) {
        Betting.Ticket t = new Betting.Ticket(); t.id = "tv"; t.playerId = pid; t.playerName = "V"; t.type = BetType.WIN; t.picks = new int[]{1}; t.amount = 100; t.createdMs = 1; return t;
    }
}
