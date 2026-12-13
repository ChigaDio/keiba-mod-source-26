package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** 勝負服・メンコ・ゼッケン、保存・出走表への反映、ダミー馬が年を取らないことの検証。 */
public class LiveryTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { model(); patterns(); saddle(); store(); entrants(); dummiesDontAge(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void model() {
        Livery.Silks s = new Livery.Silks();
        s.body = 0x123456; s.pattern = Livery.Pattern.DIAMOND; s.pattern2 = 0xABCDEF; s.sleeve = 0x111111; s.sleevePattern = Livery.SleevePattern.HOOPS; s.sleeve2 = 0x222222;
        s.cap = 0x333333; s.capPattern = Livery.CapPattern.DOT; s.cap2 = 0x444444;
        Livery.Silks r = Livery.Silks.fromMap(s.toMap());
        check(r.body == s.body && r.pattern == s.pattern && r.pattern2 == s.pattern2 && r.sleeve == s.sleeve && r.sleevePattern == s.sleevePattern && r.sleeve2 == s.sleeve2
                && r.cap == s.cap && r.capPattern == s.capPattern && r.cap2 == s.cap2, "勝負服の保存・復元");
        Livery.Silks c = Livery.Silks.fromCode(s.code());
        check(c.body == s.body && c.pattern == s.pattern && c.sleevePattern == s.sleevePattern && c.cap2 == s.cap2 && c.capPattern == s.capPattern, "コードの往復 " + s.code());
        check(s.code().split(":").length == 9, "コードは9項目");
        // 入力は信用しない
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("body", -1); bad.put("pattern", "<script>"); bad.put("sleeve", 0x7FFFFFFF); bad.put("capPattern", 12345); bad.put("pattern2", "x");
        Livery.Silks b = Livery.Silks.fromMap(bad);
        check(b.body == 0xFFFFFF && b.pattern == Livery.Pattern.SOLID && b.sleeve == 0xFFFFFF && b.capPattern == Livery.CapPattern.SOLID, "でたらめな入力は色を丸め、柄は無地にする");
        check(Livery.Silks.fromMap(null).pattern == Livery.Pattern.SOLID && Livery.Silks.fromCode("zz").pattern == Livery.Pattern.SOLID && Livery.Silks.fromCode(null) != null, "null・不正コードでも壊れない");
        Livery.Menko m = new Livery.Menko(); m.pattern = Livery.MenkoPattern.STRIPE; m.color = 0xFF0000; m.accent = 0x0000FF;
        Livery.Menko mr = Livery.Menko.fromMap(m.toMap()); Livery.Menko mc = Livery.Menko.fromCode(m.code());
        check(mr.pattern == m.pattern && mr.color == m.color && mr.accent == m.accent && mc.pattern == m.pattern && mc.accent == m.accent, "メンコの保存・復元・コード");
        check(!new Livery.Menko().present() && m.present(), "メンコは初期で着けない");
        check(!Livery.Menko.fromMap(Map.of("pattern", "???")).present(), "知らない柄のメンコは着けない");
    }

    static void patterns() {
        for (Livery.Pattern p : Livery.Pattern.values()) {
            int acc = 0, n = 0;
            for (int y = 0; y < 24; y++) for (int x = 0; x < 20; x++) { n++; if (Livery.accent(p, x, y, 20, 24)) acc++; }
            if (p == Livery.Pattern.SOLID) check(acc == 0, "無地は差し色なし");
            else check(acc > n * 0.08 && acc < n * 0.92, "柄 " + p + " は地の色と差し色が両方出る(" + acc + "/" + n + ")");
        }
        for (Livery.SleevePattern p : Livery.SleevePattern.values()) {
            int acc = 0; for (int y = 0; y < 20; y++) for (int x = 0; x < 8; x++) if (Livery.sleeveAccent(p, x, y, 8, 20)) acc++;
            check(p == Livery.SleevePattern.SOLID ? acc == 0 : acc > 10 && acc < 150, "袖の柄 " + p);
        }
        for (Livery.CapPattern p : Livery.CapPattern.values()) {
            int acc = 0; for (int y = 0; y < 9; y++) for (int x = 0; x < 16; x++) if (Livery.capAccent(p, x, y, 16, 9)) acc++;
            check(p == Livery.CapPattern.SOLID ? acc == 0 : acc > 5 && acc < 135, "帽子の柄 " + p);
        }
        for (Livery.MenkoPattern p : Livery.MenkoPattern.values()) {
            int acc = 0; for (int y = 0; y < 22; y++) for (int x = 0; x < 24; x++) if (Livery.menkoAccent(p, x, y, 24, 22)) acc++;
            check(p == Livery.MenkoPattern.NONE || p == Livery.MenkoPattern.SOLID ? acc == 0 : acc > 20 && acc < 500, "メンコの柄 " + p);
        }
        Livery.Silks s = new Livery.Silks(); s.body = 1; s.pattern2 = 2; s.pattern = Livery.Pattern.HALVED;
        check(s.bodyAt(0, 0, 10, 10) == 1 && s.bodyAt(9, 0, 10, 10) == 2, "胴の色は柄の判定どおり");
        // 自動の柄: 名前だけで決まり、地と差し色が見分けられる
        Set<String> codes = new HashSet<>();
        boolean contrastOk = true;
        for (int i = 0; i < 200; i++) {
            Livery.Silks x = Livery.auto("馬主" + i, 0), y = Livery.auto("馬主" + i, 0);
            if (!x.code().equals(y.code())) check(false, "自動の柄は毎回同じ");
            if (x.pattern != Livery.Pattern.SOLID && Math.abs(Livery.luminance(x.body) - Livery.luminance(x.pattern2)) < 90) contrastOk = false;
            codes.add(x.code());
        }
        check(contrastOk, "自動の柄は地と差し色の明るさが離れている");
        check(codes.size() > 150, "自動の柄は馬主ごとにばらける(" + codes.size() + "/200)");
        check(Livery.auto("a", 0xC62828).body == 0xC62828, "地の色を指定できる");
    }

    static void saddle() {
        int[] expect = {0xFFFFFF, 0x111111, 0xE53935, 0x1E88E5, 0xFDD835, 0x43A047, 0xFB8C00, 0xF48FB1};
        for (int g = 1; g <= 8; g++) check(Livery.SaddleCloth.color(g) == expect[g - 1], "ゼッケン " + g + "枠");
        check(Livery.SaddleCloth.color(9) == expect[0] && Livery.SaddleCloth.color(0) == expect[0] && Livery.SaddleCloth.color(-5) == expect[0], "範囲外は1枠から繰り返す");
        check(Livery.SaddleCloth.numberColor(1) == 0x111111 && Livery.SaddleCloth.numberColor(2) == 0xFFFFFF && Livery.SaddleCloth.numberColor(5) == 0x111111, "数字は読める色");
        Set<Integer> d = new HashSet<>(); for (int g = 1; g <= 8; g++) d.add(Livery.SaddleCloth.color(g));
        check(d.size() == 8, "8枠は全部ちがう色");
    }

    static GameData fresh() throws Exception {
        GameData data = new GameData(new JsonFileStore(Files.createTempDirectory("keiba-livery"))); data.load(); return data;
    }

    static void store() throws Exception {
        TradeSettings.reset();
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Ranch ranch = new Ranch(data, eco);
        long now = System.currentTimeMillis();
        Horse h = StarterHorses.foal(5, Enums.Sex.COLT, now - 3 * Training.CFG.yearMs, "lv-h1", data.skills);
        h.ownerUuid = "u1"; h.ownerName = "Steve"; h.name = "メンコ馬"; data.saveHorse(h);
        Horse other = StarterHorses.foal(6, Enums.Sex.COLT, now - 3 * Training.CFG.yearMs, "lv-h2", data.skills);
        other.ownerUuid = "u2"; other.ownerName = "Alex"; other.name = "他人馬"; data.saveHorse(other);

        check(data.silksOf("u1") == null, "登録前は null");
        Map<String, Object> in = new Livery.Silks().toMap(); in.put("body", 0x00FF00); in.put("pattern", "CHEVRON");
        check(ranch.setSilks("u1", in).ok, "勝負服を保存");
        check(data.silksOf("u1").body == 0x00FF00 && data.silksOf("u1").pattern == Livery.Pattern.CHEVRON && data.silksOf("u2") == null, "本人のぶんだけ保存される");
        check(!ranch.setSilks("u1", null).ok && !ranch.setSilks("", in).ok, "内容なし・本人不明は失敗");
        check(ranch.resetSilks("u1").ok && data.silksOf("u1") == null, "初期に戻す");

        Map<String, Object> mk = Livery.Menko.fromMap(Map.of("pattern", "DOT", "color", 0xFFFFFF, "accent", 0xFF0000)).toMap();
        check(ranch.setMenko("u1", "lv-h1", mk).ok, "メンコを保存");
        check(data.horse("lv-h1").menko.pattern == Livery.MenkoPattern.DOT, "馬にメンコが付く");
        check(!ranch.setMenko("u1", "lv-h2", mk).ok && !data.horse("lv-h2").menko.present(), "他人の馬のメンコは変えられない");
        // 再読込しても残る
        GameData again = new GameData(data.store); again.load();
        check(again.horse("lv-h1").menko.pattern == Livery.MenkoPattern.DOT && again.horse("lv-h1").menko.accent == 0xFF0000, "再読込しても残る");
        check(ranch.setMenko("u1", "lv-h1", Map.of("pattern", "NONE")).ok && !data.horse("lv-h1").menko.present(), "メンコを外せる");
        ranch.setMenko("u1", "lv-h1", mk);
        Map<String, Object> scr = ranch.liveryScreen("u1", "Steve");
        check(!Json.b(scr, "registered", true) && Json.list(scr, "horses").size() == 1 && Json.list(scr, "cloth").size() == 8, "編集画面のデータ");
        check(Json.obj(scr, "options").get("palette") != null, "選択肢が付く");
    }

    static void entrants() throws Exception {
        TradeSettings.reset();
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Ranch ranch = new Ranch(data, eco);
        long now = System.currentTimeMillis();
        Horse h = StarterHorses.foal(7, Enums.Sex.FILLY, now - 3 * Training.CFG.yearMs, "lv-e1", data.skills);
        h.ownerUuid = "u9"; h.ownerName = "Herobrine"; h.name = "出走馬"; data.saveHorse(h);
        Rng rng = new Rng(1);
        Entrant e = RaceFactory.fromHorse(h, Enums.Style.SENKO, rng); e.ownerName = "Herobrine"; e.number = 3; e.gate = 3;
        Entrant com = ComHorses.build(500, false, 0.3, Enums.Surface.TURF, 1600, rng, data.skills, new HashSet<>()); com.number = 2; com.gate = 2;
        check(e.silkOwner.equals("u9"), "出走馬に勝負服の持ち主が入る");
        List<Entrant> field = new ArrayList<>(List.of(e, com));
        data.applyLiveries(field);
        check(e.silkDesign != null && com.silkDesign != null, "全員に勝負服が付く");
        String auto = e.silkDesign.code();
        data.applyLiveries(field);
        check(e.silkDesign.code().equals(auto), "もう一度適用しても同じ");
        // 登録した勝負服が使われる
        Map<String, Object> in = new Livery.Silks().toMap(); in.put("body", 0x0000FF); in.put("pattern", "STAR"); in.put("pattern2", 0xFFFF00);
        ranch.setSilks("u9", in);
        Entrant e2 = RaceFactory.fromHorse(h, Enums.Style.SENKO, new Rng(2)); e2.ownerName = "Herobrine"; e2.gate = 1;
        data.applyLiveries(new ArrayList<>(List.of(e2)));
        check(e2.silkDesign.pattern == Livery.Pattern.STAR && e2.silks == 0x0000FF, "登録した勝負服を着る");
        // COM馬は名前で決まるので、同じ馬は同じ柄
        Entrant c2 = com.copy(); c2.silkDesign = null; data.applyLiveries(new ArrayList<>(List.of(c2)));
        check(c2.silkDesign.code().equals(com.silkDesign.code()), "COM馬の柄は名前で決まる");
        // 保存形式の往復(出走表は永続化される)
        Entrant back = Entrant.fromMap(e2.toMap());
        check(back.silkDesign != null && back.silkDesign.pattern == Livery.Pattern.STAR && back.silkOwner.equals("u9"), "出走馬の保存・復元(勝負服)");
        h.menko = Livery.Menko.fromMap(Map.of("pattern", "CHECK", "color", 0xFFFFFF, "accent", 0x00AA00));
        Entrant e3 = RaceFactory.fromHorse(h, Enums.Style.SENKO, new Rng(3));
        check(e3.menko != null && e3.menko.pattern == Livery.MenkoPattern.CHECK && e3.menkoCode().startsWith("4:"), "メンコが出走馬に付く");
        Entrant back3 = Entrant.fromMap(e3.toMap());
        check(back3.menko != null && back3.menko.pattern == Livery.MenkoPattern.CHECK, "メンコの保存・復元");
        check(Entrant.fromMap(com.toMap()).menko == null, "メンコなしは null のまま");
        // 古い保存データ(勝負服の柄なし)も読める
        Map<String, Object> old = com.toMap(); old.remove("silkDesign"); old.remove("menko"); old.remove("silkOwner");
        check(Entrant.fromMap(old).silkDesign == null && Entrant.fromMap(old).silksOrPlain().body == com.silks, "古い保存データも読める");
        // 結果の画面用の項目
        check(com.silkCode().split(":").length == 9 && e.menkoCode().isEmpty(), "画面用のコード");
    }

    @SuppressWarnings("unchecked")
    static void dummiesDontAge() throws Exception {
        TradeSettings.reset();
        GameData data = fresh();
        check(data.dummies.size() >= 700, "ダミー馬は事前に700体 " + data.dummies.size());
        for (DummyHorse d : data.dummies.values()) {
            for (String k : d.toMap().keySet()) if (k.toLowerCase().contains("age") || k.toLowerCase().contains("birth") || k.toLowerCase().contains("born") || k.equals("retired") || k.equals("deceased")) { check(false, "ダミー馬に年齢の項目がある: " + k); break; }
            break;
        }
        Map<String, String> before = new TreeMap<>();
        for (DummyHorse d : data.dummies.values()) before.put(d.id, Json.write(d.toMap()));
        // 10年ぶんの時間を進めながら、毎月レースの出走枠をダミー馬で埋める
        Venue venue = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        long year = Training.CFG.yearMs;
        int used = 0; Map<String, Integer> statsSeen = new HashMap<>();
        String[] races = {"maiden_t1", "maiden_3yo", "cond_1w", "mile_champ"};
        for (int k = 0; k < 120; k++) {
            RaceInstance in = new RaceInstance(); in.id = "x" + k; in.raceId = races[k % 4]; in.venueId = "tokyo"; in.seed = 100 + k;
            RaceFactory.closeEntries(in, data.races.get(in.raceId), venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, k * year / 12, year);
            for (Entrant e : in.entrants) if (e.id.startsWith("dmy:")) {
                used++;
                int tot = e.stats.total();
                Integer prev = statsSeen.put(e.id, tot);
                if (prev != null && prev != tot) check(false, "同じダミー馬の能力が時間で変わった " + e.id);
            }
        }
        check(used > 300, "この間にダミー馬が実際にたくさん出走した(" + used + "頭)");
        check(!statsSeen.isEmpty(), "出走したダミー馬の能力は、10年たっても同じ");
        Map<String, String> after = new TreeMap<>();
        for (DummyHorse d : data.dummies.values()) after.put(d.id, Json.write(d.toMap()));
        check(before.equals(after), "10年ぶんの時間が過ぎてもダミー馬は変わらない(年を取らない・引退しない・消えない)");
        // 保存されたものも同じ
        GameData reload = new GameData(data.store); reload.load();
        Map<String, String> disk = new TreeMap<>();
        for (DummyHorse d : reload.dummies.values()) disk.put(d.id, Json.write(d.toMap()));
        check(before.equals(disk), "保存されたダミー馬も変わらない");
        // 年齢を持つ「馬」の中にダミー馬は混ざらない
        for (Horse h : data.allHorses()) if (h.id.startsWith("dmy") || h.id.startsWith("d_")) check(false, "ダミー馬が馬の一覧に入っている " + h.id);
        check(true, "ダミー馬は馬の一覧(年を取る馬)に入らない");
    }
}
