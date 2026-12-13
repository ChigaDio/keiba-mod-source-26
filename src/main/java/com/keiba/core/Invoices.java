package com.keiba.core;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 請求書。特定の相手に、お金・闇市のアイテム・Minecraftのアイテム(すべて)を同時に請求できる。
 * 請求された人は、一覧で何を請求されたかと、自分が払えるか(お金・持ち物)を見て、払うか断る。
 * 払うとき: ①お金が足りる ②闇市のアイテムが足りる ③Minecraftのアイテムが持ち物にある
 * ④請求した人の持ち物に、受け取るアイテムが入る空きがある(ゲームにいること)。1つでも欠けると払えず、何も動かない。
 * Minecraftのアイテムの確認と受け渡しは McBridge(mc 側)が行う。
 */
public final class Invoices {
    public static final Pattern MC_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_/.-]+");
    private final GameData data;
    public volatile BlackMarket black;
    public Invoices(GameData data) { this.data = data; }

    private boolean loaded;
    private long seq;
    private final List<Map<String, Object>> list = new ArrayList<>();
    private final Map<String, Long> lastMade = new HashMap<>();

    public static boolean enabled() { return TradeSettings.i("inv.enabled") != 0; }

    @SuppressWarnings("unchecked")
    private void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "invoices");
        if (m == null) return;
        seq = Json.l(m, "seq", 0);
        for (Object o : Json.list(m, "items")) if (o instanceof Map) list.add(new LinkedHashMap<>((Map<String, Object>) o));
    }

    private void save() {
        while (list.size() > 600) {   // 終わった古いものから捨てる
            int idx = -1;
            for (int i = list.size() - 1; i >= 0; i--) if (!Json.str(list.get(i), "state", "").equals("PENDING")) { idx = i; break; }
            list.remove(idx >= 0 ? idx : list.size() - 1);
        }
        data.store.putMap(Store.NS_META, "invoices", Json.map("seq", seq, "items", new ArrayList<Object>(list)));
    }

    private void expire(long now) {
        boolean ch = false;
        for (Map<String, Object> m : list)
            if (Json.str(m, "state", "").equals("PENDING") && now > Json.l(m, "expires", Long.MAX_VALUE)) {
                m.put("state", "EXPIRED"); m.put("endMs", now); ch = true;
                data.log.add(Json.str(m, "from", ""), "invoice", "⌛ " + Json.str(m, "toName", "") + " さんへの請求書の期限が切れました", now);
            }
        if (ch) save();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> linesOf(Map<String, Object> m) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (Object o : Json.list(m, "lines")) if (o instanceof Map) l.add((Map<String, Object>) o);
        return l;
    }

    // ------------------------------------------------------------------ 相手さがし

    /** 名前検索(部分一致)。プレイヤーだけ(視聴者・CPUは除く)。 */
    public List<Map<String, Object>> findPlayers(String q, String self, int limit) {
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> out = new ArrayList<>();
        for (String id : Players.allIds(data)) {
            if (id.equals(self) || CpuOwner.isCpu(id) || Viewers.isViewer(id)) continue;
            String name = Players.nameOf(data, id);
            if (name == null || name.equals(id)) continue;
            if (!needle.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(needle)) continue;
            out.add(Json.map("uuid", id, "name", name, "online", data.mc != null && data.mc.online(id)));
            if (out.size() >= limit) break;
        }
        out.sort(Comparator.comparing((Map<String, Object> m) -> !Json.b(m, "online", false)).thenComparing(m -> Json.str(m, "name", "")));
        return out;
    }

    public List<Map<String, Object>> nearby(String self) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (data.mc == null) return out;
        for (String id : data.mc.nearby(self)) {
            if (id.equals(self) || CpuOwner.isCpu(id)) continue;
            out.add(Json.map("uuid", id, "name", Players.nameOf(data, id), "online", true));
        }
        return out;
    }

    // ------------------------------------------------------------------ 請求する

    /** lines: {k:"mc"|"sp", id, n}。名前はここで付け直す。 */
    public synchronized Ranch.Res create(String from, String fromName, String to, long money, List<Map<String, Object>> lines, String note, long now) {
        load(); expire(now);
        if (!enabled()) return Ranch.Res.fail("請求書は、いまお休み中です");
        if (to == null || to.isEmpty() || to.equals(from)) return Ranch.Res.fail("請求する相手を選んでください(自分には請求できません)");
        if (CpuOwner.isCpu(to) || Viewers.isViewer(to) || Viewers.isViewer(from)) return Ranch.Res.fail("請求できるのはプレイヤーどうしだけです");
        if (!Players.allIds(data).contains(to)) return Ranch.Res.fail("その相手が見つかりません");
        if (money < 0 || money > TradeSettings.l("inv.maxMoney")) return Ranch.Res.fail("金額は0〜" + Money.fmt(TradeSettings.l("inv.maxMoney")) + "で指定してください");
        if (lines == null) lines = List.of();
        if (lines.size() > TradeSettings.i("inv.maxLines")) return Ranch.Res.fail("アイテムは" + TradeSettings.i("inv.maxLines") + "種類までです");
        if (money == 0 && lines.isEmpty()) return Ranch.Res.fail("金額かアイテムを指定してください");
        long cd = TradeSettings.l("inv.cooldownSec") * 1000L;
        if (now - lastMade.getOrDefault(from, 0L) < cd) return Ranch.Res.fail("続けて請求するには、少し待ってください");
        int pend = 0, pendTo = 0;
        for (Map<String, Object> m : list) if (Json.str(m, "state", "").equals("PENDING") && Json.str(m, "from", "").equals(from)) { pend++; if (Json.str(m, "to", "").equals(to)) pendTo++; }
        if (pend >= TradeSettings.i("inv.maxPending")) return Ranch.Res.fail("未払いの請求が多すぎます(" + TradeSettings.i("inv.maxPending") + "件まで)");
        if (pendTo >= TradeSettings.i("inv.perTarget")) return Ranch.Res.fail("この相手への未払いの請求が多すぎます(" + TradeSettings.i("inv.perTarget") + "件まで)");
        List<Object> ls = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean needMc = false;
        for (Map<String, Object> l : lines) {
            String k = Json.str(l, "k", "mc"), id = Json.str(l, "id", "").trim();
            int n = Json.i(l, "n", 0);
            if (n < 1 || n > TradeSettings.i("inv.maxCount")) return Ranch.Res.fail("個数は1〜" + TradeSettings.i("inv.maxCount") + "で指定してください");
            if (!seen.add(k + "|" + id)) return Ranch.Res.fail("同じアイテムが重複しています(個数でまとめてください)");
            if (k.equals("mc")) {
                if (!MC_ID.matcher(id).matches()) return Ranch.Res.fail("アイテムIDが正しくありません: " + id);
                if (data.mc == null) return Ranch.Res.fail("Minecraftのアイテムは、ゲームに接続しているサーバーでだけ請求できます");
                String nm = data.mc.nameOf(id);
                if (nm == null) return Ranch.Res.fail("そのアイテムは存在しません: " + id);
                ls.add(Json.map("k", "mc", "id", id, "n", n, "name", ItemNames.JA_OR(id, nm)));
                needMc = true;
            } else if (k.equals("sp")) {
                SpecialItems.Item it = SpecialItems.get(id);
                if (it == null || it.kind == SpecialItems.Kind.PASSPORT) return Ranch.Res.fail("その闇市のアイテムは請求できません");
                if (black == null || !black.everHad(from)) return Ranch.Res.fail("闇市のアイテムを請求するには、裏パスポートが必要です");
                ls.add(Json.map("k", "sp", "id", id, "n", n, "name", it.name));
            } else return Ranch.Res.fail("アイテムの種類が正しくありません");
        }
        Map<String, Object> inv = Json.map("id", "inv-" + (++seq), "from", from, "fromName", fromName, "to", to, "toName", Players.nameOf(data, to), "money", money, "lines", ls,
                "note", note == null ? "" : (note.length() > 60 ? note.substring(0, 60) : note), "ms", now, "expires", now + TradeSettings.l("inv.expireHours") * 3_600_000L, "state", "PENDING");
        list.add(0, inv);
        lastMade.put(from, now);
        save();
        data.log.add(to, "invoice", "🧾 " + fromName + " さんから請求書が届きました: " + summary(inv), now);
        data.log.add(from, "info", "請求書を送りました → " + Players.nameOf(data, to), now);
        try { data.kpi.log("invoice_send", from, fromName, null, money, Json.str(inv, "id", ""), "sys", now); } catch (RuntimeException ignored) { }
        return Ranch.Res.ok("請求書を送りました(" + summary(inv) + ")");
    }

    public static String summary(Map<String, Object> inv) {
        StringBuilder sb = new StringBuilder();
        long money = Json.l(inv, "money", 0);
        if (money > 0) sb.append(Money.fmt(money));
        for (Map<String, Object> l : linesOf(inv)) { if (sb.length() > 0) sb.append("・"); sb.append(Json.str(l, "name", "")).append("×").append(Json.i(l, "n", 1)); }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 見る

    private Map<String, Object> find(String id) { for (Map<String, Object> m : list) if (id.equals(Json.str(m, "id", ""))) return m; return null; }

    public synchronized int pendingFor(String uuid, long now) {
        load(); expire(now);
        int n = 0;
        for (Map<String, Object> m : list) if (Json.str(m, "state", "").equals("PENDING") && Json.str(m, "to", "").equals(uuid)) n++;
        return n;
    }

    /** 払える状態か。払えないときは理由、払えるなら null。 */
    private String payBlock(Economy eco, Map<String, Object> inv) {
        String payer = Json.str(inv, "to", ""), recv = Json.str(inv, "from", "");
        long money = Json.l(inv, "money", 0);
        if (eco.balance(payer) < money) return "お金が足りません(" + Money.fmt(money) + "が必要)";
        List<McBridge.Stack> mcs = new ArrayList<>();
        for (Map<String, Object> l : linesOf(inv)) {
            if (Json.str(l, "k", "mc").equals("sp")) {
                if (black == null || black.count(payer, Json.str(l, "id", "")) < Json.i(l, "n", 1)) return Json.str(l, "name", "") + " が足りません";
                if (!black.everHad(recv)) return "請求した人は、闇市のアイテムを受け取れません";
            } else mcs.add(new McBridge.Stack(Json.str(l, "id", ""), Json.i(l, "n", 1)));
        }
        if (!mcs.isEmpty()) {
            McBridge mc = data.mc;
            if (mc == null) return "Minecraftのアイテムは、ゲームに接続しているサーバーでだけ払えます";
            if (!mc.online(payer)) return "Minecraftのアイテムを払うには、ゲームにログインしてください";
            for (McBridge.Stack s : mcs) if (mc.count(payer, s.id) < s.n) return ItemNames.ja(s.id) + " が持ち物に足りません(" + s.n + "個必要)";
            if (!mc.online(recv)) return "請求した人がゲームにいないので、アイテムを渡せません。相手がログインしてから払ってください";
            String why = mc.canGive(recv, mcs);
            if (why != null) return "請求した人の持ち物に空きがなく、払えません";
        }
        return null;
    }

    /** 請求されている一覧(払う側)。払えるか・足りないものが分かる。 */
    public synchronized Map<String, Object> inbox(Economy eco, String uuid, long now) {
        load(); expire(now);
        List<Object> pending = new ArrayList<>(), done = new ArrayList<>();
        for (Map<String, Object> m : list) {
            if (!Json.str(m, "to", "").equals(uuid)) continue;
            if (Json.str(m, "state", "").equals("PENDING")) pending.add(view(eco, m, true, now)); else if (done.size() < 12) done.add(view(eco, m, false, now));
        }
        return Json.map("pending", pending, "history", done);
    }

    /** 請求した一覧(請求する側)。 */
    public synchronized Map<String, Object> sent(Economy eco, String uuid, long now) {
        load(); expire(now);
        List<Object> pending = new ArrayList<>(), done = new ArrayList<>();
        for (Map<String, Object> m : list) {
            if (!Json.str(m, "from", "").equals(uuid)) continue;
            if (Json.str(m, "state", "").equals("PENDING")) pending.add(view(eco, m, false, now)); else if (done.size() < 12) done.add(view(eco, m, false, now));
        }
        return Json.map("pending", pending, "history", done);
    }

    private Map<String, Object> view(Economy eco, Map<String, Object> m, boolean checkPay, long now) {
        Map<String, Object> v = new LinkedHashMap<>(m);
        v.put("summary", summary(m));
        v.put("moneyText", Money.fmt(Json.l(m, "money", 0)));
        v.put("remainingMs", Math.max(0, Json.l(m, "expires", now) - now));
        if (checkPay) {
            String payer = Json.str(m, "to", "");
            List<Object> have = new ArrayList<>();
            for (Map<String, Object> l : linesOf(m)) {
                int has = Json.str(l, "k", "mc").equals("sp") ? (black == null ? 0 : black.count(payer, Json.str(l, "id", ""))) : (data.mc == null ? -1 : data.mc.count(payer, Json.str(l, "id", "")));
                Map<String, Object> c = new LinkedHashMap<>(l);
                c.put("have", has); c.put("ok", has >= Json.i(l, "n", 1));
                have.add(c);
            }
            v.put("lines", have);
            v.put("moneyOk", eco.balance(payer) >= Json.l(m, "money", 0));
            String why = payBlock(eco, m);
            v.put("canPay", why == null); v.put("blockReason", why == null ? "" : why);
        }
        return v;
    }

    // ------------------------------------------------------------------ 払う・断る・取り下げ

    public synchronized Ranch.Res pay(Economy eco, String uuid, String id, long now) {
        load(); expire(now);
        Map<String, Object> inv = find(id);
        if (inv == null || !Json.str(inv, "to", "").equals(uuid)) return Ranch.Res.fail("その請求書はありません");
        if (!Json.str(inv, "state", "").equals("PENDING")) return Ranch.Res.fail("この請求書は、もう終わっています");
        String why = payBlock(eco, inv);
        if (why != null) return Ranch.Res.fail(why);
        String recv = Json.str(inv, "from", "");
        long money = Json.l(inv, "money", 0);
        List<McBridge.Stack> mcs = new ArrayList<>();
        for (Map<String, Object> l : linesOf(inv)) if (!Json.str(l, "k", "mc").equals("sp")) mcs.add(new McBridge.Stack(Json.str(l, "id", ""), Json.i(l, "n", 1)));
        if (!mcs.isEmpty()) {
            String e = data.mc.take(uuid, mcs);
            if (e != null) return Ranch.Res.fail(e);
            e = data.mc.give(recv, mcs);
            if (e != null) { data.mc.give(uuid, mcs); return Ranch.Res.fail("アイテムを渡せませんでした: " + e); }
        }
        if (money > 0 && !eco.transfer(uuid, recv, money)) {
            if (!mcs.isEmpty()) { data.mc.take(recv, mcs); data.mc.give(uuid, mcs); }
            return Ranch.Res.fail("お金を払えませんでした");
        }
        for (Map<String, Object> l : linesOf(inv)) if (Json.str(l, "k", "mc").equals("sp")) { black.takeItems(uuid, Json.str(l, "id", ""), Json.i(l, "n", 1)); black.give(recv, Json.str(l, "id", ""), Json.i(l, "n", 1)); }
        inv.put("state", "PAID"); inv.put("endMs", now);
        save();
        data.log.add(recv, "invoice", "💰 " + Json.str(inv, "toName", "") + " さんが請求書を支払いました: " + summary(inv), now);
        data.log.add(uuid, "info", "請求書を支払いました → " + Json.str(inv, "fromName", ""), now);
        try { data.kpi.log("invoice_paid", uuid, "", null, money, id, "sys", now); } catch (RuntimeException ignored) { }
        return Ranch.Res.ok("支払いました: " + summary(inv));
    }

    public synchronized Ranch.Res decline(String uuid, String id, long now) {
        load();
        Map<String, Object> inv = find(id);
        if (inv == null || !Json.str(inv, "to", "").equals(uuid) || !Json.str(inv, "state", "").equals("PENDING")) return Ranch.Res.fail("その請求書はありません");
        inv.put("state", "DECLINED"); inv.put("endMs", now); save();
        data.log.add(Json.str(inv, "from", ""), "invoice", "✖ " + Json.str(inv, "toName", "") + " さんが請求書を断りました", now);
        return Ranch.Res.ok("請求書を断りました");
    }

    public synchronized Ranch.Res cancel(String uuid, String id, long now) {
        load();
        Map<String, Object> inv = find(id);
        if (inv == null || !Json.str(inv, "from", "").equals(uuid) || !Json.str(inv, "state", "").equals("PENDING")) return Ranch.Res.fail("その請求書はありません");
        inv.put("state", "CANCELED"); inv.put("endMs", now); save();
        data.log.add(Json.str(inv, "to", ""), "invoice", "請求書が取り下げられました(" + Json.str(inv, "fromName", "") + ")", now);
        return Ranch.Res.ok("請求書を取り下げました");
    }
}
