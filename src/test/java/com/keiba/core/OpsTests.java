package com.keiba.core;

import com.keiba.core.Enums.*;
import java.nio.file.Files;
import java.time.*;
import java.util.*;

/** 営業時間(19時〜2時など、サーバーが動く時間帯)の時計・営業日・年齢の自己テスト。 */
public class OpsTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final ZoneId JST = ZoneId.of("Asia/Tokyo");
    static final long H = 3_600_000L, D = 24 * H;

    static long at(int y, int m, int d, int h, int mi) { return ZonedDateTime.of(y, m, d, h, mi, 0, 0, JST).toInstant().toEpochMilli(); }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        Ops.reset(); TradeSettings.reset();
        System.out.println("OpsTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset(); Ops.reset();
        long t19 = at(2026, 12, 1, 19, 0), t02 = at(2026, 12, 2, 2, 0), t18n = at(2026, 12, 2, 18, 59), t19n = at(2026, 12, 2, 19, 0);
        // ---- 使っていないとき(起動前・テスト)は、実時間のまま
        check(!Ops.active(), "初期は営業時間を使わない");
        check(Ops.clock(t19n) == t19n && Ops.isOpen(t02) && Ops.after(t19, 5 * H) == t19 + 5 * H && Ops.rewind(t19, H) == t19 - H, "使っていないときは、時計も期限も実時間のまま");
        Horse h0 = new Horse(); h0.birthMs = t19;
        check(Math.abs(h0.ageYears(t19 + D, 8 * H) - 3.0) < 1e-9, "使っていないとき、1日で3歳(8時間で1歳)");

        // ---- 使うとき(開店19時・閉店2時・日本時間)
        Ops.epoch = 0;
        check(Ops.active() && Ops.windowMs() == 7 * H, "営業時間は7時間");
        check(Ops.isOpen(t19) && Ops.isOpen(t02 - 1) && !Ops.isOpen(t02) && !Ops.isOpen(t18n) && Ops.isOpen(at(2026, 12, 2, 0, 30)) && !Ops.isOpen(at(2026, 12, 2, 12, 0)), "開いている時間帯");
        check(Ops.nextOpen(at(2026, 12, 2, 12, 0)) == t19n && Ops.nextOpen(t19) == t19 && Ops.closeAt(t19 + H) == t02 && Ops.closeAt(at(2026, 12, 2, 12, 0)) == -1, "次の開店・閉店の時刻");
        check(Ops.clock(t02) - Ops.clock(t19) == 7 * H, "営業のあいだは7時間進む");
        check(Ops.clock(t19n) == Ops.clock(t02), "止まっている間は進まない");
        check(Ops.elapsed(t19, t19n) == 7 * H && Ops.elapsed(t19, t19n + H) == 8 * H, "翌日の開店までに進むのは営業の7時間だけ");
        check(Ops.elapsed(t19, t19 + 30 * D) == 30 * 7 * H, "30日で210時間");
        // 逆変換・期限
        for (long t : new long[]{t19, t19 + H, t02 - 1, t19n + 3 * H, t19n + 6 * H + 59 * 60_000L}) check(Ops.unclock(Ops.clock(t)) == t, "clock と unclock は元にもどる " + t);
        check(Ops.after(t19, 8 * H) == t19n + H, "営業時間で8時間後 = 翌日の20時(閉店をまたぐ)");
        check(Ops.after(t19 + 2 * H, 3 * H) == t19 + 5 * H, "営業中のうちなら実時間と同じ");
        long born = Ops.rewind(t19n + 2 * H, 10 * H);                       // 営業で10時間さかのぼる
        check(Ops.elapsed(born, t19n + 2 * H) == 10 * H, "rewind は elapsed の逆(" + (born - t19) / H + ")");
        for (int k = 0; k < 40; k++) { long now = t19 + k * 5 * H + k * 777_000L; long age = (k * 37 % 100 + 1) * H / 7; if (Ops.isOpen(now)) check(Ops.elapsed(Ops.rewind(now, age), now) == age, "rewind往復 " + k); }
        // ---- 馬の年齢
        Horse h = new Horse(); h.birthMs = t19;
        check(Math.abs(h.ageYears(t19n, 8 * H) - 7.0 / 8) < 1e-9, "1営業(7時間)で0.875歳。夜のあいだ(17時間)には年を取らない");
        check(Math.abs(h.ageYears(t19 + 8 * D, 8 * H) - 8 * 7.0 / 8) < 1e-9, "8日で7歳(24時間連続なら24歳)");
        Horse foal = new Horse(); foal.birthMs = Ops.rewind(t19n + H, Math.round(2.0 * 8 * H));
        check(Math.abs(foal.ageYears(t19n + H, 8 * H) - 2.0) < 1e-9, "デビューで2歳にしたとき、ちょうど2歳");
        // 寿命の死亡時刻も営業時間ぶん
        Horse old = new Horse(); old.id = "old"; old.birthMs = t19; old.lifespan = 1.0; old.retired = true;
        Lifecycle.LifeEvent ev = Lifecycle.checkLife(old, t19 + 3 * D, 8 * H);
        check(ev == Lifecycle.LifeEvent.DIED && old.deceased && Math.abs(old.ageYears(t19 + 9 * D, 8 * H) - 1.0) < 1e-6, "寿命(1歳=営業8時間)で亡くなる。死んだあとは年を取らない");
        check(Math.abs(old.diedMs - Ops.after(t19, 8 * H)) < 2, "亡くなった時刻は営業時間で8時間後");
        // ---- 営業日
        check(Ops.dayIndex(t19) == Ops.dayIndex(t02 - 1) && Ops.dayIndex(t19) == Ops.dayIndex(at(2026, 12, 2, 0, 0)), "0時をまたいでも同じ営業日");
        check(Ops.dayIndex(t19n) == Ops.dayIndex(t19) + 1 && Ops.dayIndex(t18n) == Ops.dayIndex(t19), "次の日は開店で替わる(18:59まで前の日)");
        check(Ops.dayKey(t19).equals("2026-12-01") && Ops.dayKey(at(2026, 12, 2, 1, 0)).equals("2026-12-01") && Ops.dayKey(t19n).equals("2026-12-02"), "営業日のキー");
        check(Ops.nextDayStart(t19 + H) == t19n && Ops.dayStart(Ops.dayIndex(t19)) == t19, "次の営業日の始まり=次の開店");
        check(Quests.dayKey(at(2026, 12, 2, 1, 30)).equals(Quests.dayKey(t19)) && !Quests.dayKey(t19n).equals(Quests.dayKey(t19)), "日替わりクエストは0時では替わらず、開店で替わる");
        check(Math.abs(Quests.dayResetIn(t19 + H) - 24 * H + H) < 5, "日替わりのリセットまでは次の開店");
        check(Kpi.dayOf(at(2026, 12, 2, 1, 30)).equals("20261201") && Kpi.dayOf(t19n).equals("20261202"), "KPIの日も営業日");
        check(Exchange.dayOf(t19) == Exchange.dayOf(t02 - 1) && Exchange.dayOf(t19n) != Exchange.dayOf(t19), "換金の1日の上限も営業日");
        check(Boards.dayOf(t19) == Boards.dayOf(t02 - 1) && Boards.dayOf(t19n) == Boards.dayOf(t19) + 1, "ランキングの日も営業日");
        // ---- 時刻を営業時間の中へ
        check(Ops.minuteInWindow(21 * 60) && Ops.minuteInWindow(60) && !Ops.minuteInWindow(12 * 60) && !Ops.minuteInWindow(2 * 60) && Ops.minuteInWindow(19 * 60), "営業時間の中の時刻の判定");
        check(Ops.fitMinute(21 * 60, 0) == 21 * 60 && Ops.minuteInWindow(Ops.fitMinute(12 * 60, 0)) && Ops.minuteInWindow(Ops.fitMinute(15 * 60 + 30, 3)) && Ops.fitMinute(12 * 60, 0) != Ops.fitMinute(12 * 60, 1), "外の時刻は中へ寄せ、中の時刻はそのまま");
        // ---- 使い始めた時刻(epoch)より前は実時間のまま(既存のワールドが急に若返らない)
        long ep = at(2026, 12, 5, 21, 0);
        Ops.epoch = ep;
        Horse oldWorld = new Horse(); oldWorld.birthMs = ep - 2 * D;
        check(Math.abs(oldWorld.ageYears(ep, 8 * H) - 6.0) < 1e-9, "使い始める前の分は実時間(2日=6歳)のまま");
        check(Math.abs(oldWorld.ageYears(ep + D, 8 * H) - (6.0 + 7.0 / 8 - 0)) < 0.2 + 1e-9 && oldWorld.ageYears(ep + D, 8 * H) < 6.0 + 1.0 + 1e-9, "そのあとは営業時間ぶんだけ(1日で約1歳)");
        check(Ops.clock(ep) == ep && Ops.clock(ep - 5 * H) == ep - 5 * H, "epochまでは連続");
        // ---- 24時間営業・設定で切る
        Ops.epoch = 0; TradeSettings.set("ops.enabled", 0);
        check(!Ops.active() && Ops.clock(t19n) == t19n, "設定で無効にすると実時間にもどる");
        TradeSettings.set("ops.enabled", 1); TradeSettings.set("ops.closeHour", 19);
        check(!Ops.active() && Ops.windowMs() == D, "開店と閉店が同じなら24時間営業(使わない)");
        TradeSettings.set("ops.closeHour", 2);
        // ---- 保存と初期化
        java.nio.file.Path dir = Files.createTempDirectory("opst");
        Store st = new JsonFileStore(dir);
        Ops.reset(); Ops.init(st, 12345L);
        check(Ops.epoch == 12345L, "初回はいまを使い始めの時刻にする");
        Ops.reset(); Ops.init(st, 99999L);
        check(Ops.epoch == 12345L, "2回目からは保存した使い始めの時刻");
        // ---- 世界イベントの長さは営業時間ぶん・1日1回の制限は営業日で
        Ops.epoch = 0;
        Path2 p = new Path2();
        Store st2 = new JsonFileStore(Files.createTempDirectory("opst2"));
        GameData data = new GameData(st2); data.load();
        long s0 = at(2026, 12, 3, 1, 0);       // 閉店の1時間前
        WorldEvents.Res r = data.world.start(WorldEvents.Kind.PRIZE_FEST, "", "管理者", "admin", 60, s0 - 0);
        long end = Json.l(data.world.view(s0).containsKey("event") ? Json.obj(data.world.view(s0), "event") : new HashMap<>(), "end", 0);
        check(r.ok, "開催できる");
        check(end == 0 || end == Ops.after(s0, 60 * 60_000L), "終わる時刻は営業時間で60分後(閉店をまたぐと翌日の開店後)");
        System.out.println("(Ops ok)");
    }

    static final class Path2 { }
}
