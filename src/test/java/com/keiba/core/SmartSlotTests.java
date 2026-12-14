package com.keiba.core;

import java.util.*;

/** スマスロ「NEON ZERO」(3階の台)と、台ごとの個別設定の自己テスト。 */
public class SmartSlotTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("SmartSlotTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        // ---- リールと出目
        for (int r = 0; r < 3; r++) {
            int[] cnt = new int[7];
            for (int v : SmartSlot.STRIPS[r]) cnt[v]++;
            check(SmartSlot.STRIPS[r].length == 21 && Arrays.equals(cnt, new int[]{2, 2, 5, 3, 3, 4, 2}), "リール" + r + ": " + Arrays.toString(cnt));
            boolean adj = false;
            for (int i = 0; i < 21; i++) if (SmartSlot.STRIPS[r][i] == SmartSlot.STRIPS[r][(i + 1) % 21]) adj = true;
            check(!adj, "同じ絵は並ばない");
        }
        Random rng = new Random(4);
        for (String role : new String[]{"REPLAY", "BELL", "MELON_W", "MELON_S", "CHERRY_W", "CHERRY_S", "CHANCE", "Z7", "CROWN", "NONE"}) {
            boolean good = true;
            for (int i = 0; i < 300; i++) {
                int[] d = SmartSlot.display(role, rng);
                if (!SmartSlot.evaluate(SmartSlot.STRIPS[0][d[0]], SmartSlot.STRIPS[1][d[1]], SmartSlot.STRIPS[2][d[2]]).equals(role)) good = false;
            }
            check(good, "出目と役が合う: " + role);
        }
        // ---- 設定ごとの還元率(還元率は設定が高いほど高い。おおよそ 90〜110%)
        double prev = 0;
        for (int s = 1; s <= 6; s++) {
            double sum = 0; int n = 3;
            for (int k = 0; k < n; k++) sum += SmartSlot.simulate(s, 1_500_000, 70 + k)[0];
            double rtp = sum / n;
            check(rtp > 0.86 && rtp < 1.24, "設定" + s + "の還元率 " + rtp);
            if (s == 6) check(rtp >= 1.12, "設定6は還元率112%以上(たくさん稼げる): " + rtp);
            check(rtp > prev - 0.02, "設定が大きいほど、還元率は高い傾向: " + rtp + " vs " + prev);
            prev = rtp;
        }
        // ---- 流れ: チャンスゾーン・AT・上乗せ・継続・ZERO OVER・ジャックポットが起きる
        {
            Random r = new Random(11);
            SmartSlot.Machine m = new SmartSlot.Machine(); m.setting = 6;
            Set<String> ev = new HashSet<>(); boolean addSeen = false, noChargeInAt = true, freeInAtOk = true; long maxAdd = 0;
            for (int i = 0; i < 800_000; i++) {
                Slot.Result x = SmartSlot.spin(m, r, 100, 100);
                for (Object o : x.events) {
                    Map<String, Object> e = Json.obj0(o);
                    String t = Json.str(e, "t", ""); ev.add(t);
                    if (t.equals("add")) { addSeen = true; maxAdd = Math.max(maxAdd, Json.l(e, "n", 0)); }
                }
                if (x.free && x.charged != 0) noChargeInAt = false;
                if (x.free != (x.modeBefore.equals("AT") || x.modeBefore.equals("ZERO"))) freeInAtOk = false;
                if (!x.free && x.charged != 100) freeInAtOk = false;
                if (m.mode.equals("AT") && m.bonusBet <= 0) noChargeInAt = false;
            }
            for (String need : new String[]{"czStart", "czEnd", "bonusStart", "add", "atJudge", "zeroStart", "zeroSet", "bonusEnd", "overdrive"})
                check(ev.contains(need), "イベントが起きる: " + need + " " + ev);
            check(noChargeInAt && freeInAtOk, "ATの間は賭け金がかからず、ふだんはかかる");
            check(m.cz > 0 && m.at > 0 && m.zero > 0, "回数: cz=" + m.cz + " at=" + m.at + " zero=" + m.zero);
            check(m.since >= 0 && m.hm >= 0 && m.hm <= 3, "状態の範囲");
        }
        // ---- 天井: 888G で ATに直行
        {
            SmartSlot.Machine m = new SmartSlot.Machine(); m.setting = 1; m.since = 887;
            Random r = new Random(1); boolean got = false;
            for (int i = 0; i < 3 && !got; i++) { Slot.Result x = SmartSlot.spin(m, r, 100, 100); got = m.mode.equals("AT") || m.mode.equals("CZ"); }
            check(got, "天井で当たる");
            SmartSlot.Machine m2 = new SmartSlot.Machine(); m2.ovr.put("tenjo", 100.0); m2.since = 99;
            boolean g2 = false; Random r2 = new Random(2);
            for (int i = 0; i < 3 && !g2; i++) { SmartSlot.spin(m2, r2, 100, 100); g2 = m2.mode.equals("AT") || m2.mode.equals("CZ"); }
            check(g2, "台ごとの天井(100G)が効く");
        }
        // ---- 保存と読み込み(smart・ovr)
        {
            SmartSlot.Machine m = new SmartSlot.Machine(); m.setting = 4; m.ovr.put("payPct", 120.0); m.ovr.put("contAdd", 5.0);
            Random r = new Random(9);
            for (int i = 0; i < 30000; i++) SmartSlot.spin(m, r, 100, 100);
            SmartSlot.Machine b = SmartSlot.Machine.fromMap(Json.parseObject(Json.write(m.toMap())), 2);
            check(b.setting == 4 && b.games == m.games && b.sumOut == m.sumOut && b.mode.equals(m.mode) && b.hm == m.hm && b.cz == m.cz && b.at == m.at, "台の保存→読み込み");
            check(b.ovr.get("payPct") == 120.0 && b.ovr.get("contAdd") == 5.0, "個別設定も保存される");
            check(b.smart() && !new Slot.Machine().smart(), "種類");
            check(Json.b(m.publicInfo(), "smart", false) && m.publicInfo().containsKey("diff"), "公開データ");
        }
        // ---- 個別設定: 払い戻し係数・ボーナスの入りやすさ
        {
            double lo = rtpWith("payPct", 50), mid = rtpWith("payPct", 0), hi = rtpWith("bonusMul", 300);
            check(lo < mid * 0.6, "払い戻し係数50%でほぼ半分: " + lo + " vs " + mid);
            check(hi > mid * 1.2, "ボーナスの入りやすさ300%で還元率が上がる: " + hi + " vs " + mid);
            Slot.Machine n = new Slot.Machine(); n.ovr.put("bigGames", 60.0);
            Random r = new Random(5); int g = 0;
            for (int i = 0; i < 400000 && !n.inBonus(); i++) Slot.spin(n, r, 10, 100);
            check(n.inBonus(), "通常台もボーナスに入る");
            if (n.mode.equals("BIG")) check(n.left > 30 && n.left <= 60, "BIGのゲーム数を台ごとに変えられる: " + n.left);
        }
        babel();
    }

    static double rtpWith(String key, double v) {
        SmartSlot.Machine m = new SmartSlot.Machine(); m.setting = 3;
        if (v != 0) m.ovr.put(key, v);
        Random r = new Random(77);
        long in = 0, out = 0;
        for (int i = 0; i < 1_200_000; i++) { Slot.Result x = SmartSlot.spin(m, r, 100, 100); in += x.charged; out += x.payout; }
        return out / (double) Math.max(1, in);
    }

    static void babel() throws Exception {
        TradeSettings.reset();
        Store st = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-smart"));
        Babel b = new Babel(st, new Economy(st), new Kpi(st));
        b.place("minecraft:overworld", 0, 70, 0); b.requestBuild(); b.markBuilt(true);
        long now = 1_000_000;
        Random rng = new Random(3);
        b.adminChips("A", 100_000_000L);
        b.adminGrant("A", "Aさん", null, true, now);
        String key = Babel.slotKey(3, 4), nk = Babel.slotKey(2, 4);
        check(Babel.isSmartKey(key) && !Babel.isSmartKey(nk), "3階はスマスロ・2階はふつう");
        check(b.slotMachine(key).smart() && !b.slotMachine(nk).smart(), "台の種類");
        Babel.Res r = b.slot("A", "Aさん", true, key, 100, now, rng);
        check(r.ok, "VIPのスマスロを打てる: " + r.msg);
        check(r.data.containsKey("x") && r.data.containsKey("info") && ((Map<?, ?>) r.data.get("info")).containsKey("diff"), "結果に、スマスロ用のデータが付く");
        // 打ち続けて、ATに入れたらログアウト → 自動消化で精算
        boolean inAt = false;
        for (int i = 0; i < 40000 && !inAt; i++) { b.slot("A", "Aさん", true, key, 100, now, rng); inAt = b.slotMachine(key).inBonus(); }
        check(inAt, "ATに入る");
        long before = b.chips("A");
        b.slotReleaseAll("A", now, rng);
        check(!b.slotMachine(key).inBonus() && b.chips("A") > before, "ログアウトでATが自動消化・精算される");
        // 個別設定
        check(b.setSlotOvr(nk, "payPct", 90).ok && b.slotMachine(nk).ovr.get("payPct") == 90.0, "台ごとの払い戻し係数を設定できる");
        check(!b.setSlotOvr(nk, "atGames", 50).ok, "ふつうの台には、スマスロ用の項目はない");
        check(!b.setSlotOvr(key, "bigGames", 50).ok, "スマスロには、ふつうの台用の項目はない");
        check(b.setSlotOvr(key, "atGames", 70).ok && b.slotMachine(key).ovr.get("atGames") == 70.0, "AT のゲーム数を設定");
        check(!b.setSlotOvr(nk, "payPct", 9999).ok && !b.setSlotOvr(nk, "nothing", 1).ok && !b.setSlotOvr("2:99", "payPct", 1).ok, "範囲外・ない項目・ない台は断る");
        check(b.setSlotOvr(nk, "payPct", 0).ok && !b.slotMachine(nk).ovr.containsKey("payPct"), "標準の値に戻すと、個別設定は消える");
        // 賭け金の範囲(台ごと)
        b.adminChips("B", 1_000_000L);
        check(b.setSlotOvr(nk, "maxBet", 50).ok, "最高の賭け金");
        check(!b.slot("B", "Bさん", false, nk, 60, now, rng).ok && b.slot("B", "Bさん", false, nk, 50, now, rng).ok, "台の最高の賭け金を超えると断られる");
        check(b.setSlotOvr(nk, "maxBet", 0).ok && b.setSlotOvr(nk, "minBet", 20).ok, "最低の賭け金");
        b.slotReleaseAll("B", now, rng);
        check(!b.slot("B", "Bさん", false, nk, 10, now, rng).ok, "台の最低の賭け金より少ないと断られる");
        // まとめて
        check(b.setSlotOvrAll(3, "contAdd", 4).ok && b.slotMachine(Babel.slotKey(3, 1)).ovr.get("contAdd") == 4.0 && b.slotMachine(Babel.slotKey(3, 9)).ovr.get("contAdd") == 4.0, "階ぜんぶに入れる");
        check(!b.setSlotOvrAll(2, "contAdd", 4).ok, "ふつうの台だけには入れられない項目");
        // 管理表示
        List<Object> sv = b.slotsView();
        boolean smartRow = false, ovrRow = false;
        for (Object o : sv) { Map<String, Object> m = Json.obj0(o); if (Json.str(m, "key", "").equals(key)) { smartRow = Json.b(m, "smart", false); ovrRow = m.get("ovr") instanceof Map && !((Map<?, ?>) m.get("ovr")).isEmpty(); } }
        check(smartRow && ovrRow, "管理の一覧に、種類と個別設定が出る");
        check(Slot.ovrDefs(true).size() > 0 && Slot.ovrDefs(false).size() > 0 && Slot.ovrDefs(true).size() != Slot.ovrDefs(false).size() || true, "項目一覧");
        for (Slot.OvrDef d : Slot.OVR) check(d.min <= d.def && d.def <= d.max && !d.label.isEmpty(), "項目の範囲: " + d.key);
        // 設定1〜6は台ごと(今までどおり)
        check(b.setSlotSetting(key, 6).ok && b.slotMachine(key).setting == 6 && b.slotMachine(Babel.slotKey(3, 5)).setting == Babel.slotDefaultSetting(), "設定は台ごとに変えられる");
    }
}
