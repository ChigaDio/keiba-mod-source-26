package com.keiba.core;

import com.keiba.core.Ranch.Res;
import com.keiba.core.SpecialItems.Item;
import com.keiba.core.SpecialItems.Kind;

import java.util.*;

/**
 * 闇市(裏パスポート・特殊アイテム)。
 * <ul>
 * <li>裏パスポート: 競馬場の「ちょっと見た目が違う観客」に、レースが終わるまでの間に決まった回数(既定10回)話しかけると、買えるかどうか聞かれる。
 *     レースが終わると話しかけた回数は0に戻る。一度でも手に入れると、タブレットに悪魔のアイコンが出て、ランクアップ(解放)と再発行ができる</li>
 * <li>ランク: 1〜5。ランクが上がるほど、買えるアイテムが増える。ランクアップには費用がかかる</li>
 * <li>アイテム: 買うと「持ち物(バッグ)」に入り、マイページ・タブレットから馬に使える。ゲーム内では実物のアイテムとして取り出し、手に持って馬に使うこともできる</li>
 * <li>能力・調子・疲れなどレースに関わる効果は、出走受付中にだけ使える</li>
 * </ul>
 * お金・持ち物はこのクラスだけが書き換える。ゲーム内の実物アイテムは、取り出した分だけ持ち物から減る(使うと実物が1つ減る)。
 */
public final class BlackMarket {
    private final GameData data;
    private final Economy eco;
    private final Scheduler sched;
    public static final String SRC = "black";

    public BlackMarket(GameData data, Economy eco, Scheduler sched) { this.data = data; this.eco = eco; this.sched = sched; }

    // ------------------------------------------------------------------ 状態

    private Map<String, Object> doc(String uuid) {
        Map<String, Object> m = data.store.getMap(Store.NS_BLACK, uuid);
        return m == null ? new LinkedHashMap<>() : m;
    }
    private void save(String uuid, Map<String, Object> m) { data.store.putMap(Store.NS_BLACK, uuid, m); }

    public synchronized boolean everHad(String uuid) { return uuid != null && Json.b(doc(uuid), "ever", false); }
    public synchronized int rank(String uuid) { return everHad(uuid) ? Math.max(1, Math.min(SpecialItems.MAX_RANK, Json.i(doc(uuid), "rank", 1))) : 0; }

    public synchronized Map<String, Integer> bag(String uuid) {
        Map<String, Integer> out = new LinkedHashMap<>();
        Object b = doc(uuid).get("bag");
        if (b instanceof Map<?, ?> bm) for (Map.Entry<?, ?> e : bm.entrySet()) if (e.getValue() instanceof Number n && n.intValue() > 0) out.put(String.valueOf(e.getKey()), n.intValue());
        return out;
    }

