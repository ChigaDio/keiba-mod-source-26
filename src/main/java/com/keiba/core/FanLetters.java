package com.keiba.core;

import java.util.*;

/**
 * ファンレター。応援や、プレイヤーの馬(出走馬・幼駒・種牡馬・繁殖牝馬)へのメッセージが、ときどき届く。
 *
 * <h3>文面(1500種類・自動)</h3>
 * 5つの話題(応援・出走馬・幼駒・種牡馬・繁殖牝馬) × 10人の差出人(書き出しと結びが違う) × 30通りの本文(出だし6×つづき5) = 1500。
 * 馬の話題には、その人の実際の馬の名前が入る。同じ番号なら必ず同じ文面で、番号が違えば必ず文面が違う。
 *
 * <h3>贈り物のレベルデザイン</h3>
 * 手紙の約半分に贈り物がつく。贈り物は4段階: コモン(エサ・石炭・板材など)→アンコモン(金のニンジン・金・エメラルド・闇市の低ランクの品)→
 * レア(ダイヤ・金のリンゴ・馬鎧・鞍・ネザライトの欠片)→超レア(ネザライトのインゴット・不死のトーテム・ダイヤブロックなど)。
 * 段階の出やすさ・全体の確率・1日の通数・保管数・保管日数は、管理画面の「ファンレター」で変えられる。
 * 受け取るときは、持ち物に空きがないと受け取れない(マイクラのアイテムが入りきらないとき)。
 */
public final class FanLetters {
    public static final String NS_ID = "letters";

    public enum Subject {
        CHEER("応援"), HORSE("出走馬"), FOAL("幼駒"), SIRE("種牡馬"), DAM("繁殖牝馬");
        public final String label;
        Subject(String l) { label = l; }
    }

    public static final int SUBJECTS = 5, PERSONAS = 10, VARIANTS = 30, TOTAL = SUBJECTS * PERSONAS * VARIANTS;

    // ------------------------------------------------------------------ 文面の部品
    static final String[] PERSONA = { "小学生のファン", "競馬歴40年の老紳士", "牧場の娘さん", "会社帰りの会社員", "遠くに住む学生", "元・厩舎スタッフ", "入院中のファン", "初めて競馬を見た主婦", "記者志望の青年", "海外に住むファン" };
    static final String[][] PEN = {
            { "ポニーくん", "にんじん大好き", "ゆうた" }, { "白髪の常連", "老いた観客", "馬券おじさん" }, { "麦わら帽子", "丘の牧場より", "朝露" },
            { "終電間際", "残業帰り", "窓際の観客" }, { "春の下宿より", "夜行バス", "試験前の応援団" }, { "元・厩務員", "朝の調教場", "蹄鉄の音" },
            { "窓辺の観客", "白い病室より", "テレビの前" }, { "ベランダの主婦", "初心者の私", "日曜の観客" }, { "見習い記者", "取材ノート", "夢の実況席" },
            { "海の向こうより", "時差ぼけの応援", "遠い国の観客" } };
    static final String[] GREET = {
            "はじめまして! ぼく、{o}さんのファンです。", "拝啓、{o}殿。突然の手紙をお許しください。", "{o}さん、こんにちは。牧場のそばから手紙を書いています。", "{o}さん、お疲れさまです。電車の中で書いています。",
            "{o}さんへ。遠くから、ずっと応援しています。", "{o}さん、ご無沙汰しています。むかし馬の世話をしていた者です。", "{o}さんへ。病室の窓から、レースの画面を見ています。", "{o}さん、はじめまして。競馬のことはまだよく分かりませんが。",
            "{o}さん、お手紙失礼します。いつか実況席に座るのが夢の者です。", "{o}さんへ。海の向こうから、手紙を送ります。" };
    static final String[] CLOSE = {
            "おうえんしてます! がんばってね!", "末筆ながら、ご健康と、馬たちの無事を祈っております。", "また、朝の牧場に遊びに来てくださいね。", "明日も仕事ですが、あなたの馬のおかげで頑張れます。",
            "次のレースも、画面の前で叫びます!", "馬たちを、どうか大事にしてやってください。", "元気をもらっています。ありがとう。", "これからも、少しずつ勉強して応援します。",
            "いつか、あなたの馬の記事を書くのが目標です。", "時差があっても、夜中に起きて見ています。" };

