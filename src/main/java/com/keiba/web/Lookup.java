package com.keiba.web;

import com.keiba.core.*;
import java.util.*;

/**
 * ユーザー・CPU馬主・馬の検索(マイページと視聴者ページ共通)。
 * 馬の中身(能力・スキル)は出さない。馬の詳細は RaceInfo.horse(他ユーザーの馬は牧場レベルに応じた精度のコメントだけ)に任せる。
 * ダミー馬(地下競馬の数合わせ馬)は検索にも戦歴にも出さない。
 */
final class Lookup {
    private Lookup() { }

    static final int OWNER_MAX = 20, HORSE_MAX = 40;

    private static boolean dummy(GameData data, String horseId) { return data.dummies.containsKey(horseId); }

    private static String ownerName(GameData data, TradeHub hub, String key) {
        if (CpuOwner.isCpu(key)) {
            CpuOwner o = hub == null ? null : hub.cpus.get(key.substring(CpuOwner.PREFIX.length()));
            return o != null ? o.name : (data.ownerNameOf(key) != null ? data.ownerNameOf(key) : key);
        }
        return Players.nameOf(data, key);
    }

    /** 名前の一部で、馬主(ユーザー・CPU)と馬を探す。空なら成績の良い馬主・馬を並べる。 */
    static Map<String, Object> search(GameData data, TradeHub hub, String q) {
        String k = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Map<String, int[]> tally = new HashMap<>();   // 馬主 → {頭数, 勝ち}
        List<Horse> all = data.allHorses();
        for (Horse h : all) {
            if (dummy(data, h.id) || h.ownerUuid.isEmpty()) continue;
            int[] t = tally.computeIfAbsent(h.ownerUuid, x -> new int[2]);
            t[0]++; t[1] += h.wins;
        }
        Set<String> keys = new LinkedHashSet<>(tally.keySet());
        for (String id : Players.allIds(data)) if (!CpuOwner.isCpu(id)) keys.add(id);
        if (hub != null) for (CpuOwner o : hub.cpus.list()) keys.add(o.uuid());
        List<Object[]> hit = new ArrayList<>();
        for (String key : keys) {
            String nm = ownerName(data, hub, key);
            if (!k.isEmpty() && !nm.toLowerCase(Locale.ROOT).contains(k)) continue;
            int[] t = tally.getOrDefault(key, new int[2]);
            hit.add(new Object[]{key, nm, t[0], t[1]});
        }
        hit.sort((a, b) -> Integer.compare((int) b[3], (int) a[3]));
        List<Object> owners = new ArrayList<>();
        for (Object[] h : hit) {
            if (owners.size() >= OWNER_MAX) break;
            owners.add(Json.map("key", h[0], "name", h[1], "kind", CpuOwner.isCpu((String) h[0]) ? "cpu" : "user", "horses", (long) (int) h[2], "wins", (long) (int) h[3]));
        }
        List<Horse> hs = new ArrayList<>();
        for (Horse h : all) if (!dummy(data, h.id) && !h.name.isEmpty() && (k.isEmpty() ? h.runs > 0 : h.name.toLowerCase(Locale.ROOT).contains(k))) hs.add(h);
        hs.sort(Comparator.comparingInt((Horse x) -> -x.g1Wins).thenComparingInt(x -> -x.wins).thenComparing(x -> x.id));
        List<Object> horses = new ArrayList<>();
        for (Horse h : hs) {
            if (horses.size() >= HORSE_MAX) break;
            horses.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.label, "owner", h.ownerName, "ownerKey", h.ownerUuid, "runs", (long) h.runs, "wins", (long) h.wins, "g1Wins", (long) h.g1Wins, "retired", h.retired));
        }
        return Json.map("q", q == null ? "" : q.trim(), "owners", owners, "horses", horses);
    }

    /** 馬主のページ: 勝利数・クラス別の勝ち・直近の勝ち・出走ごとの着順・売り出し中の馬・持ち馬。 */
    @SuppressWarnings("unchecked")
    static Map<String, Object> owner(GameData data, TradeHub hub, String key) {
        boolean cpu = CpuOwner.isCpu(key);
        if (cpu && (hub == null || hub.cpus.get(key.substring(CpuOwner.PREFIX.length())) == null)) throw new WebAdmin.HttpError(404, "馬主が見つかりません");
        if (!cpu && !Players.allIds(data).contains(key)) throw new WebAdmin.HttpError(404, "ユーザーが見つかりません");
        List<Horse> hs = new ArrayList<>();
        for (Horse h : data.horsesOf(key)) if (!dummy(data, h.id) && !h.deceased) hs.add(h);
        hs.sort(Comparator.comparingInt((Horse x) -> -x.wins).thenComparing(x -> x.id));
        long wins = 0, runs = 0, g1 = 0, earn = 0;
        Map<String, Long> byClass = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Object> horses = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        for (Horse h : hs) {
            wins += h.wins; runs += h.runs; g1 += h.g1Wins; earn += h.earnings;
            for (Object o : data.records.horseResults(h.id, Records.KEEP_PER_HORSE)) {
                Map<String, Object> r = new LinkedHashMap<>((Map<String, Object>) o);
                r.put("horse", h.name); r.put("horseId", h.id);
                rows.add(r);
                if (Json.i(r, "rank", 0) == 1) byClass.merge(Json.str(r, "gradeLabel", Json.str(r, "grade", "")), 1L, Long::sum);
            }
            String role = h.retired ? (h.sex == Enums.Sex.FILLY ? "繁殖牝馬" : h.sex == Enums.Sex.COLT ? "種牡馬" : "引退馬") : "現役";
            horses.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.label, "role", role, "runs", (long) h.runs, "wins", (long) h.wins, "g1Wins", (long) h.g1Wins, "earnings", h.earnings));
        }
        rows.sort((a, b) -> Long.compare(Json.l(b, "ms", 0), Json.l(a, "ms", 0)));
        List<Object> recentWins = new ArrayList<>(), entries = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> e = Json.map("ms", Json.l(r, "ms", 0), "race", Json.str(r, "race", ""), "gradeLabel", Json.str(r, "gradeLabel", ""), "venue", Json.str(r, "venue", ""), "horse", Json.str(r, "horse", ""),
                    "horseId", Json.str(r, "horseId", ""), "rank", Json.l(r, "rank", 0), "field", Json.l(r, "field", 0), "time", Json.d(r, "time", 0), "number", Json.l(r, "number", 0));
            if (Json.i(r, "rank", 0) == 1 && recentWins.size() < 10) recentWins.add(e);
            if (entries.size() < 40) entries.add(e);
        }
        List<Object> sale = new ArrayList<>();
        if (hub != null) {
            for (Market.Listing l : hub.market.open()) if (key.equals(l.sellerUuid) && !dummy(data, l.horseId)) sale.add(Json.map("kind", "売買", "horseId", l.horseId, "horse", l.horseName, "price", l.price, "note", "売買サイトで販売中"));
            for (Sales.Event ev : hub.sales.events()) {
                if (!ev.active()) continue;
                for (Sales.Lot lot : ev.lots) if (key.equals(lot.sellerUuid) && lot.status == Sales.LotStatus.LISTED && !dummy(data, lot.horseId))
                    sale.add(Json.map("kind", "セール", "horseId", lot.horseId, "horse", lot.horseName, "price", lot.reserve, "note", ev.venueName + " 第" + (lot.no + 1) + "ロット(" + ev.state.label + ")"));
            }
        }
        List<Object> byc = new ArrayList<>();
        for (Map.Entry<String, Long> e : byClass.entrySet()) byc.add(Json.map("grade", e.getKey(), "wins", e.getValue()));
        return Json.map("key", key, "name", ownerName(data, hub, key), "kind", cpu ? "cpu" : "user", "horseCount", (long) hs.size(), "wins", wins, "runs", runs, "g1Wins", g1, "earnings", earn,
                "byClass", byc, "recentWins", recentWins, "entries", entries, "forSale", sale, "horses", horses,
                "note", "いま持っている馬の戦績をまとめています(手放した馬の分は入りません)");
    }

    /** 馬ページにつける追加情報: 親・子ども(種牡馬・繁殖牝馬)。 */
    static void addFamily(GameData data, Horse h, long now, Map<String, Object> m) {
        m.put("sireId", h.sireId); m.put("damId", h.damId); m.put("sireName", h.sireName); m.put("damName", h.damName);
        m.put("ownerKey", h.ownerUuid);
        List<Object> kids = new ArrayList<>();
        Valuation.Index ix = Valuation.index(data, now);
        List<Horse> off = new ArrayList<>(ix.offspring(h));
        off.sort(Comparator.comparingLong((Horse x) -> -x.birthMs));
        for (Horse x : off) {
            if (dummy(data, x.id)) continue;
            if (kids.size() >= 60) break;
            kids.add(Json.map("id", x.id, "name", x.name, "sex", x.sex.label, "owner", x.ownerName, "runs", (long) x.runs, "wins", (long) x.wins, "g1Wins", (long) x.g1Wins));
        }
        m.put("children", kids);
        m.put("childCount", (long) off.size());
    }
}
