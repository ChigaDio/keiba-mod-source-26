package com.keiba.core;

import com.keiba.core.Jobs.*;

import java.nio.file.Files;
import java.util.*;

/** 第11版: 野生馬の成長タイプ・特殊な姿・最大数、交配での姿の遺伝、見立て(ぼんやり表示)、馬探放牧ブロックの名簿。 */
public class Job11Tests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("Job11Tests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static GameData fresh() throws Exception {
        TradeSettings.reset(); Ops.reset();
        GameData data = new GameData(new JsonFileStore(Files.createTempDirectory("keiba-j11"))); data.load();
        return data;
    }

    static void run() throws Exception {
        spawnSettings();
        looks();
        breeding();
        fuzzy();
        paddock();
        slotArtTool();
    }

    // ---------------------------------------------------------------- 出現の設定
    static void spawnSettings() throws Exception {
        GameData d = fresh();
        long now = 1_000_000L;
        check(TradeSettings.def("wild.perPoint") != null && TradeSettings.def("wild.perPoint").max >= 32, "1地点の最大数は32まで");
        check(TradeSettings.def("wild.maxTotal") != null, "全体の上限の設定がある");
        for (int i = 0; i < 5; i++) check(TradeSettings.def("wild.growth." + i) != null, "成長タイプの重み " + i);
        check(TradeSettings.def("wild.look.none") != null && TradeSettings.def("wild.look.dragon") != null && TradeSettings.def("wild.look.variants") != null, "姿の重み・色違いの数");
        for (DummyLook lk : DummyLook.values()) if (lk != DummyLook.NONE) check(TradeSettings.def("wild.look." + lk.name().toLowerCase()) != null, "姿の重み: " + lk.name());
        check(!WildSpawn.overridable("wild.maxTotal") && !WildSpawn.overridable("wild.look.variants") && WildSpawn.overridable("wild.growth.0"), "全体だけの設定は地点で上書きできない");

        // 1地点の最大数 12 で、12頭出る
        TradeSettings.set("wild.perPoint", 12);
        WildSpawn.Point p = d.wild.addPoint("A", "minecraft:overworld", 0, 64, 0, now);
        d.wild.fillNow(p.id, now);
        check(d.wild.point(p.id).wilds.size() == 12, "perPoint=12 で12頭: " + d.wild.point(p.id).wilds.size());
        // 全体の上限
        TradeSettings.set("wild.maxTotal", 15);
        WildSpawn.Point q = d.wild.addPoint("B", "minecraft:overworld", 100, 64, 0, now);
        d.wild.fillNow(q.id, now);
        check(d.wild.totalWilds() <= 15, "全体の上限を超えない: " + d.wild.totalWilds());
        check(d.wild.totalWilds() == 15, "上限まで出る: " + d.wild.totalWilds());

        // 成長タイプの重み: 晩成だけにすると全員晩成
        TradeSettings.set("wild.maxTotal", 500);
        for (int i = 0; i < 5; i++) TradeSettings.set("wild.growth." + i, i == 4 ? 100 : 0);
        d.wild.rerollAll(p.id, now + 1);
        boolean allLate = true; for (WildSpawn.Wild w : d.wild.point(p.id).wilds) allLate &= w.horse.growth == Enums.Growth.LATE;
        check(allLate && !d.wild.point(p.id).wilds.isEmpty(), "成長タイプの重みで晩成だけになる");
        // 重みの割合が画面用に出る
        double[] gr = d.wild.growthRates(d.wild.point(p.id));
        check(Math.abs(gr[4] - 1.0) < 1e-9, "成長タイプの割合: 晩成 100%");
        // 地点ごとの上書き
        d.wild.setOverride(p.id, "wild.growth.0", 400.0);
        d.wild.setOverride(p.id, "wild.growth.4", 0.0);
        check(Math.abs(d.wild.growthRates(d.wild.point(p.id))[0] - 1.0) < 1e-9, "地点だけの上書きが効く");
        check(Math.abs(d.wild.growthRates(d.wild.point(q.id))[4] - 1.0) < 1e-9, "別の地点は全体の設定のまま");
    }

    // ---------------------------------------------------------------- 特殊な姿
    static void looks() throws Exception {
        GameData d = fresh();
        long now = 2_000_000L;
        TradeSettings.set("wild.perPoint", 32);
        WildSpawn.Point p = d.wild.addPoint("L", "minecraft:overworld", 0, 64, 0, now);
        d.wild.fillNow(p.id, now);
        boolean allNormal = true; for (WildSpawn.Wild w : d.wild.point(p.id).wilds) allNormal &= !DummyLook.special(w.horse.look);
        // 既定の重み(ふつう1000 : 特殊の合計 約47)なので、32頭のほとんどはふつう
        int sp = 0; for (WildSpawn.Wild w : d.wild.point(p.id).wilds) if (DummyLook.special(w.horse.look)) sp++;
        check(sp <= 8, "既定ではほとんどがふつうの姿: 特殊 " + sp + "/32");
        // ふつうを0、ドラゴンだけにすると全員ドラゴン・色は 0..variants-1 のランダム
        TradeSettings.set("wild.look.none", 0);
        for (DummyLook lk : DummyLook.values()) if (lk != DummyLook.NONE) TradeSettings.set("wild.look." + lk.name().toLowerCase(), lk == DummyLook.DRAGON ? 10 : 0);
        TradeSettings.set("wild.look.variants", 4);
        d.wild.rerollAll(p.id, now + 1);
        Set<Integer> vs = new TreeSet<>(); boolean allDragon = true;
        for (WildSpawn.Wild w : d.wild.point(p.id).wilds) { allDragon &= DummyLook.special(w.horse.look) && DummyLook.of(w.horse.look) == DummyLook.DRAGON; vs.add(DummyLook.variant(w.horse.look)); }
        check(allDragon, "ドラゴンだけの重みで全員ドラゴン");
        check(vs.size() >= 2 && vs.stream().allMatch(v -> v >= 0 && v < 4), "色はランダム(0〜3の中): " + vs);
        double[] lr = d.wild.lookRates(d.wild.point(p.id));
        check(lr.length >= 13 && Math.abs(lr[DummyLook.DRAGON.ordinal()] - 1.0) < 1e-9, "姿の割合の表示");
        // 保存して読み込み直しても姿が残る
        Horse h = d.wild.point(p.id).wilds.get(0).horse;
        Horse h2 = Horse.fromMap(h.toMap());
        check(h.look.equals(h2.look) && !h.look.isEmpty(), "姿が保存される: " + h.look);
        check(Horse.fromMap(fresh0().toMap()).look.isEmpty(), "ふつうの馬は姿が空");
        // 出走データに姿が渡る
        check(DummyLook.make(DummyLook.DRAGON, 2).equals("dragon#2") && DummyLook.make(DummyLook.NONE, 1).isEmpty(), "DummyLook.make");
    }

    static Horse fresh0() { Horse h = new Horse(); h.id = "t0"; return h; }

    // ---------------------------------------------------------------- 交配で姿が遺伝
    static Horse withLook(String id, String look) { Horse h = new Horse(); h.id = id; h.look = look; return h; }

    static void breeding() throws Exception {
        fresh();
        // ふつう × ふつう → ふつう
        boolean ok = true;
        for (int i = 0; i < 200; i++) ok &= Genetics.inheritLook(withLook("s", ""), withLook("d", ""), 1000 + i).isEmpty();
        check(ok, "ふつう同士の仔はふつう");
        // 特殊 × ふつう → 親のどちらか(ドラゴンの仔 or ふつう)。両方出る
        int sp = 0, no = 0; boolean onlyParents = true;
        for (int i = 0; i < 400; i++) {
            String r = Genetics.inheritLook(withLook("s", "dragon#1"), withLook("d", ""), 5000 + i);
            if (r.isEmpty()) no++; else { sp++; onlyParents &= DummyLook.of(r) == DummyLook.DRAGON; }
        }
        check(onlyParents && sp > 100 && no > 100, "親のどちらかの姿になる: 特殊 " + sp + " / ふつう " + no);
        // 特殊 × 別の特殊 → どちらかの種類
        Set<DummyLook> kinds = new HashSet<>();
        for (int i = 0; i < 300; i++) kinds.add(DummyLook.of(Genetics.inheritLook(withLook("s", "golem#0"), withLook("d", "frost#3"), 9000 + i)));
        check(kinds.equals(new HashSet<>(Arrays.asList(DummyLook.GOLEM, DummyLook.FROST))), "2種の親からは、その2種だけ: " + kinds);
        // 色の引き継ぎ: 100%なら必ず同じ色、0%なら必ず別の色
        TradeSettings.set("breed.look.keepPct", 100);
        boolean same = true;
        for (int i = 0; i < 200; i++) { String r = Genetics.inheritLook(withLook("s", "dragon#2"), withLook("d", "dragon#2"), 300 + i); same &= r.equals("dragon#2"); }
        check(same, "keepPct=100: 色を必ず引き継ぐ");
        TradeSettings.set("breed.look.keepPct", 0);
        boolean diff = true; Set<Integer> seen = new TreeSet<>();
        for (int i = 0; i < 200; i++) { String r = Genetics.inheritLook(withLook("s", "dragon#2"), withLook("d", "dragon#2"), 700 + i); diff &= !r.equals("dragon#2") && DummyLook.of(r) == DummyLook.DRAGON; seen.add(DummyLook.variant(r)); }
        check(diff && seen.size() >= 2 && !seen.contains(2), "keepPct=0: 必ず別の色(いろいろ): " + seen);
        // 同じ種のまま、種類は変わらない / 色違いの数が1なら引き継ぐ
        TradeSettings.set("wild.look.variants", 1);
        check(Genetics.inheritLook(withLook("s", "dragon#0"), withLook("d", "dragon#0"), 1).equals("dragon#0"), "色違いが1つしかなければ同じ色");
        // 同じ種(同じ seed)なら、結果は毎回同じ
        TradeSettings.reset();
        check(Genetics.inheritLook(withLook("s", "dragon#1"), withLook("d", "creeper#2"), 77).equals(Genetics.inheritLook(withLook("s", "dragon#1"), withLook("d", "creeper#2"), 77)), "同じ種なら同じ結果");
        // breed() 全体でも仔に姿が付く
        Horse s = withLook("sire", "unicorn#1"), dm = withLook("dam", "unicorn#1");
        s.sex = Enums.Sex.COLT; dm.sex = Enums.Sex.FILLY;
        TradeSettings.set("breed.look.keepPct", 100);
        try {
            Horse f = Genetics.breed(s, dm, 4242L, 1000L, "foal1", null);
            check(f != null && "unicorn#1".equals(f.look), "breed() の仔が親の姿を受け継ぐ: " + (f == null ? null : f.look));
        } catch (RuntimeException e) {
            check(false, "breed() が例外: " + e);
        }
    }

    // ---------------------------------------------------------------- 見立て
    static void fuzzy() throws Exception {
        GameData d = fresh();
        long now = 5_000_000L;
        String me = "scout-1";
        new Economy(d.store).deposit(me, 1_000_000L * Money.K);
        d.jobs.join(me, Job.SCOUT, now);
        WildSpawn.Point p = d.wild.addPoint("F", "minecraft:overworld", 0, 64, 0, now);
        d.wild.fillNow(p.id, now);
        List<WildSpawn.Wild> ws = d.wild.point(p.id).wilds;
        check(!ws.isEmpty(), "野生馬がいる");
        int bad = 0, nonDet = 0, rangeBad = 0, barsBad = 0;
        for (WildSpawn.Wild w : ws) {
            for (int lv = 1; lv <= 5; lv++) {
                Map<String, Object> a = d.scout.fuzzy(me, w, lv, false), b = d.scout.fuzzy(me, w, lv, false);
                if (!a.toString().equals(b.toString())) nonDet++;
                // 素質ランクの範囲に本当のランクが入っている
                String rt = String.valueOf(a.get("rankText"));
                int lo = -1, hi = -1;
                for (int r = 1; r <= 5; r++) { String[] sp = rt.split("〜"); if (WildSpawn.RANK_JA[r].equals(sp[0])) lo = r; if (WildSpawn.RANK_JA[r].equals(sp[sp.length - 1])) hi = r; }
                if (!(lo >= 1 && hi >= lo && lo <= w.quality && w.quality <= hi)) rangeBad++;
                int width = hi - lo + 1;
                if (width > JobScout.rankWidth(lv, false)) rangeBad++;
                for (Object o : (List<?>) a.get("bars")) { Map<?, ?> m = (Map<?, ?>) o; long l = ((Number) m.get("lo")).longValue(), h = ((Number) m.get("hi")).longValue(); if (l > h || l < 0 || h > 100) barsBad++; }
                if (((List<?>) a.get("bars")).size() != 5) barsBad++;
            }
        }
        check(nonDet == 0, "同じ馬・同じ人には、いつも同じ表示");
        check(rangeBad == 0, "素質ランクの範囲に本当のランクが入る(幅も段階どおり)");
        check(barsBad == 0, "グラフの範囲は 0〜100 で lo<=hi・5本");
        WildSpawn.Wild w = ws.get(0);
        Map<String, Object> l1 = d.scout.fuzzy(me, w, 1, false), l3 = d.scout.fuzzy(me, w, 3, false), l5 = d.scout.fuzzy(me, w, 5, false);
        check(val(l1, "系統").equals("???") && val(l1, "脚質").equals("???") && val(l1, "成長タイプ").equals("???"), "段階1は系統・脚質・成長タイプが???");
        check(!val(l3, "系統").equals("???") && !val(l3, "脚質").equals("???") && !val(l3, "成長タイプ").equals("???"), "段階3は全部分かる");
        check(((List<?>) l1.get("skillsKnown")).isEmpty() && ((Number) l1.get("skillsHidden")).intValue() == -1, "段階1はスキルも数も分からない");
        check(((Number) l3.get("skillsHidden")).intValue() >= 0, "段階3でスキルの数は分かる");
        check(((List<?>) l5.get("skillsKnown")).size() == w.horse.skills.size(), "段階5でスキルが全部分かる");
        // 幅は段階が上がるほど狭い
        double w1 = width(l1), w5 = width(l5);
        check(w1 > w5, "グラフの幅は段階が上がるほど狭い: " + w1 + " > " + w5);
        // 見立てのスキル(sense)があるとランクが1つに決まる
        Map<String, Object> s5 = d.scout.fuzzy(me, w, 3, true);
        check(!String.valueOf(s5.get("rankText")).contains("〜"), "見立てのスキルでランクが1つに決まる");
        // inspect は従来のキーを残す
        Map<String, Object> ins = d.scout.inspect(me, w.id, true, now);
        check(ins != null && ins.containsKey("comments") && ins.containsKey("chance") && ins.containsKey("rows") && ins.containsKey("bars") && ins.containsKey("look"), "inspect に新旧のキーがある");
        check(d.scout.inspect("nobody", w.id, true, now) == null, "馬探屋でなければ見立てられない");
    }

    static String val(Map<String, Object> m, String k) {
        for (Object o : (List<?>) m.get("rows")) { Map<?, ?> r = (Map<?, ?>) o; if (k.equals(r.get("k"))) return String.valueOf(r.get("v")); }
        return null;
    }
    static double width(Map<String, Object> m) {
        double s = 0; for (Object o : (List<?>) m.get("bars")) { Map<?, ?> r = (Map<?, ?>) o; s += ((Number) r.get("hi")).doubleValue() - ((Number) r.get("lo")).doubleValue(); }
        return s;
    }

    // ---------------------------------------------------------------- 馬探放牧ブロックの名簿
    static void paddock() throws Exception {
        GameData d = fresh();
        long now = 8_000_000L;
        String me = "pd-scout", other = "pd-other";
        new Economy(d.store).deposit(me, 1_000_000L * Money.K);
        d.jobs.join(me, Job.SCOUT, now);
        check(TradeSettings.def("job.paddock.rDefault") != null && TradeSettings.def("job.paddock.rMin") != null && TradeSettings.def("job.paddock.rMax") != null, "放牧ブロックの設定がある");
        // 馬探屋でなければ置けない
        ScoutPaddock.Rec none = d.paddock.get(other);
        check(none == null && !d.paddock.place(other, "minecraft:overworld", 0, 64, 0, now).ok, "馬探屋でない人は置けない");
        // 捕まえた馬を2頭用意
        for (int i = 0; i < 2; i++) { Horse h = new Horse(); h.id = "ph" + i; h.ownerUuid = me; h.caught = true; d.saveHorse(h); }
        Horse notCaught = new Horse(); notCaught.id = "pn"; notCaught.ownerUuid = me; notCaught.caught = false; d.saveHorse(notCaught);
        Jobs.Res r = d.paddock.place(me, "minecraft:overworld", 10, 64, 10, now);
        check(r.ok && d.paddock.isActive(me), "置ける: " + r.msg);
        ScoutPaddock.Rec rec = d.paddock.get(me);
        check(rec.held.size() == 2 && rec.held.contains("ph0") && rec.held.contains("ph1") && !rec.held.contains("pn"), "捕まえた馬だけが名簿に入る: " + rec.held);
        check(rec.radius == ScoutPaddock.clampR(TradeSettings.get("job.paddock.rDefault")), "はじめの範囲は設定どおり");
        check(d.paddock.holds("ph0") && !d.paddock.holds("pn"), "名簿の馬は牧場の自動移動の対象外");
        check(d.paddock.at("minecraft:overworld", 10, 64, 10) != null && d.paddock.at("minecraft:overworld", 11, 64, 10) == null, "場所から持ち主を引ける");
        // ひとり1つ: 別の場所には置けない
        Jobs.Res r2 = d.paddock.place(me, "minecraft:overworld", 50, 64, 50, now + 1);
        check(!r2.ok && d.paddock.get(me).x == 10, "2つ目は置けない");
        // 範囲の設定: 最小〜最大に収まる
        check(d.paddock.setRadius(me, 1000).ok && d.paddock.get(me).radius == ScoutPaddock.rMax(), "範囲は最大に収まる");
        check(d.paddock.setRadius(me, -5).ok && d.paddock.get(me).radius == ScoutPaddock.rMin(), "範囲は最小に収まる");
        check(d.paddock.setRadius(me, 12).ok && d.paddock.get(me).radius == 12, "範囲を変えられる");
        // 新しく捕まえた馬を足す
        d.paddock.addHeld(me, "ph9");
        check(d.paddock.holds("ph9"), "新しい馬も名簿に入る");
        // 壊れた: 馬は名簿に残る(そのまま)。置き直すと、新しい場所へ
        d.paddock.deactivate(me);
        check(!d.paddock.isActive(me) && d.paddock.holds("ph0") && d.paddock.at("minecraft:overworld", 10, 64, 10) == null, "壊すと働かなくなるが、馬は名簿に残る");
        Jobs.Res r3 = d.paddock.place(me, "minecraft:nether", 5, 70, 5, now + 2);
        check(r3.ok && d.paddock.get(me).dim.equals("minecraft:nether") && d.paddock.get(me).x == 5 && d.paddock.get(me).radius == 12, "別の場所に置き直せる(範囲はそのまま)");
        // 売った・逃がした馬は名簿から外れる
        d.deleteHorse("ph1");
        check(!d.paddock.holds("ph1"), "馬を削除すると名簿から外れる");
        // 保存して読み込み直しても残る
        GameData d2 = new GameData(d.store); d2.load();
        check(d2.paddock.isActive(me) && d2.paddock.get(me).radius == 12 && d2.paddock.holds("ph0"), "再起動しても残る");
    }

    // ---------------------------------------------------------------- スロットの絵のツール(ファイルがあること・大きさ)
    static void slotArtTool() throws Exception {
        String src = System.getProperty("keiba.src");
        if (src == null) return;
        java.nio.file.Path data = java.nio.file.Paths.get(src, "src/main/java/com/keiba/mc/client/ui/SlotArtData.java");
        check(Files.exists(data), "SlotArtData.java がある");
        String s = new String(Files.readAllBytes(data), java.nio.charset.StandardCharsets.UTF_8);
        int icons = 0; int runs = 0; boolean inRun = false; Set<Integer> wIcon = new HashSet<>(), wRun = new HashSet<>(); int rowsIcon = 0, rowsRun = 0;
        for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.startsWith("static final String[][] HORSE_RUN")) inRun = true;
            if (t.startsWith("{ //")) { if (inRun) runs++; else icons++; }
            if (t.startsWith("\"") && t.endsWith("\",")) { int n = t.length() - 3; if (inRun) { wRun.add(n); rowsRun++; } else { wIcon.add(n); rowsIcon++; } }
        }
        check(icons == 7 && wIcon.equals(Collections.singleton(14)) && rowsIcon == 7 * 14, "絵柄は 14x14 が7つ");
        check(runs == 2 && wRun.equals(Collections.singleton(26)) && rowsRun == 2 * 16, "走る馬は 26x16 が2コマ");
        check(Files.exists(java.nio.file.Paths.get(src, "tools/slot_art/slot_art.py")) && Files.exists(java.nio.file.Paths.get(src, "tools/slot_art/README.md")), "差し替えツールと説明がある");
        // マシン台番号のモデルが 1〜24 ぶん(通常・VIP)そろっている
        for (int n = 1; n <= 24; n++) {
            check(Files.exists(java.nio.file.Paths.get(src, "src/main/resources/assets/keiba/models/block/slot_upper_" + n + ".json")) && Files.exists(java.nio.file.Paths.get(src, "src/main/resources/assets/keiba/models/block/slot_upper_vip_" + n + ".json"))
                    && Files.exists(java.nio.file.Paths.get(src, "src/main/resources/assets/keiba/textures/block/slot_num_" + n + ".png")) && Files.exists(java.nio.file.Paths.get(src, "src/main/resources/assets/keiba/textures/block/slot_numv_" + n + ".png")), "台番号 " + n + " のモデルと看板");
        }
    }
}