    // 話題ごとの出だし(6) と つづき(5)。{h}=馬の名前 {o}=持ち主
    static final String[][] OPEN = {
            { "いつも配信のようなレースを楽しませてもらっています。", "{o}さんの名前を、競馬場で見かけるたびに嬉しくなります。", "この前のレースの熱が、まだ冷めません。", "競馬場に来ると、{o}さんの勝負服を探してしまいます。", "毎日、{o}さんの結果を調べるのが日課です。", "牧場の景色と、{o}さんの馬たちが大好きです。" },
            { "{h}の走りを見て、胸が熱くなりました。", "{h}がゲートに入る瞬間、息を止めて見ていました。", "{h}の末脚が忘れられません。", "{h}が先頭に立った瞬間、思わず立ち上がりました。", "パドックの{h}は、本当に落ち着いていて立派でした。", "{h}の最後の直線は、何度でも見返したくなります。" },
            { "{h}はまだ小さいのに、元気に走り回っていますね。", "幼い{h}を放牧場で見かけました。", "{h}の成長が、毎日の楽しみです。", "{h}は、どんな大人の馬になるのでしょう。", "小さな{h}が、母馬のそばを離れない姿に和みました。", "{h}の目が、とても澄んでいました。" },
            { "種牡馬の{h}の血統を、ずっと追いかけています。", "{h}の子どもたちが走る日を、楽しみにしています。", "{h}は、本当に立派な父になりましたね。", "引退した{h}が、種牡馬として元気だと聞いて嬉しくなりました。", "{h}の産駒を、いつか見てみたいです。", "{h}の現役時代の走りを、まだ覚えています。" },
            { "繁殖牝馬の{h}が、無事に過ごしていると聞いて安心しました。", "{h}の母としての優しさが、牧場の人たちの話題です。", "{h}の仔が、いつか走る日を待っています。", "引退した{h}が、のんびり暮らしている姿が好きです。", "{h}の血を、ぜひ大切に繋いでください。", "{h}は、きっといいお母さんになります。" } };
    static final String[][] BODY = {
            { "勝っても負けても、応援し続けます。", "馬と人が一緒に走っているようで、感動しました。", "次はどんな名勝負が見られるのか、わくわくしています。", "あなたの馬のおかげで、競馬が好きになりました。", "一頭一頭を大切にしているのが、伝わってきます。" },
            { "あの根性は、きっと日々の調教のたまものですね。", "どうか怪我なく、長く走り続けてほしいです。", "次のレースでは、きっと大きな舞台に立つと信じています。", "勝負服が、風にたなびく姿がまぶしかったです。", "あの走りは、これからも語り継がれると思います。" },
            { "元気に育って、いつかターフで会えますように。", "牧場の人たちに大切にされているのが分かります。", "初めて立ったときの話も、聞いてみたいです。", "名前の由来も、いつか教えてください。", "怪我や病気をせず、すくすく育ちますように。" },
            { "血統表を眺めるだけで、一日が過ぎてしまいます。", "どうか、いい繁殖牝馬との出会いがありますように。", "産駒たちが、父の走りを受け継いでくれると信じています。", "父として、これからも元気でいてください。", "いつか、産駒のレースを一緒に見たいです。" },
            { "出産は、馬にとって大仕事ですね。どうかご無事で。", "母馬の優しさは、仔馬に伝わると思います。", "この血が、また新しい名馬を生むと信じています。", "のんびりした毎日が、何よりのごほうびですね。", "牧場で一緒に暮らせるなんて、うらやましいです。" } };

    // ------------------------------------------------------------------ 贈り物の表
    private static final class G {
        final String id; final int lo, hi;
        G(String id, int lo, int hi) { this.id = id.contains(":") ? id : "minecraft:" + id; this.lo = lo; this.hi = hi; }
    }
    private static G g(String id, int lo, int hi) { return new G(id, lo, hi); }

