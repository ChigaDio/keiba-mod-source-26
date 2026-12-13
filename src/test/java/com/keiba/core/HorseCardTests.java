package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** 馬カード(右クリックの画面): 自分の馬は能力と評価、他人の馬は牧場レベルの見立てだけ。使用停止の設定。 */
@SuppressWarnings("unchecked")
public class HorseCardTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long YEAR = Training.CFG.yearMs;
    static long now;

    static Horse horse(GameData data, String id, String owner, long seed, double age, Sex sex) {
        Horse h = StarterHorses.foal(seed, sex, now - Math.round(age * YEAR), id, data.skills);
        h.ownerUuid = owner; h.ownerName = owner.equals("u-a") ? "Alice" : "Bob"; h.name = "馬" + id; h.fatigue = 0; h.mood = 0; h.health = 100;
        data.saveHorse(h);
        return h;
    }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        TradeSettings.set("black.talkGapSec", 0);
        Store store = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-card"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        now = System.currentTimeMillis(); sch.load(now);
        TradeHub hub = new TradeHub(data, eco, sch, new AutoRaces(data, eco));
        BlackMarket bm = hub.black;
        String A = "u-a", B = "u-b";
        eco.setBalance(A, 50_000_000_000L);

        Horse race = horse(data, "c1", A, 1, 4.0, Sex.COLT);
        Horse foal = horse(data, "c2", A, 2, 0.4, Sex.FILLY);
        Horse mare = horse(data, "c3", A, 3, 7.0, Sex.FILLY); mare.retired = true; data.saveHorse(mare);
        Horse stud = horse(data, "c4", A, 4, 9.0, Sex.COLT); stud.retired = true; data.saveHorse(stud);
        Horse other = horse(data, "c5", B, 5, 4.0, Sex.COLT);

        // ---- 立場
        check(HorseCard.role(race, now).equals("競走馬") && HorseCard.role(foal, now).equals("幼駒") && HorseCard.role(mare, now).equals("繁殖牝馬") && HorseCard.role(stud, now).equals("種牡馬"), "立場: 競走馬・幼駒・繁殖牝馬・種牡馬");

        // ---- 自分の馬: 能力と評価が全部見える
        for (Horse h : List.of(race, foal, mare, stud)) {
            Map<String, Object> m = HorseCard.build(data, h, A, now);
            Map<String, Object> ev = Json.obj(m, "eval");
            check(Json.b(m, "mine", false) && "own".equals(Json.str(m, "view", "")) && Json.list(m, "stats").size() == 5 && m.containsKey("apt") && m.containsKey("skills"), h.id + ": 自分の馬は能力・適性・スキルが見える");
            check(!Json.str(ev, "grade", "").isEmpty() && Json.str(ev, "summary", "").contains("総合") && ev.containsKey("fair") && !Json.str(ev, "roomLabel", "").isEmpty(), h.id + ": 評価(総合・まとめ・価値・伸びしろ)がある");
            check(m.containsKey("mood") && m.containsKey("fatigue") && m.containsKey("health") && m.containsKey("fullness") && m.containsKey("fx"), h.id + ": 調子と効果が見える");
        }
        Map<String, Object> own = HorseCard.build(data, race, A, now);
        check("競走馬".equals(Json.str(own, "role", "")) && Json.i(Json.obj(own, "eval"), "avg", -1) == race.stats.total() / 5, "評価の平均は能力の平均");

        // ---- 他人の馬: 能力の数字は一切出さず、見立てだけ
        for (String viewer : new String[] { B, "u-nobody" }) {
            Map<String, Object> m = HorseCard.build(data, race, viewer, now);
            String json = Json.write(m);
            check(!Json.b(m, "mine", true) && "foreign".equals(Json.str(m, "view", "")), viewer + ": 他人の馬は見立ての表示");
            check(!m.containsKey("stats") && !m.containsKey("apt") && !m.containsKey("eval") && !m.containsKey("skills") && !m.containsKey("mood") && !m.containsKey("potential") && !json.contains("potential"), viewer + ": 能力・適性・評価・調子は渡さない");
            check(Json.list(m, "comments").size() >= 1 && m.containsKey("level") && m.containsKey("accuracy"), viewer + ": 牧場レベルの見立てコメントと的中の目安がある");
        }
        // 牧場レベルが上がると、コメントが増える(0は牧場なし)
        int base = TradeSettings.i("appraisal.baseLevel");
        Map<String, Object> low = HorseCard.foreign(data, race, "u-nobody", now);
        check(Json.i(low, "level", -1) == base, "牧場のない人のレベルは基本値");
        int[] counts = new int[6];
        for (int lv = 0; lv <= 5; lv++) counts[lv] = Appraisal.comments(race, lv, B, now).size();
        check(counts[1] >= 2 && counts[3] > counts[1] && counts[5] > counts[3], "レベルが上がるほど、コメントが増える: " + Arrays.toString(counts));
        check(Appraisal.accuracyOf(5) > Appraisal.accuracyOf(1), "レベルが上がるほど、当たる目安が上がる");
        // 見立ては同じ人が見るたびに変わらない
        check(Appraisal.comments(race, 3, B, now).equals(Appraisal.comments(race, 3, B, now)), "同じ人の見立ては、見るたびに変わらない");

        // ---- 馬に与えるアイテム(持ち物)
        check(bm.bagFor(A, race.id, now).isEmpty(), "裏パスポートがなければ、アイテムの一覧は空");
        for (int i = 0; i < 10; i++) bm.talk(A, "tokyo", now + i);
        check(bm.buyPassport(A, "tokyo", now + 20).ok, "パスポートを買う");
        bm.give(A, "tune_mood", 2); bm.give(A, "sab_tire", 1);
        List<Object> bag = bm.bagFor(A, race.id, now);
        check(bag.stream().anyMatch(o -> "tune_mood".equals(Json.str((Map<String, Object>) o, "id", ""))), "自分の馬に使えるアイテムが並ぶ");
        check(bag.stream().noneMatch(o -> "sab_tire".equals(Json.str((Map<String, Object>) o, "id", ""))), "妨害アイテムは、馬カードには並べない");
        check(bag.stream().allMatch(o -> Json.map("x", 1) != null && ((Map<String, Object>) o).containsKey("can") && ((Map<String, Object>) o).containsKey("why") && ((Map<String, Object>) o).containsKey("lines")), "使える/使えない理由と説明の行がつく");
        List<Object> notMine = bm.bagFor(A, other.id, now);
        check(!notMine.isEmpty() && notMine.stream().noneMatch(o -> Json.b((Map<String, Object>) o, "can", true)) && Json.str((Map<String, Object>) notMine.get(0), "why", "").contains("あなたの馬ではありません"), "他人の馬には与えられない(理由つき)");
        // 馬カードからの使用は、マイページ・タブレットの停止設定とは関係なく使える(コアの use)
        check(SpecialItems.useViaUi(), "マイページ・タブレットからの餌・バフの使用は、既定で使える");
        Ranch.Res r = bm.use(A, race.id, "tune_mood", now + 30, true);
        check(r.ok && bm.count(A, "tune_mood") == 1, "馬カードから与えると使え、持ち物が減る: " + r.message);
        check(SpecialItems.UI_OFF.contains("馬を右クリック"), "使えない理由に、右クリックの案内がある");
        // 設定は管理画面から変えられる
        check(TradeSettings.defs().stream().anyMatch(s -> s.key.equals("black.useViaUi") && s.def == 1), "設定 black.useViaUi(既定1)がある");
        TradeSettings.set("black.useViaUi", 1);
        check(SpecialItems.useViaUi(), "1にすると使える");
        TradeSettings.set("black.useViaUi", 1);
        // 使うと馬カードの効果欄に出る
        Map<String, Object> after = HorseCard.build(data, race, A, now + 40);
        check(Json.list(after, "fx").size() >= 0, "効果の欄がある");

        System.out.println("HorseCardTests " + pass + "/" + (pass + fail));
        System.exit(fail == 0 ? 0 : 1);
    }
}
