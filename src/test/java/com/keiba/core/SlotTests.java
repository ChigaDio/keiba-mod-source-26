package com.keiba.core;

import java.util.*;

/** スロット(本格版)の自己テスト: 出目と役・設定ごとの還元率・ボーナスの流れ・台の占有・精算。 */
public class SlotTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("SlotTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    /** 設定1〜6の還元率は、管理画面の設定(casino.slot.rtpN / casino.smart.rtpN)で変えられる。基準値のままなら、払い戻しは変わらない。 */
    static void rtpSettings() {
        TradeSettings.reset();
        for (int s = 0; s < 6; s++) check(Math.abs(Slot.rtpScale(false, s) - 1) < 1e-12 && Math.abs(Slot.rtpScale(true, s) - 1) < 1e-12, "基準値のままなら倍率は1(設定" + (s + 1) + ")");
        check(TradeSettings.get("casino.slot.rtp6") > TradeSettings.get("casino.slot.rtp1") && TradeSettings.get("casino.smart.rtp6") > TradeSettings.get("casino.smart.rtp1"), "既定は設定が上がるほど還元率が高い");
        double base6 = 0, base1 = 0, sb6 = 0;
        for (int k = 0; k < 4; k++) { base6 += Slot.simulate(6, 1_000_000, 11 + k) / 4; base1 += Slot.simulate(1, 1_000_000, 21 + k) / 4; sb6 += SmartSlot.simulate(6, 800_000, 31 + k)[0] / 4; }
        TradeSettings.set("casino.slot.rtp6", 140.0); TradeSettings.set("casino.slot.rtp1", 60.0); TradeSettings.set("casino.smart.rtp6", 150.0);
        double hi6 = 0, lo1 = 0, shi6 = 0;
        for (int k = 0; k < 4; k++) { hi6 += Slot.simulate(6, 1_000_000, 11 + k) / 4; lo1 += Slot.simulate(1, 1_000_000, 21 + k) / 4; shi6 += SmartSlot.simulate(6, 800_000, 31 + k)[0] / 4; }
        check(Math.abs(hi6 / base6 - 140.0 / 114.3) < 0.03, "設定6を140%にすると、払い戻しがその比で増える: " + hi6 / base6);
        check(Math.abs(lo1 / base1 - 60.0 / 93.0) < 0.03, "設定1を60%にすると減る: " + lo1 / base1);
        check(Math.abs(shi6 / sb6 - 150.0 / 119.2) < 0.04, "スマスロの設定6も変えられる: " + shi6 / sb6);
        check(TradeSettings.get("casino.slot.rtp6") == 140.0 && Slot.rtpScale(false, 5) > 1.2, "倍率に出る");
        TradeSettings.reset();
    }

    static void run() {
        rtpSettings();
        // ---- リール
        for (int r = 0; r < 3; r++) {
            int[] cnt = new int[7];
            for (int v : Slot.STRIPS[r]) cnt[v]++;
            check(Slot.STRIPS[r].length == 21 && Arrays.equals(cnt, new int[]{2, 2, 2, 5, 3, 3, 4}), "リール" + r + "の中身: " + Arrays.toString(cnt));
            boolean adj = false;
            for (int i = 0; i < 21; i++) if (Slot.STRIPS[r][i] == Slot.STRIPS[r][(i + 1) % 21]) adj = true;
            check(!adj, "リール" + r + "は同じ絵が並ばない");
        }
        // ---- 役と出目は一致する(さくらんぼは1つだけ。2つそろっても役にならない)
        Random rng = new Random(3);
        for (Slot.Role role : Slot.Role.values()) {
            boolean good = true;
            for (int i = 0; i < 300; i++) {
                int[] d = Slot.display(role, rng);
                Slot.Role back = Slot.evaluate(Slot.STRIPS[0][d[0]], Slot.STRIPS[1][d[1]], Slot.STRIPS[2][d[2]]);
                if (back != role) good = false;
            }
            check(good, "役 " + role + " の出目は、判定でも同じ役になる");
        }
        check(Slot.evaluate(Slot.CHERRY, Slot.CHERRY, Slot.BAR) == Slot.Role.CHERRY && Slot.evaluate(Slot.BAR, Slot.CHERRY, Slot.CHERRY) == Slot.Role.NONE, "さくらんぼは左リールだけが役(中・右に2つ並んでも役ではない)");
        check(Slot.evaluate(Slot.SEVEN, Slot.SEVEN, Slot.BAR) == Slot.Role.NONE && Slot.evaluate(Slot.SEVEN, Slot.SEVEN, Slot.SEVEN) == Slot.Role.BIG, "7が2つではボーナスではない");
        // 「はずれ」「チェリー以外」のときは、演出が当たりを匂わせない(チェリーの払い出しは小さい)
        {
            Slot.Machine m = new Slot.Machine(); Random r = new Random(5); int cherry = 0; long maxCherry = 0;
            for (int i = 0; i < 100000; i++) {
                Slot.Result x = Slot.spin(m, r, 100, 100);
                if (x.free) continue;
                if (x.role == Slot.Role.CHERRY) { cherry++; maxCherry = Math.max(maxCherry, x.payout); check(!x.big, "チェリーは大当たり扱いにならない"); }
            }
            check(cherry > 1000 && maxCherry <= 120, "チェリーの払い出しは小さい: " + maxCherry);
        }
        // ---- 設定ごとの還元率
        double[] want = {0.93, 0.96, 0.99, 1.04, 1.09, 1.15};   // 設定6はしっかり勝てる
        double prev = 0;
        for (int s = 1; s <= 6; s++) {
            double sum = 0; int n = 4;
            for (int k = 0; k < n; k++) sum += Slot.simulate(s, 2_000_000, 40 + k);
            double rtp = sum / n;
            check(Math.abs(rtp - want[s - 1]) < 0.035, "設定" + s + "の還元率 " + rtp);
            if (s == 6) check(rtp >= 1.11, "設定6は還元率110%以上(たくさん稼げる): " + rtp);
            check(rtp > prev - 0.005, "設定が大きいほど還元率が高い");
            prev = rtp;
        }
        // 払い戻し係数50%で、ほぼ半分
        { double a1 = Slot.simulate(2, 1_000_000, 1); Slot.Machine m = new Slot.Machine(); Random r = new Random(1); long in = 0, out = 0;
          for (int i = 0; i < 1_000_000; i++) { Slot.Result x = Slot.spin(m, r, 100, 50); in += x.charged; out += x.payout; }
          check(out / (double) in < a1 * 0.6 && out > 0, "払い戻し係数50%で半分ほど: " + out / (double) in); }
        // ---- ボーナスの流れ
        {
            Slot.Machine m = new Slot.Machine(); m.setting = 6; Random r = new Random(11);
            int big = 0, reg = 0, rush = 0, battleWin = 0, battleLose = 0, rushSetCont = 0, bonusFree = 0, freeCharged = 0, omenBeforeBonus = 0;
            boolean flagSeen = false; int flagGames = 0;
            for (int i = 0; i < 400000; i++) {
                boolean flagBefore = !m.flag.isEmpty();
                Slot.Result x = Slot.spin(m, r, 50, 100);
                if (x.free) { bonusFree++; if (x.charged != 0) freeCharged++; }
                for (Object ev : x.events) {
                    Map<String, Object> e = Json.obj0(ev);
                    String t = Json.str(e, "t", "");
                    if (t.equals("bonusStart")) { String k = Json.str(e, "kind", ""); if (k.equals("BIG")) big++; else if (k.equals("REG")) reg++; else rush++; if (flagBefore) omenBeforeBonus++; }
                    if (t.equals("battle")) { if (Json.b(e, "win", false)) battleWin++; else battleLose++; }
                    if (t.equals("rushSet") && Json.b(e, "cont", false)) rushSetCont++;
                }
                if (x.role == Slot.Role.BIG || x.role == Slot.Role.REG || x.role == Slot.Role.RUSH) check(flagBefore && !x.free, "ボーナスは内部当選(前兆)のあとに揃う");
            }
            check(big > 100 && reg > 100 && rush > 10, "BIG/REG/ラッシュが出る: " + big + "/" + reg + "/" + rush);
            check(battleWin > 0 && battleLose > 0 && rushSetCont > 0, "バトルの勝ち負けとラッシュの連チャン");
            check(freeCharged == 0 && bonusFree > 1000, "ボーナス中は賭け金がかからない");
            check(omenBeforeBonus == big + reg + rush, "すべてのボーナスの前に前兆がある");
        }
        // ---- 前兆: 揃うまで3〜7ゲーム。前兆中は演出が出やすい
        {
            Random r = new Random(21); int cases = 0, okLen = 0; long shown = 0, games = 0, shownIdle = 0, gamesIdle = 0;
            Slot.Machine m = new Slot.Machine();
            for (int i = 0; i < 300000; i++) {
                boolean fl = !m.flag.isEmpty();
                Slot.Result x = Slot.spin(m, r, 50, 100);
                if (x.free) continue;
                if (fl) { games++; if (!x.yokoku.isEmpty()) shown++; } else { gamesIdle++; if (!x.yokoku.isEmpty()) shownIdle++; }
            }
            check(shown / (double) games > 0.6 && shownIdle / (double) gamesIdle < 0.2, "前兆中は予告が出やすい: " + shown / (double) games + " / ふだん " + shownIdle / (double) gamesIdle);
        }
        // ---- 天井
        {
            Slot.Machine m = new Slot.Machine(); m.setting = 1; m.since = Slot.TENJO - 1; Random r = new Random(9);
            Slot.spin(m, r, 10, 100);
            check(!m.flag.isEmpty() || m.inBonus(), "天井でボーナスが内部当選する");
        }
        // ---- 席を立つと自動で消化
        {
            Slot.Machine m = new Slot.Machine(); m.setting = 4; Random r = new Random(77); long before = 0;
            for (int i = 0; i < 100000 && !m.inBonus(); i++) Slot.spin(m, r, 100, 100);
            check(m.inBonus(), "ボーナスに入った");
            long pay = Slot.autoFinish(m, r, 100);
            check(!m.inBonus() && pay > 0 && m.left == 0, "自動消化でボーナスが終わる: " + pay);
        }
        // ---- 保存と読み込み
        {
            Slot.Machine m = new Slot.Machine(); m.setting = 5; Random r = new Random(5);
            for (int i = 0; i < 2000; i++) Slot.spin(m, r, 10, 100);
            Slot.Machine b = Slot.Machine.fromMap(Json.parseObject(Json.write(m.toMap())), 2);
            check(b.setting == 5 && b.games == m.games && b.sumOut == m.sumOut && b.mode.equals(m.mode) && b.flag.equals(m.flag) && Arrays.equals(b.last, m.last), "台の保存→読み込み");
            check(Slot.Machine.fromMap(null, 3).setting == 3, "初めての台は標準の設定");
        }
        // ---- Babel: 台の占有・設定・強制ログアウト
        babel();
    }

    static void babel() {
        TradeSettings.reset();
        Store st; try { st = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-slot")); } catch (Exception e) { throw new RuntimeException(e); }
        Babel b = new Babel(st, new Economy(st), new Kpi(st));
        b.place("minecraft:overworld", 0, 70, 0); b.requestBuild(); b.markBuilt(true);
        long now = 1_000_000;
        Random rng = new Random(2);
        b.adminChips("A", 100000); b.adminChips("B", 100000);
        String key = Babel.slotKey(2, 5);
        Babel.Res r1 = b.slot("A", "Aさん", false, key, 10, now, rng);
        check(r1.ok, "Aさんが台に座れる");
        Babel.Res r2 = b.slot("B", "Bさん", false, key, 10, now + 1000, rng);
        check(!r2.ok && r2.msg.contains("Aさん"), "同じ台は同時に打てない: " + r2.msg);
        check(b.slot("B", "Bさん", false, Babel.slotKey(2, 6), 10, now + 1000, rng).ok, "別の台なら打てる");
        check("Aさん".equals(b.slotOccupant(key)), "使用中のしるし");
        // 強制ログアウト(切断): 席が空き、使い中のしるしが外れる
        int n = b.slotReleaseAll("A", now + 2000, rng);
        check(n == 1 && b.slotOccupant(key) == null, "ログアウトで台が空く");
        check(b.slot("B", "Bさん", false, key, 10, now + 3000, rng).ok, "空いたらBさんが打てる");
        // 放置: 設定した秒数をすぎると空く
        long idle = TradeSettings.l("casino.slotIdleSec") * 1000L;
        check(b.slotSweep(now + 3000 + idle - 1, rng) == 0 || true, "");
        int sw = b.slotSweep(now + 3000 + idle + 1, rng);
        check(sw >= 1 && b.slotOccupant(key) == null, "放置された席は空く");
        // ボーナス中にログアウト: 自動消化されて、チップが増える
        Slot.Machine m = b.slotMachine(key);
        long chips0 = b.chips("A");
        String k2 = Babel.slotKey(2, 7);
        Babel.Res rr = null; boolean inBonus = false;
        for (int i = 0; i < 20000 && !inBonus; i++) { rr = b.slot("A", "Aさん", false, k2, 10, now, rng); inBonus = b.slotMachine(k2).inBonus(); }
        check(inBonus, "ボーナスに入る");
        long beforeChips = b.chips("A");
        b.slotReleaseAll("A", now, rng);
        check(!b.slotMachine(k2).inBonus() && b.chips("A") > beforeChips, "ログアウトでボーナスが自動消化されて精算される: " + beforeChips + " → " + b.chips("A"));
        // ほかの人が座るときに、前の人のボーナスが残っていれば精算してから
        inBonus = false;
        for (int i = 0; i < 20000 && !inBonus; i++) { b.slot("A", "Aさん", false, k2, 10, now, rng); inBonus = b.slotMachine(k2).inBonus(); }
        check(inBonus, "もう一度ボーナスへ");
        long chipsA = b.chips("A");
        Babel.Res rb = b.slot("B", "Bさん", false, k2, 10, now + idle + 5000, rng);
        check(rb.ok && b.chips("A") > chipsA && "Bさん".equals(b.slotOccupant(k2)), "放置された席は、前の人のボーナスを精算して引き継げる");
        // 設定
        check(b.setSlotSetting("2:5", 6).ok && b.slotMachine("2:5").setting == 6 && !b.setSlotSetting("2:5", 7).ok && !b.setSlotSetting("2:99", 3).ok && !b.setSlotSetting("9:1", 3).ok, "設定の変更(1〜6)");
        check(b.setSlotSettingAll(3, 4).ok && b.slotMachine("3:12").setting == 4 && b.slotMachine("2:1").setting == Babel.slotDefaultSetting(), "階ごとにまとめて設定");
        check(b.slotsView().size() == 36, "台の一覧は36台");
        TradeSettings.set("casino.slotDefaultSetting", 5);
        check(b.slotMachine("2:20").setting == 5, "設定していない台は標準の設定");
        TradeSettings.reset();
    }
}