    private void putBag(String uuid, Map<String, Integer> bag) {
        Map<String, Object> d = doc(uuid);
        Map<String, Object> b = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : bag.entrySet()) if (e.getValue() > 0) b.put(e.getKey(), e.getValue());
        d.put("bag", b);
        save(uuid, d);
    }

    public synchronized int count(String uuid, String itemId) { return bag(uuid).getOrDefault(itemId, 0); }

    /** 持ち物にアイテムを足す(購入・報酬・実物をしまうとき)。 */
    public synchronized void give(String uuid, String itemId, int n) {
        Map<String, Integer> b = bag(uuid);
        b.merge(itemId, n, Integer::sum);
        putBag(uuid, b);
    }

    /** 持ち物から n 個取り上げる(足りなければ false で何も取らない)。 */
    public synchronized boolean takeItems(String uuid, String itemId, int n) {
        Map<String, Integer> b = bag(uuid);
        int have = b.getOrDefault(itemId, 0);
        if (n < 1 || have < n) return false;
        b.put(itemId, have - n);
        putBag(uuid, b);
        return true;
    }

    private boolean take(String uuid, String itemId) {
        Map<String, Integer> b = bag(uuid);
        int have = b.getOrDefault(itemId, 0);
        if (have < 1) return false;
        b.put(itemId, have - 1);
        putBag(uuid, b);
        return true;
    }

    // ------------------------------------------------------------------ 競馬場の話しかけ(裏パスポート)

    public static final class Talk {
        public int count, needed;
        /** 「買うかい?」の選択肢を出す */
        public boolean offer;
        public long price;
        public String line = "";
    }

    private long epoch(String venueId) {
        Map<String, Object> m = data.store.getMap(Store.NS_BLACK, "_epoch");
        return m == null ? 0 : Json.l(m, venueId, 0);
    }

    /** その競馬場のレースが終わった。話しかけた回数は、みんな0に戻る。 */
    public synchronized void onRaceEnd(String venueId) {
        Map<String, Object> m = data.store.getMap(Store.NS_BLACK, "_epoch");
        if (m == null) m = new LinkedHashMap<>();
        m.put(venueId, Json.l(m, venueId, 0) + 1);
        data.store.putMap(Store.NS_BLACK, "_epoch", m);
    }

    private static final String[] LINES = {
            "……見ない顔だな。", "こんなところで、何を見ている。", "レースは、馬券だけが楽しみじゃない。", "……いい目をしているな。", "声が大きい。もう少し小さく話せ。",
            "裏の話に、興味があるのか。", "……俺を、信用していいと思うか?", "もう少しだ。もう少し話そう。", "ここまで付き合うやつは、珍しい。", "……いいだろう。"};

    /** 見た目の違う観客に話しかけた。話した回数を1つ進める。 */
    public synchronized Talk talk(String uuid, String venueId, long now) {
        Talk t = new Talk();
        t.needed = TradeSettings.i("black.talkNeeded"); t.price = Math.round(TradeSettings.get("black.passportPrice"));
        if (!SpecialItems.enabled()) { t.line = "……"; return t; }
        Map<String, Object> d = doc(uuid);
        @SuppressWarnings("unchecked") Map<String, Object> tk = d.get("talk") instanceof Map ? (Map<String, Object>) d.get("talk") : new LinkedHashMap<>();
        @SuppressWarnings("unchecked") Map<String, Object> v = tk.get(venueId) instanceof Map ? (Map<String, Object>) tk.get(venueId) : new LinkedHashMap<>();
        long ep = epoch(venueId);
        int n = Json.l(v, "ep", -1) == ep ? Json.i(v, "n", 0) : 0;
        long at = Json.l(v, "at", 0);
        boolean ever = Json.b(d, "ever", false);
        if (ever) { t.count = n; t.line = "もう渡しただろう。……なくしたなら、あの端末(タブレット)の悪魔の印から、また用意してやる。"; return t; }
        long gap = Math.round(TradeSettings.get("black.talkGapSec") * 1000);
        if (n > 0 && now - at < gap) { t.count = n; t.offer = n >= t.needed; t.line = n >= t.needed ? "……どうする。" : "……少し、間をおけ。"; return t; }
        n++;
        v.put("ep", ep); v.put("n", n); v.put("at", now);
        tk.put(venueId, v); d.put("talk", tk); save(uuid, d);
        t.count = n; t.offer = n >= t.needed;
        if (t.offer) t.line = "……いいだろう。裏の世界の入口を開く、パスポートを売ってやる。" + Money.fmt(t.price) + "だ。買うか?";
        else t.line = LINES[Math.min(LINES.length - 1, (int) Math.floor((n - 1) * (double) LINES.length / Math.max(1, t.needed)))];
        return t;
    }

    /** 今のレースの間に話した回数(話しかけていなければ0)。 */
    public synchronized int talkCount(String uuid, String venueId) {
        Map<String, Object> d = doc(uuid);
        if (!(d.get("talk") instanceof Map<?, ?> tk) || !(tk.get(venueId) instanceof Map<?, ?> v)) return 0;
        @SuppressWarnings("unchecked") Map<String, Object> vm = (Map<String, Object>) v;
        return Json.l(vm, "ep", -1) == epoch(venueId) ? Json.i(vm, "n", 0) : 0;
    }

    /** 話しかけた回数がそろったあとに、パスポートを買う。 */
    public synchronized Res buyPassport(String uuid, String venueId, long now) {
        if (!SpecialItems.enabled()) return Res.fail("いまは取り扱っていません");
        if (everHad(uuid)) return Res.fail("もうパスポートを持っています(なくしたときは、タブレットの悪魔のアイコンから再発行できます)");
        if (talkCount(uuid, venueId) < TradeSettings.i("black.talkNeeded")) return Res.fail("……まだ、話は終わっていない");
        long price = Math.round(TradeSettings.get("black.passportPrice"));
        if (!eco.withdraw(uuid, price)) return Res.fail("所持金が足りません(" + Money.fmt(price) + ")");
        Map<String, Object> d = doc(uuid);
        d.put("ever", true); d.put("rank", 1); d.put("since", now);
        save(uuid, d);
        data.kpi.log("black_passport", uuid, "", null, price, "buy", SRC, now);
        return Res.ok("裏パスポートを手に入れた。(" + Money.fmt(price) + ")");
    }

    /**
     * 管理者が裏パスポートを付与する(自分に・補填として)。お金はかからず、話しかける必要もない。
     * まだ持ったことがなければ入手済みにして、ランクを rank にする(1〜最高)。すでに持っている人には、
     * ランクは下げず(rank のほうが高ければ上げる)、パスポートのアイテムをもう一度渡す(なくした人への補填)。
     * アイテムそのものは、ゲーム内でその人がオンラインのときに渡される(takePending)。
     */
    public synchronized Res adminGrant(String uuid, int rank, long now, String by) {
        if (uuid == null || uuid.isEmpty()) return Res.fail("プレイヤーを選んでください");
        boolean had = everHad(uuid);
        int cur = rank(uuid);
        int to = Math.max(Math.max(1, cur), Math.min(SpecialItems.MAX_RANK, Math.max(1, rank)));
        Map<String, Object> d = doc(uuid);
        d.put("ever", true); d.put("rank", to); d.put("pending", true);
        if (!had) d.put("since", now);
        save(uuid, d);
        data.kpi.log("black_passport", by == null ? "" : by, "", null, 0, "admin grant " + uuid + " rank" + to, SRC, now);
        return Res.ok(had ? "裏パスポートをもう一度渡します(ランク" + to + ")" : "裏パスポートを付与しました(ランク" + to + ")");
    }

    /** 渡すのを待っているパスポート(管理者の付与)があるか。 */
    public synchronized boolean hasPending(String uuid) { return Json.b(doc(uuid), "pending", false); }

    /** 待っていたパスポートを渡す(あれば true。印は消える)。 */
    public synchronized boolean takePending(String uuid) {
        Map<String, Object> d = doc(uuid);
        if (!Json.b(d, "pending", false)) return false;
        d.remove("pending"); save(uuid, d);
        return true;
    }

    /** なくしたパスポートの再発行(ランクはそのまま)。 */
    public synchronized Res reissue(String uuid, long now) {
        if (!everHad(uuid)) return Res.fail("まだ裏パスポートを持ったことがありません");
        long price = Math.round(TradeSettings.get("black.reissuePrice"));
        if (!eco.withdraw(uuid, price)) return Res.fail("所持金が足りません(" + Money.fmt(price) + ")");
        data.kpi.log("black_passport", uuid, "", null, price, "reissue", SRC, now);
        return Res.ok("裏パスポートを再発行しました。(" + Money.fmt(price) + ")");
    }

    public static long rankCost(int toRank) { return Math.round(TradeSettings.get("black.rank" + toRank + "Cost")); }

    /** パスポートのランクを1つ上げる(解放)。 */
    public synchronized Res rankUp(String uuid, long now) {
        if (!SpecialItems.enabled()) return Res.fail("いまは取り扱っていません");
        if (!everHad(uuid)) return Res.fail("裏パスポートがありません");
        int r = rank(uuid);
        if (r >= SpecialItems.MAX_RANK) return Res.fail("これ以上は上がりません(ランク" + r + "が最高です)");
        long cost = rankCost(r + 1);
        if (!eco.withdraw(uuid, cost)) return Res.fail("所持金が足りません(" + Money.fmt(cost) + ")");
        Map<String, Object> d = doc(uuid);
        d.put("rank", r + 1); save(uuid, d);
        data.kpi.log("black_rank", uuid, "", null, cost, "rank" + (r + 1), SRC, now);
        List<String> unlocked = new ArrayList<>();
        for (Item it : SpecialItems.onSale()) if (it.rank == r + 1) unlocked.add(it.name);
        return Res.ok("パスポートがランク" + (r + 1) + "になりました。" + (unlocked.isEmpty() ? "" : "新しく買える物: " + String.join("、", unlocked)) + "(" + Money.fmt(cost) + ")");
    }

    // ------------------------------------------------------------------ 買い物

    /** どのお店で売るか。強いエサは競馬場の地下、それ以外はセール会場の地下。 */
    public static String shopOf(Item it) { return it.kind == Kind.FEED ? "course" : "sale"; }

    /** お店の品揃え(ランクに足りないものも「鍵つき」で載せる)。 */
    public synchronized List<Object> catalogFor(String uuid, String shop) {
        int rk = rank(uuid);
        List<Object> out = new ArrayList<>();
        for (Item it : SpecialItems.onSale()) {
            if (shop != null && !shop.isEmpty() && !shop.equals(shopOf(it))) continue;
            Map<String, Object> m = new LinkedHashMap<>(it.toMap());
            m.put("locked", it.rank > rk); m.put("shop", shopOf(it)); m.put("have", count(uuid, it.id));
            out.add(m);
        }
        return out;
    }

    public synchronized Res buy(String uuid, String itemId, int count, String shop, long now) {
        if (!SpecialItems.enabled()) return Res.fail("いまは取り扱っていません");
        if (!everHad(uuid)) return Res.fail("裏パスポートがありません");
        Item it = SpecialItems.get(itemId);
        if (it == null || it.kind == Kind.PASSPORT || it.hidden) return Res.fail("そんな品物は扱っていません");
        if (shop != null && !shop.isEmpty() && !shop.equals(shopOf(it))) return Res.fail("この店では扱っていません");
        if (it.rank > rank(uuid)) return Res.fail("この品物はランク" + it.rank + "から買えます(いまはランク" + rank(uuid) + ")。タブレットの悪魔のアイコンから解放してください");
        if (count < 1 || count > 64) return Res.fail("数量は1〜64個で指定してください");
        if (count + count(uuid, itemId) > 999) return Res.fail("持ちきれません");
        long cost = Money.mul(it.price, count);
        double disc = Math.max(data.ugEvents.brokerDiscountPct(now), data.world.discountPct(now));   // 闇商人が来ている間・大特価セールの間は割引
        if (disc > 0) cost = Math.max(0, Math.round(cost * (1 - disc / 100.0)));
        if (!eco.withdraw(uuid, cost)) return Res.fail("所持金が足りません(" + Money.fmt(cost) + ")");
        give(uuid, itemId, count);
        data.kpi.log("black_buy", uuid, "", null, cost, itemId + " x" + count, SRC, now);
        return Res.ok(it.name + "を" + count + "個買いました(" + Money.fmt(cost) + ")");
    }

    /** 持ち物から実物のアイテムを取り出す(ゲーム内で手に持つため)。 */
    public synchronized Res takeOut(String uuid, String itemId) {
        if (SpecialItems.get(itemId) == null) return Res.fail("そんなアイテムはありません");
        if (!take(uuid, itemId)) return Res.fail("持っていません");
        return Res.ok("取り出しました");
    }

    // ------------------------------------------------------------------ 使う

    private Horse horseOf(String id) { return id == null || id.isEmpty() ? null : data.horse(id); }

    /** その馬に、いま特殊アイテムが使えるか(レースの締め切り・売却中など)。使えれば null。 */
    private String usable(Item it, Horse h) {
        if (h.deceased) return "亡くなった馬には使えません";
        if (!h.saleRef.isEmpty()) return "売りに出し中の馬には使えません";
        if (it.raceRelated && it.kind != Kind.SABOTAGE) {
            if (h.location != Enums.Location.FARM && it.kind != Kind.SEX && it.kind != Kind.AGE) return "レース会場に移動中の馬には使えません";
        }
        if (it.raceRelated && sched != null && sched.horseLocked(h.id))
            return "この馬は、受付が終わったレースに入っているので、いまは使えません(レースが終わってから、または次のレースの受付中に使えます)";
        return null;
    }

    /**
     * 自分の馬にアイテムを使う。fromBag=true なら持ち物から1つ減らす(実物を使ったときは、実物のほうを呼び出し側が減らす)。
     */
    public synchronized Res use(String uuid, String horseId, String itemId, long now, boolean fromBag) {
        if (!SpecialItems.enabled()) return Res.fail("いまは使えません");
        Item it = SpecialItems.get(itemId);
        if (it == null || it.kind == Kind.PASSPORT) return Res.fail("そのアイテムは馬に使えません");
        if (it.kind == Kind.SABOTAGE) return Res.fail("これは他の人の馬に使うアイテムです");
        Horse h = horseOf(horseId);
        if (h == null || !uuid.equals(h.ownerUuid)) return Res.fail("あなたの馬ではありません");
        if (fromBag && count(uuid, itemId) < 1) return Res.fail("持っていません");
        String why = usable(it, h);
        if (why != null) return Res.fail(why);
        long yearMs = Training.CFG.yearMs;
        why = SpecialItems.check(it, h, now, yearMs);
        if (why != null) return Res.fail(why);
        if (fromBag) take(uuid, itemId);
        Rng rng = new Rng(now ^ h.id.hashCode() * 31L ^ itemId.hashCode());
        String msg = SpecialItems.apply(it, h, now, yearMs, rng, "");
        data.saveHorse(h);
        data.kpi.log("black_use", uuid, h.ownerName, h.id, 0, itemId, SRC, now);
        return Res.ok(msg);
    }

    /** 妨害アイテムの使い道になる、いま出走受付中のレースに登録している他の人の馬。 */
    public synchronized List<Object> targets(String uuid, long now) {
        List<Object> out = new ArrayList<>();
        if (sched == null) return out;
        for (RaceInstance inst : sched.all()) {
            if (!sched.registrationOpen(inst.id)) continue;
            RaceDef def = data.races.get(inst.raceId);
            Venue v = data.venues.get(inst.venueId);
            for (RaceInstance.Entry e : inst.entries) {
                if (e.com || e.ownerUuid == null || e.ownerUuid.isEmpty() || e.ownerUuid.equals(uuid)) continue;
                Horse h = data.horse(e.horseId);
                if (h == null) continue;
                out.add(Json.map("horseId", h.id, "name", h.name, "owner", e.ownerName, "race", def == null ? inst.raceId : def.name, "venue", v == null ? inst.venueId : v.name,
                        "hostile", HorseFx.hostileCount(h, now), "ward", h.fx.stream().anyMatch(f -> "ward".equals(f.kind) && HorseFx.alive(f, now))));
            }
        }
        return out;
    }

    /** 他の人の馬に妨害アイテムを使う。 */
    public synchronized Res sabotage(String uuid, String targetHorseId, String itemId, long now, boolean fromBag) {
        if (!SpecialItems.enabled()) return Res.fail("いまは使えません");
        if (!SpecialItems.sabotageEnabled()) return Res.fail("妨害アイテムは、いま使えません");
        Item it = SpecialItems.get(itemId);
        if (it == null || it.kind != Kind.SABOTAGE) return Res.fail("これは妨害アイテムではありません");
        Horse h = horseOf(targetHorseId);
        if (h == null || h.ownerUuid == null || h.ownerUuid.isEmpty()) return Res.fail("その馬には使えません");
        if (h.ownerUuid.equals(uuid)) return Res.fail("自分の馬には使えません");
        if (fromBag && count(uuid, itemId) < 1) return Res.fail("持っていません");
        if (sched == null || sched.openEntriesOfHorse(h.id).isEmpty()) return Res.fail("出走受付中のレースに登録している、他の人の馬にだけ使えます");
        if (sched.horseLocked(h.id)) return Res.fail("その馬は、受付が終わったレースに入っているので、いまは使えません");
        Map<String, Object> d = doc(uuid);
        long cdMs = Math.round(TradeSettings.get("black.sabotageCooldownMin") * 60_000.0);
        long last = Json.l(d, "sabAt", 0);
        if (cdMs > 0 && last > 0 && now - last < cdMs) return Res.fail("続けては使えません(あと" + ((cdMs - (now - last)) / 60_000 + 1) + "分)");
        String why = SpecialItems.check(it, h, now, Training.CFG.yearMs);
        if (why != null) return Res.fail(why);
        HorseFx.prune(h, now);
        if (HorseFx.hostileCount(h, now) >= TradeSettings.i("black.maxHostilePerHorse") && !hasWard(h, now)) return Res.fail("その馬には、もう妨害が掛かりすぎています");
        if (fromBag) take(uuid, itemId);
        d = doc(uuid);   // 持ち物を減らしたあとの最新の状態に書き足す(古い状態で上書きしない)
        d.put("sabAt", now); save(uuid, d);
        boolean notify = TradeSettings.get("black.noticeVictim") >= 0.5;
        data.kpi.log("black_sabotage", uuid, "", h.id, 0, itemId, SRC, now);
        if (HorseFx.consumeWard(h, now)) {
            data.saveHorse(h);
            if (notify) Notices.add(data.store, h.ownerUuid, "info", "🛡 「" + h.name + "」への妨害を、護符が防ぎました", now);
            return Res.ok("妨害は、護符に防がれた…(アイテムは使われました)");
        }
        String msg = SpecialItems.apply(it, h, now, Training.CFG.yearMs, new Rng(now ^ h.id.hashCode()), "");
        data.saveHorse(h);
        if (notify) Notices.add(data.store, h.ownerUuid, "info", "⚠ 「" + h.name + "」が、何者かに妨害されました(" + effectOf(it) + ")", now);
        return Res.ok(msg);
    }

    private static boolean hasWard(Horse h, long now) { return h.fx.stream().anyMatch(f -> "ward".equals(f.kind) && HorseFx.alive(f, now) && f.uses > 0); }

    private static String effectOf(Item it) {
        if (it.pct != 0) return SpecialItems.statName(it.stat) + SpecialItems.pct(it.pct) + "%";
        if (it.cond != 0) return "レースの調子" + it.cond;
        if (it.fatigue > 0) return "疲れ+" + it.fatigue;
        return "調子" + it.mood;
    }

    // ------------------------------------------------------------------ 表示用

    /** 馬にかかっている効果の表示用。 */
    public static List<Object> fxView(Horse h, long now) {
        List<Object> l = new ArrayList<>();
        for (Horse.Fx f : h.fx) {
            if (!HorseFx.alive(f, now)) continue;
            String eff;
            switch (f.kind) {
                case "stat": eff = SpecialItems.statName(f.stat) + (f.v >= 0 ? "+" : "") + SpecialItems.pct(f.v) + "%"; break;
                case "cond": eff = "レースの調子 " + (f.v >= 0 ? "+" : "") + Math.round(f.v); break;
                case "tired": eff = "疲れ+" + Math.round(f.v); break;
                case "breed": eff = "種付け: 受胎率+" + SpecialItems.pct(f.v) + "ポイント・運+" + SpecialItems.pct(Math.round(f.v2 * 1000) / 10.0) + "%"; break;
                case "ward": eff = "妨害を防ぐ"; break;
                default: eff = f.kind;
            }
            List<String> left = new ArrayList<>();
            if (f.untilMs > 0 && now > 0) left.add("あと" + Math.max(1, (f.untilMs - now + 59_999) / 60_000) + "分");
            if (f.raceBound) left.add("あと" + f.races + "レース");
            if (f.uses > 0) left.add("あと" + f.uses + "回");
            l.add(Json.map("label", f.label, "effect", eff, "left", String.join("・", left), "hostile", f.hostile));
        }
        return l;
    }

    /**
     * 馬カード用: 持ち物のうち、この馬に使えるアイテム一覧(使える/使えない理由つき)。
     * 妨害アイテム・パスポートは含めない(自分の馬に与えるアイテムだけ)。
     */
    @SuppressWarnings("unchecked")
    public synchronized List<Object> bagFor(String uuid, String horseId, long now) {
        List<Object> out = new ArrayList<>();
        if (!everHad(uuid)) return out;
        Horse h = horseOf(horseId);
        for (Map.Entry<String, Integer> e : bag(uuid).entrySet()) {
            Item it = SpecialItems.get(e.getKey());
            if (it == null || it.kind == Kind.PASSPORT || it.kind == Kind.SABOTAGE) continue;
            String why = null;
            if (h == null || !uuid.equals(h.ownerUuid)) why = "あなたの馬ではありません";
            else {
                why = usable(it, h);
                if (why == null) why = SpecialItems.check(it, h, now, Training.CFG.yearMs);
            }
            Map<String, Object> m = new LinkedHashMap<>(it.toMap());
            m.put("count", e.getValue()); m.put("can", why == null); m.put("why", why == null ? "" : why);
            out.add(m);
        }
        out.sort((a, b) -> {
            int c = Boolean.compare(Json.b((Map<String, Object>) b, "can", false), Json.b((Map<String, Object>) a, "can", false));
            return c != 0 ? c : Integer.compare(Json.i((Map<String, Object>) a, "rank", 1), Json.i((Map<String, Object>) b, "rank", 1));
        });
        return out;
    }

    private static String sexLabel(Horse h) { return SpecialItems.sexName(h.sex); }

    /** 自分の馬(アイテムを使う相手)の一覧。 */
    public synchronized List<Object> horsesOf(String uuid, long now) {
        List<Object> out = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) {
            if (h.deceased) continue;
            out.add(Json.map("id", h.id, "name", h.name, "sex", sexLabel(h), "age", Math.round(h.ageYears(now, Training.CFG.yearMs) * 10) / 10.0, "retired", h.retired,
                    "locked", sched != null && sched.horseLocked(h.id), "forSale", !h.saleRef.isEmpty(), "fx", fxView(h, now)));
        }
        return out;
    }

    /** タブレット・マイページ用のまとめ。 */
    public synchronized Map<String, Object> info(String uuid, long now) {
        boolean ever = everHad(uuid);
        int rk = rank(uuid);
        List<Object> items = new ArrayList<>();
        Map<String, Integer> bag = bag(uuid);
        for (Map.Entry<String, Integer> e : bag.entrySet()) {
            Item it = SpecialItems.get(e.getKey());
            if (it == null) continue;
            Map<String, Object> m = new LinkedHashMap<>(it.toMap()); m.put("count", e.getValue()); items.add(m);
        }
        List<Object> ranks = new ArrayList<>();
        for (int r = 1; r <= SpecialItems.MAX_RANK; r++) {
            List<Object> names = new ArrayList<>();
            for (Item it : SpecialItems.onSale()) if (it.rank == r) names.add(it.name);
            if (r == 1) names.add(0, "(裏パスポート入手時)");
            ranks.add(Json.map("rank", r, "cost", r == 1 ? 0 : rankCost(r), "items", names, "reached", r <= rk));
        }
        return Json.map("enabled", SpecialItems.enabled(), "ever", ever, "rank", rk, "maxRank", SpecialItems.MAX_RANK,
                "nextCost", ever && rk < SpecialItems.MAX_RANK ? rankCost(rk + 1) : 0, "reissue", Math.round(TradeSettings.get("black.reissuePrice")),
                "passportPrice", Math.round(TradeSettings.get("black.passportPrice")), "bag", items, "ranks", ranks, "balance", eco.balance(uuid),
                "sabotage", SpecialItems.sabotageEnabled());
    }
}