    static final List<G> T1 = List.of(g("carrot", 4, 12), g("apple", 3, 10), g("wheat", 6, 16), g("sugar", 4, 12), g("beetroot", 3, 8), g("melon_slice", 4, 10), g("hay_block", 1, 3),
            g("coal", 8, 24), g("copper_ingot", 4, 16), g("iron_ingot", 3, 10), g("redstone", 8, 24), g("lapis_lazuli", 6, 16), g("oak_planks", 16, 48), g("stone_bricks", 16, 48),
            g("glass", 8, 24), g("bread", 4, 12), g("cooked_beef", 4, 10));
    static final List<G> T2 = List.of(g("golden_carrot", 2, 6), g("honey_bottle", 2, 5), g("gold_ingot", 3, 8), g("iron_ingot", 10, 24), g("amethyst_shard", 4, 12), g("quartz", 8, 20),
            g("emerald", 1, 4), g("hay_block", 3, 8), g("golden_apple", 1, 1), g("copper_block", 2, 6), g("lapis_block", 1, 3), g("glowstone", 4, 12), g("white_wool", 8, 16), g("cake", 1, 1));
    static final List<G> T3 = List.of(g("diamond", 1, 3), g("emerald", 4, 12), g("golden_apple", 1, 2), g("gold_block", 1, 3), g("iron_block", 2, 5), g("netherite_scrap", 1, 1),
            g("experience_bottle", 4, 12), g("ender_pearl", 2, 4), g("name_tag", 1, 2), g("saddle", 1, 1), g("iron_horse_armor", 1, 1), g("golden_horse_armor", 1, 1), g("diamond_horse_armor", 1, 1));
    static final List<G> T4 = List.of(g("diamond", 4, 8), g("emerald_block", 1, 3), g("netherite_ingot", 1, 1), g("enchanted_golden_apple", 1, 1), g("totem_of_undying", 1, 1),
            g("netherite_scrap", 2, 3), g("diamond_block", 1, 1));
    static final String[] TIER_NAME = { "", "ささやかな贈り物", "うれしい贈り物", "すごい贈り物", "奇跡の贈り物" };

    /** 受け取るために必要なスロット数の見積もり(64個で1スロット)。 */
    public static int slotsNeeded(List<Map<String, Object>> gifts) {
        int s = 0;
        for (Map<String, Object> m : gifts) if (Json.str(m, "k", "mc").equals("mc")) s += (Math.max(1, Json.i(m, "n", 1)) + 63) / 64;
        return s;
    }

    // ------------------------------------------------------------------ 文面の組み立て
    /** 手紙の番号(0〜1499)から、話題・差出人・本文の番号を決める。 */
    public static int subjectOf(int t) { return t % SUBJECTS; }
    public static int personaOf(int t) { return (t / SUBJECTS) % PERSONAS; }
    public static int variantOf(int t) { return t / (SUBJECTS * PERSONAS); }

    public static String text(int t, String owner, String horse) {
        int s = subjectOf(t), p = personaOf(t), v = variantOf(t);
        String body = GREET[p] + "\n" + OPEN[s][v % 6] + BODY[s][v / 6] + "\n" + CLOSE[p];
        return body.replace("{o}", owner).replace("{h}", horse);
    }

    public static String title(int t, String pen) { return "「" + pen + "」さんからの手紙(" + Subject.values()[subjectOf(t)].label + ")"; }

    // ------------------------------------------------------------------ 状態
    private final GameData data;
    public volatile BlackMarket black;
    public volatile Economy eco;
    public FanLetters(GameData data) { this.data = data; }

    private final Map<String, Long> nextCheck = new HashMap<>();
    private long seq;

    private Map<String, Object> doc(String uuid) {
        Map<String, Object> m = data.store.getMap(Store.NS_META, "letters:" + uuid);
        return m == null ? Json.map("items", new ArrayList<>(), "next", 0L, "day", 0L, "today", 0) : m;
    }
    private void save(String uuid, Map<String, Object> d) { data.store.putMap(Store.NS_META, "letters:" + uuid, d); }

