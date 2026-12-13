package com.keiba.core;

import java.util.*;

/**
 * 営業時間・設定の変更の適用。営業時間(開店・閉店・有効/無効)や馬の1歳の長さを変えると、世界時計の数え方が変わるので、
 * いまいる馬の年齢はそのまま保つ(生まれた日を付け替える)。レベルデザインの数値は、自動では変えない。
 */
public final class OpsTune {
    private OpsTune() {}

    /** 営業時間(時間)。開店=閉店なら24。 */
    public static double windowHours(int open, int close) {
        int w = Math.floorMod(close - open, 24);
        return w == 0 ? 24 : w;
    }

    /** 営業時間・年齢に関わる設定の「いまの値」の組(変わったか調べる用)。 */
    private static String ageSig() {
        return TradeSettings.l("ops.enabled") + "/" + TradeSettings.l("ops.openHour") + "/" + TradeSettings.l("ops.closeHour") + "/" + TradeSettings.l("ops.zoneOffsetMin") + "/" + Training.CFG.yearMs;
    }

    /** 全馬の年齢(年)を控える。死んだ馬は死んだ時点の年齢。 */
    private static Map<String, double[]> snapshotAges(GameData data, long now) {
        Map<String, double[]> m = new HashMap<>();
        long y = Training.CFG.yearMs;
        for (String id : new ArrayList<>(data.store.ids(Store.NS_HORSES))) {
            Horse h = data.horse(id);
            if (h == null) continue;
            long t = h.deceased && h.diedMs > 0 ? Math.min(now, h.diedMs) : now;
            m.put(id, new double[]{h.ageYears(now, y), t});
        }
        return m;
    }

    /** 控えた年齢になるよう、生まれた日を付け替える(営業時間や年の長さを変えたあと)。 */
    private static int restoreAges(GameData data, Map<String, double[]> ages) {
        long y = Training.CFG.yearMs;
        int n = 0;
        for (Map.Entry<String, double[]> e : ages.entrySet()) {
            Horse h = data.horse(e.getKey());
            if (h == null) continue;
            long t = (long) e.getValue()[1];
            long nb = Ops.rewind(t, Math.round(e.getValue()[0] * y));
            if (nb != h.birthMs) { h.birthMs = nb; data.saveHorse(h); n++; }
        }
        return n;
    }

    /** 営業時間の外にあるセールの時刻・開催枠の時刻を、営業時間の中へ寄せる。 */
    public static int fitSchedules(GameData data, TradeHub hub) {
        if (!Ops.active()) return 0;
        int fixed = 0, n = 0;
        if (hub != null) {
            for (SaleVenue v : new ArrayList<>(hub.sales.venues())) {
                List<Integer> out = new ArrayList<>(); boolean ch = false;
                for (int m : v.startMinutes) { int f = Ops.fitMinute(m, n); if (f != m) { n++; ch = true; } out.add(f); }
                if (ch) { v.startMinutes = out; hub.sales.saveVenue(v); fixed++; }
            }
        }
        for (EventSlot s : new ArrayList<>(data.slots.values())) {
            if (s.dayMask == 0) continue;   // 単発は、管理者が日時を決めたものなのでそのまま
            int f = Ops.fitMinute(s.minuteOfDay, 0);
            if (f != s.minuteOfDay) { s.minuteOfDay = f; data.saveSlot(s); fixed++; }
        }
        return fixed;
    }

    /** 設定を全部置き換える(プリセットの読み込み・初期化)。馬の年齢は保つ。 */
    public static Map<String, Object> replaceAll(GameData data, TradeHub hub, Map<String, Double> values, long now) {
        String before = ageSig();
        Map<String, double[]> ages = snapshotAges(data, now);
        TradeSettings.reset();
        if (Training.baseYearMs > 0) Training.CFG.yearMs = Training.baseYearMs;   // 年の長さを設定していないなら、設定ファイルの値にもどす
        for (Map.Entry<String, Double> e : values.entrySet()) TradeSettings.set(e.getKey(), e.getValue());
        Training.applySettings();
        int aged = before.equals(ageSig()) ? 0 : restoreAges(data, ages);
        TradeSettings.save(data.store);
        return Json.map("changed", (long) values.size(), "agesKept", (long) aged);
    }

    /**
     * 設定の変更をまとめて適用する。values=変える設定(キー→値)。fit=営業時間の外にある予定を中へ寄せる。
     * 営業時間・馬の年齢に関わる設定が変わるときは、いまいる馬の年齢を保つ。
     */
    public static Map<String, Object> apply(GameData data, TradeHub hub, Map<String, Double> values, boolean fit, long now) {
        String before = ageSig();
        Map<String, double[]> ages = snapshotAges(data, now);
        int changed = 0;
        for (Map.Entry<String, Double> e : values.entrySet()) if (TradeSettings.def(e.getKey()) != null && TradeSettings.set(e.getKey(), e.getValue())) changed++;
        Training.applySettings();
        int aged = 0;
        if (!before.equals(ageSig())) aged = restoreAges(data, ages);
        int fitted = fit ? fitSchedules(data, hub) : 0;
        TradeSettings.save(data.store);
        return Json.map("changed", (long) changed, "agesKept", (long) aged, "fitted", (long) fitted);
    }
}
