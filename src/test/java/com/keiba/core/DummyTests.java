package com.keiba.core;

import com.keiba.core.DummyHorse.Cls;
import com.keiba.core.Enums.*;

import java.nio.file.*;
import java.util.*;

/** ダミー馬(クラス別の穴埋め馬): 事前データ・強さの設計・出走枠の埋め方・設定・永続化。 */
public class DummyTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static RaceInstance inst(String raceId, long seed) {
        RaceInstance i = new RaceInstance(); i.id = "t" + seed; i.raceId = raceId; i.venueId = "tokyo"; i.seed = seed; return i;
    }
    static int count(RaceInstance i, String prefix) { int n = 0; for (Entrant e : i.entrants) if (e.id.startsWith(prefix)) n++; return n; }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-dm"));
        GameData data = new GameData(store); data.load();
        Venue venue = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");

        // ---- 事前データ
        check(data.dummies.size() == 800 && data.dummies.values().stream().filter(d -> d.cls != Cls.UNDERGROUND).count() == 700, "ダミー馬が事前に800体(通常7クラス×100+地下100)入っている: " + data.dummies.size());
        Map<Cls, List<DummyHorse>> by = new EnumMap<>(Cls.class);
        for (DummyHorse d : data.dummies.values()) if (d.cls != Cls.UNDERGROUND) by.computeIfAbsent(d.cls, k -> new ArrayList<>()).add(d);
        boolean hundred = true; for (Cls c : Cls.values()) if (c != Cls.UNDERGROUND && by.getOrDefault(c, List.of()).size() != 100) hundred = false;
        check(hundred, "新馬・未勝利・マイナー・ローカル・G3・G2・G1 が100体ずつ");
        check(new HashSet<>(data.dummies.values().stream().map(d -> d.name).toList()).size() == 800, "名前は全員ちがう");
        double prev = 0; boolean up = true; boolean weak = true;
        StringBuilder avgs = new StringBuilder();
        for (Cls c : Cls.values()) {
            if (c == Cls.UNDERGROUND) continue;
            double avg = by.get(c).stream().mapToInt(d -> d.stats.total() / 5).average().orElse(0);
            avgs.append(c.label).append(Math.round(avg)).append(' ');
            if (avg <= prev) up = false; prev = avg;
            // そのクラスのCOM馬の標準より弱い方(平均が標準の80〜95%、9割の馬が標準未満)
            long below = by.get(c).stream().filter(d -> d.stats.total() / 5 < c.baseLevel).count();
            if (!(avg >= c.baseLevel * 0.80 && avg <= c.baseLevel * 0.95 && below >= 75)) weak = false;
        }
        check(up, "クラスが上がるほど能力の平均が高い (" + avgs + ")");
        check(weak, "同じクラスの中では弱い方(平均が標準の80〜95%・4分の3以上が標準未満)");
        check(by.get(Cls.G1).stream().allMatch(d -> d.stats.total() / 5 > by.get(Cls.MAIDEN).stream().mapToInt(x -> x.stats.total() / 5).min().getAsInt()), "G1のダミー馬は、最弱の未勝利ダミーより強い");
        check(by.get(Cls.G1).stream().mapToInt(d -> d.skills.size()).average().getAsDouble() > by.get(Cls.MAIDEN).stream().mapToInt(d -> d.skills.size()).average().getAsDouble(), "上のクラスほどスキルが多い");
        List<DummyHorse> again = Dummies.defaults(100, data.skills);
        check(again.get(5).name.equals(data.dummies.get(again.get(5).id).name) && again.get(650).stats.total() == data.dummies.get(again.get(650).id).stats.total(), "事前データは毎回同じ顔ぶれ");

        // ---- クラスの決まり方
        check(Cls.of(data.races.get("maiden_t1")) == Cls.DEBUT && Cls.of(data.races.get("maiden_3yo")) == Cls.MAIDEN, "新馬戦→新馬 / 未勝利戦→未勝利");
        check(Cls.of(data.races.get("cond_1w")) == Cls.MINOR && Cls.of(data.races.get("cent_cond_1w")) == Cls.MINOR, "条件戦・マイナーローカル→マイナー");
        check(Cls.of(data.races.get("cent_open_a")) == Cls.LOCAL && Cls.of(data.races.get("local_open_a")) == Cls.LOCAL, "ローカル・オープン→ローカル");
        check(Cls.of(data.races.get("local_g3_a")) == Cls.G3 && Cls.of(data.races.get("local_g2_a")) == Cls.G2 && Cls.of(data.races.get("eikan_derby")) == Cls.G1, "G3/G2/G1");

        // ---- 出走枠の埋め方
        RaceDef g1 = data.races.get("mile_champ");
        RaceInstance r1 = inst("mile_champ", 11);
        RaceFactory.closeEntries(r1, g1, venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, 0, 3600_000L);
        int target = r1.entrants.size();
        check(target >= g1.minField && target <= g1.maxField, "頭数は規定の範囲 " + target);
        check(count(r1, "dmy:") == target && count(r1, "com:") == 0, "プレイヤー馬がいなければ、全員ダミー馬で埋まる");
        check(new HashSet<>(r1.entrants.stream().map(e -> e.name).toList()).size() == target, "同じ馬は2回出ない");
        boolean allG1 = true; for (Entrant e : r1.entrants) { DummyHorse d = data.dummies.get(e.id.substring(4)); if (d == null || d.cls != Cls.G1) allG1 = false; }
        check(allG1, "G1にはG1クラスのダミー馬が出る");
        check(r1.entries.stream().allMatch(e -> e.com) && r1.entries.size() == target, "出走表のエントリーはCPU扱い");
        RaceInstance r1b = inst("mile_champ", 11);
        RaceFactory.closeEntries(r1b, g1, venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, 0, 3600_000L);
        boolean same = r1b.entrants.size() == target; for (int k = 0; same && k < target; k++) same = r1.entrants.get(k).id.equals(r1b.entrants.get(k).id) && r1.entrants.get(k).stats.total() == r1b.entrants.get(k).stats.total();
        check(same, "同じシードなら同じ顔ぶれ(結果を再現できる)");
        RaceInstance r1c = inst("mile_champ", 12);
        RaceFactory.closeEntries(r1c, g1, venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, 0, 3600_000L);
        check(!r1c.entrants.stream().map(e -> e.id).toList().equals(r1.entrants.stream().map(e -> e.id).toList()), "シードが違えば顔ぶれも変わる");

        // プレイヤー馬がいれば、そのあとに足す
        Horse h = new Horse(); h.id = "hp1"; h.name = "プレイヤー号"; h.sex = Sex.COLT; h.birthMs = 0; h.ownerUuid = "u1"; h.ownerName = "Alex";
        h.stats = new Stats(500, 500, 500, 500, 500); h.location = Location.FARM;
        RaceDef mai = data.races.get("maiden_3yo");
        RaceInstance r2 = inst("maiden_3yo", 21);
        RaceInstance.Entry en = new RaceInstance.Entry(); en.horseId = "hp1"; en.ownerUuid = "u1"; en.ownerName = "Alex"; r2.entries.add(en);
        Map<String, Horse> hm = new HashMap<>(); hm.put("hp1", h);
        RaceFactory.closeEntries(r2, mai, venue, hm, new ArrayList<>(), data.dummies.values(), data.skills, 1_000_000L, 3600_000L);
        check(r2.entrants.stream().anyMatch(e -> e.id.equals("hp1")) && count(r2, "dmy:") >= mai.minField - 1, "プレイヤー馬のほかを、未勝利のダミー馬が埋める");
        check(r2.entrants.stream().filter(e -> e.id.startsWith("dmy:")).allMatch(e -> data.dummies.get(e.id.substring(4)).cls == Cls.MAIDEN), "未勝利戦には未勝利クラスだけ");

        // 管理画面で作ったCPU馬(ライバル)が先、ダミーはそのあと
        CpuHorseDef rival = new CpuHorseDef(); rival.id = "rv"; rival.name = "ライバル号"; rival.raceIds.add("mile_champ");
        RaceInstance r3 = inst("mile_champ", 31);
        RaceFactory.closeEntries(r3, g1, venue, new HashMap<>(), new ArrayList<>(List.of(rival)), data.dummies.values(), data.skills, 0, 3600_000L);
        check(count(r3, "cpu:") == 1 && count(r3, "dmy:") == r3.entrants.size() - 1, "指定のライバル馬が先に入り、残りをダミー馬が埋める");

        // 強さの設定が効く
        TradeSettings.set("race.comScale", 0.5);
        RaceInstance r4 = inst("mile_champ", 11);
        RaceFactory.closeEntries(r4, g1, venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, 0, 3600_000L);
        double s1 = r1.entrants.stream().mapToInt(e -> e.stats.total()).average().getAsDouble(), s4 = r4.entrants.stream().mapToInt(e -> e.stats.total()).average().getAsDouble();
        check(s4 < s1 * 0.6 && s4 > s1 * 0.4, "race.comScale=0.5 ならダミー馬の能力も半分ほど (" + Math.round(s1) + "→" + Math.round(s4) + ")");
        TradeSettings.reset();

        // 使わない設定・プールが空のとき
        TradeSettings.set("dummy.enabled", 0);
        RaceInstance r5 = inst("mile_champ", 41);
        RaceFactory.closeEntries(r5, g1, venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, 0, 3600_000L);
        check(count(r5, "dmy:") == 0 && count(r5, "com:") == r5.entrants.size(), "dummy.enabled=0 ならその場でCOM馬を作る");
        TradeSettings.reset();
        RaceInstance r6 = inst("mile_champ", 42);
        RaceFactory.closeEntries(r6, g1, venue, new HashMap<>(), new ArrayList<>(), new ArrayList<DummyHorse>(), data.skills, 0, 3600_000L);
        check(count(r6, "com:") == r6.entrants.size() && r6.entrants.size() >= g1.minField, "ダミー馬が1体もいなくても、COM馬で埋まる");
        List<DummyHorse> few = new ArrayList<>(by.get(Cls.G1).subList(0, 3));
        RaceInstance r7 = inst("mile_champ", 43);
        RaceFactory.closeEntries(r7, g1, venue, new HashMap<>(), new ArrayList<>(), few, data.skills, 0, 3600_000L);
        check(count(r7, "dmy:") == 3 && count(r7, "com:") == r7.entrants.size() - 3, "ダミー馬が足りなければ、足りないぶんだけCOM馬");

        // 馬場・距離が合う馬が選ばれやすい
        DummyHorse turf = by.get(Cls.G1).get(0), dirt = by.get(Cls.G1).get(1);
        List<DummyHorse> two = new ArrayList<>(); 
        DummyHorse t = DummyHorse.fromMap(turf.toMap()); t.id = "tt"; t.name = "芝巧者"; t.apt.turf = Apt.A; t.apt.dirt = Apt.G; t.apt.mile = Apt.A;
        DummyHorse dd = DummyHorse.fromMap(dirt.toMap()); dd.id = "dd"; dd.name = "砂巧者"; dd.apt.turf = Apt.G; dd.apt.dirt = Apt.A; dd.apt.mile = Apt.A;
        two.add(t); two.add(dd);
        int tt = 0; Rng rng = new Rng(1);
        for (int k = 0; k < 400; k++) { List<DummyHorse> p = Dummies.pick(two, g1, Surface.TURF, 1, rng, new HashSet<>()); if (p.get(0).id.equals("tt")) tt++; }
        check(tt > 280, "芝のレースには芝が得意なダミー馬が選ばれやすい (" + tt + "/400)");

        // ---- 追加・削除と永続化
        String id = Dummies.nextId(data.dummies.values(), Cls.G3);
        check(id.equals("d_g3_101"), "次のIDは番号の続き " + id);
        data.deleteDummy("d_g3_001");
        GameData data2 = new GameData(store); data2.load();
        check(data2.dummies.size() == 799 && !data2.dummies.containsKey("d_g3_001"), "削除は保存され、再読み込みしても戻らない(1度きりの事前追加)");
        for (DummyHorse d : new ArrayList<>(data2.dummies.values())) if (d.cls == Cls.G2) data2.deleteDummy(d.id);
        GameData data3 = new GameData(store); data3.load();
        check(data3.dummies.values().stream().noneMatch(d -> d.cls == Cls.G2), "クラスを空にしても、勝手に補充されない");
        check(data3.seedDummies(100) == 101, "「入れ直す」は足りないぶんだけ入れる(G2の100体+消した1体) → " + data3.dummies.size());

        // 再作成: 設定で強さが変わる
        TradeSettings.set("dummy.levelRatio", 0.7);
        List<DummyHorse> weaker = Dummies.defaults(30, data.skills);
        double w = weaker.stream().filter(d -> d.cls == Cls.G3).mapToInt(d -> d.stats.total() / 5).average().getAsDouble();
        double n = by.get(Cls.G3).stream().mapToInt(d -> d.stats.total() / 5).average().getAsDouble();
        check(w < n * 0.9, "dummy.levelRatio を下げると、作り直したダミー馬が弱くなる (" + Math.round(n) + "→" + Math.round(w) + ")");
        TradeSettings.reset();
        boolean reg = false; for (Object o : TradeSettings.describe()) if (((Map<?, ?>) o).get("key").equals("dummy.levelRatio")) reg = true;
        check(reg && "ダミー馬".equals(TradeSettings.def("dummy.levelRatio").group), "dummy.* が「ダミー馬」グループとして管理画面の設定に出る");

        // 変換
        DummyHorse sample = by.get(Cls.LOCAL).get(0);
        DummyHorse back = DummyHorse.fromMap(sample.toMap());
        check(back.name.equals(sample.name) && back.stats.total() == sample.stats.total() && back.cls == sample.cls && back.skills.equals(sample.skills), "保存して読み戻しても同じ");
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
