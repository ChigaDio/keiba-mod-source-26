package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 競馬新聞(紙面データ・オッズ入り)と、競馬場の大型ビジョンの内容(レース前=オッズ、レース後=最終着順)。 */
public class PaperVisionTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        // ---- 単体: 文字の整形
        check("3.4".equals(PaperFace.oddsText(3.4)) && "-".equals(PaperFace.oddsText(0)) && "120".equals(PaperFace.oddsText(120.3)), "オッズの文字: " + PaperFace.oddsText(3.4) + " " + PaperFace.oddsText(0) + " " + PaperFace.oddsText(120.3));
        check("2:24.5".equals(VisionBoard.clock(144.5)) && "0:59.0".equals(VisionBoard.clock(59.0)), "タイムの文字: " + VisionBoard.clock(144.5));
        check("あいうえお…".equals(VisionBoard.clip("あいうえおかきくけこ", 6)) && "abc".equals(VisionBoard.clip("abc", 6)), "長い馬名は省略");
        check(VisionBoard.build(null, null, null, null, -1, false).phase == VisionBoard.Phase.IDLE, "レースが無ければ待機");

        // ---- 通し: 実際にレースを進めて、各段階の内容を確かめる
        Path dir = Files.createTempDirectory("keiba-paper");
        Store store = new JsonFileStore(dir);
        GameData data = new GameData(store);
        data.load();
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京");
        v.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ"));
        data.saveVenue(v);
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.lookAhead = 1; sch.forecastSims = 20;
        sch.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, State f) {}
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
            public void notifyPlayer(String id, String m) {}
        };
        long now = 1_000_000_000L;
        sch.load(now);
        sch.tick(now);
        String id = sch.activeOf("tokyo").get(0).id;
        RaceDef def = data.races.get("shunko_sho");
        Venue venue = data.venues.get("tokyo");

        RaceInstance reg = sch.instance(id);
        VisionBoard.Board w = VisionBoard.build(reg, def, venue, sch.prepared(id), -1, false);
        check(w.phase == VisionBoard.Phase.WAIT && w.rows.isEmpty() && w.footer.contains("出走登録"), "受付中は出走表待ち: " + w.footer);

        now += sch.timing.registration + 1000;
        sch.tick(now);
        Map<State, VisionBoard.Board> boards = new LinkedHashMap<>();
        Map<String, Object> paperAtPrep = null;
        long end = now + 40 * 60_000L;
        while (now < end) {
            RaceInstance cur = sch.instance(id);
            if (cur == null) break;
            RaceFactory.Prepared pr = sch.prepared(id);
            if (!boards.containsKey(cur.state)) {
                boards.put(cur.state, VisionBoard.build(cur, def, venue, pr, sch.remaining(cur, now), sch.bettingOpen(cur, now)));
                if (cur.state == State.PREP) paperAtPrep = PaperFace.build(pr, now);
            }
            now += 1000;
            sch.tick(now);
        }
        // 新聞
        check(paperAtPrep != null, "出走表の確定後に新聞が作れる");
        int n = sch.instance(id) == null ? 0 : sch.instance(id).entrants.size();
        List<Object> es = Json.list(paperAtPrep, "entries");
        n = es.size();
        check(n >= 8 && n <= 16, "新聞に全頭が載る(" + n + "頭)");
        boolean sorted = true, allOdds = true, marks = false;
        int prev = 0;
        for (Object o : es) {
            Map<String, Object> m = Json.obj0(o);
            int no = Json.i(m, "number", 0);
            if (no <= prev) sorted = false;
            prev = no;
            if (Json.d(m, "winOdds", 0) <= 0) allOdds = false;
            if (!Json.str(m, "mark", "").isEmpty()) marks = true;
        }
        check(sorted, "新聞の馬柱は馬番順");
        check(allOdds && PaperFace.hasOdds(paperAtPrep), "新聞に全頭の単勝オッズが載る");
        check(marks, "印(◎○▲△)がつく");
        List<String> pl = PaperFace.lines(paperAtPrep);
        String all = String.join("\n", pl);
        check(all.contains("東京") && all.contains("倍") && all.contains("◎") && all.contains("発行"), "説明文: 競馬場・オッズ・印・発行日時\n" + all);
        check(id.equals(PaperFace.instanceId(paperAtPrep)) && !Json.str(paperAtPrep, "headline", "").isEmpty() && !Json.str(paperAtPrep, "pace", "").isEmpty(), "レースID・見出し・展開予想");
        check(PaperFace.build(null, now) == null, "出走表が無ければ新聞は作らない");
        // 人気とオッズの整合(人気が高いほどオッズが低い)
        double bestPop = 0, worstPop = 0; int bp = 99, wp = 0;
        for (Object o : es) { Map<String, Object> m = Json.obj0(o); int pop = Json.i(m, "pop", 0); double od = Json.d(m, "winOdds", 0); if (pop < bp) { bp = pop; bestPop = od; } if (pop > wp) { wp = pop; worstPop = od; } }
        check(bestPop < worstPop, "1番人気のオッズ(" + bestPop + ")は最低人気(" + worstPop + ")より低い");

        // ビジョン
        VisionBoard.Board pre = boards.get(State.PADDOCK);
        check(pre != null && pre.phase == VisionBoard.Phase.ODDS && pre.rows.size() == n, "レース前は出走馬ごとのオッズ表(" + (pre == null ? "-" : pre.rows.size()) + "行)");
        check(pre != null && Arrays.equals(pre.headers, new String[]{"番", "馬名", "単勝", "人気"}), "表の見出し(番・馬名・単勝・人気)");
        boolean oddsOk = true, nums = true; int last = 0;
        if (pre != null) for (String[] r : pre.rows) { if (r[2].equals("-") || r[2].isEmpty()) oddsOk = false; int no = Integer.parseInt(r[0]); if (no <= last) nums = false; last = no; }
        check(oddsOk && nums, "全頭にオッズがあり馬番順");
        check(pre != null && pre.footer.contains("馬券発売中") && pre.title.contains(def.name), "発売中の表示とレース名: " + (pre == null ? "" : pre.footer));
        long goldRows = pre == null ? 0 : pre.colors.stream().filter(VisionBoard.GOLD::equals).count();
        check(goldRows == 1, "1番人気だけが金色");
        String preSig = pre == null ? "" : pre.signature();
        for (State s : new State[]{State.PREP, State.TRANSFER, State.STABLE, State.GATE}) {
            VisionBoard.Board b = boards.get(s);
            if (b == null) continue;
            check(b.phase == VisionBoard.Phase.ODDS && !b.footer.contains("着順") && b.rows.stream().noneMatch(r -> r[0].equals("着")), s + " はまだ結果を出さない");
        }
        VisionBoard.Board racing = boards.get(State.RACING);
        check(racing != null && racing.phase == VisionBoard.Phase.RACING && racing.footer.contains("レース中") && racing.headers[0].equals("番"), "レース中は着順を出さない(レース中の表示)");
        VisionBoard.Board res = boards.get(State.RESULT);
        check(res != null && res.phase == VisionBoard.Phase.RESULT && res.rows.size() == n, "レース後は最終着順(" + (res == null ? "-" : res.rows.size()) + "行)");
        if (res != null) {
            check(Arrays.equals(res.headers, new String[]{"着", "番", "馬名", "タイム/着差"}), "着順表の見出し");
            boolean inOrder = true;
            for (int k = 0; k < res.rows.size(); k++) if (!res.rows.get(k)[0].equals(String.valueOf(k + 1))) inOrder = false;
            check(inOrder, "1着から順に並ぶ");
            check(res.rows.get(0)[3].matches("\\d:\\d\\d\\.\\d") && res.rows.get(1)[3].startsWith("+"), "1着はタイム、2着以降は着差: " + res.rows.get(0)[3] + " / " + res.rows.get(1)[3]);
            check(VisionBoard.GOLD.equals(res.colors.get(0)) && VisionBoard.SILVER.equals(res.colors.get(1)) && VisionBoard.BRONZE.equals(res.colors.get(2)), "1〜3着の色");
            RaceInstance stored = RaceInstance.fromMap(store.getMap(Store.NS_INSTANCES, id));
            check(Integer.parseInt(res.rows.get(0)[1]) == stored.finishNumbers[0], "1着の馬番が確定結果と一致");
            check(res.footer.startsWith("確定") && res.footer.contains("単勝"), "配当の行: " + res.footer);
            check(!res.signature().equals(preSig), "表示内容の変化を検知できる");
        }
        // 保存された結果だけからも着順が作れる(出走表が消えたあと・再起動後)
        RaceInstance stored = RaceInstance.fromMap(store.getMap(Store.NS_INSTANCES, id));
        VisionBoard.Board late = VisionBoard.build(stored, def, venue, null, -1, false);
        check(late.phase == VisionBoard.Phase.RESULT && late.rows.size() == n && late.rows.get(0)[2].length() > 0, "出走表が無くても保存データから最終着順を出せる");

        // ---- 配置(VisionLayout): 向き・列・コマンド文字列
        check(VisionLayout.yaw(0, 1) == 0f && VisionLayout.yaw(-1, 0) == 90f && VisionLayout.yaw(0, -1) == 180f && VisionLayout.yaw(1, 0) == 270f, "向き: 南0・西90・北180・東270");
        int[] rt = VisionLayout.right(0, 1);
        check(rt[0] == 1 && rt[1] == 0, "南向き(客席が南)なら右は東(+x)");
        check(VisionLayout.right(1, 0)[1] == -1, "東を向くなら右は北(-z)");
        VisionBoard.Board lb = VisionBoard.build(stored, def, venue, null, -1, false);
        List<VisionLayout.Slot> slots = VisionLayout.layout(lb);
        Set<String> names = new HashSet<>();
        for (VisionLayout.Slot sl : slots) names.add(sl.name);
        check(slots.size() == 3 + 8 && names.containsAll(Arrays.asList("t", "s", "f", "l0", "l3", "r0", "r3")), "題名・副題・足元・左右4列ずつ: " + names);
        int rowsShown = 0;
        for (VisionLayout.Slot sl : slots) if (sl.name.equals("l2") || sl.name.equals("r2")) for (int i = 1; i < sl.lines.size(); i++) if (!sl.lines.get(i).trim().isEmpty()) rowsShown++;
        check(rowsShown == n, "表の行が左右に漏れなく振り分けられる: " + rowsShown + "/" + n);
        boolean same = true;
        for (VisionLayout.Slot sl : slots) if (sl.lines.size() != sl.colors.size()) same = false;
        check(same, "各表示で行数と色数が一致");
        String c = VisionLayout.comp(Arrays.asList("A\"B", "ウ'マ"), Arrays.asList("#FFFFFF", "#FFD84D"));
        check(c.startsWith("[{\"text\":\"A\\\"B\\n\"") && c.contains("#FFD84D"), "JSONの引用符・改行: " + c);
        String sn = VisionLayout.snbt(c);
        check(sn.startsWith("'") && sn.endsWith("'") && sn.contains("ウ\\'マ"), "SNBTの引用符: " + sn);
        String sm = VisionLayout.summon("minecraft:overworld", "tokyo", "l0", 1.5, 70, -3.25, 1.8, "center", 180f);
        check(sm.startsWith("execute in minecraft:overworld unless entity @e[type=minecraft:text_display,tag=kv_tokyo_l0,limit=1] run summon minecraft:text_display 1.500 70.000 -3.250 ")
                && sm.contains("Tags:[\"keiba_vision\",\"kvall_tokyo\",\"kv_tokyo_l0\"]") && sm.contains("Rotation:[180.0f,0.0f]") && sm.contains("scale:[1.80f,1.80f,1.80f]"), "summonコマンド: " + sm);
        String cs = VisionLayout.compSnbt(Arrays.asList("A\"B", "ウ'マ\\"), Arrays.asList("#FFFFFF", "#FFD84D"));
        check(cs.equals("[{text:\"A\\\"B\\n\",color:\"#FFFFFF\"},{text:\"ウ'マ\\\\\",color:\"#FFD84D\"}]"), "26.xのSNBTコンポーネント(JSON文字列にしない・改行は\\n): " + cs);
        check(!cs.contains("\"text\""), "キーを引用符で囲まない(SNBT)");
        check(VisionLayout.setText("minecraft:overworld", "tokyo", "t", "[]").equals("execute in minecraft:overworld run data modify entity @e[type=minecraft:text_display,tag=kv_tokyo_t,limit=1] text set value []"), "書き換えコマンド(NBTのまま)");
        check(sm.contains("text:\"\",line_width"), "初期の text は空のNBT文字列(JSONの生文字が出ない)");
        check(VisionLayout.killAll("minecraft:overworld", "to-kyo").contains("kvall_to_kyo"), "競馬場IDの記号は _ に直す");
        VisionBoard.Board odds = VisionBoard.build(null, null, null, null, -1, false);
        check(VisionLayout.layout(odds).size() == 11, "待機でも表示の数は変わらない(消し忘れ防止)");

        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
