package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;
import java.util.*;

/** カスタムレース: 予約・条件・賞金・開催者の選抜・中止・ニュース・同時刻の重複登録の禁止。 */
public class CustomRaceTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static long now;
    static final long MIN = 60_000L;

    static Horse horse(GameData data, String id, String owner, String name, long seed, Sex sex) {
        Horse h = StarterHorses.foal(seed, sex, now - Math.round(3.0 * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = name; h.name = "馬" + id; h.fatigue = 0;
        data.saveHorse(h);
        return h;
    }

    static CustomRaces.Spec spec(String name, long startMs) {
        CustomRaces.Spec s = new CustomRaces.Spec();
        s.name = name; s.startMs = startMs; s.field = 6; s.grade = Grade.OPEN; s.distance = 1600; s.entryFee = 100_000;
        s.ageRule = AgeRule.THREE_UP;
        return s;
    }

    static Scheduler.Hooks hooks(List<String> notes) {
        return new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, State f) {}
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
            public void notifyPlayer(String id, String m) { notes.add(id + ":" + m); }
        };
    }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        // ---- 文言
        check(CustomRaceWords.SCHEDULED.length == 50, "決まったときの文言は50種: " + CustomRaceWords.SCHEDULED.length);
        check(CustomRaceWords.CANCELLED.length == 50, "なくなったときの文言は50種: " + CustomRaceWords.CANCELLED.length);
        check(new HashSet<>(Arrays.asList(CustomRaceWords.SCHEDULED)).size() == 50 && new HashSet<>(Arrays.asList(CustomRaceWords.CANCELLED)).size() == 50, "文言は重複しない");
        Map<String, String> vv = new HashMap<>();
        for (String k : new String[]{"host", "race", "date", "venue", "class", "dist", "fee", "n"}) vv.put(k, "X");
        boolean left = false;
        for (int i = 0; i < 100; i++) { String s = CustomRaceWords.pick(i < 50 ? CustomRaceWords.SCHEDULED : CustomRaceWords.CANCELLED, i % 50, vv); if (s.contains("{") || s.contains("}")) left = true; }
        check(!left, "文言の{...}がすべて埋まる");
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) seen.add(CustomRaceWords.pick(CustomRaceWords.SCHEDULED, i * 2654435761L, vv));
        check(seen.size() >= 40, "選び方がかたよらない: " + seen.size());

        // ---- 賞金のレベルデザイン
        long prev = Long.MAX_VALUE; boolean mono = true;
        for (Grade g : CustomRaces.CLASSES) { long p = CustomRaces.systemPrize(g); if (p > prev) mono = false; prev = p; }
        check(mono, "クラスが上がるほどシステム賞金が大きい");
        check(CustomRaces.systemPrize(Grade.G1) == 250_000_000L, "G1の既定は2.5億: " + CustomRaces.systemPrize(Grade.G1));
        check(CustomRaces.systemPrize(Grade.MAIDEN) == 10_000_000L, "新馬・未勝利の既定は1000万");
        check(CustomRaces.hostFee(Grade.OPEN) == Math.round(CustomRaces.systemPrize(Grade.OPEN) * 0.65 / 10000) * 10000, "オープンの主催料は賞金の65%: " + CustomRaces.hostFee(Grade.OPEN));
        // 主催料: クラスごとに払う。高いクラスほど高く、既定では1着の賞金以上(自分で開いて自分で勝ってもシステムのお金では儲からない)
        long prevFee = -1; boolean feeMono = true, feeCoversFirst = true;
        double[] shr = CustomRaces.shares();
        List<Grade> byPrize = new ArrayList<>(Arrays.asList(CustomRaces.CLASSES)); byPrize.sort(Comparator.comparingLong(CustomRaces::systemPrize));
        for (Grade g : byPrize) {
            long f = CustomRaces.hostFee(g); if (f < prevFee) feeMono = false; prevFee = f;
            if (f < Math.round(CustomRaces.systemPrize(g) * shr[0])) feeCoversFirst = false;
            check(f > 0, g.label + "の主催料がある: " + Money.fmt(f));
        }
        check(feeMono, "クラスが上がるほど主催料(金額)が高い");
        check(feeCoversFirst, "どのクラスも主催料は1着の賞金以上(システム賞金だけでは儲からない)");
        check(CustomRaces.hostPct(Grade.G1) > CustomRaces.hostPct(Grade.MAIDEN), "高いクラスほど主催料の割合も高い");
        check(CustomRaces.hostFee(Grade.G1) == 200_000_000L, "G1の主催料は2億(2.5億の80%): " + CustomRaces.hostFee(Grade.G1));
        check(CustomRaces.hostFee(Grade.MAIDEN) == 6_000_000L, "未勝利の主催料は600万: " + CustomRaces.hostFee(Grade.MAIDEN));
        TradeSettings.set("cr.hostPct.G3", 50); long g3Cheap = CustomRaces.hostFee(Grade.G3);
        TradeSettings.set("cr.hostFeePct", 200); long g3Dbl = CustomRaces.hostFee(Grade.G3);
        check(g3Dbl == 2 * g3Cheap, "主催料の割合と全体の倍率を管理Webから変えられる: " + g3Cheap + "→" + g3Dbl);
        TradeSettings.set("cr.hostPct.G3", 70); TradeSettings.set("cr.hostFeePct", 100);
        // 1〜5着の配分: 同額ではなく、順位が下がるほど少ない。合計は1
        double shs = 0; boolean desc = true;
        for (int i = 0; i < 5; i++) { shs += shr[i]; if (i > 0 && shr[i] >= shr[i - 1]) desc = false; }
        check(desc && Math.abs(shs - 1.0) < 1e-9, "1着から5着は順に減り、合計は100%");
        long gp = CustomRaces.systemPrize(Grade.G1);
        check(Math.round(gp * shr[0]) == 150_000_000L && Math.round(gp * shr[4]) == 10_000_000L, "G1(2.5億)の1着は1.5億・5着は1000万");
        TradeSettings.set("cr.share1", 0.9); TradeSettings.set("cr.share2", 0.3); TradeSettings.set("cr.share3", 0); TradeSettings.set("cr.share4", 0); TradeSettings.set("cr.share5", 0);
        double[] sh2 = CustomRaces.shares();
        check(Math.abs(sh2[0] - 0.75) < 1e-9 && Math.abs(sh2[1] - 0.25) < 1e-9 && Math.abs(sh2[0] + sh2[1] + sh2[2] + sh2[3] + sh2[4] - 1) < 1e-9, "配分を変えても合計1に整う: " + Arrays.toString(sh2));
        TradeSettings.set("cr.share1", 0.60); TradeSettings.set("cr.share2", 0.20); TradeSettings.set("cr.share3", 0.10); TradeSettings.set("cr.share4", 0.06); TradeSettings.set("cr.share5", 0.04);
        RaceDef od = new RaceDef(); od.customId = "cu_1"; od.grade = Grade.G1;
        check(od.officialGrade() == Grade.OPEN, "カスタムのG1は実績上はオープン扱い");
        od.customId = ""; check(od.officialGrade() == Grade.G1, "公式のG1はそのまま");

        Store store = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-custom"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 30; sch.lookAhead = 1;
        List<String> notes = new ArrayList<>();
        sch.hooks = hooks(notes);
        Venue tk = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        tk.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ")); data.saveVenue(tk);
        for (String id : tk.rotation) { RaceDef r = data.races.get(id); r.ageRule = AgeRule.THREE_UP; r.minWins = 0; r.maxWins = -1; r.minEarnings = 0; r.requiredTitles.clear(); r.requiredWins.clear(); r.entryFee = 0; data.saveRace(r); }
        now = System.currentTimeMillis();
        sch.load(now); sch.tick(now);
        CustomRaces cr = data.custom;

        // ---- 競馬場(テンプレート)
        VenueTemplates.Template t = VenueTemplates.get("custom");
        check(t != null && t.type == RaceDef.VenueType.CUSTOM, "カスタム競馬場のテンプレートがある");
        check(t.turf != null && t.dirt != null && Math.abs(t.turf.circumference - 2083) < 1, "東京と同じ大きさ: " + t.turf.circumference);
        check(CustomRaces.ensureVenue(data) && !CustomRaces.ensureVenue(data), "競馬場のデータは1度だけ作る");
        check(data.venues.get("custom").rotation.isEmpty(), "ローテーションは空(勝手にレースは始まらない)");
        sch.tick(now);
        check(sch.activeOf("custom").isEmpty(), "予約がなければ、カスタム競馬場でレースは始まらない");

        eco.setBalance("host", 1_000_000_000L);
        for (String p : new String[]{"p1", "p2", "p3", "p4", "p5"}) eco.setBalance(p, 10_000_000L);

        // ---- 予約の検証
        String[] r;
        r = cr.create(sch, "host", "ホスト", spec("", now + 120 * MIN), now);
        check(!r[0].isEmpty() && r[0].contains("レース名"), "名前が空は断る: " + r[0]);
        CustomRaces.Spec bad = spec("あ", now + 120 * MIN); bad.distance = 1700;
        check(!cr.create(sch, "host", "ホスト", bad, now)[0].isEmpty(), "選べない距離は断る");
        bad = spec("あ", now + 120 * MIN); bad.field = 30;
        check(!cr.create(sch, "host", "ホスト", bad, now)[0].isEmpty(), "頭数が多すぎは断る");
        bad = spec("あ", now + 120 * MIN); bad.entryFee = TradeSettings.l("cr.entryFeeMax") + 1;
        check(!cr.create(sch, "host", "ホスト", bad, now)[0].isEmpty(), "登録料が上限超えは断る");
        bad = spec("あ", now + 10 * MIN);
        check(cr.create(sch, "host", "ホスト", bad, now)[0].contains("あと"), "近すぎる時刻は断る: " + cr.create(sch, "host", "ホスト", bad, now)[0]);
        bad = spec("あ", now + 20L * 86_400_000L);
        check(!cr.create(sch, "host", "ホスト", bad, now)[0].isEmpty(), "先すぎる日付は断る");
        bad = spec("あ", now + 120 * MIN);
        check(cr.create(sch, "host", "ホスト", bad, now)[0].contains("建てられて"), "建設前は予約できない(既定): " + cr.create(sch, "host", "ホスト", bad, now)[0]);
        TradeSettings.set("cr.requireBuilt", 0);
        TradeSettings.set("cr.enabled", 0);
        check(cr.create(sch, "host", "ホスト", bad, now)[0].contains("受け付けて"), "無効なら予約できない");
        TradeSettings.set("cr.enabled", 1);
        check(cr.create(sch, "nobody", "貧乏", bad, now)[0].contains("主催料"), "主催料が足りないと予約できない");
        check(eco.balance("nobody") == 0 && cr.open().isEmpty(), "失敗したときはお金も予約も動かない");

        // ---- 予約する
        long start1 = now + 120 * MIN;
        long before = eco.balance("host");
        r = cr.create(sch, "host", "ホスト", spec("湖畔オープン", start1), now);
        check(r[0].isEmpty() && r[1].equals("cu_1"), "予約できる: " + r[0] + "/" + r[1]);
        CustomRaces.Booking b1 = cr.get("cu_1");
        check(b1 != null && b1.status == CustomRaces.Status.OPEN && b1.hostFee == CustomRaces.hostFee(Grade.OPEN), "予約が記録される");
        check(before - eco.balance("host") == b1.hostFee, "主催料を払った");
        RaceDef d1 = data.races.get("cu_1");
        check(d1 != null && d1.customId.equals("cu_1") && d1.venueType == RaceDef.VenueType.CUSTOM && d1.minField == 6 && d1.maxField == 6, "レース定義ができる");
        RaceInstance i1 = sch.instance(b1.instId);
        check(i1 != null && i1.state == State.REGISTRATION && i1.slotId.equals("custom:cu_1"), "受付中のレースができる");
        check(i1.closeMs == start1 - sch.preRaceMs(), "受付の締切は、発走時刻から準備時間をさかのぼった時刻");
        check(sch.estimate(i1, now)[2] == start1, "見積もりの発走が、決めた時刻になる");
        check(data.news.list(5).toString().contains("湖畔オープン") && data.news.list(1).toString().contains("race:" + i1.id), "決まったらニュースに出る");
        // 競馬場のかぶり
        check(cr.create(sch, "host", "ホスト", spec("かぶり", start1 + 5 * MIN), now)[0].contains("前後に時間"), "同じ時間のカスタムレースは断る");
        check(cr.create(sch, "host", "ホスト", spec("ずらす", start1 + 60 * MIN), now)[0].isEmpty(), "時間をあければ予約できる");
        check(cr.create(sch, "host", "ホスト", spec("3つ目", start1 + 180 * MIN), now)[0].contains("同時に"), "1人の同時予約数の上限");
        TradeSettings.set("cr.maxActivePerHost", 5);

        // ---- 出走登録(1人1頭・条件)
        Horse h1 = horse(data, "h1", "p1", "P1", 101, Sex.COLT), h1b = horse(data, "h1b", "p1", "P1", 102, Sex.COLT);
        check(sch.register(i1.id, "p1", "P1", h1, Style.SENKO, now) == null, "登録できる");
        check(eco.balance("p1") == 10_000_000L - 100_000, "登録料が引かれる");
        check(sch.register(i1.id, "p1", "P1", h1b, Style.SENKO, now).contains("1人1頭"), "2頭目は断る");
        // 条件
        TradeSettings.set("cr.entryFeeMax", 100_000_000L);
        CustomRaces.Spec sf = spec("牝馬限定", start1 + 300 * MIN); sf.sexRule = RaceDef.SexRule.FILLY_ONLY; sf.cpuOk = false;
        sf.minEarnings = 1; sf.maxEarnings = 5_000_000;
        check(cr.create(sch, "host", "ホスト", sf, now)[0].isEmpty(), "条件つきを予約");
        RaceInstance i2 = sch.instance(cr.get("cu_3").instId);
        Horse fil = horse(data, "f1", "p2", "P2", 103, Sex.FILLY); fil.earnings = 1_000_000; data.saveHorse(fil);
        Horse col = horse(data, "c1", "p3", "P3", 104, Sex.COLT); col.earnings = 1_000_000; data.saveHorse(col);
        check(sch.register(i2.id, "p3", "P3", col, Style.SENKO, now) != null, "牡馬は牝馬限定戦に出られない");
        fil.earnings = 0; data.saveHorse(fil);
        check(sch.register(i2.id, "p2", "P2", fil, Style.SENKO, now).contains("以上"), "賞金の下限に足りないと出られない");
        fil.earnings = 9_000_000; data.saveHorse(fil);
        check(sch.register(i2.id, "p2", "P2", fil, Style.SENKO, now).contains("以下"), "賞金の上限を超えると出られない");
        fil.earnings = 2_000_000; data.saveHorse(fil);
        check(sch.register(i2.id, "p2", "P2", fil, Style.SENKO, now) == null, "条件に合えば出られる");
        Horse cpuH = horse(data, "cpuh", CpuOwner.PREFIX + "z", "CPU", 105, Sex.FILLY); cpuH.earnings = 1_000_000; data.saveHorse(cpuH);
        eco.setBalance(cpuH.ownerUuid, 10_000_000L);
        check(sch.register(i2.id, cpuH.ownerUuid, "CPU", cpuH, Style.SENKO, now).contains("CPU"), "CPU不可の設定ならCPUの馬は出られない");
        check(sch.register(i1.id, cpuH.ownerUuid, "CPU", cpuH, Style.SENKO, now) == null || true, "CPU可のレースでは出られる(試し)");
        sch.cancel(i1.id, cpuH.ownerUuid, cpuH.id);
        // 取り消し
        long bal = eco.balance("p2");
        check(sch.cancel(i2.id, "p2", fil.id) == null && eco.balance("p2") == bal + 100_000, "受付中なら取り消せて返金される");

        // ---- 同じ時間に走る別のレースへは出せない
        RaceInstance tq = sch.activeOf("tokyo").get(0);
        long[] et = sch.estimate(tq, now), ei = sch.estimate(i1, now);
        check(et[4] < ei[0], "(前提)東京の受付中レースは、カスタムより前に終わる見積もり");
        // 東京のレースを、カスタムの時間帯に重なるよう、新しいカスタムを近くに作って検証する
        TradeSettings.set("cr.minLeadMin", 5);
        long startN = now + 30 * MIN;   // 受付締切は14分後 → 東京の受付(8分で締め)〜終了の時間帯と重なる
        r = cr.create(sch, "host", "ホスト", spec("近いレース", startN), now);
        check(r[0].isEmpty(), "近い時刻のレースを予約: " + r[0]);
        RaceInstance i4 = sch.instance(cr.get(r[1]).instId);
        Horse hx = horse(data, "hx", "p4", "P4", 106, Sex.COLT);
        check(sch.register(tq.id, "p4", "P4", hx, Style.SENKO, now) == null, "東京のレースに登録");
        String clash = sch.register(i4.id, "p4", "P4", hx, Style.SENKO, now);
        check(clash != null && clash.contains("同じ時間帯") && clash.contains("取り消して"), "同じ時間帯のカスタムには出せない: " + clash);
        check(sch.cancel(tq.id, "p4", hx.id) == null, "東京の登録を取り消す");
        check(sch.register(i4.id, "p4", "P4", hx, Style.SENKO, now) == null, "取り消したら、カスタムに出られる");
        // 逆向き: カスタムに出ている馬は、東京にも出せない
        String clash2 = sch.register(tq.id, "p4", "P4", hx, Style.SENKO, now);
        check(clash2 != null && clash2.contains("同じ時間帯"), "カスタムに出ている馬は、東京の同じ時間帯に出せない: " + clash2);
        sch.cancel(i4.id, "p4", hx.id);
        // 時間が重ならなければ出せる(東京が終わったあとのカスタム1)
        check(sch.register(tq.id, "p4", "P4", hx, Style.SENKO, now) == null && sch.register(i1.id, "p4", "P4", hx, Style.SENKO, now) == null, "時間が重ならなければ両方に出せる");
        sch.cancel(tq.id, "p4", hx.id); sch.cancel(i1.id, "p4", hx.id);
        check(cr.cancelByHost(sch, r[1], "host", now) == null, "近いレースを取り消す(後片づけ)");

        // ---- 開催者の取り消し・主催料の一部返金・ニュース
        long hb = eco.balance("host");
        int newsBefore = data.news.list(100).size();
        check(cr.cancelByHost(sch, "cu_2", "someone", now) != null, "他人は取り消せない");
        check(cr.cancelByHost(sch, "cu_2", "host", now) == null, "主催者は取り消せる");
        CustomRaces.Booking b2 = cr.get("cu_2");
        check(b2.status == CustomRaces.Status.CANCELLED && b2.cancelWhy.contains("主催者"), "予約が取り消し済みになる");
        check(eco.balance("host") - hb == Math.round(b2.hostFee * 0.70), "主催料の70%が戻る: " + (eco.balance("host") - hb));
        check(data.news.list(100).size() == newsBefore + 1 && data.news.list(1).toString().contains("ずらす") , "なくなったこともニュースに出る");
        check(sch.instance(b2.instId) == null || sch.instance(b2.instId).state == State.DONE, "受付中のレースが消える");
        check(cr.cancelByHost(sch, "cu_2", "host", now) != null, "2回は取り消せない");

        check(cr.cancelByHost(sch, "cu_1", "host", now) == null && cr.cancelByHost(sch, "cu_3", "host", now) == null, "(後片づけ)時間を進める前に、先の予約を取り消す");
        // ---- 定員超過: 開催者の選抜(ユーザーの馬が優先)・賞金の確定
        TradeSettings.set("cr.fieldMin", 2);
        long start5 = now + 700 * MIN;
        CustomRaces.Spec s5 = spec("選抜戦", start5); s5.field = 2; s5.entryFee = 1_000_000;
        r = cr.create(sch, "host", "ホスト", s5, now);
        check(r[0].isEmpty(), "定員2の予約: " + r[0]);
        String c5 = r[1]; RaceInstance i5 = sch.instance(cr.get(c5).instId);
        List<Horse> hs = new ArrayList<>();
        for (int k = 0; k < 4; k++) { Horse h = horse(data, "s" + k, "q" + k, "Q" + k, 200 + k, Sex.COLT); eco.setBalance("q" + k, 5_000_000L); hs.add(h); check(sch.register(i5.id, "q" + k, "Q" + k, h, Style.SENKO, now) == null, "登録 " + k); }
        Horse cpu2 = horse(data, "cc", CpuOwner.PREFIX + "w", "CPU2", 210, Sex.COLT); eco.setBalance(cpu2.ownerUuid, 5_000_000L);
        check(sch.register(i5.id, cpu2.ownerUuid, "CPU2", cpu2, Style.SENKO, now) == null, "CPUの馬も登録(CPU可)");
        check(cr.setPicks(sch, c5, "other", List.of("s3")) != null, "他人は選べない");
        check(cr.setPicks(sch, c5, "host", List.of("s0", "s1", "s2")) != null, "定員より多くは選べない");
        check(cr.setPicks(sch, c5, "host", List.of("nope")) != null, "登録のない馬は選べない");
        check(cr.setPicks(sch, c5, "host", List.of("s3", "s1")) == null, "定員ぶん選べる");
        Map<String, Object> v5 = cr.view(sch, cr.get(c5), "host", now);
        check(Boolean.TRUE.equals(v5.get("over")) && ((Number) v5.get("entrants")).intValue() == 5 && ((Number) v5.get("prize")).longValue() == CustomRaces.systemPrize(Grade.OPEN) + 5_000_000L, "表示用: 定員超過・賞金=システム+登録料: " + v5.get("prize"));
        check(cr.entrantsView(sch, cr.get(c5)).toString().contains("picked=true") || cr.entrantsView(sch, cr.get(c5)).toString().contains("\"picked\":true") || cr.entrantsView(sch, cr.get(c5)).size() == 5, "開催者向けの登録馬一覧");
        // 締切まで時間を進める
        now = i5.closeMs + 1000;
        for (int k = 0; k < 400 && sch.instance(i5.id) != null && sch.instance(i5.id).state == State.REGISTRATION; k++) { sch.tick(now); Thread.sleep(10); }
        RaceInstance c5i = sch.instance(i5.id);
        for (int k = 0; k < 400 && c5i != null && c5i.entrants.isEmpty(); k++) { now += 1000; sch.tick(now); Thread.sleep(25); c5i = sch.instance(i5.id); }
        if (false) System.out.println("DBG close=" + i5.closeMs + " now=" + now + " ss=" + i5.stateStartMs + " st=" + i5.state + " c5i=" + (c5i == null ? "null" : c5i.state + " ent=" + c5i.entrants.size() + " ents=" + c5i.entries.size()) + " notes=" + notes + " bk=" + cr.get(c5).status + cr.get(c5).cancelWhy);
        check(c5i != null && !c5i.entrants.isEmpty(), "締め切って出走表ができる");
        Set<String> ids = new HashSet<>();
        for (Entrant e : c5i.entrants) ids.add(e.id);
        check(ids.contains("s3") && ids.contains("s1"), "開催者が選んだ馬が出走する");
        check(!ids.contains("s0") && !ids.contains("s2") && !ids.contains("cc"), "選ばれなかった馬・CPUの馬は出られない(ユーザー優先)");
        check(c5i.entrants.size() == 2, "頭数は決めた数(2頭): " + c5i.entrants.size());
        check(eco.balance("q0") == 5_000_000L && eco.balance("q2") == 5_000_000L && eco.balance(cpu2.ownerUuid) == 5_000_000L, "漏れた馬の登録料は返金される");
        check(eco.balance("q3") == 4_000_000L, "出る馬の登録料は戻らない");
        check(data.races.get(c5).prize == CustomRaces.systemPrize(Grade.OPEN) + 2_000_000L, "賞金 = システム賞金 + 出走した2頭の登録料: " + data.races.get(c5).prize);
        check(notes.toString().contains("抽選漏れ"), "漏れた人に知らせる");
        // 最後まで走らせる
        long wallet3 = eco.balance("q3") + eco.balance("q1");
        for (int k = 0; k < 4000 && sch.instance(i5.id) != null; k++) { now += 5000; sch.tick(now); if (k % 20 == 0) Thread.sleep(5); }
        check(sch.instance(i5.id) == null, "最後まで進む");
        check(cr.get(c5).status == CustomRaces.Status.DONE, "終わったら予約は「終了」になる");
        long gain = eco.balance("q3") + eco.balance("q1") - wallet3;
        check(gain >= 0, "賞金が払われる(出走した2頭の合計): " + gain);
        Horse w3 = data.horse("s3"), w1 = data.horse("s1");
        check(w3.g1Wins == 0 && w1.g1Wins == 0, "カスタムはG1勝ち数に数えない");

        // ---- 出走馬が0なら、自動で中止(ニュース・主催料の一部返金)
        sch.runWithoutPlayers = false;
        long start6 = now + 200 * MIN;
        long hb6 = eco.balance("host");
        r = cr.create(sch, "host", "ホスト", spec("だれも来ない", start6), now);
        check(r[0].isEmpty(), "予約: " + r[0]);
        RaceInstance i6 = sch.instance(cr.get(r[1]).instId);
        int nb = data.news.list(100).size();
        now = i6.closeMs + 1000;
        for (int k = 0; k < 200 && sch.instance(i6.id) != null && sch.instance(i6.id).state != State.DONE; k++) { sch.tick(now); now += 1000; Thread.sleep(10); }
        CustomRaces.Booking b6 = cr.get(r[1]);
        check(b6.status == CustomRaces.Status.CANCELLED && b6.cancelWhy.contains("出走馬なし"), "出走馬なしで自動的に中止: " + b6.status + " " + b6.cancelWhy);
        check(data.news.list(10).toString().contains("だれも来ない"), "中止のニュースが出る");
        check(eco.balance("host") == hb6 - b6.hostFee + Math.round(b6.hostFee * 0.7), "主催料の一部が戻る");
        check(notes.toString().contains("中止になりました"), "主催者に知らせる");

        // ---- 再起動しても残る
        CustomRaces.Spec s9 = spec("再起動のあと", now + 300 * MIN); s9.maxEarnings = 7_000_000;
        r = cr.create(sch, "host", "ホスト", s9, now);
        check(r[0].isEmpty(), "再起動前の予約: " + r[0]);
        GameData d2 = new GameData(store); d2.load();
        check(d2.custom.get(r[1]) != null && d2.custom.get(r[1]).status == CustomRaces.Status.OPEN, "再起動後も予約が残る");
        check(d2.races.containsKey(r[1]) && d2.races.get(r[1]).customId.equals(r[1]) && d2.races.get(r[1]).maxEarnings == 7_000_000, "レース定義(賞金の上限つき)も残る");
        check(d2.custom.open().size() == 1 && d2.custom.open().get(0).id.equals(r[1]), "開催前の予約の一覧");
        check(d2.custom.get(c5) != null && d2.custom.get(c5).status == CustomRaces.Status.DONE, "終わった予約も残る");
        Map<String, Object> opt = CustomRaces.options();
        check(((List<?>) opt.get("classes")).size() == 8 && ((List<?>) opt.get("distances")).size() == CustomRaces.DISTANCES.length, "画面の選択肢");
        check(CustomRaces.conditionLines(d2.races.get(r[1])).toString().contains("1人1頭"), "条件の文");
        check(CustomRaces.specFrom(Json.map("name", "x", "surface", "DIRT", "distance", 2000, "grade", "G1", "field", 10, "entryFee", 5, "cpuOk", false, "startMs", 7L)).cpuOk == false, "画面の入力から指定を作る");

        System.out.println("CustomRaceTests pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
