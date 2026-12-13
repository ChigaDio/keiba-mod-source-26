package com.keiba.core;

import com.keiba.core.Enums.*;

import java.nio.file.*;
import java.util.*;

/** 馬名(500種類以上)・実況の言い回し・ニュースの種類。 */
public class WordsTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static List<String> kinds(GameData data) { List<String> k = new ArrayList<>(); for (Object o : data.news.list(500)) k.add(Json.str((Map<String, Object>) o, "kind", "")); return k; }

    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        // ---------------------------------------------------------------- 馬名
        List<String> all = HorseNames.all();
        check(all.size() >= 500, "馬名が500種類以上: " + all.size());
        check(new HashSet<>(all).size() == all.size(), "馬名に重複がない");
        boolean fmt = true; for (String n : all) if (!n.matches("[ァ-ヶー]{2,9}")) { fmt = false; System.out.println("  bad name " + n); }
        check(fmt, "全部カタカナ2〜9文字");
        Set<String> real = Set.of("ディープインパクト", "オグリキャップ", "ナリタブライアン", "シンボリルドルフ", "ディープスカイ", "ウオッカ", "ダイワスカーレット", "アーモンドアイ", "イクイノックス", "スペシャルウィーク", "グラスワンダー", "ハイペリオン");
        check(all.stream().noneMatch(real::contains), "実在の名馬の名前は入れていない");
        Rng r = new Rng(7); Set<String> used = new HashSet<>(); int got = 0;
        for (int i = 0; i < all.size(); i++) { if (HorseNames.pick(r, used) != null) got++; }
        check(got == all.size() && HorseNames.pick(r, used) == null, "使い切るまで重複せず、使い切ったら null");
        Set<String> gen = new HashSet<>(); Set<String> u2 = new HashSet<>(); Rng r2 = new Rng(99); int fromPool = 0;
        Set<String> pool = new HashSet<>(all);
        for (int i = 0; i < 1500; i++) { String n = ComHorses.name(r2, u2); gen.add(n); if (pool.contains(n)) fromPool++; }
        check(gen.size() == 1500, "COM馬の名前を1500頭ぶん作っても重複なし: " + gen.size());
        check(fromPool > 500 && fromPool < 1100, "考えた名前と組み合わせ名がまざる(プール由来 " + fromPool + "/1500)");
        check(new Rng(5).nextLong() == new Rng(5).nextLong() && ComHorses.name(new Rng(3), new HashSet<>()).equals(ComHorses.name(new Rng(3), new HashSet<>())), "同じ乱数なら同じ名前");

        Store store = new JsonFileStore(Files.createTempDirectory("keiba-words"));
        GameData data = new GameData(store); data.load();
        List<String> dn = new ArrayList<>(); for (DummyHorse d : data.dummies.values()) dn.add(d.name);
        long curated = dn.stream().filter(pool::contains).count();
        check(dn.size() == 800 && new HashSet<>(dn).size() == 800, "ダミー馬800体(通常700+地下100)の名前は全部ちがう");
        check(curated >= 350, "ダミー馬の名前の半分以上は考えた名前: " + curated);
        long distinctKinds = dn.stream().map(n -> n.length()).distinct().count();
        check(distinctKinds >= 6, "名前の長さがばらばら(" + distinctKinds + "通り)");

        // ---------------------------------------------------------------- 実況
        check(Announcer.phraseCount() >= 400, "実況の言い回しが400種類以上(基本104+追加300超): " + Announcer.phraseCount());
        Venue venue = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        Set<String> allLines = new HashSet<>(); Set<String> shapes = new HashSet<>();
        int orderOk = 0, orderBad = 0, orderRaces = 0, callLines = 0; boolean top6ok = true, kindOk = true;
        int races = 0; boolean ordered = true, det = true, hasEnd = true, noEmpty = true, noBrace = true, noDanglingComma = true;
        String[] rids = {"maiden_3yo", "maiden_t1"};
        List<RaceDef> defs = new ArrayList<>();
        for (RaceDef d : data.racesList()) if (d.grade != null) defs.add(d);
        Rng pickR = new Rng(1234);
        long yearMs = Training.CFG.yearMs;
        for (int i = 0; i < 40; i++) {
            RaceDef def = defs.get(pickR.nextInt(defs.size()));
            RaceInstance inst = new RaceInstance(); inst.id = "w" + i; inst.raceId = def.id; inst.venueId = "tokyo"; inst.seed = 5000 + i * 17L;
            try {
                RaceFactory.closeEntries(inst, def, venue, new HashMap<>(), new ArrayList<>(), data.dummies.values(), data.skills, 1_000_000L, yearMs);
                RaceFactory.Prepared p = RaceFactory.prepare(inst, def, venue, data.skills, new HashMap<>(), null, 1_000_000L, yearMs, 1, 1);
                if (p.commentary == null || p.commentary.isEmpty()) { hasEnd = false; continue; }
                races++;
                List<Announcer.Line> again = Announcer.generate(p.result, p.field, def.name, p.spec);
                if (again.size() != p.commentary.size()) det = false;
                else for (int k = 0; k < again.size(); k++) if (!again.get(k).text.equals(p.commentary.get(k).text) || again.get(k).time != p.commentary.get(k).time) det = false;
                double prev = -1;
                for (Announcer.Line l : p.commentary) {
                    if (l.time < prev) ordered = false; prev = l.time;
                    if (l.text.trim().isEmpty()) noEmpty = false;
                    if (l.text.contains("{") || l.text.contains("}")) { noBrace = false; System.out.println("  brace: " + l.text); }
                    if (l.text.endsWith("、")) { noDanglingComma = false; System.out.println("  dangling: " + l.text); }
                    allLines.add(l.text);
                    shapes.add(l.text.replaceAll("[ァ-ヶー一-龥]+", "◇"));
                }
                // 前から順に読み上げる実況: 全頭が前から順に1回ずつ出る/終盤は上位6頭だけ
                int nF = p.field.size();
                if (p.commentary.stream().noneMatch(l -> l.kind == 1)) kindOk = false;
                callLines += (int) p.commentary.stream().filter(l -> l.kind == 1).count();
                for (double frac : new double[]{0.3, 0.7}) {
                    double tt = p.result.winnerTime() * frac;
                    int[] ord = Announcer.orderAt(p.result, tt);
                    List<Announcer.Line> lst = new ArrayList<>();
                    Announcer.orderCall(lst, new Rng(11 + i), p.result, p.field, tt, ord, nF, true);
                    StringBuilder oc = new StringBuilder(); for (Announcer.Line l : lst) oc.append(l.text).append('\n');
                    int from = 0; boolean good = true;
                    for (int k = 0; k < nF; k++) { int ix = oc.indexOf(p.field.get(ord[k]).name, from); if (ix < 0) { good = false; break; } from = ix + p.field.get(ord[k]).name.length(); }
                    orderRaces++; if (good) orderOk++; else { orderBad++; System.out.println("  order call mismatch: " + oc.toString().replace('\n', '/')); }
                    List<Announcer.Line> top = new ArrayList<>();
                    Announcer.orderCall(top, new Rng(5), p.result, p.field, tt, ord, Math.min(6, nF), true);
                    StringBuilder ta = new StringBuilder(); for (Announcer.Line l : top) ta.append(l.text);
                    if (nF > 7 && ta.indexOf(p.field.get(ord[nF - 1]).name) >= 0 && !p.field.get(ord[nF - 1]).name.equals(p.field.get(ord[0]).name) && ta.indexOf(p.field.get(ord[nF - 1]).name, 0) >= 0 && ta.toString().contains("最後方")) top6ok = false;
                }
                Announcer.Line last = p.commentary.get(p.commentary.size() - 1);
                if (!(p.commentary.stream().anyMatch(l -> l.emphasis == 2))) hasEnd = false;
            } catch (RuntimeException ex) { check(false, "実況の生成で例外 " + ex); }
        }
        check(races >= 30, "40レースぶん実況を作れた: " + races);
        check(kindOk && callLines > races * 15, "どのレースにも前から順に読み上げる実況がある(1レース平均 " + (races == 0 ? 0 : callLines / races) + "行)");
        check(orderRaces > 50 && orderBad == 0, "読み上げは全頭が前から順に出る(" + orderOk + "/" + orderRaces + ")");
        check(top6ok, "終盤の読み上げは上位だけで、最後方は読まない");
        check(Announcer.gapText(0.2).equals("鼻面を並べて") && Announcer.gapText(2.4).equals("1馬身差で") && Announcer.gapText(100).equals("大きく離れて"), "差の言い方(馬身)");
        check(ordered, "実況は時刻順");
        check(det, "同じレースからは同じ実況");
        check(hasEnd, "どのレースにも決着の実況がある");
        check(noEmpty && noBrace, "空の行や置き換え忘れ({0}など)がない");
        check(noDanglingComma, "文末が「、」で終わらない");
        check(shapes.size() >= 40, "言い回しの型が40種類以上現れた: " + shapes.size());
        check(allLines.size() > 300, "40レースで実況の文が300種類以上: " + allLines.size());

        // ---------------------------------------------------------------- ニュース
        long now = System.currentTimeMillis();
        Horse mare = new Horse(); mare.id = "m1"; mare.name = "テストメア"; mare.ownerName = "Steve"; mare.sex = Sex.FILLY; mare.g1Wins = 1;
        Horse foal = new Horse(); foal.sex = Sex.COLT;
        data.records.announceBirth(mare, foal, now);
        check(kinds(data).contains("birth"), "G1馬の出産がニュースに載る");
        int before = data.news.list(500).size();
        Horse plain = new Horse(); plain.id = "m2"; plain.name = "ふつう"; plain.sex = Sex.FILLY; plain.wins = 0;
        data.records.announceBirth(plain, foal, now);
        check(data.news.list(500).size() == before, "勝っていない馬の出産は載せない");
        plain.wins = TradeSettings.i("news.birthMinWins");
        data.records.announceBirth(plain, foal, now);
        check(data.news.list(500).size() == before + 1, "規定の勝利数以上なら名牝として載る");

        // 連勝・初勝利・デビュー勝ち・圧勝・接戦・1番人気敗退
        RaceDef g1 = null; for (RaceDef d : data.racesList()) if (d.grade == Grade.G1) { g1 = d; break; }
        Horse w = new Horse(); w.id = "wh"; w.name = "連勝ホース"; w.ownerName = "Alex"; w.runs = 5; w.wins = 4;
        for (int i = 0; i < 4; i++) data.records.addHorseRecord("wh", Json.map("rank", 1, "race", "x"));
        check(data.records.winStreak("wh") == 4, "連勝数を数える");
        data.records.addHorseRecord("wh", Json.map("rank", 3, "race", "x"));
        for (int i = 0; i < 2; i++) data.records.addHorseRecord("wh", Json.map("rank", 1, "race", "x"));
        check(data.records.winStreak("wh") == 2, "途中で負けたら数えなおし");
        for (int i = 0; i < 2; i++) data.records.addHorseRecord("wh", Json.map("rank", 1, "race", "x"));
        data.records.announceExtras(g1, w, w.name, 1.5, true, "人気馬", 6, 12, false, "race:x", now);
        List<String> k = kinds(data);
        check(k.contains("streak") && k.contains("dominant") && k.contains("flop"), "連勝・圧勝・1番人気敗退が載る " + k);
        Horse deb = new Horse(); deb.id = "dh"; deb.name = "新馬勝ち"; deb.runs = 1; deb.wins = 1;
        data.records.announceExtras(g1, deb, deb.name, 0.01, true, "", 0, 10, false, "race:x", now);
        Horse fst = new Horse(); fst.id = "fh"; fst.name = "初勝利"; fst.runs = 4; fst.wins = 1;
        data.records.announceExtras(g1, fst, fst.name, 0.5, false, "", 0, 10, true, "race:x", now);
        k = kinds(data);
        check(k.contains("debut") && k.contains("first") && k.contains("photo"), "デビュー勝ち・初勝利・接戦が載る " + k);
        int c0 = data.news.list(500).size();
        data.records.announceExtras(g1, null, "", 0.5, false, "人気", 7, 6, false, "race:x", now);
        check(data.news.list(500).size() == c0, "頭数が少ないレースの人気馬の敗退は載せない(n=6)");
        TradeSettings.set("news.streakMin", 0);
        c0 = data.news.list(500).size();
        Horse s2 = new Horse(); s2.id = "wh"; s2.name = "連勝ホース"; s2.runs = 9; s2.wins = 6;
        data.records.announceExtras(g1, s2, s2.name, 0.5, false, "", 0, 10, true, "race:x", now);
        check(data.news.list(500).size() == c0, "news.streakMin=0 なら連勝は載せない");
        TradeSettings.reset();

        // 高額落札(売買・セール)
        Economy eco = new Economy(store); Trade trade = new Trade(data, eco);
        Horse sold = new Horse(); sold.id = "sh"; sold.name = "高額馬";
        trade.deal("u1", "u2", sold, TradeSettings.l("news.bigSale") + 1, "sale", now);
        trade.deal("u1", "u2", sold, TradeSettings.l("news.bigSale") + 1, "market", now);
        k = kinds(data);
        check(k.contains("sale") && k.contains("market"), "高額のセール落札・売買が載る");
        c0 = data.news.list(500).size();
        trade.deal("u1", "u2", sold, 100, "sale", now);
        check(data.news.list(500).size() == c0, "安い取引は載せない");
        for (String key : new String[]{"news.streakMin", "news.birthMinWins", "news.bigSale", "news.ranchLevel"}) check(TradeSettings.def(key) != null, "設定キーが実在: " + key);

        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
