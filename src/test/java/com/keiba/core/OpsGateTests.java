package com.keiba.core;

import com.keiba.core.Enums.*;
import java.nio.file.Files;
import java.time.*;
import java.util.*;

/** 営業時間の適用・間隔で開く予定・プリセット・営業時間外の停止(門番の判定)・ラストコールの自己テスト。 */
public class OpsGateTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final ZoneId JST = ZoneId.of("Asia/Tokyo");
    static final long H = 3_600_000L, D = 24 * H;
    static long at(int d, int h, int m) { return ZonedDateTime.of(2026, 12, d, h, m, 0, 0, JST).toInstant().toEpochMilli(); }

    static CustomRaces.Spec spec(String name, long startMs) {
        CustomRaces.Spec s = new CustomRaces.Spec();
        s.name = name; s.startMs = startMs; s.field = 6; s.grade = Grade.OPEN; s.distance = 1600; s.entryFee = 100_000;
        s.ageRule = AgeRule.THREE_UP;
        return s;
    }

    public static void main(String[] a) throws Exception {
        long keepYear = Training.CFG.yearMs;
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        Ops.reset(); TradeSettings.reset(); Training.CFG.yearMs = keepYear; Training.baseYearMs = 0;
        System.out.println("OpsGateTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horse(GameData data, String id, double ageYears, long now) {
        Horse h = StarterHorses.foal(id.hashCode(), Sex.COLT, now, id, data.skills);
        h.birthMs = Ops.rewind(now, Math.round(ageYears * Training.CFG.yearMs)); h.ownerUuid = "p"; h.ownerName = "P"; h.name = "馬" + id;
        data.saveHorse(h);
        return h;
    }

    static double age(GameData data, String id, long now) { return data.horse(id).ageYears(now, Training.CFG.yearMs); }

    
    @SuppressWarnings("unchecked")
    static void run() throws Exception {
        TradeSettings.reset(); Ops.reset(); Training.CFG.yearMs = 8 * H;
        // ---- 標準値
        check(TradeSettings.i("world.host.dailyLimit") == 3 && TradeSettings.i("world.auto.perDay") == 3, "世界イベントの標準: 闇開催人は営業1回に3回・自動は3回");
        check(TradeSettings.def("world.host.dailyLimit").max >= 50, "闇開催人の上限は50まで変えられる");
        check(TradeSettings.i("ops.freeze") == 1 && TradeSettings.i("ops.kick") == 1 && TradeSettings.get("horse.yearHours") == 8.0, "営業時間の標準(止める・キック)と、馬の1歳(8時間)は変えていない");

        // ---- 適用: 営業時間を変えても、いまいる馬の年齢は変わらない
        java.nio.file.Path pth = Files.createTempDirectory("opsgate");
        Store st = new JsonFileStore(pth);
        GameData data = new GameData(st); data.load();
        long now = at(5, 21, 0);
        Ops.epoch = at(1, 19, 0);
        TradeSettings.set("ops.enabled", 1);
        horse(data, "a", 3.0, now); horse(data, "b", 0.4, now); horse(data, "c", 6.5, now);
        Horse dead = horse(data, "d", 5.0, now); dead.deceased = true; dead.diedMs = at(4, 22, 0); dead.birthMs = Ops.rewind(dead.diedMs, 5 * Training.CFG.yearMs); data.saveHorse(dead);
        double a0 = age(data, "a", now), b0 = age(data, "b", now), c0 = age(data, "c", now), d0 = age(data, "d", now);
        check(Math.abs(a0 - 3.0) < 1e-6 && Math.abs(d0 - 5.0) < 1e-6, "準備: 年齢");
        Map<String, Object> r = OpsTune.apply(data, null, new LinkedHashMap<>(Map.of("ops.openHour", 18.0, "ops.closeHour", 4.0, "horse.yearHours", 10.0)), false, now);
        check(TradeSettings.i("ops.openHour") == 18 && TradeSettings.i("ops.closeHour") == 4 && OpsTune.windowHours(18, 4) == 10, "営業時間が18〜4時(10時間)に変わった");
        check(TradeSettings.get("horse.yearHours") == 10.0 && Training.CFG.yearMs == 10 * H, "馬の1歳の長さを10時間にした(すぐ反映)");
        check(!TradeSettings.isSet("cpu.slotMin") && !TradeSettings.isSet("world.auto.perDay") && TradeSettings.i("cpu.slotMin") == 360, "営業時間を変えても、ほかの数値(レベルデザイン)は自動では変わらない");
        check(Math.abs(age(data, "a", now) - a0) < 1e-4 && Math.abs(age(data, "b", now) - b0) < 1e-4 && Math.abs(age(data, "c", now) - c0) < 1e-4, "営業時間を変えても、いまいる馬の年齢は変わらない");
        check(Math.abs(age(data, "d", now) - d0) < 1e-4, "亡くなった馬の年齢(亡くなった時点)も変わらない");
        check(Json.l(r, "agesKept", 0) == 4, "適用の結果: 年齢を付け替えた馬 " + Json.l(r, "agesKept", 0));
        long open18 = at(6, 18, 0);
        check(Math.abs(data.horse("a").ageYears(open18 + 10 * H, Training.CFG.yearMs) - data.horse("a").ageYears(open18, Training.CFG.yearMs) - 1.0) < 1e-6, "新しい営業時間では、営業10時間で1歳");
        Store st2 = new JsonFileStore(pth);
        TradeSettings.reset(); TradeSettings.load(st2);
        check(TradeSettings.get("horse.yearHours") == 10.0 && TradeSettings.i("ops.openHour") == 18, "変更は保存される");
        double slotBefore = TradeSettings.get("cpu.slotMin");
        OpsTune.apply(data, null, new LinkedHashMap<>(Map.of("ops.closeHour", 3.0)), false, now);
        check(TradeSettings.get("cpu.slotMin") == slotBefore && TradeSettings.get("horse.yearHours") == 10.0, "営業時間だけ変えても、ほかの数値は変えない");
        check(Math.abs(age(data, "a", now) - a0) < 1e-4, "営業時間を変えたときは、年齢を保つ");

        // ---- プリセット
        TradeSettings.reset(); TradeSettings.set("race.chaos", 2.5); TradeSettings.set("ops.openHour", 20);
        String n1 = Presets.save(data.store, "  通常運営 ", "ふだん", now);
        TradeSettings.set("race.chaos", 9); TradeSettings.set("cpu.cap", 77);
        Presets.save(data.store, "お祭り", "", now + 1000);
        check(n1.equals("通常運営") && Presets.list(data.store).size() == 2, "プリセットを2つ保存(名前の前後の空白は消える)");
        check(Json.str((Map<String, Object>) Presets.list(data.store).get(0), "name", "").equals("お祭り"), "一覧は新しい順");
        Map<String, Object> lr = Presets.load(data, null, "通常運営", now + 2000);
        check(TradeSettings.get("race.chaos") == 2.5 && TradeSettings.i("ops.openHour") == 20 && !TradeSettings.isSet("cpu.cap") && TradeSettings.get("cpu.cap") == TradeSettings.def("cpu.cap").def, "読み込むと、その内容に置き換わる(ほかの項目は標準値)");
        check(Presets.list(data.store).stream().anyMatch(o -> Presets.BACKUP_NAME.equals(Json.str((Map<String, Object>) o, "name", ""))), "読み込む前の設定が「(直前の設定)」に残る");
        Presets.load(data, null, Presets.BACKUP_NAME, now + 3000);
        check(TradeSettings.get("race.chaos") == 9 && TradeSettings.i("cpu.cap") == 77, "「(直前の設定)」を読み込むと、元にもどる");
        check(Presets.delete(data.store, "お祭り") && !Presets.delete(data.store, "お祭り"), "削除");
        boolean bad = false; try { Presets.save(data.store, "  ", "", now); } catch (IllegalArgumentException e) { bad = true; }
        check(bad, "名前が空のプリセットは作れない");
        bad = false; try { Presets.load(data, null, "ない", now); } catch (IllegalArgumentException e) { bad = true; }
        check(bad, "ないプリセットは読み込めない");
        for (int i = 0; i < Presets.MAX + 3; i++) { try { Presets.save(data.store, "p" + i, "", now + i); } catch (IllegalArgumentException e) { break; } }
        check(Presets.list(data.store).size() <= Presets.MAX, "プリセットの数には上限がある");
        for (Object o : Presets.list(data.store)) Presets.delete(data.store, Json.str((Map<String, Object>) o, "name", ""));
        // 年の長さ: 読み込んだプリセットに無ければ設定ファイルの値にもどり、馬の年齢は保たれる
        TradeSettings.reset(); Training.baseYearMs = 12 * H; Training.CFG.yearMs = 12 * H;
        Presets.save(data.store, "年なし", "", now);
        OpsTune.apply(data, null, new LinkedHashMap<>(Map.of("horse.yearHours", 6.0)), false, now);
        double a1 = age(data, "a", now);
        check(Training.CFG.yearMs == 6 * H, "年の長さを6時間に");
        Presets.load(data, null, "年なし", now);
        check(Training.CFG.yearMs == 12 * H && Math.abs(age(data, "a", now) - a1) < 1e-4, "プリセットに年の長さが無ければ、設定ファイルの値(12時間)にもどる。年齢は変わらない");
        Training.baseYearMs = 0;

        // ---- 営業時間外の判定(門番)
        TradeSettings.reset(); Ops.epoch = 0; Training.CFG.yearMs = 8 * H;
        long noon = at(2, 12, 0), eve = at(2, 20, 0), late = at(3, 1, 45);
        check(Ops.frozen(noon) && !Ops.frozen(eve) && !Ops.frozen(late), "営業時間外は止める(正午=止まる・20時=動く)");
        check(Ops.kicking(noon) && !Ops.kicking(eve), "営業時間外はキックする");
        TradeSettings.set("ops.freeze", 0);
        check(!Ops.frozen(noon) && Ops.kicking(noon), "「止める」だけ切ると、止めずにキックだけする");
        TradeSettings.set("ops.freeze", 1); TradeSettings.set("ops.kick", 0);
        check(Ops.frozen(noon) && !Ops.kicking(noon), "「キック」だけ切ると、止めて入れる");
        TradeSettings.set("ops.kick", 1);
        check(Ops.lastCall(late) && !Ops.lastCall(eve) && !Ops.lastCall(noon), "閉店の30分前からラストコール(1:45=はい・20時=いいえ・閉店中=いいえ)");
        TradeSettings.set("ops.lastCallMin", 0);
        check(!Ops.lastCall(late), "ラストコール0分ならなし");
        TradeSettings.set("ops.lastCallMin", 30);
        check(Ops.lastClose(noon) == at(2, 2, 0) && Ops.lastClose(eve) == at(2, 2, 0) && Ops.lastClose(at(2, 23, 0)) == at(2, 2, 0) && Ops.lastClose(at(3, 3, 0)) == at(3, 2, 0), "直前の閉店の時刻");
        check(Ops.closedMessage(noon).contains("19:00〜2:00") && Ops.closedMessage(noon).contains("12/2 19:00"), "案内の文: " + Ops.closedMessage(noon));
        TradeSettings.set("ops.enabled", 0);
        check(!Ops.frozen(noon) && !Ops.kicking(noon) && !Ops.lastCall(late) && Ops.lastClose(noon) == 0, "営業時間を使わないときは、止めない・キックしない");
        TradeSettings.set("ops.enabled", 1);
        // ---- 営業時間外も入れる人
        java.nio.file.Path pth3 = Files.createTempDirectory("opsallow");
        Store st3 = new JsonFileStore(pth3);
        Ops.saveAllow(st3, List.of(" Alice ", "bob", "", "ALICE"));
        check(Ops.isAllowed("alice") && Ops.isAllowed("Bob ") && !Ops.isAllowed("carol") && !Ops.isAllowed(null) && Ops.allowList().size() == 2, "管理人の名前の一覧(大文字小文字は区別しない・重複は1つ)");
        Ops.saveAllow(st3, List.of("zed")); Ops.loadAllow(new JsonFileStore(pth3));
        check(Ops.isAllowed("zed") && !Ops.isAllowed("alice"), "保存して読み込める");
        check(((Map<?, ?>) Ops.status(noon)).get("frozen").equals(true), "状態にも出る");

        // ---- 「〇〇分ごと」の予定(指定時刻ではなく間隔)
        TradeSettings.reset(); Ops.epoch = at(1, 19, 0);
        long i180 = 180 * 60_000L;
        long ev1 = Ops.nextEvery(at(2, 19, 5), i180, 0, 0);
        check(Ops.isOpen(ev1) && ev1 > at(2, 19, 5) && Ops.elapsed(Ops.epoch, ev1) % i180 == 0, "間隔の次の開始は営業時間のなかで、世界時計の180分の倍数: " + Instant.ofEpochMilli(ev1).atZone(JST));
        long ev2 = Ops.nextEvery(ev1 + 1, i180, 0, 0);
        check(Ops.elapsed(ev1, ev2) == i180, "次の開始まで、営業時間で180分");
        long ev3 = Ops.nextEvery(at(2, 12, 0), i180, 0, 0);
        check(ev3 >= at(2, 19, 0) && Ops.isOpen(ev3), "閉店中に聞くと、次の開店のあとになる");
        check(Ops.nextEvery(ev1, i180, 0, 0) == ev1, "ちょうどの時刻なら、その時刻");
        check(Ops.everyIndex(at(2, 20, 0), i180, 0, 0) == Ops.everyIndex(at(2, 19, 10), i180, 0, 0) && Ops.everyIndex(at(2, 19, 0) + 8 * H, i180, 0, 0) >= Ops.everyIndex(at(2, 19, 0), i180, 0, 0), "周期の番号は、営業時間で進む");
        long before = Ops.everyIndex(at(3, 1, 59), i180, 0, 0), afterGap = Ops.everyIndex(at(3, 19, 0), i180, 0, 0);
        check(afterGap - before <= 1, "閉店のあいだは周期の番号が進まない(" + before + "→" + afterGap + ")");
        Ops.reset();
        long legacy = Ops.nextEvery(at(2, 12, 10), 360 * 60_000L, 0, 9 * H);
        check(legacy == at(2, 18, 0), "営業時間を使っていないときは、0時を起点にした実時間の間隔(12:10の次の6時間ごと=18:00): " + Instant.ofEpochMilli(legacy).atZone(JST));
        Ops.epoch = at(1, 19, 0);
        // セール会場
        SaleVenue sv = new SaleVenue(); sv.intervalMin = 180; sv.offsetMin = 30;
        long ns = sv.nextStart(at(2, 19, 5));
        check(ns > 0 && Ops.isOpen(ns) && Ops.elapsed(Ops.epoch, ns) % i180 == 30 * 60_000L, "セール会場: 営業時間で180分ごと(最初は30分後)");
        check(sv.scheduleText().contains("3時間ごと") && SaleVenue.fromMap(sv.toMap()).intervalMin == 180 && SaleVenue.fromMap(sv.toMap()).offsetMin == 30, "表示と保存");
        sv.intervalMin = 0; sv.startMinutes = new ArrayList<>(List.of(21 * 60));
        check(sv.nextStart(at(2, 12, 0)) == at(2, 21, 0), "間隔が0なら、従来どおり指定の時刻");
        Store stH = new JsonFileStore(Files.createTempDirectory("opshub"));
        GameData dH = new GameData(stH); dH.load();
        TradeHub hub = new TradeHub(dH, new Economy(stH), new Scheduler(dH, new Economy(stH)), new AutoRaces(dH, new Economy(stH)));
        hub.seedDefaults(System.currentTimeMillis());
        List<SaleVenue> vs = hub.sales.venues();
        check(vs.size() == 4 && vs.stream().allMatch(v -> v.intervalMin >= 60 && v.listingMin == 60), "標準のセール会場は、すべて間隔で開く(" + vs.size() + "会場)");
        check(vs.stream().map(v -> v.intervalMin + "/" + v.offsetMin).distinct().count() == 4, "会場ごとに間隔と開始をずらしてある");
        Ops.reset(); TradeSettings.reset();
        // 古い設定(時間・時刻)から、分ごとの設定へ引き継ぐ
        Store stM = new JsonFileStore(Files.createTempDirectory("opsmig"));
        stM.putMap(Store.NS_META, "tradesettings", Json.map("cpu.slotHours", 3.0, "farm.slotHours", 12.0, "farm.breedIntervalHours", 2.0, "cpu.breedPerDay", 4.0));
        TradeSettings.load(stM);
        check(TradeSettings.i("cpu.slotMin") == 180 && TradeSettings.i("farm.slotMin") == 720 && TradeSettings.i("farm.breedIntervalMin") == 120 && TradeSettings.i("cpu.breedEveryMin") == 360, "古い設定を、分ごとの設定へ引き継ぐ");
        TradeSettings.reset();
        check(TradeSettings.i("cpu.slotMin") == 360 && TradeSettings.i("cpu.breedEveryMin") == 240 && TradeSettings.i("farm.slotMin") == 360 && TradeSettings.i("farm.genEveryMin") == 1440 && TradeSettings.i("farm.breedIntervalMin") == 240, "標準は、これまでと同じ間隔(6時間・4時間・24時間)");

        // ---- 開催の予約は、営業時間の中だけ(別の日でもよい)
        TradeSettings.reset(); Ops.epoch = at(1, 19, 0);
        check(Ops.startOk(at(2, 20, 0), 0) && !Ops.startOk(at(2, 12, 0), 0) && !Ops.startOk(at(3, 2, 30), 0), "営業時間の中だけ開催できる");
        check(Ops.startOk(at(3, 1, 20), 0) && !Ops.startOk(at(3, 1, 40), 0), "閉店のラストコール(30分)より後は開催できない");
        check(!Ops.startOk(at(2, 19, 5), 16 * 60_000L) && Ops.startOk(at(2, 19, 30), 16 * 60_000L), "受付の準備ぶんも、同じ営業の中におさまる");
        TradeSettings.set("ops.freeze", 0);
        check(Ops.startOk(at(3, 1, 50), 0), "止めない設定なら、閉店の直前でもよい");
        TradeSettings.set("ops.freeze", 1);
        check(Ops.minuteStartOk(21 * 60) && !Ops.minuteStartOk(12 * 60) && !Ops.minuteStartOk(1 * 60 + 45) && Ops.minuteStartOk(1 * 60 + 15), "毎週の時刻も、営業時間の中だけ");
        check(Ops.startRuleText().contains("19:00〜2:00") && Ops.startRuleText().contains("30分前"), "言葉: " + Ops.startRuleText());
        check(CustomRaces.validate(spec("湖畔", at(2, 20, 0)), at(1, 19, 30)) == null, "営業時間の中の予約は通る(別の日)");
        String crBad = CustomRaces.validate(spec("湖畔", at(2, 12, 0)), at(1, 19, 30));
        check(crBad != null && crBad.contains("営業時間"), "営業時間の外の予約は断る: " + crBad);
        check(CustomRaces.validate(spec("湖畔", at(2, 12, 0)), at(1, 19, 30), 0) != null && CustomRaces.validate(spec("湖畔", at(2, 19, 5)), at(1, 19, 30), 21 * 60_000L) != null, "準備ぶんが閉店中に食い込む予約も断る");
        Map<String, Object> opt = CustomRaces.options();
        check(Json.b(opt, "opsActive", false) && Json.l(opt, "opsWinMin", 0) == 420 && Json.l(opt, "opsOpenMin", 0) == 19 * 60 && Json.l(opt, "opsHoldMin", -1) == 30, "画面に営業時間を知らせる");
        EventSlot es = new EventSlot();
        es.id = "slot1"; es.name = "テスト枠"; es.venueId = "tokyo"; es.raceId = "r1"; es.enabled = true; es.dayMask = 0x7F; es.minuteOfDay = 12 * 60;
        check(es.validate() != null && es.validate().contains("営業時間"), "毎週の開催枠: 営業時間の外は保存できない");
        es.minuteOfDay = 21 * 60;
        check(es.validate() == null, "毎週の開催枠: 営業時間の中なら通る");
        es.dayMask = 0; es.onceMs = at(5, 12, 0);
        check(es.validate() != null, "単発の開催枠: 営業時間の外は保存できない");
        es.onceMs = at(5, 21, 0);
        check(es.validate() == null, "単発の開催枠: 別の日の営業時間の中なら通る");
        es.enabled = false; es.onceMs = at(5, 12, 0);
        check(es.validate() == null, "止めている枠は確かめない");
        // 日替わりニュースは「〇〇分ごと」(営業時間のなかだけ数える)
        long nz = 9 * H, nI = 420 * 60_000L, nO = 120 * 60_000L;
        check(Ops.everyIndex(at(1, 20, 59), nI, nO, nz) + 1 == Ops.everyIndex(at(1, 21, 0), nI, nO, nz), "日替わりニュース: 開店の2時間後に切りかわる");
        check(Ops.everyIndex(at(2, 20, 59), nI, nO, nz) + 1 == Ops.everyIndex(at(2, 21, 0), nI, nO, nz) && Ops.everyIndex(at(2, 21, 0), nI, nO, nz) == Ops.everyIndex(at(1, 21, 0), nI, nO, nz) + 1, "次の営業日も2時間後(閉店のあいだは数えない)");
        Store stN = new JsonFileStore(Files.createTempDirectory("opsnews"));
        stN.putMap(Store.NS_META, "tradesettings", Json.map("news.pickupHours", 6.0, "news.dailyHour", 23.0));
        TradeSettings.load(stN);
        check(TradeSettings.i("news.pickupMin") == 360 && TradeSettings.i("news.dailyOffsetMin") == 240, "古いニュースの設定(時間・時刻)を引き継ぐ");
        TradeSettings.reset();
        check(TradeSettings.i("news.pickupMin") == 240 && TradeSettings.i("news.dailyEveryMin") == 420 && TradeSettings.i("news.dailyOffsetMin") == 120, "ニュースの標準値");
        // 牧場の1日(昼夜)は、営業時間のあいだにひと巡りする(世界の時計を使わないとき)
        RanchSites.clockHour = -1;
        double rh0 = RanchSites.hourNow(at(2, 19, 0)), rh1 = RanchSites.hourNow(at(2, 19, 0) + 105 * 60_000L), rh2 = RanchSites.hourNow(at(2, 19, 0) + 210 * 60_000L), rh3 = RanchSites.hourNow(at(3, 1, 59));
        check(Math.abs(rh0 - 6.0) < 1e-6 && Math.abs(rh1 - 12.0) < 1e-6 && Math.abs(rh2 - 18.0) < 1e-6 && rh3 > 5.5 && rh3 < 6.0 + 1e-6 || rh3 > 23.0, "牧場の時計: 開店=朝6時から、営業の終わりで一巡(" + rh0 + "/" + rh1 + "/" + rh2 + "/" + rh3 + ")");
        // 営業時間の外の予定は、寄せるボタンで保存できる時刻になる
        TradeSettings.set("ops.lastCallMin", 60);
        for (int mm = 0; mm < 1440; mm += 7) check(Ops.minuteStartOk(Ops.fitMinute(mm, 0)) && Ops.minuteStartOk(Ops.fitMinute(mm, 5)), "寄せた時刻は保存できる(" + mm + "分→" + Ops.fitMinute(mm, 0) + "/" + Ops.fitMinute(mm, 5) + ")");
        TradeSettings.reset();

        // ---- ラストコールで新しいレースを始めない / 開店でレースの時計をずらす
        Store st4 = new JsonFileStore(Files.createTempDirectory("opssch"));
        GameData d4 = new GameData(st4); d4.load();
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, d4.racesList()); d4.saveVenue(v);
        Economy eco = new Economy(st4);
        Scheduler sch = new Scheduler(d4, eco); sch.forecastSims = 20; sch.runWithoutPlayers = true; sch.lookAhead = 3;
        long t0 = System.currentTimeMillis(); sch.load(t0);
        sch.holdNew = true; sch.tick(t0);
        check(sch.all().isEmpty(), "ラストコール中は、新しいレースを始めない");
        sch.holdNew = false; sch.tick(t0);
        check(sch.all().size() == 3, "ラストコールでなければ、受付が並ぶ");
        long s0 = sch.all().get(0).stateStartMs;
        sch.holdNew = true; sch.tick(t0 + 3_600_000L);
        check(sch.all().stream().allMatch(i -> i.state == RaceInstance.State.REGISTRATION), "ラストコール中は、受付中のレースは先へ進まない(時間がたっても)");
        sch.shiftAfterClose(t0 + 1000, 5 * H);
        check(sch.all().get(0).stateStartMs == s0 + 5 * H, "開店のとき、止まっていた時間ぶんだけ先へずらす");
        sch.shiftAfterClose(t0 + 1000, 5 * H);
        check(sch.all().get(0).stateStartMs == s0 + 5 * H, "閉店より後に始まった段階はずらさない(二重にずらさない)");
        System.out.println("(OpsGate ok)");
    }
}
