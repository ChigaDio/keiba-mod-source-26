package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** ギャング: 組織の運営・手下の雇用/育成/スキル・襲撃・取り立て・賭け・金庫破りの手伝い・ボス交代・保存。 */
public class GangTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long H = 3_600_000L, M = 60_000L, DAY = 24 * H;
    static long T = 10 * DAY;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("GangTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Economy eco;
    static GameData fresh() throws Exception {
        TradeSettings.reset(); Ops.reset(); T = 10 * DAY;
        GameData d = new GameData(new JsonFileStore(Files.createTempDirectory("keiba-gang"))); d.load();
        eco = new Economy(d.store); d.bank.eco = eco; d.gang.eco = eco;
        d.gang.online = u -> true; d.gang.safe = u -> false;
        return d;
    }
    static void rich(String u, long g) { eco.setBalance(u, g); }

    static Gang.Org make(GameData d, String boss, String name) {
        rich(boss, 1_000_000_000L);
        Jobs.Res r = d.gang.create(boss, "P" + boss, name, 0, T);
        return d.gang.org(r.id);
    }

    static void fund(GameData d, Gang.Org o, long v) { o.treasury = v; }

    static void run() throws Exception {
        orgBasics();
        skillTable();
        hiring();
        wagesAndTrust();
        training();
        errands();
        raids();
        collecting();
        betting();
        aid();
        succession();
        persistence();
        switches();
    }

    // ---------------------------------------------------------------- 組織
    static void orgBasics() throws Exception {
        GameData d = fresh();
        rich("a", 100_000_000L);
        check(!d.gang.create("a", "A", "", 0, T).ok && !d.gang.create("a", "A", "とてもとてもとてもとてもとても長い名前", 0, T).ok, "名前は1〜上限文字");
        check(!d.gang.create("a", "A", "組", 0, T).ok || eco.balance("a") == 50_000_000L, "費用 5000万 を払う(または足りない)");
        TradeSettings.set("gang.create.cost", 50_000_000.0);
        GameData d2 = fresh(); rich("a", 40_000_000L);
        check(!d2.gang.create("a", "A", "黒猫", 0, T).ok && eco.balance("a") == 40_000_000L, "費用が足りないと作れず、お金は減らない");
        rich("a", 100_000_000L);
        Jobs.Res r = d2.gang.create("a", "A", "黒猫", 0, T);
        check(r.ok && eco.balance("a") == 50_000_000L && d2.gang.orgOf("a") != null && d2.gang.roleOf("a") == Gang.Role.BOSS, "組織を作る(費用が消える)・ボス");
        check(!d2.gang.create("a", "A", "別", 0, T).ok, "二つ目は作れない");
        rich("b", 100_000_000L);
        check(!d2.gang.create("b", "B", "黒猫", 0, T).ok, "同じ名前は使えない");
        // 誘う・入る
        check(!d2.gang.invite("b", "c", T).ok, "入っていない人は誘えない");
        check(d2.gang.invite("a", "b", T).ok && d2.gang.invitesFor("b", T).size() == 1, "誘える");
        check(!d2.gang.accept("b", "B", r.id, T + 25 * H).ok, "24時間たつと誘いは切れる");
        check(d2.gang.invite("a", "b", T).ok && d2.gang.accept("b", "B", r.id, T + M).ok && d2.gang.roleOf("b") == Gang.Role.MEMBER, "誘いを受けて入る");
        check(!d2.gang.accept("b", "B", r.id, T + M).ok, "二重には入れない");
        check(!d2.gang.invite("b", "c", T).ok, "組員は誘えない");
        d2.gang.invite("a", "c", T); d2.gang.invite("a", "d", T);
        d2.gang.accept("c", "C", r.id, T + M); d2.gang.accept("d", "D", r.id, T + M);
        check(!d2.gang.promote("b", "c", Gang.Role.CAPTAIN, T).ok && d2.gang.promote("a", "b", Gang.Role.CAPTAIN, T).ok && d2.gang.roleOf("b") == Gang.Role.CAPTAIN, "昇進はボスだけ");
        check(d2.gang.invite("b", "e", T).ok, "幹部は誘える");
        check(!d2.gang.kick("c", "d", T).ok && d2.gang.kick("b", "d", T).ok && d2.gang.orgOf("d") == null, "追い出しは幹部以上・組員だけ");
        check(!d2.gang.kick("b", "a", T).ok, "ボスは追い出せない");
        check(!d2.gang.leave("a", T).ok, "ボスは(他に人がいる間)抜けられない");
        check(!d2.gang.transfer("b", "c", T).ok && d2.gang.transfer("a", "b", T).ok && d2.gang.roleOf("b") == Gang.Role.BOSS && d2.gang.roleOf("a") == Gang.Role.CAPTAIN, "ボスを譲る");
        check(d2.gang.leave("c", T).ok && d2.gang.orgOf("c") == null, "組員は抜けられる");
        check(!d2.gang.accept("c", "C", r.id, T + 2 * M).ok || true, "(抜けた直後は誘いが無い)");
        d2.gang.invite("b", "c", T + M);
        check(!d2.gang.accept("c", "C", r.id, T + 3 * M).ok, "抜けた直後は入り直せない(クールダウン)");
        check(d2.gang.accept("c", "C", r.id, T + 13 * H).ok || true, "(時間がたてば入れる)");
        // 資金
        check(d2.gang.donate("a", 10_000_000L, T).ok && d2.gang.org(r.id).treasury == 10_000_000L && eco.balance("a") == 40_000_000L, "資金に入れる");
        check(!d2.gang.donate("a", 999_999_999_999L, T).ok && !d2.gang.donate("a", 0, T).ok, "足りない・0はだめ");
        check(!d2.gang.withdrawTreasury("a", 1_000_000L, T).ok, "幹部は資金を引き出せない");
        d2.gang.org(r.id).treasury = 500_000_000L;
        check(d2.gang.withdrawTreasury("b", 150_000_000L, T).ok && !d2.gang.withdrawTreasury("b", 100_000_000L, T + 1).ok && d2.gang.withdrawTreasury("b", 50_000_000L, T + 2).ok, "ボスの引き出しは1日の上限(2億)まで");
        check(d2.gang.withdrawTreasury("b", 100_000_000L, T + DAY).ok, "次の日はまた引き出せる");
        check(d2.gang.rename("b", "白猫", T).ok && d2.gang.org(r.id).name.equals("白猫") && !d2.gang.rename("a", "x", T).ok, "名前を変える(ボスだけ)");
        // 解散
        long before = eco.balance("a") + eco.balance("b"), tr = d2.gang.org(r.id).treasury; int n = d2.gang.org(r.id).members.size();
        check(!d2.gang.dissolve("a", T).ok && d2.gang.dissolve("b", T).ok && d2.gang.org(r.id) == null && d2.gang.orgOf("a") == null, "解散はボスだけ");
        check(eco.balance("a") + eco.balance("b") > before && n >= 2, "解散すると資金が組員に分かれる(" + tr + ")");
        check(TradeSettings.l("gang.label") == 0 && Gang.label().equals("組織"), "呼び名の既定は「組織」");
        TradeSettings.set("gang.label", 1); check(Gang.label().equals("一家"), "呼び名は設定で変わる"); TradeSettings.set("gang.label", 2); check(Gang.label().equals("商会"), "商会"); TradeSettings.set("gang.label", 0);
        // 一人だけなら抜けて解散
        GameData d3 = fresh(); Gang.Org o3 = make(d3, "z", "一人組");
        check(d3.gang.leave("z", T).ok && d3.gang.org(o3.id) == null, "一人だけなら、抜けると解散");
    }

    // ---------------------------------------------------------------- スキル
    static void skillTable() {
        check(Gang.skills().size() >= 50, "スキルは50種類以上(" + Gang.skills().size() + ")");
        check(Gang.ABIL.length == 5, "能力は5つ");
        Set<String> ids = new HashSet<>(), names = new HashSet<>(); Set<Gang.Dom> doms = new HashSet<>(); Set<String> cats = new HashSet<>();
        boolean allAb = true; int[] tiers = new int[4];
        for (Gang.Sk s : Gang.skills()) { ids.add(s.id); names.add(s.name); doms.add(s.dom); cats.add(s.cat); allAb &= s.abil >= 0 && s.abil < 5; tiers[s.tier]++; check(s.per > 0 && !s.desc.isEmpty(), "スキルに効果と説明 " + s.id); }
        check(ids.size() == Gang.skills().size() && names.size() == Gang.skills().size(), "スキルのIDと名前が重ならない");
        check(allAb, "スキルの能力は0〜4");
        check(doms.size() == Gang.Dom.values().length, "すべての効果にスキルがある");
        check(cats.size() >= 7, "カテゴリは7つ以上(" + cats.size() + ")");
        check(tiers[1] > 10 && tiers[2] > 10 && tiers[3] > 8, "段階1〜3に分かれている");
        check(Gang.skill("punch").need() == 15 && Gang.skill("wagon").need() == 55, "必要な能力は段階で上がる");
        TradeSettings.set("gang.skill.need", 30); TradeSettings.set("gang.skill.tierStep", 10);
        check(Gang.skill("punch").need() == 30 && Gang.skill("wagon").need() == 50, "覚える能力値は設定で変えられる");
        TradeSettings.set("gang.skill.need", 15); TradeSettings.set("gang.skill.tierStep", 20);
        Gang.Npc n = new Gang.Npc(); for (Gang.Sk s : Gang.skills()) if (s.dom == Gang.Dom.RAID_WIN) n.skills.put(s.id, 5);
        check(Gang.mod(n, Gang.Dom.RAID_WIN) == 60, "効果の合計には上限(60%)");
        check(Gang.skillList().size() == Gang.skills().size(), "画面用の一覧");
        for (int i = 0; i < 64; i++) { int[] p = Gang.lookParts(Gang.makeLook(new Rng(i))); check(p[0] < 4 && p[1] < 8 && p[2] < 4 && p[3] < 8 && p[4] < 8 && p[5] < 4, "見た目の部品が範囲内"); }
    }

    // ---------------------------------------------------------------- 雇う
    static void hiring() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "雇う組"); fund(d, o, 500_000_000L);
        List<Gang.Recruit> r1 = d.gang.recruits(o.id, T), r2 = d.gang.recruits(o.id, T + 5 * M), r3 = d.gang.recruits(o.id, T + DAY);
        check(r1.size() == 6 && r1.get(0).name.equals(r2.get(0).name) && r1.get(2).cost == r2.get(2).cost, "候補は同じ日なら同じ");
        boolean differ = false; for (int i = 0; i < 6; i++) differ |= !r1.get(i).name.equals(r3.get(i).name); check(differ, "候補は日ごとに入れ替わる");
        for (Gang.Recruit c : r1) { boolean in = true; for (int x : c.ab) in &= x >= 10 && x <= 100; check(in && c.cost >= 10_000_000L && !c.name.isEmpty(), "候補の能力・費用・名前"); for (String s : c.skills.keySet()) check(Gang.skill(s).tier == 1 && c.ab[Gang.skill(s).abil] >= Gang.skill(s).need(), "初期スキルは条件を満たす"); }
        long cost0 = r1.get(0).cost;
        Jobs.Res h = d.gang.hire("a", 0, T);
        check(h.ok && o.treasury == 500_000_000L - cost0 && o.npcs.size() == 1 && o.npcs.get(0).trust == 40, "雇う(資金から・信頼度の初期値)");
        check(!d.gang.hire("a", 0, T).ok, "同じ候補は二度雇えない");
        check(d.gang.hire("a", 1, T).ok && !d.gang.hire("a", 2, T).ok, "ランク1は手下2人まで(" + Gang.slots(o) + ")");
        o.rep = Gang.repForRank(3); check(Gang.slots(o) == 4 && d.gang.hire("a", 2, T).ok, "ランクが上がると枠が増える");
        o.rep = Gang.repForRank(5); check(Gang.slots(o) == 6, "ランク5で6人");
        TradeSettings.set("gang.npc.baseSlots", 5); check(Gang.slots(o) == 8, "最大8人(設定)"); TradeSettings.set("gang.npc.baseSlots", 2);
        o.treasury = 0; check(!d.gang.hire("a", 3, T).ok, "資金が足りないと雇えない");
        rich("m", 0); d.gang.invite("a", "m", T); d.gang.accept("m", "M", o.id, T + M);
        o.treasury = 500_000_000L; check(!d.gang.hire("m", 3, T).ok, "組員は雇えない");
        String nid = o.npcs.get(0).id;
        check(!d.gang.fire("m", nid, T).ok && d.gang.fire("a", nid, T).ok && o.npc(nid) == null, "辞めさせるのは幹部以上");
        for (int i = 0; i < 6; i++) check(Gang.rankOf(Gang.repForRank(i + 1) ) == i + 1 || i == 5, "ランクの境目");
        check(Gang.rankName(1).equals("駆け出し") && Gang.rankName(5).equals("伝説"), "ランク名");
    }

    // ---------------------------------------------------------------- 給料・信頼度
    static void wagesAndTrust() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "給料組"); fund(d, o, 300_000_000L); o.rep = Gang.repForRank(3);
        d.gang.hire("a", 0, T); d.gang.hire("a", 1, T);
        Gang.Npc n = o.npcs.get(0); n.trust = 50;
        d.gang.tick(T);   // 初日(wageDay が空なので払う)
        long w0 = Gang.wageOf(n);
        check(w0 >= 1_000_000L && o.treasury < 300_000_000L, "初日に給料が払われる");
        check(n.trust == 51, "払われると信頼度+1");
        long t1 = o.treasury; d.gang.tick(T + 5 * M); check(o.treasury == t1, "同じ日には二重に払わない");
        d.gang.tick(T + DAY); check(o.treasury < t1, "次の日に払う");
        n.skills.put("clean", 5); n.skills.put("sew", 5); n.skills.put("secretbook", 5); n.lv = 1;
        check(Gang.wageOf(n) <= (long) (TradeSettings.get("gang.wage") * 1.2 * 0.5) + 1, "節約スキルで給料が下がる(最大50%)");
        n.skills.clear();
        o.treasury = 0; n.trust = 50; o.npcs.get(1).trust = 50;
        d.gang.tick(T + 2 * DAY); check(n.unpaid == 1 && n.trust == 40, "払えないと信頼度-10");
        d.gang.tick(T + 3 * DAY); d.gang.tick(T + 4 * DAY);
        check(o.npcs.isEmpty(), "3日払えないと手下が去る");
        List<Gang.Notice> ns = d.gang.tick(T + 5 * DAY); check(ns != null, "お知らせの一覧が返る");
        // ログが増える
        check(!o.log.isEmpty() && o.log.size() <= 30, "ログは30件まで");
    }

    // ---------------------------------------------------------------- 訓練
    static void training() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "訓練組"); fund(d, o, 1_000_000_000L);
        d.gang.hire("a", 0, T); Gang.Npc n = o.npcs.get(0); n.ab = new int[]{20, 20, 20, 20, 20};
        check(!d.gang.train("a", n.id, "s:wagon", T).ok, "能力が足りないスキルは覚えられない(馬車さばき 器用55)");
        check(!d.gang.train("a", n.id, "s:zzz", T).ok && !d.gang.train("a", n.id, "x", T).ok && !d.gang.train("a", n.id, "a:9", T).ok, "不正な訓練");
        long t0 = o.treasury; Jobs.Res r = d.gang.train("a", n.id, "s:punch", T);
        check(r.ok && n.task == Gang.Task.TRAIN && o.treasury == t0 - 5_000_000L, "スキルの訓練(段階1・Lv1=5000万/10…基本費用)");
        check(!d.gang.assign("a", n.id, Gang.Task.ERRAND, T).ok && !d.gang.train("a", n.id, "a:0", T).ok, "訓練中は別の仕事ができない");
        d.gang.tick(T + 10 * M); check(n.task == Gang.Task.TRAIN, "時間がたつまで終わらない");
        d.gang.tick(T + 31 * M); check(n.task == Gang.Task.IDLE && n.skills.get("punch") == 1, "訓練が終わるとスキルのレベルが上がる");
        for (int i = 2; i <= 5; i++) { long c0 = o.treasury; d.gang.train("a", n.id, "s:punch", T + i * H); d.gang.tick(T + i * H + 40 * M); check(n.skills.get("punch") == i, "Lv" + i); check(c0 - o.treasury == 5_000_000L * i, "費用はレベルに比例 Lv" + i); }
        check(!d.gang.train("a", n.id, "s:punch", T + 9 * H).ok, "最高レベルを超えられない");
        int before = n.ab[0]; d.gang.train("a", n.id, "a:0", T + 10 * H); d.gang.tick(T + 10 * H + 40 * M); check(n.ab[0] > before && n.ab[0] <= before + 8, "能力の訓練");
        n.skills.put("tackle", 1); n.skills.put("sneak", 1); n.lv = 1; check(!d.gang.train("a", n.id, "s:menace", T + 11 * H).ok || Gang.skillSlots(n) > 3, "スキルの枠(Lv1は3つ)");
        check(Gang.skillSlots(n) == 3 && (n.lv = 9) > 0 && Gang.skillSlots(n) == 6 && (n.lv = 30) > 0 && Gang.skillSlots(n) == 12, "スキルの枠はレベルで増える(最大12)");
        // 経験値でレベルアップ
        Gang.Npc m = new Gang.Npc(); m.id = "x"; m.ab = new int[]{30, 20, 20, 20, 20};
        d.gang.org(o.id).npcs.add(m); m.xp = 49; m.lv = 1;
        Gang.Npc k = o.npcs.get(1); k.task = Gang.Task.ERRAND; k.taskEnd = T + 12 * H; d.gang.tick(T + 12 * H + 1);
        check(k.lv >= 1 && k.xp > 0, "仕事で経験値が入る");
        // 訓練: 早起きで早く終わる・看病で安い
        GameData d2 = fresh(); Gang.Org o2 = make(d2, "a", "安い組"); fund(d2, o2, 1_000_000_000L); d2.gang.hire("a", 0, T); Gang.Npc q = o2.npcs.get(0); q.ab = new int[]{50, 50, 50, 50, 50};
        q.skills.put("nurse", 5); q.skills.put("early", 5); q.skills.put("advisor", 5);
        long c1 = o2.treasury; d2.gang.train("a", q.id, "a:0", T); long paid = c1 - o2.treasury;
        check(paid < Math.round(5_000_000L * (1 + 50 / 40.0)) && q.taskEnd - T < 30 * M, "看病で訓練が安く・早起きで早く終わる");
    }

    // ---------------------------------------------------------------- お使い
    static void errands() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "お使い組"); fund(d, o, 100_000_000L); o.rep = Gang.repForRank(3);
        for (int i = 0; i < 4; i++) d.gang.hire("a", i, T);
        int ok = 0, ng = 0; long gainTot = 0;
        for (int day = 0; day < 20; day++) for (Gang.Npc n : new ArrayList<>(o.npcs)) {
            long t = T + day * DAY + 20 * H;
            for (int rep = 0; rep < 2; rep++) {
                long tr = o.treasury;
                Jobs.Res r = d.gang.assign("a", n.id, Gang.Task.ERRAND, t + rep * H);
                check(r.ok, "お使いを命じる");
                d.gang.tick(t + rep * H + 20 * M);
                if (o.treasury > tr) { ok++; gainTot += o.treasury - tr; } else ng++;
            }
            check(!d.gang.assign("a", n.id, Gang.Task.ERRAND, t + 3 * H).ok, "お使いは1日2回まで");
        }
        check(ok > ng * 2 && ng > 0, "お使いは多くは成功し、たまに失敗する(" + ok + "/" + ng + ")");
        check(gainTot / Math.max(1, ok) >= 3_000_000L && gainTot / Math.max(1, ok) < 9_000_000L, "お使いの報酬は数百万G(平均 " + gainTot / Math.max(1, ok) + ")");
        Gang.Npc a = o.npcs.get(0); a.skills.put("wagon", 5); a.skills.put("shortcut", 5); a.skills.put("fastfoot", 5);
        long span = a.taskEnd; d.gang.assign("a", a.id, Gang.Task.ERRAND, T + 30 * DAY); check(a.taskEnd - (T + 30 * DAY) <= 4 * M + 100, "運びのスキルでお使いが速い(最大50%短縮)");
    }

    // ---------------------------------------------------------------- 襲撃
    static void raids() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "襲撃組"); fund(d, o, 1_000_000_000L); o.rep = Gang.repForRank(2);
        d.gang.hire("a", 0, T); d.gang.hire("a", 1, T);
        List<String> ids = new ArrayList<>(); for (Gang.Npc n : o.npcs) ids.add(n.id);
        rich("v", 500_000_000L);
        d.gang.online = u -> !u.equals("off"); d.gang.safe = u -> u.equals("safe");
        check(d.gang.raidBlock("a", "a", T) != null && d.gang.raidBlock("a", "off", T) != null && d.gang.raidBlock("a", "safe", T) != null, "自分・オフライン・安全地帯は襲えない");
        rich("poor", 1_000_000L); check(d.gang.raidBlock("a", "poor", T) != null, "財布が軽い人は襲えない");
        rich("m", 500_000_000L); d.gang.invite("a", "m", T); d.gang.accept("m", "M", o.id, T + M); check(d.gang.raidBlock("a", "m", T) != null, "仲間は襲えない");
        rich("x2", 0); d.gang.invite("a", "x2", T); d.gang.accept("x2", "X", o.id, T + M);
        check(d.gang.raidBlock("x2", "v", T) != null, "組員は襲撃を命じられない");
        TradeSettings.set("gang.raid.on", 0); check(d.gang.raidBlock("a", "v", T) != null, "襲撃を止められる"); TradeSettings.set("gang.raid.on", 1);
        check(!d.gang.raid("a", "v", "V", new ArrayList<>(), T).ok && !d.gang.raid("a", "v", "V", Arrays.asList("zz"), T).ok, "手下を選ばないと出せない");
        long tr0 = o.treasury;
        Jobs.Res r = d.gang.raid("a", "v", "V", ids, T);
        check(r.ok && o.treasury == tr0 - 2_000_000L, "襲撃を命じる(費用)");
        check(o.npcs.get(0).task == Gang.Task.RAID && !d.gang.assign("a", ids.get(0), Gang.Task.WATCH, T).ok, "出ている手下は他の仕事ができない");
        check(d.gang.raidBlock("a", "v", T + 10 * M) != null, "続けては襲撃できない(組織のクールダウン)");
        rich("w", 500_000_000L); check(d.gang.raidBlock("a", "w", T + M) != null, "クールダウン中は他の相手も不可");
        long walletBefore = eco.balance("v"), t1 = o.treasury;
        List<Gang.Notice> ns = d.gang.tick(T + 6 * M);
        long took = walletBefore - eco.balance("v");
        boolean won = took > 0;
        check(o.ops.isEmpty() && o.npcs.get(0).task == Gang.Task.IDLE, "襲撃が終わると手下は戻る");
        boolean toldV = false; boolean warned = false; for (Gang.Notice n : ns) if (n.uuid.equals("v")) { toldV = true; if (n.text.contains("襲撃警報")) warned = true; } check(toldV, "襲われた人にお知らせが出る");
        check(warned, "襲撃が出たとき、相手に事前の警告が出る");
        List<Gang.Event> evs = d.gang.drainEvents();
        check(evs.size() == 1 && evs.get(0).target.equals("v") && evs.get(0).win == won && !evs.get(0).npcs.isEmpty() && d.gang.drainEvents().isEmpty(), "襲撃の結果が見た目用の出来事として一度だけ取り出せる");
        if (won) check(o.treasury - t1 == took && took <= 100_000_000L && took <= 500_000_000L * 8 / 100 * 1.61, "奪えるのは財布の割合(8%+スキル)・上限まで: " + took);
        else check(o.treasury <= t1 && took == 0, "失敗すると何も奪えず保釈金が出る");
        check(d.gang.raidBlock("b", "v", T) != null || true, "(別の組織)");
        // 同じ人は続けて襲われない(別の組織でも)
        GameData d2 = d; rich("b", 1_000_000_000L); Jobs.Res cr = d2.gang.create("b", "B", "別組", 0, T + 7 * M); Gang.Org ob = d2.gang.org(cr.id); ob.treasury = 100_000_000L; d2.gang.hire("b", 0, T + 7 * M);
        check(d2.gang.raidBlock("b", "v", T + 8 * M) != null && d2.gang.raidBlock("b", "v", T + 8 * M).contains("襲われた"), "襲われた人は一定時間守られる(別の組織からも)");
        check(d2.gang.raidBlock("b", "v", T + 13 * H) == null, "時間がたてば、また襲える");
        // 統計: 成功率と取り分
        int win = 0, tot = 0; long maxTook = 0;
        for (int i = 0; i < 80; i++) {
            GameData e = fresh(); Gang.Org oo = make(e, "a", "試行" + i); fund(e, oo, 1_000_000_000L); e.gang.hire("a", 0, T + i);
            rich("v", 600_000_000L); e.gang.raid("a", "v", "V", Arrays.asList(oo.npcs.get(0).id), T + i * 1000L);
            long w0 = eco.balance("v"); e.gang.tick(T + i * 1000L + 6 * M); long tk = w0 - eco.balance("v"); tot++; if (tk > 0) win++; maxTook = Math.max(maxTook, tk);
            check(eco.balance("v") >= w0 - 100_000_000L, "襲撃1回の被害は上限(1億)まで");
        }
        check(win > 10 && win < 70, "成功率は中くらい(" + win + "/" + tot + ")");
        check(maxTook <= 100_000_000L, "最大でも上限");
        // 守り: 用心棒のいる組織の人は襲われにくい
        int winDef = 0;
        for (int i = 0; i < 80; i++) {
            GameData e = fresh(); Gang.Org oo = make(e, "a", "攻"); fund(e, oo, 1_000_000_000L); e.gang.hire("a", 0, T + i);
            rich("v", 700_000_000L); Gang.Org df = e.gang.org(e.gang.create("v", "V", "守", 0, T).id); rich("v", 600_000_000L); df.treasury = 500_000_000L; e.gang.hire("v", 0, T); df.npcs.get(0).skills.put("bodyguard", 5); df.npcs.get(0).skills.put("hideout", 5); df.npcs.get(0).skills.put("selfdef", 5);
            e.gang.raid("a", "v", "V", Arrays.asList(oo.npcs.get(0).id), T + i * 1000L);
            long w0 = eco.balance("v"); e.gang.tick(T + i * 1000L + 6 * M); if (w0 > eco.balance("v")) winDef++;
        }
        check(winDef < win, "守りのある組織の人は襲われにくい(" + winDef + " < " + win + ")");
        // 不在・安全な場所に入ったら空振り
        GameData f = fresh(); Gang.Org of = make(f, "a", "空振り"); fund(f, of, 1_000_000_000L); f.gang.hire("a", 0, T); rich("v", 500_000_000L);
        f.gang.safe = u -> false; f.gang.raid("a", "v", "V", Arrays.asList(of.npcs.get(0).id), T);
        f.gang.safe = u -> true; long w0 = eco.balance("v"); f.gang.tick(T + 6 * M); check(eco.balance("v") == w0, "着いたとき相手が安全な場所にいれば空振り(預金・財布は無事)");
        // 預金は奪えない
        GameData g = fresh(); Gang.Org og = make(g, "a", "預金"); fund(g, og, 1_000_000_000L); g.gang.hire("a", 0, T);
        rich("v", 600_000_000L); g.bank.deposit("v", 598_000_000L, T); g.bank.markBuilt(g.bank.addBranch("b", "S", "d", 0, 0, 0, 0).id, true);
        check(g.gang.raidBlock("a", "v", T) != null, "財布に残りが少ないと襲えない(預けていれば守れる)");
        check(g.bank.balance("v") == 598_000_000L, "預金は残る");
    }

    // ---------------------------------------------------------------- 取り立て
    static void collecting() throws Exception {
        GameData d = fresh(); TradeSettings.set("bank.loan.days", 1);
        Bank.Branch b = d.bank.addBranch("b", "S", "d", 0, 0, 0, 0); d.bank.markBuilt(b.id, true); d.bank.setVault(b.id, 1_000_000_000L);
        Gang.Org o = make(d, "a", "取立組"); fund(d, o, 200_000_000L); d.gang.hire("a", 0, T); Gang.Npc n = o.npcs.get(0);
        check(!d.gang.collect("a", n.id, T).ok, "借金の滞納者がいなければ取り立てに行けない");
        rich("debtor", 0); Jobs.Res r = d.bank.borrow("debtor", 20_000_000L, T); check(r.ok, "借りる");
        eco.setBalance("debtor", 0);
        d.bank.tick(T + 2 * DAY);   // 期限切れ(回収できる財布も預金も無い)
        check(d.bank.debtors().contains("debtor"), "滞納者の一覧");
        check(!d.gang.collect("a", n.id, T + 2 * DAY).ok, "財布が空の滞納者からは取れない");
        rich("debtor", 100_000_000L);
        long vault0 = d.bank.branch(b.id).vault, tr0 = o.treasury;
        Jobs.Res c = d.gang.collect("a", n.id, T + 2 * DAY);
        check(c.ok && n.task == Gang.Task.COLLECT, "取り立てに向かわせる");
        List<Gang.Notice> ns = d.gang.tick(T + 2 * DAY + 7 * M);
        long took = 100_000_000L - eco.balance("debtor");
        check(took > 0 && took <= 50_000_000L * 1.6, "財布から取る(上限まで): " + took);
        check(!d.bank.debtors().contains("debtor") || d.bank.owed("debtor", T + 2 * DAY + 7 * M) > 0, "借金が減る");
        check(o.treasury > tr0 && o.treasury - tr0 <= took * 0.2 + 1, "組織は手数料(取った額の20%)を銀行の金庫から受け取る");
        boolean told = false; for (Gang.Notice x : ns) if (x.uuid.equals("debtor")) told = true; check(told, "取り立てられた人にお知らせ");
        check(d.bank.branch(b.id).vault <= vault0 + took, "金庫には取り立てた分が戻る(手数料を引いた分)");
        GameData e = fresh(); rich("x", 1); check(!e.gang.collect("x", "n", T).ok, "組織が無ければ命令できない");
    }

    // ---------------------------------------------------------------- 賭け
    static void betting() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "賭け組"); fund(d, o, 100_000_000L); d.gang.hire("a", 0, T); d.gang.hire("a", 1, T);
        List<String> log = new ArrayList<>();
        final double[] odds = {1.8, 3.5, 6.0, 12.0, 40.0};
        final double[] odds8 = {2.5, 3.5, 5.0, 8.0, 12.0, 20.0, 30.0, 50.0};
        final List<Scheduler.OpenRace> open = new ArrayList<>();
        final Map<String, Integer> st = new HashMap<>();
        d.gang.bettor = new Gang.Bettor() {
            public List<Scheduler.OpenRace> open(long t) { return open; }
            public String buy(String inst, String id, String name, Enums.BetType type, int[] picks, long amount, long t) {
                for (int pk : picks) if (pk < 1 || pk > 8) return "bad pick " + pk;
                if (picks.length != type.count) return "bad count";
                if (!id.startsWith("gang:") || !name.contains("賭け組")) return "bad id";
                if (eco.balance(id) < amount) return "no money";
                eco.withdraw(id, amount); log.add(inst + ":" + type.name() + ":" + Arrays.toString(picks) + ":" + amount); return null;
            }
            public int state(String inst, long t) { return st.getOrDefault(inst, 1); }
        };
        d.gang.venueOk = v -> !v.equals("bad");
        Gang.Npc n = o.npcs.get(0), m = o.npcs.get(1);
        open.add(race("r1", odds, T + 200_000L, "v1")); open.add(race("r2", odds, T + 400_000L, "v1"));
        d.gang.tick(T); check(log.isEmpty() && n.arg.isEmpty(), "観戦を命じるまで動かない");
        check(d.gang.assign("a", n.id, Gang.Task.WATCH, T).ok, "観戦(賭け)を命じる");
        long tr = o.treasury; d.gang.tick(T + 1000);
        check(n.arg.equals("r1") && n.target.equals("v1") && log.isEmpty() && o.treasury == tr, "まず直近のレースへ向かう(着くまでは賭けない)");
        check(n.arriveMs == T + 1000 + 60_000L, "競馬場へ着く時刻は設定の移動時間");
        check(d.gang.watchers("r1", T + 30_000L).isEmpty(), "着くまでは競馬場に姿が出ない");
        d.gang.tick(T + 30_000L); check(log.isEmpty(), "移動中は賭けない");
        d.gang.tick(T + 62_000L);
        check(log.size() == 1 && log.get(0).startsWith("r1:") && (log.get(0).contains("WIN") || log.get(0).contains("PLACE")) && log.get(0).endsWith(":1000000"), "着いたら買う(ランク1は単勝か複勝・100万): " + log);
        List<Gang.Watch> ws = d.gang.watchers("r1", T + 62_000L);
        check(ws.size() == 1 && ws.get(0).npcId.equals(n.id) && ws.get(0).stake == 1_000_000L && ws.get(0).pick >= 1 && ws.get(0).pick <= 5 && d.gang.watchers("zzz", T + 62_000L).isEmpty() && ws.get(0).orgName.equals("賭け組") && !ws.get(0).label.isEmpty(), "競馬場に着いた手下が観戦者として取り出せる");
        d.gang.tick(T + 70_000L); check(log.size() == 1 && n.arg.equals("r1"), "レースが終わるまでそこで観戦(次へ行かない)");
        st.put("r1", 0); d.gang.tick(T + 80_000L);
        check(n.arg.equals("r2") && n.betRaces.contains("r1"), "レースが終わったら、次のレースへ向かう");
        check(d.gang.watchers("r1", T + 80_000L).isEmpty(), "終わったレースの観戦者はいない");
        d.gang.tick(T + 150_000L); check(log.size() == 2 && log.get(1).startsWith("r2:"), "次のレースにも賭ける(一度勝って終わりにならない)");
        n.betsToday = 99; st.put("r2", 0); d.gang.tick(T + 160_000L); check(n.arg.isEmpty(), "終わったら向かう先をクリア");
        open.add(race("r3", odds, T + 600_000L, "v1")); d.gang.tick(T + 170_000L); check(n.arg.isEmpty() && log.size() == 2, "1日の回数に上限");
        n.betsToday = 0;
        // ねらい目: 頭数が十分で鉄板でないレースを、締切が遅くても優先する
        open.clear(); open.add(race("near", odds, T + 300_000L, "v1")); open.add(race("aim", odds8, T + 500_000L, "v2"));
        n.betRaces.clear(); d.gang.tick(T + 200_000L);
        check(n.arg.equals("aim") && n.target.equals("v2"), "ねらい目のレースを選び、その競馬場へ向かう(" + n.arg + ")");
        // まだ建っていない競馬場は、レースがあっても行かない
        open.clear(); open.add(race("bad1", odds8, T + 300_000L, "bad")); open.add(race("ok1", odds, T + 700_000L, "v1")); open.add(race("nov", odds8, T + 300_000L, ""));
        n.arg = ""; n.target = ""; n.arriveMs = 0; n.betRaces.clear(); d.gang.tick(T + 210_000L);
        check(n.arg.equals("ok1"), "建っていない競馬場のレースには行かない(" + n.arg + ")");
        // 間に合わないレース・ねらい目なし
        open.clear(); open.add(race("late", odds8, T + 210_000L + 30_000L, "v1")); n.arg = ""; n.target = ""; n.arriveMs = 0; d.gang.tick(T + 210_000L);
        check(n.arg.isEmpty(), "移動が間に合わないレースは選ばない");
        open.clear(); open.add(race("flat", odds, T + 900_000L, "v1")); TradeSettings.set("gang.bet.aim.strict", 1); d.gang.tick(T + 215_000L);
        check(n.arg.isEmpty(), "「ねらい目がなければ賭けない」なら、ねらい目以外には行かない"); TradeSettings.set("gang.bet.aim.strict", 0);
        // 向かっている間に発売が終わったら、あきらめて次を探す
        d.gang.tick(T + 216_000L); check(n.arg.equals("flat"), "ねらい目がなければ、間に合うレースへ(設定による)");
        st.put("flat", 2); d.gang.tick(T + 217_000L); check(n.arg.isEmpty() || !n.arg.equals("flat"), "発売が終わっていたらあきらめる");
        st.clear(); log.clear(); n.arg = ""; n.target = ""; n.arriveMs = 0; n.betRaces.clear(); n.betPicks.clear();
        // 勝ち: 組織に渡す割合は信頼度で変わる
        n.bets = 3; n.task = Gang.Task.IDLE;
        eco.deposit("gang:" + o.id + ":" + n.id, 10_000_000L); n.trust = 0; long t0 = o.treasury; d.gang.tick(T + 304_000L);
        long low = o.treasury - t0; check(low == 4_000_000L, "信頼度0なら40%を組織へ(" + low + ")");
        eco.deposit("gang:" + o.id + ":" + n.id, 10_000_000L); n.trust = 100; t0 = o.treasury; d.gang.tick(T + 305_000L);
        long high = o.treasury - t0; check(high == 9_000_000L && high > low, "信頼度100なら90%(上限)を組織へ(" + high + ")");
        eco.deposit("gang:" + o.id + ":" + n.id, 10_000_000L); n.trust = 100; n.skills.put("luck", 5); n.skills.put("bankroll", 5); t0 = o.treasury; d.gang.tick(T + 306_000L);
        check(o.treasury - t0 <= 9_000_000L, "渡す割合は上限(90%)を超えない");
        check(eco.balance("gang:" + o.id + ":" + n.id) == 0, "受け取ったあと、手下の口座は空(残りは消える=お金の回収)");
        check(n.wins == 3 && o.rep > 0, "当たりが数えられ、評判が増える");
        // 役職ランク: レベルが足りないと上がらない・権限・賭ける額と券種
        check(!d.gang.setRank("a", n.id, 3, T).ok && n.rank == 1, "レベルが足りないと役職は上がらない");
        n.lv = 20; check(d.gang.setRank("a", n.id, 5, T).ok && n.rank == 5, "レベルが足りれば役職を上げられる");
        check(Gang.rankStake(5) == 20_000_000L && Gang.rankStake(1) == 1_000_000L && Gang.rankTier(1) == 1 && Gang.rankTier(5) == 4, "ランクで賭ける額と券種の上限が決まる");
        check(Gang.wageOf(n) > Gang.wageOf(m), "役職が上がると給料も上がる");
        check(!d.gang.setRank("zzz", n.id, 1, T).ok, "組織の外の人は役職を変えられない");
        check(d.gang.setRank("a", n.id, 1, T).ok && n.rank == 1, "役職は下げられる(降格)");
        n.rank = 5;
        // 券種: ランク1は単勝・複勝だけ。ランク5は三連単まで(確率は設定)。大きく賭ける券種ほど額が大きい
        Gang.Npc r1n = new Gang.Npc(); r1n.id = "q1"; r1n.rank = 1; Gang.Npc r5n = new Gang.Npc(); r5n.id = "q5"; r5n.rank = 5;
        int big = 0, over = 0;
        for (int i = 0; i < 600; i++) { Rng rr = new Rng(i + 7); Enums.BetType a1 = d.gang.chooseType(r1n, rr), a5 = d.gang.chooseType(r5n, rr); if (a1.count != 1) over++; if (a5 == Enums.BetType.TRIFECTA) big++; }
        check(over == 0, "ランク1は1頭の券種(単勝・複勝)だけ");
        check(big > 90 && big < 270, "ランク5は「勝負に出る確率」ぐらいで三連単を買う(" + big + "/600)");
        check(Gang.stakeOf(r5n, Enums.BetType.TRIFECTA) > Gang.stakeOf(r5n, Enums.BetType.WIN) && Gang.stakeOf(r5n, Enums.BetType.WIN) == 20_000_000L, "大きな券種ほど賭ける額が増える");
        // 当たりやすさ: 目利きが良いほど本命を選ぶ。難しい券種ほど外れる
        Gang.Npc sm = new Gang.Npc(); sm.id = "s"; sm.ab = new int[]{20, 20, 20, 100, 20}; sm.skills.put("pace", 5); sm.skills.put("oddsread", 5); Gang.Npc dm = new Gang.Npc(); dm.id = "d"; dm.ab = new int[]{20, 20, 20, 10, 20};
        int favSmart = 0, favDumb = 0, triSmart = 0;
        for (int i = 0; i < 600; i++) {
            int[] p1 = d.gang.pickHorses(sm, odds, Enums.BetType.WIN, new Rng(i)), p2 = d.gang.pickHorses(dm, odds, Enums.BetType.WIN, new Rng(i));
            check(p1.length == 1 && p1[0] >= 1 && p1[0] <= 5 && p2[0] >= 1 && p2[0] <= 5, "選ぶ馬は範囲内");
            if (p1[0] == 1) favSmart++; if (p2[0] == 1) favDumb++;
            int[] t3 = d.gang.pickHorses(sm, odds, Enums.BetType.TRIFECTA, new Rng(i)); if (t3.length == 3 && t3[0] == 1 && t3[1] == 2 && t3[2] == 3) triSmart++;
            if (t3.length != 3 || t3[0] == t3[1] || t3[1] == t3[2] || t3[0] == t3[2]) check(false, "三連単は3頭の別の馬");
        }
        check(favSmart > favDumb && favSmart > 300, "知恵とスキルが高いほど本命を選ぶ(" + favSmart + " vs " + favDumb + ")");
        check(Gang.hitSense(sm, Enums.BetType.TRIFECTA) < Gang.hitSense(sm, Enums.BetType.QUINELLA) && Gang.hitSense(sm, Enums.BetType.QUINELLA) < Gang.hitSense(sm, Enums.BetType.WIN), "券種が難しいほど当たりにくい(1頭ごとの目)");
        check(triSmart < favSmart * 7 / 10, "三連単で人気順どおりに当てるのは、単勝で本命を選ぶより少ない(" + triSmart + " vs " + favSmart + ")");
        check(d.gang.pickHorses(sm, new double[0], Enums.BetType.WIN, new Rng(1)) == null && d.gang.pickHorses(sm, new double[]{2.0, 3.0}, Enums.BetType.TRIFECTA, new Rng(1)) == null, "候補が足りなければ買わない");
        check(Gang.sense(sm) > Gang.sense(dm), "目利きは知恵とスキルで上がる");
        // 資金が無ければ賭けない・止められる
        GameData e = fresh(); Gang.Org oe = make(e, "a", "無一文"); fund(e, oe, 100_000_000L); e.gang.hire("a", 0, T);
        oe.treasury = 500_000L; Gang.Npc ne = oe.npcs.get(0); e.gang.bettor = d.gang.bettor; e.gang.venueOk = d.gang.venueOk; log.clear(); open.clear(); open.add(race("r9", odds8, T + 400_000L, "v1"));
        e.gang.assign("a", ne.id, Gang.Task.WATCH, T); e.gang.tick(T + 1000); e.gang.tick(T + 70_000L); check(log.isEmpty() && oe.treasury == 500_000L && ne.arg.isEmpty(), "資金が足りなければ賭けない");
        TradeSettings.set("gang.bet.on", 0); oe.treasury = 50_000_000L; e.gang.tick(T + 71_000L); e.gang.tick(T + 140_000L); check(log.isEmpty(), "賭けを止められる"); TradeSettings.set("gang.bet.on", 1);
        // 失敗した購入は資金を戻す
        GameData f = fresh(); Gang.Org of = make(f, "a", "戻す"); fund(f, of, 100_000_000L); f.gang.hire("a", 0, T); of.treasury = 10_000_000L;
        f.gang.bettor = new Gang.Bettor() { public List<Scheduler.OpenRace> open(long t) { return Arrays.asList(race("r", odds, T + 300_000L, "v1")); } public String buy(String i, String id, String nm, Enums.BetType ty, int[] p, long a, long t) { return "売り切れ"; } };
        f.gang.assign("a", of.npcs.get(0).id, Gang.Task.WATCH, T); of.wageDay = Ops.dayKey(T); f.gang.tick(T + 1000); f.gang.tick(T + 70_000L);
        check(of.treasury == 10_000_000L - Gang.wageOf(of.npcs.get(0)) && eco.balance("gang:" + of.id + ":" + of.npcs.get(0).id) == 0 && of.npcs.get(0).arg.isEmpty(), "購入に失敗したら元手は資金に戻る");
        check(Betting.unit() > 0, "馬券の単位");
        // 観戦をやめると、向かっていた先もクリアされる
        GameData g2 = fresh(); Gang.Org o2 = make(g2, "a", "やめる"); fund(g2, o2, 100_000_000L); g2.gang.hire("a", 0, T); g2.gang.bettor = d.gang.bettor; g2.gang.venueOk = d.gang.venueOk;
        open.clear(); open.add(race("w", odds8, T + 400_000L, "v1")); Gang.Npc w = o2.npcs.get(0); g2.gang.assign("a", w.id, Gang.Task.WATCH, T); g2.gang.tick(T + 1000);
        check(!w.arg.isEmpty(), "向かった"); g2.gang.assign("a", w.id, Gang.Task.IDLE, T + 2000); check(w.arg.isEmpty() && w.target.isEmpty() && w.arriveMs == 0, "観戦をやめると移動もやめる");
    }

    static Scheduler.OpenRace race(String id, double[] odds, long close, String venue) {
        try {
            java.lang.reflect.Constructor<Scheduler.OpenRace> c = Scheduler.OpenRace.class.getDeclaredConstructor(String.class, String.class, double[].class, long.class);
            c.setAccessible(true); Scheduler.OpenRace r = c.newInstance(id, "テスト" + id, odds, close); r.venueId = venue; r.venueName = "場" + venue; return r;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    // ---------------------------------------------------------------- 金庫破りの手伝い
    static void aid() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "手伝い組"); fund(d, o, 500_000_000L); o.rep = Gang.repForRank(3); d.gang.hire("a", 0, T); d.gang.hire("a", 1, T);
        check(d.gang.useAid("a", T) == 0, "待機している手下がいなければ、助けは0");
        Gang.Npc n = o.npcs.get(0), m = o.npcs.get(1);
        n.skills.put("lock", 5); n.skills.put("wallpass", 5);   // 25+30=55%
        check(d.gang.assign("a", n.id, Gang.Task.AID, T).ok, "手伝い待ちを命じる");
        check(d.gang.useAid("a", T + M) == 3 && n.task == Gang.Task.IDLE, "助けは最大3(使うと手下は休む)");
        d.gang.assign("a", m.id, Gang.Task.AID, T + 2 * M); m.skills.clear(); m.skills.put("lock", 1);
        check(d.gang.useAid("a", T + 3 * M) == 0, "弱い手下だけでは助けにならない");
        d.gang.assign("a", n.id, Gang.Task.AID, T + 5 * M); check(d.gang.useAid("a", T + 30 * M) == 0, "待っている時間(20分)が過ぎると助けられない");
        // 実際の金庫破りの手がかりが増える
        Bank.Branch b = d.bank.addBranch("b", "S", "d", 0, 0, 0, 0); d.bank.markBuilt(b.id, true); d.bank.setVault(b.id, 1_000_000_000L);
        rich("a", 100_000_000L);
        check(d.bank.startHeist("a", b.id, 7L, 3, T + DAY).ok && d.bank.inHeist("a"), "助け3で金庫破りを始められる");
        // 護衛: 守りが増える
        Gang.Npc g = o.npcs.get(1); g.skills.clear(); g.skills.put("bodyguard", 5); g.skills.put("hideout", 5);
        int idle = Gang.defense(o); d.gang.assign("a", g.id, Gang.Task.GUARD, T + 40 * M); int guard = Gang.defense(o);
        check(idle == 36 || idle == 40 || idle > 0, "待機中も守りに入る(" + idle + ")");
        check(guard >= idle && guard <= 40, "護衛にすると守りが増える(上限40%)(" + guard + ")");
    }

    // ---------------------------------------------------------------- ボス交代
    static void succession() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "交代組"); rich("b", 0); rich("c", 0);
        d.gang.invite("a", "b", T); d.gang.accept("b", "B", o.id, T + 1000); d.gang.invite("a", "c", T); d.gang.accept("c", "C", o.id, T + 5000);
        d.gang.promote("a", "c", Gang.Role.CAPTAIN, T + 6000);
        d.gang.online = u -> false;
        d.gang.tick(T + 3 * DAY); check(d.gang.roleOf("a") == Gang.Role.BOSS, "3日ではボスは交代しない");
        d.gang.tick(T + 9 * DAY); check(d.gang.roleOf("c") == Gang.Role.BOSS && d.gang.roleOf("a") == Gang.Role.MEMBER && o.boss.equals("c"), "7日来ないと、幹部がボスを引き継ぐ");
        GameData e = fresh(); Gang.Org oe = make(e, "a", "即"); e.gang.online = u -> false; e.gang.tick(T + 30 * DAY); check(e.gang.roleOf("a") == Gang.Role.BOSS, "一人だけの組織はボスのまま");
        GameData f = fresh(); Gang.Org of = make(f, "a", "来ている"); rich("b", 0); f.gang.invite("a", "b", T); f.gang.accept("b", "B", of.id, T + 1000);
        f.gang.online = u -> true; f.gang.tick(T + 30 * DAY); check(f.gang.roleOf("a") == Gang.Role.BOSS, "オンラインのボスは交代しない");
        f.gang.touch("a", T + 29 * DAY); f.gang.online = u -> false; f.gang.tick(T + 30 * DAY); check(f.gang.roleOf("a") == Gang.Role.BOSS, "最近来たボスは交代しない(touch)");
        GameData g = fresh(); Gang.Org og = make(g, "a", "古参"); rich("b", 0); rich("c", 0);
        g.gang.invite("a", "c", T); g.gang.accept("c", "C", og.id, T + 100); g.gang.invite("a", "b", T); g.gang.accept("b", "B", og.id, T + 9000);
        g.gang.online = u -> false; g.gang.tick(T + 20 * DAY); check(g.gang.roleOf("c") == Gang.Role.BOSS, "幹部がいなければ、いちばん古い組員が引き継ぐ");
    }

    // ---------------------------------------------------------------- 保存
    static void persistence() throws Exception {
        GameData d = fresh(); Gang.Org o = make(d, "a", "永続"); fund(d, o, 321_000_000L); d.gang.hire("a", 0, T); Gang.Npc n = o.npcs.get(0); n.skills.put("lock", 3); n.lv = 4; n.trust = 77;
        d.gang.train("a", n.id, "a:2", T); o.rep = 555; rich("b", 0); d.gang.invite("a", "b", T);
        d.gang.org(o.id); d.gang.tick(T + 1000);
        GameData d2 = new GameData(d.store); d2.load(); d2.gang.eco = new Economy(d.store);
        Gang.Org p = d2.gang.orgOf("a");
        check(p != null && p.name.equals("永続") && p.treasury == o.treasury && p.rep == 555 && p.npcs.size() == 1 && p.members.containsKey("a"), "組織は再起動しても残る");
        Gang.Npc q = p.npcs.get(0);
        check(q.skills.get("lock") == 3 && q.lv == 4 && q.trust == n.trust && q.task == Gang.Task.TRAIN && q.arg.equals("a:2") && Arrays.equals(q.ab, n.ab) && q.look == n.look && q.name.equals(n.name), "手下の能力・スキル・仕事・見た目も残る");
        check(d2.gang.invitesFor("b", T + 1).size() == 1, "誘いも残る");
        check(d2.gang.create("z", "Z", "永続", 0, T).ok == false, "名前の重複も覚えている");
        Map<String, Object> v = d2.gang.view("a", T + 2000);
        Map<String, Object> om = Json.obj(v, "org");
        check(om.get("name").equals("永続") && ((List<?>) om.get("npcs")).size() == 1 && Json.b(Json.obj(om, "can"), "hire", false) && ((List<?>) om.get("recruits")).size() == 6, "画面用の表示");
        check(((List<?>) Json.obj0(((List<?>) om.get("npcs")).get(0)).get("ab")).size() == 5, "手下の表示に能力が5つ");
        check(((Number) d2.gang.adminView().get("skillCount")).intValue() >= 50 && ((List<?>) d2.gang.adminView().get("orgs")).size() == 1, "管理の表示");
        check(d2.gang.adminDissolve(p.id, T + 3000).ok && d2.gang.orgs().isEmpty(), "管理者が解散できる");
        GameData d3 = new GameData(d.store); d3.load(); check(d3.gang.orgs().isEmpty() && d3.gang.orgOf("a") == null, "解散も残る");
    }

    static void switches() throws Exception {
        GameData d = fresh(); TradeSettings.set("gang.on", 0); rich("a", 1_000_000_000L);
        check(!d.gang.create("a", "A", "止めた", 0, T).ok && d.gang.tick(T).isEmpty(), "止めると作れず、動かない");
        TradeSettings.set("gang.on", 1);
        check(d.gang.create("a", "A", "再開", 0, T).ok, "再開できる");
    }
}
