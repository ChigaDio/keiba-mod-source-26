package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** ファンレター(1500種・贈り物・空き必須)と請求書(請求・支払い・持ち物の確認)と左下ログの自己テスト。 */
public class PostalTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("PostalTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    /** 持ち物を模した橋渡し。1人あたり slots スロット(64個で1スロット)。 */
    static final class Fake implements McBridge {
        final Map<String, Map<String, Integer>> inv = new HashMap<>();
        final Set<String> online = new HashSet<>();
        int slots = 36;
        int used(String u) { int s = 0; for (int n : inv.getOrDefault(u, Map.of()).values()) s += (n + 63) / 64; return s; }
        public boolean online(String u) { return online.contains(u); }
        int need(List<Stack> items) { int s = 0; for (Stack x : items) s += (x.n + 63) / 64; return s; }
        public String canGive(String u, List<Stack> items) { return used(u) + need(items) > slots ? "持ち物に空きがありません" : null; }
        public String give(String u, List<Stack> items) { String w = canGive(u, items); if (w != null) return w; for (Stack s : items) inv.computeIfAbsent(u, k -> new HashMap<>()).merge(s.id, s.n, Integer::sum); return null; }
        public int count(String u, String id) { return online.contains(u) ? inv.getOrDefault(u, Map.of()).getOrDefault(id, 0) : -1; }
        public String take(String u, List<Stack> items) { for (Stack s : items) if (count(u, s.id) < s.n) return "足りません"; for (Stack s : items) inv.get(u).merge(s.id, -s.n, Integer::sum); return null; }
        public String nameOf(String id) { return id.startsWith("minecraft:") && !id.contains("nope") ? ItemNames.ja(id) : null; }
        public List<String[]> search(String q, int limit) { List<String[]> l = new ArrayList<>(); for (String id : ItemNames.ids()) if (id.contains(q)) l.add(new String[]{id, ItemNames.ja(id)}); return l; }
        public List<String> nearby(String u) { return new ArrayList<>(List.of("u2")); }
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-postal"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        BlackMarket black = new BlackMarket(data, eco, null);
        data.letters.black = black; data.letters.eco = eco; data.invoices.black = black;
        Fake mc = new Fake(); data.mc = mc;
        long now = 1_000_000_000L;
        Players.set(store, "u1", "Alice"); Players.set(store, "u2", "Bob"); Players.set(store, "u3", "Carol");

        // ---- 1500種の文面
        check(FanLetters.TOTAL == 1500, "文面は1500種類");
        Set<String> texts = new HashSet<>(); boolean allSubst = true, nonEmpty = true;
        for (int t = 0; t < FanLetters.TOTAL; t++) {
            String x = FanLetters.text(t, "Alice", "ハルカゼ");
            if (x.contains("{") || x.contains("}")) allSubst = false;
            if (x.isBlank()) nonEmpty = false;
            texts.add(x);
        }
        check(texts.size() == 1500, "1500通すべて文面が違う(" + texts.size() + ")");
        check(allSubst && nonEmpty, "プレースホルダーは全部置き換わる");
        check(FanLetters.text(300, "Alice", "ハルカゼ").equals(FanLetters.text(300, "Alice", "ハルカゼ")), "同じ番号は同じ文面");
        check(FanLetters.text(1, "Alice", "ハルカゼ").contains("ハルカゼ"), "馬の話題には馬の名前が入る");

        // ---- 馬の状況に応じた話題
        Horse racing = new Horse(); racing.id = "h1"; racing.name = "アカツキ"; racing.ownerUuid = "u1"; racing.birthMs = now - 3 * Training.CFG.yearMs; racing.sex = Enums.Sex.COLT;
        Horse foal = new Horse(); foal.id = "h2"; foal.name = "コハル"; foal.ownerUuid = "u1"; foal.birthMs = now - Training.CFG.yearMs / 2; foal.sex = Enums.Sex.FILLY;
        Horse sire = new Horse(); sire.id = "h3"; sire.name = "オウゴン"; sire.ownerUuid = "u1"; sire.birthMs = now - 9 * Training.CFG.yearMs; sire.sex = Enums.Sex.COLT; sire.retired = true;
        Horse dam = new Horse(); dam.id = "h4"; dam.name = "シラユキ"; dam.ownerUuid = "u1"; dam.birthMs = now - 9 * Training.CFG.yearMs; dam.sex = Enums.Sex.FILLY; dam.retired = true;
        List<Horse> hs = List.of(racing, foal, sire, dam);
        Map<String, String> want = Map.of("HORSE", "アカツキ", "FOAL", "コハル", "SIRE", "オウゴン", "DAM", "シラユキ");
        for (int s = 1; s <= 4; s++) {
            Map<String, Object> it = data.letters.make("u1", "Alice", hs, new Random(s), now, s);
            String sub = Json.str(it, "subject", "");
            check(Json.str(it, "text", "").contains(want.get(sub)) && Json.str(it, "horseName", "").equals(want.get(sub)), "話題 " + sub + " に対応する馬の名前が入る");
        }
        Map<String, Object> cheer = data.letters.make("u1", "Alice", List.of(), new Random(5), now, 4);
        check(Json.str(cheer, "subject", "").equals("CHEER"), "対象の馬がいなければ応援になる");

        // ---- 贈り物のレベルデザイン
        int[] tiers = new int[5]; int gifted = 0, N = 6000; boolean oneGiftOk = true; boolean allExist = true;
        Random rr = new Random(42);
        for (int i = 0; i < N; i++) {
            Map<String, Object> it = data.letters.make("u1", "Alice", hs, rr, now);
            List<Object> gl = Json.list(it, "gifts");
            if (!gl.isEmpty()) { gifted++; tiers[Json.i(it, "tier", 0)]++; }
            for (Object o : gl) { Map<String, Object> g = Json.obj0(o); if (Json.i(g, "n", 0) < 1) oneGiftOk = false; if (Json.str(g, "k", "").equals("mc") && mc.nameOf(Json.str(g, "id", "")) == null) allExist = false; }
        }
        double gp = gifted * 100.0 / N;
        check(gp > 44 && gp < 56, "贈り物は約半分につく (" + gp + "%)");
        check(tiers[1] > tiers[2] && tiers[2] > tiers[3] && tiers[3] > tiers[4] && tiers[4] > 0, "コモン>アンコモン>レア>超レア (" + Arrays.toString(tiers) + ")");
        check(oneGiftOk && allExist, "贈り物の個数は1以上で、実在するアイテムだけ");
        TradeSettings.set("letter.giftPct", 100); TradeSettings.set("letter.w.common", 0); TradeSettings.set("letter.w.uncommon", 0); TradeSettings.set("letter.w.rare", 0); TradeSettings.set("letter.w.epic", 1);
        Map<String, Object> epic = data.letters.make("u1", "Alice", hs, new Random(1), now);
        check(Json.i(epic, "tier", 0) == 4 && !Json.list(epic, "gifts").isEmpty(), "設定で出やすさを変えられる(超レアだけ)");
        TradeSettings.reset();

        // ---- 届ける・未読・上限
        TradeSettings.set("letter.giftPct", 100);
        long t0 = now;
        for (Horse h : hs) { h.deceased = false; data.saveHorse(h); }
        data.letters.deliverDue("u1", "Alice", t0);      // 初回は予定を決めるだけ
        check(data.letters.unread("u1") == 0, "初回は届かない(予定を決める)");
        long later = t0 + 3L * 3_600_000L;
        int got = data.letters.deliverDue("u1", "Alice", later);
        check(got >= 1 && data.letters.unread("u1") == got, "時間が経つと届き、未読になる");
        check(!data.log.since("u1", 0, later).isEmpty(), "届いたらログが出る");
        Map<String, Object> mine = data.letters.mine("u1", "Alice", later);
        check(Json.i(mine, "unread", 0) == got, "一覧の未読数");
        Map<String, Object> first = Json.obj0(Json.list(mine, "items").get(0));
        data.letters.markRead("u1", Json.str(first, "id", ""));
        check(data.letters.unread("u1") == got - 1, "読むと未読が減る");
        data.letters.markRead("u1", "*");
        check(data.letters.unread("u1") == 0, "すべて既読");
        TradeSettings.set("letter.maxPerDay", 2);
        long day2 = later + 2L * 86_400_000L;
        int made = 0; for (int i = 0; i < 40; i++) made += data.letters.deliverDue("u1", "Alice", day2 + i * 3_600_000L / 2) > 0 ? 1 : 0;
        TradeSettings.reset();
        check(data.letters.unread("u1") >= 1 && data.letters.unread("u1") <= 4, "1日の上限が効く(2通/日×最大2日=4通まで: " + data.letters.unread("u1") + ")");

        // ---- 受け取り: 持ち物に空きが必要
        mc.online.add("u1");
        Map<String, Object> g1 = data.letters.make("u1", "Alice", hs, new Random(7), now);
        TradeSettings.set("letter.giftPct", 100);
        Map<String, Object> gl = null; Random r2 = new Random(9);
        while (gl == null || Json.list(gl, "gifts").stream().noneMatch(o -> Json.str(Json.obj0(o), "k", "").equals("mc"))) gl = data.letters.make("u1", "Alice", hs, r2, now);
        // 手紙を直接入れる
        Map<String, Object> doc = Json.map("items", new ArrayList<Object>(List.of(gl)), "next", now + 10_000_000_000L, "day", 0L, "today", 0);
        store.putMap(Store.NS_META, "letters:u1", doc);
        String lid = Json.str(gl, "id", "");
        mc.slots = 0;
        Ranch.Res full = data.letters.claim("u1", lid, now);
        check(!full.ok && full.message.contains("空き"), "持ち物がいっぱいだと受け取れない (" + full.message + ")");
        check(mc.inv.getOrDefault("u1", Map.of()).isEmpty() && !Json.b(Json.obj0(Json.list(data.letters.mine("u1", "Alice", now), "items").get(0)), "claimed", true), "受け取れなかったときは何も動かない");
        mc.online.remove("u1"); mc.slots = 36;
        check(!data.letters.claim("u1", lid, now).ok, "ゲームにいないと受け取れない");
        mc.online.add("u1");
        Ranch.Res okr = data.letters.claim("u1", lid, now);
        check(okr.ok && !mc.inv.get("u1").isEmpty(), "空きがあれば受け取れて、持ち物に入る (" + okr.message + ")");
        check(!data.letters.claim("u1", lid, now).ok, "二重には受け取れない");
        check(data.letters.unclaimed("u1") == 0, "受け取り済みの数");
        data.mc = null;
        store.putMap(Store.NS_META, "letters:u1", doc);
        check(!data.letters.claim("u1", lid, now).ok, "単体サーバー(橋渡しなし)ではマイクラのアイテムは受け取れない");
        data.mc = mc;
        // 期限切れ
        long far = now + 40L * 86_400_000L;
        check(Json.list(data.letters.mine("u1", "Alice", far), "items").stream().noneMatch(o -> Json.str(Json.obj0(o), "id", "").equals(lid)), "期限切れの手紙は消える");
        TradeSettings.reset();

        // ---- 請求書
        eco.setBalance("u1", 10_000_000L); eco.setBalance("u2", 10_000_000L); eco.setBalance("u3", 0);
        mc.online.addAll(List.of("u1", "u2", "u3")); mc.inv.clear();
        TradeSettings.set("inv.cooldownSec", 0);
        check(!data.invoices.create("u1", "Alice", "u1", 100, List.of(), "", now).ok, "自分には請求できない");
        check(!data.invoices.create("u1", "Alice", "u2", 0, List.of(), "", now).ok, "金額もアイテムも無い請求は不可");
        check(!data.invoices.create("u1", "Alice", "zzz", 100, List.of(), "", now).ok, "いない相手には請求できない");
        check(!data.invoices.create("u1", "Alice", "u2", 100, List.of(Json.map("k", "mc", "id", "minecraft:nope", "n", 1)), "", now).ok, "存在しないアイテムは請求できない");
        check(!data.invoices.create("u1", "Alice", "viewer:v1", 100, List.of(), "", now).ok, "視聴者には請求できない");
        Map<String, Object> dia = Json.map("k", "mc", "id", "minecraft:diamond", "n", 5);
        Ranch.Res c1 = data.invoices.create("u1", "Alice", "u2", 1_000_000L, List.of(dia, Json.map("k", "mc", "id", "minecraft:apple", "n", 10)), "代金", now);
        check(c1.ok, "お金とアイテムを同時に請求できる (" + c1.message + ")");
        check(!data.log.since("u2", 0, now).isEmpty() && data.log.since("u2", 0, now).get(0).text.contains("請求書"), "請求されると相手の左下にログが出る");
        check(data.invoices.pendingFor("u2", now) == 1, "請求された数");
        Map<String, Object> inbox = data.invoices.inbox(eco, "u2", now);
        Map<String, Object> iv = Json.obj0(Json.list(inbox, "pending").get(0));
        check(!Json.b(iv, "canPay", true) && Json.str(iv, "blockReason", "").contains("足りません"), "持っていないと払えない: " + Json.str(iv, "blockReason", ""));
        String id = Json.str(iv, "id", "");
        check(!data.invoices.pay(eco, "u2", id, now).ok, "払えないときは払えない");
        mc.inv.computeIfAbsent("u2", k -> new HashMap<>()).put("minecraft:diamond", 5);
        mc.inv.get("u2").put("minecraft:apple", 10);
        // 請求した人の持ち物がいっぱい
        mc.slots = 0; mc.slots = Math.max(0, 0);
        mc.inv.computeIfAbsent("u1", k -> new HashMap<>()).put("minecraft:stone", 64 * 36);
        mc.slots = 36;
        Ranch.Res noRoom = data.invoices.pay(eco, "u2", id, now);
        check(!noRoom.ok && noRoom.message.contains("空き"), "請求した人の持ち物に空きがないと払えない (" + noRoom.message + ")");
        check(eco.balance("u2") == 10_000_000L && mc.inv.get("u2").get("minecraft:diamond") == 5, "払えなかったときは、お金もアイテムも動かない");
        mc.inv.get("u1").clear();
        mc.online.remove("u1");
        check(!data.invoices.pay(eco, "u2", id, now).ok, "請求した人がゲームにいないとアイテムは渡せない");
        mc.online.add("u1");
        Ranch.Res paid = data.invoices.pay(eco, "u2", id, now);
        check(paid.ok, "そろえば払える (" + paid.message + ")");
        check(eco.balance("u1") == 11_000_000L && eco.balance("u2") == 9_000_000L, "お金が移る");
        check(mc.inv.get("u1").get("minecraft:diamond") == 5 && mc.inv.get("u1").get("minecraft:apple") == 10 && mc.inv.get("u2").get("minecraft:diamond") == 0, "アイテムが移る");
        check(!data.invoices.pay(eco, "u2", id, now).ok, "二重には払えない");
        check(data.log.since("u1", 0, now).stream().anyMatch(e -> e.text.contains("支払いました")), "支払われると請求した人にログ");
        check(data.invoices.pendingFor("u2", now) == 0, "払ったら未払いが消える");

        // 断る・取り下げ・期限・上限
        Ranch.Res c2 = data.invoices.create("u1", "Alice", "u2", 500, List.of(), "", now);
        Ranch.Res c3 = data.invoices.create("u1", "Alice", "u3", 500, List.of(), "", now);
        check(c2.ok && c3.ok, "別の請求を出せる");
        String id2 = Json.str(Json.obj0(Json.list(data.invoices.inbox(eco, "u2", now), "pending").get(0)), "id", "");
        check(data.invoices.decline("u2", id2, now).ok && data.invoices.pendingFor("u2", now) == 0, "断れる");
        String id3 = Json.str(Json.obj0(Json.list(data.invoices.sent(eco, "u1", now), "pending").get(0)), "id", "");
        check(data.invoices.cancel("u1", id3, now).ok && data.invoices.pendingFor("u3", now) == 0, "取り下げられる");
        check(!data.invoices.cancel("u2", id3, now).ok, "他人の請求は取り下げられない");
        data.invoices.create("u1", "Alice", "u2", 100, List.of(), "", now);
        check(data.invoices.pendingFor("u2", now + TradeSettings.l("inv.expireHours") * 3_600_000L + 1) == 0, "期限が過ぎると無効になる");
        TradeSettings.set("inv.perTarget", 1);
        data.invoices.create("u1", "Alice", "u3", 100, List.of(), "", now);
        check(!data.invoices.create("u1", "Alice", "u3", 100, List.of(), "", now).ok, "同じ相手への未払いの上限");
        TradeSettings.reset(); TradeSettings.set("inv.cooldownSec", 100);
        check(!data.invoices.create("u1", "Alice", "u2", 100, List.of(), "", now + 1).ok, "続けては請求できない(間隔)");
        TradeSettings.reset();

        // お金が足りない
        TradeSettings.set("inv.cooldownSec", 0);
        data.invoices.create("u2", "Bob", "u3", 5_000L, List.of(), "", now);
        String id4 = Json.str(Json.obj0(Json.list(data.invoices.inbox(eco, "u3", now), "pending").get(0)), "id", "");
        check(!data.invoices.pay(eco, "u3", id4, now).ok && !Json.b(Json.obj0(Json.list(data.invoices.inbox(eco, "u3", now), "pending").get(0)), "moneyOk", true), "お金が足りないと払えない");

        // 闇市アイテムの請求
        SpecialItems.Item sp = null; for (SpecialItems.Item it : SpecialItems.onSale()) if (it.kind != SpecialItems.Kind.PASSPORT && !it.hostile && it.rank <= 1) { sp = it; break; }
        check(!data.invoices.create("u1", "Alice", "u2", 0, List.of(Json.map("k", "sp", "id", sp.id, "n", 1)), "", now).ok, "裏パスポートが無いと闇市のアイテムは請求できない");
        store.putMap(Store.NS_BLACK, "u1", Json.map("ever", true, "rank", 3)); store.putMap(Store.NS_BLACK, "u2", Json.map("ever", true, "rank", 3));
        TradeSettings.set("inv.perTarget", 9);
        Ranch.Res c5 = data.invoices.create("u1", "Alice", "u2", 0, List.of(Json.map("k", "sp", "id", sp.id, "n", 1)), "", now + 5);
        check(c5.ok, "闇市のアイテムも請求できる (" + c5.message + ")");
        String id5 = null; for (Object o : Json.list(data.invoices.inbox(eco, "u2", now), "pending")) if (Json.str(Json.obj0(o), "summary", "").contains(sp.name)) id5 = Json.str(Json.obj0(o), "id", "");
        check(!data.invoices.pay(eco, "u2", id5, now).ok, "闇市のアイテムが無いと払えない");
        black.give("u2", sp.id, 1);
        check(data.invoices.pay(eco, "u2", id5, now).ok && black.count("u1", sp.id) == 1 && black.count("u2", sp.id) == 0, "闇市のアイテムが移る");

        // 検索
        check(!data.invoices.findPlayers("bo", "u1", 10).isEmpty() && Json.str(data.invoices.findPlayers("bo", "u1", 10).get(0), "name", "").equals("Bob"), "名前検索(部分一致)");
        check(data.invoices.findPlayers("alice", "u1", 10).isEmpty(), "自分は出ない");
        check(data.invoices.nearby("u1").size() == 1, "近くのプレイヤー");
        // 保存・再読込
        GameData d2 = new GameData(store); d2.load(); d2.mc = mc; d2.invoices.black = black;
        check(d2.invoices.sent(eco, "u1", now).get("history") != null, "再起動しても請求書が残る");

        // ログ
        GameLog gl2 = new GameLog();
        gl2.add("x", "info", "a", 1000); gl2.add("x", "info", "b", 2000);
        check(gl2.since("x", 0, 3000).size() == 2 && gl2.since("x", gl2.since("x", 0, 3000).get(0).id, 3000).size() == 1, "ログは新しい分だけ取れる");
        check(gl2.since("x", 0, 3000 + GameLog.MAX_AGE_MS).isEmpty(), "時間が経つと消える");
        TradeSettings.reset();
    }
}