    public static boolean enabled() { return TradeSettings.i("letter.enabled") != 0; }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> d) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (Object o : Json.list(d, "items")) if (o instanceof Map) l.add((Map<String, Object>) o);
        return l;
    }

    public synchronized int unread(String uuid) {
        int n = 0;
        for (Map<String, Object> m : items(doc(uuid))) if (!Json.b(m, "read", false)) n++;
        return n;
    }

    /** 受け取っていない贈り物がある通数。 */
    public synchronized int unclaimed(String uuid) {
        int n = 0;
        for (Map<String, Object> m : items(doc(uuid))) if (!Json.b(m, "claimed", false) && !Json.list(m, "gifts").isEmpty()) n++;
        return n;
    }

    // ------------------------------------------------------------------ 届ける

    /** 毎秒呼んでよい(内部で間引く)。最近ゲーム・Webに来た人のところへ、間をあけて手紙を届ける。 */
    public synchronized void tick(long now) {
        if (!enabled()) return;
        if (now - lastScan < 30_000L) return;
        lastScan = now;
        long activeMs = TradeSettings.l("letter.activeDays") * 86_400_000L;
        for (String id : data.store.ids(Store.NS_PLAYERS)) {
            Map<String, Object> pm = data.store.getMap(Store.NS_PLAYERS, id);
            if (pm == null || CpuOwner.isCpu(id)) continue;
            if (now - Json.l(pm, "lastSeen", 0) > activeMs) continue;
            try { deliverDue(id, Json.str(pm, "name", id), now); } catch (RuntimeException e) { System.err.println("[keiba] ファンレター: " + e); }
        }
    }
    private long lastScan;

    /** 届ける時刻が来ていれば届ける。届けた通数を返す。 */
    public synchronized int deliverDue(String uuid, String name, long now) {
        if (!enabled()) return 0;
        Map<String, Object> d = doc(uuid);
        long next = Json.l(d, "next", 0);
        List<Horse> hs = data.horsesOf(uuid);
        hs.removeIf(h -> h.deceased);
        int alive = hs.size();
        double interval = Math.max(1, TradeSettings.get("letter.intervalMin")) * 60_000.0 / Math.min(3.0, 1.0 + 0.15 * alive);
        if (next == 0) { d.put("next", now + (long) (interval * (0.3 + 0.7 * new Random(uuid.hashCode()).nextDouble()))); save(uuid, d); return 0; }
        int made = 0;
        while (now >= next && made < 3) {
            long day = Ops.active() ? Ops.dayIndex(now) : now / 86_400_000L;
            int today = Json.l(d, "day", 0) == day ? Json.i(d, "today", 0) : 0;
            if (today >= TradeSettings.i("letter.maxPerDay")) break;
            Random rng = new Random(Objects.hash(uuid, next, seq++));
            Map<String, Object> it = make(uuid, name, hs, rng, now);
            if (it != null) {
                List<Map<String, Object>> l = items(d);
                l.add(0, it);
                int max = TradeSettings.i("letter.maxStored");
                while (l.size() > max) {   // 古い読んだ手紙から捨てる
                    int idx = -1;
                    for (int i = l.size() - 1; i >= 0; i--) if (Json.b(l.get(i), "read", false) && (Json.b(l.get(i), "claimed", false) || Json.list(l.get(i), "gifts").isEmpty())) { idx = i; break; }
                    l.remove(idx >= 0 ? idx : l.size() - 1);
                }
                d.put("items", new ArrayList<Object>(l));
                d.put("day", day); d.put("today", today + 1);
                made++;
                data.log.add(uuid, "letter", "✉ ファンレターが届きました(" + Json.str(it, "title", "") + ")", now);
            }
            next += (long) (interval * (0.6 + 0.8 * rng.nextDouble()));
            if (next <= now) next = now + (long) interval;
        }
        d.put("next", Math.max(next, now + 60_000L));
        save(uuid, d);
        return made;
    }

    /** 手紙を1通つくる(話題はその人の馬の状況から)。 */
    public synchronized Map<String, Object> make(String uuid, String name, List<Horse> hs, Random rng, long now) {
        return make(uuid, name, hs, rng, now, -1);
    }

    public synchronized Map<String, Object> make(String uuid, String name, List<Horse> hs, Random rng, long now, int forceSubject) {
        List<Horse> racing = new ArrayList<>(), foals = new ArrayList<>(), sires = new ArrayList<>(), dams = new ArrayList<>();
        for (Horse h : hs) {
            if (h.deceased) continue;
            double age = h.ageYears(now, Training.CFG.yearMs);
            if (h.retired) { if (h.sex == Enums.Sex.COLT) sires.add(h); else if (h.sex == Enums.Sex.FILLY) dams.add(h); }
            else if (age < 2.0) foals.add(h);
            else racing.add(h);
        }
        double[] w = { 2, racing.isEmpty() ? 0 : 3, foals.isEmpty() ? 0 : 3, sires.isEmpty() ? 0 : 2, dams.isEmpty() ? 0 : 2 };
        int s;
        if (forceSubject >= 0) s = forceSubject;
        else {
            double sum = 0; for (double x : w) sum += x;
            double r = rng.nextDouble() * sum; s = 0;
            for (int i = 0; i < w.length; i++) { r -= w[i]; if (r < 0) { s = i; break; } }
        }
        List<Horse> pool = s == 1 ? racing : s == 2 ? foals : s == 3 ? sires : s == 4 ? dams : List.of();
        if (s != 0 && pool.isEmpty()) s = 0;
        Horse h = s == 0 ? null : pool.get(rng.nextInt(pool.size()));
        int p = rng.nextInt(PERSONAS), v = rng.nextInt(VARIANTS);
        int t = v * (SUBJECTS * PERSONAS) + p * SUBJECTS + s;
        String pen = PEN[p][rng.nextInt(PEN[p].length)];
        Map<String, Object> it = Json.map("id", "ltr-" + Long.toHexString(now) + "-" + (seq++), "t", t, "ms", now, "subject", Subject.values()[s].name(), "subjectLabel", Subject.values()[s].label,
                "persona", PERSONA[p], "pen", pen, "title", title(t, pen), "text", text(t, name, h == null ? "" : h.name), "horse", h == null ? "" : h.id, "horseName", h == null ? "" : h.name,
                "read", false, "claimed", false, "expires", now + TradeSettings.l("letter.expireDays") * 86_400_000L);
        List<Object> gifts = rollGifts(uuid, h, rng);
        it.put("gifts", gifts);
        it.put("tier", gifts.isEmpty() ? 0 : Json.i((Map<String, Object>) gifts.get(0), "tier", 1));
        return it;
    }

    private int pickTier(Random rng) {
        double w1 = TradeSettings.get("letter.w.common"), w2 = TradeSettings.get("letter.w.uncommon"), w3 = TradeSettings.get("letter.w.rare"), w4 = TradeSettings.get("letter.w.epic");
        double sum = Math.max(0.0001, w1 + w2 + w3 + w4), r = rng.nextDouble() * sum;
        if ((r -= w1) < 0) return 1; if ((r -= w2) < 0) return 2; if ((r -= w3) < 0) return 3; return 4;
    }

    private List<Object> rollGifts(String uuid, Horse h, Random rng) {
        List<Object> out = new ArrayList<>();
        if (rng.nextDouble() * 100 >= TradeSettings.get("letter.giftPct")) return out;
        int tier = pickTier(rng);
        List<G> tbl = tier == 1 ? T1 : tier == 2 ? T2 : tier == 3 ? T3 : T4;
        int kinds = tier == 1 ? 1 : tier == 2 ? 1 + rng.nextInt(2) : tier == 3 ? 2 : 2 + rng.nextInt(2);
        Set<String> used = new HashSet<>();
        for (int i = 0; i < kinds; i++) {
            G x = tbl.get(rng.nextInt(tbl.size()));
            if (!used.add(x.id)) continue;
            McBridge mc = data.mc;
            if (mc != null && mc.nameOf(x.id) == null) continue;   // このバージョンに無いアイテムは出さない
            int n = x.lo + (x.hi > x.lo ? rng.nextInt(x.hi - x.lo + 1) : 0);
            out.add(Json.map("k", "mc", "id", x.id, "n", n, "name", ItemNames.ja(x.id), "tier", tier));
        }
        // 闇市の品(ランクの低いもの): 裏パスポートを持つ人だけ。アンコモン以上で、ときどき
        if (tier >= 2 && black != null && black.everHad(uuid) && rng.nextDouble() < 0.35) {
            int maxRank = tier == 2 ? 1 : tier == 3 ? 2 : 3;
            List<SpecialItems.Item> cand = new ArrayList<>();
            for (SpecialItems.Item it : SpecialItems.onSale()) if (it.kind != SpecialItems.Kind.PASSPORT && !it.hostile && it.rank <= maxRank && it.rank >= Math.max(1, maxRank - 1)) cand.add(it);
            if (!cand.isEmpty()) {
                SpecialItems.Item it = cand.get(rng.nextInt(cand.size()));
                out.add(Json.map("k", "sp", "id", it.id, "n", 1, "name", it.name, "tier", tier));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 読む・受け取る

    public synchronized Map<String, Object> mine(String uuid, String name, long now) {
        if (enabled()) deliverDue(uuid, name, now);
        Map<String, Object> d = doc(uuid);
        List<Map<String, Object>> l = items(d);
        boolean changed = l.removeIf(m -> now > Json.l(m, "expires", Long.MAX_VALUE));
        if (changed) { d.put("items", new ArrayList<Object>(l)); save(uuid, d); }
        List<Object> out = new ArrayList<>();
        int unread = 0;
        for (Map<String, Object> m : l) {
            if (!Json.b(m, "read", false)) unread++;
            Map<String, Object> c = new LinkedHashMap<>(m);
            c.put("giftText", giftText(m));
            c.put("giftSlots", slotsNeeded(giftsOf(m)));
            c.put("remainingMs", Math.max(0, Json.l(m, "expires", now) - now));
            out.add(c);
        }
        return Json.map("enabled", enabled(), "items", out, "unread", unread, "unclaimed", unclaimed(uuid), "total", TOTAL, "mc", data.mc != null);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> giftsOf(Map<String, Object> m) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (Object o : Json.list(m, "gifts")) if (o instanceof Map) l.add((Map<String, Object>) o);
        return l;
    }

    public static String giftText(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> g : giftsOf(m)) { if (sb.length() > 0) sb.append("、"); sb.append(Json.str(g, "name", "")).append(" ×").append(Json.i(g, "n", 1)); }
        return sb.toString();
    }

    public synchronized boolean markRead(String uuid, String id) {
        Map<String, Object> d = doc(uuid);
        boolean any = false;
        for (Map<String, Object> m : items(d)) if (id.equals(Json.str(m, "id", "")) || id.equals("*")) { if (!Json.b(m, "read", false)) { m.put("read", true); any = true; } }
        if (any) { List<Object> l = new ArrayList<>(); for (Map<String, Object> m : items(d)) l.add(m); d.put("items", l); save(uuid, d); }
        return any;
    }

    public synchronized Ranch.Res claim(String uuid, String id, long now) {
        Map<String, Object> d = doc(uuid);
        List<Map<String, Object>> l = items(d);
        Map<String, Object> m = null;
        for (Map<String, Object> x : l) if (id.equals(Json.str(x, "id", ""))) m = x;
        if (m == null) return Ranch.Res.fail("その手紙はありません");
        List<Map<String, Object>> gifts = giftsOf(m);
        if (Json.b(m, "claimed", false)) return Ranch.Res.fail("贈り物はもう受け取りました");
        if (gifts.isEmpty()) return Ranch.Res.fail("この手紙に贈り物はありません");
        List<McBridge.Stack> mcs = new ArrayList<>();
        for (Map<String, Object> g : gifts) if (Json.str(g, "k", "mc").equals("mc")) mcs.add(new McBridge.Stack(Json.str(g, "id", ""), Json.i(g, "n", 1)));
        if (!mcs.isEmpty()) {
            McBridge mc = data.mc;
            if (mc == null) return Ranch.Res.fail("Minecraftのアイテムは、ゲームに接続しているサーバーでだけ受け取れます");
            if (!mc.online(uuid)) return Ranch.Res.fail("Minecraftのアイテムを受け取るには、ゲームにログインしてください");
            String why = mc.canGive(uuid, mcs);
            if (why != null) return Ranch.Res.fail(why);
            why = mc.give(uuid, mcs);
            if (why != null) return Ranch.Res.fail(why);
        }
        for (Map<String, Object> g : gifts) if (Json.str(g, "k", "mc").equals("sp") && black != null) black.give(uuid, Json.str(g, "id", ""), Json.i(g, "n", 1));
        m.put("claimed", true); m.put("read", true);
        List<Object> out = new ArrayList<>(); for (Map<String, Object> x : l) out.add(x);
        d.put("items", out); save(uuid, d);
        data.log.add(uuid, "letter", "🎁 贈り物を受け取りました: " + giftText(m), now);
        try { data.kpi.log("letter_claim", uuid, "", null, gifts.size(), Json.str(m, "id", ""), "sys", now); } catch (RuntimeException ignored) { }
        return Ranch.Res.ok("贈り物を受け取りました: " + giftText(m));
    }
}
