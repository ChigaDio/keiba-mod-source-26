package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;

import java.time.*;
import java.util.*;

/**
 * セール会場の設定。会場は複数作れて、会場ごとに開催スケジュール(毎日・曜日・時刻)と、どんな馬を扱うセールか(幼駒・競走馬・牡馬・繁殖牝馬、年齢、勝ち数など)を決める。
 * 管理画面・コマンド・ゲーム内UIから変えられる。会場の建物は Minecraft 側が dim/x/y/z に建てる。
 */
public final class SaleVenue {
    public String id = "";
    public String name = "セール会場";
    public String description = "";
    public boolean enabled = true;

    // ---- 扱う馬
    public Set<Cat> cats = EnumSet.noneOf(Cat.class);   // 空=すべて
    public int minAge = 0, maxAge = 0;                  // 年齢(歳)。0=制限なし(上限は含まない小数も使える)
    public int minWins = 0, maxWins = -1;               // -1=制限なし
    public int minG1 = 0;
    public String sexRule = "";                         // ""=不問 / COLT / FILLY
    public long minReserve = 30_000;                        // 最低価格の下限
    public int maxLots = 24;                            // 1回に並べる頭数の上限
    public String lineage = "";                         // 系統名(空=不問・部分一致)
    /** 野生専用のセリ: 馬探屋が野生から捕まえた馬だけを扱う */
    public boolean wildOnly = false;

    // ---- スケジュール
    public List<Integer> startMinutes = new ArrayList<>(List.of(21 * 60));  // 開始時刻(その日の何分目か)
    /** 0=「開始時刻」(startMinutes と曜日)で開く。1以上=営業時間の中で、この分数ごとに開く(offsetMin を起点)。止まっているあいだは数えない */
    public int intervalMin = 0;
    public int offsetMin = 0;                           // 間隔で開くとき、最初の開始(世界時計の0分からの分)
    public int dayMask = 0x7F;                          // bit0=月 … bit6=日
    public int listingMin = 120;                        // 受付期間(開始の何分前から出品を受けるか)
    public int zoneOffsetMin = Integer.MIN_VALUE;       // 時刻の基準(MIN_VALUE=全体設定 cpu.zoneOffsetMin)

    // ---- 会場の場所(Minecraft)
    public String dim = "";
    public int x, y, z, facing;
    public boolean built;
    public String note = "";

    public int zone() { return zoneOffsetMin == Integer.MIN_VALUE ? TradeSettings.i("cpu.zoneOffsetMin") : zoneOffsetMin; }

    public boolean placed() { return !dim.isEmpty(); }

    /** この会場に出せる馬か。出せるなら null、だめなら理由。 */
    public String accepts(Horse h, long now) {
        if (h.deceased) return "亡くなっています";
        if (wildOnly && !h.caught) return "このセリは、馬探屋が野生から捕まえた馬だけを扱います";
        Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
        if (c == null) return "この馬はセールに出せません(セン馬の引退馬など)";
        if (!cats.isEmpty() && !cats.contains(c)) return "このセールでは" + catsLabel() + "だけを扱います(この馬は" + c.label + ")";
        double age = h.ageYears(now, Training.CFG.yearMs);
        if (minAge > 0 && age < minAge) return minAge + "歳以上の馬が対象です";
        if (maxAge > 0 && age >= maxAge) return maxAge + "歳未満の馬が対象です";
        if (h.wins < minWins) return minWins + "勝以上の馬が対象です";
        if (maxWins >= 0 && h.wins > maxWins) return maxWins + "勝以下の馬が対象です";
        if (h.g1Wins < minG1) return "G1を" + minG1 + "勝以上した馬が対象です";
        if (!sexRule.isEmpty()) {
            Sex s = sexRule.equals("COLT") ? Sex.COLT : Sex.FILLY;
            if (h.sex != s) return s.label + "馬だけが対象です";
        }
        if (!lineage.isEmpty() && !(h.lineage != null && h.lineage.contains(lineage)) && !h.sireName.contains(lineage)) return "「" + lineage + "」系統の馬が対象です";
        if (!h.saleRef.isEmpty()) return "ほかのセール・売買サイトに出品中です";
        if (h.location != Location.FARM) return "牧場にいません";
        return null;   // レースの登録は、出品するとき(受付中なら)自動で取り消す。出走が決まっている馬は Sales.list が断る
    }

    public String catsLabel() {
        if (cats.isEmpty()) return "すべての馬";
        StringBuilder sb = new StringBuilder();
        for (Cat c : cats) { if (sb.length() > 0) sb.append("・"); sb.append(c.label); }
        return sb.toString();
    }

    /** 条件の説明(画面用)。 */
    public String conditionText() {
        List<String> l = new ArrayList<>();
        l.add(catsLabel());
        if (minAge > 0 || maxAge > 0) l.add((minAge > 0 ? minAge + "歳以上" : "") + (maxAge > 0 ? maxAge + "歳未満" : ""));
        if (minWins > 0) l.add(minWins + "勝以上");
        if (maxWins >= 0) l.add(maxWins + "勝以下");
        if (minG1 > 0) l.add("G1 " + minG1 + "勝以上");
        if (!sexRule.isEmpty()) l.add(sexRule.equals("COLT") ? "牡馬のみ" : "牝馬のみ");
        if (!lineage.isEmpty()) l.add("系統:" + lineage);
        return String.join(" / ", l);
    }

    // ------------------------------------------------------------------ 日程

    private ZonedDateTime local(long ms) { return Instant.ofEpochMilli(ms).atZone(ZoneOffset.ofTotalSeconds(zone() * 60)); }

    /** now 以降で最初の開始時刻(ミリ秒)。開催が無い設定なら -1。 */
    public long nextStart(long nowMs) {
        if (intervalMin > 0) return Ops.nextEvery(nowMs, intervalMin * 60_000L, offsetMin * 60_000L, zone() * 60_000L);
        if (startMinutes.isEmpty() || dayMask == 0) return -1;
        ZonedDateTime n = local(nowMs);
        LocalDate d0 = n.toLocalDate();
        long best = -1;
        for (int add = 0; add <= 8; add++) {
            LocalDate d = d0.plusDays(add);
            int bit = d.getDayOfWeek().getValue() - 1;   // 月=0
            if ((dayMask & (1 << bit)) == 0) continue;
            for (int m : startMinutes) {
                long t = d.atStartOfDay(ZoneOffset.ofTotalSeconds(zone() * 60)).toInstant().toEpochMilli() + m * 60_000L;
                if (t >= nowMs && (best < 0 || t < best)) best = t;
            }
            if (best >= 0) return best;
        }
        return best;
    }

    public String scheduleText() {
        if (intervalMin > 0) return "営業中 " + (intervalMin % 60 == 0 ? (intervalMin / 60) + "時間" : intervalMin + "分") + "ごと(受付は開始の" + listingMin + "分前から)";
        String[] dn = {"月", "火", "水", "木", "金", "土", "日"};
        StringBuilder d = new StringBuilder();
        if (dayMask == 0x7F) d.append("毎日"); else for (int i = 0; i < 7; i++) if ((dayMask & (1 << i)) != 0) d.append(dn[i]);
        StringBuilder t = new StringBuilder();
        List<Integer> sm = new ArrayList<>(startMinutes); Collections.sort(sm);
        for (int m : sm) { if (t.length() > 0) t.append("・"); t.append(String.format("%d:%02d", m / 60, m % 60)); }
        return d + " " + t + "(受付は開始の" + listingMin + "分前から)";
    }

    // ------------------------------------------------------------------ 保存

    public Map<String, Object> toMap() {
        List<Object> cl = new ArrayList<>(); for (Cat c : cats) cl.add(c.name());
        List<Object> sm = new ArrayList<>(); for (int m : startMinutes) sm.add(m);
        return Json.map("id", id, "name", name, "description", description, "enabled", enabled, "cats", cl,
                "minAge", minAge, "maxAge", maxAge, "minWins", minWins, "maxWins", maxWins, "minG1", minG1, "sexRule", sexRule,
                "minReserve", minReserve, "maxLots", maxLots, "lineage", lineage, "wildOnly", wildOnly,
                "startMinutes", sm, "intervalMin", intervalMin, "offsetMin", offsetMin, "dayMask", dayMask, "listingMin", listingMin, "zoneOffsetMin", zoneOffsetMin == Integer.MIN_VALUE ? "" : (Object) zoneOffsetMin,
                "dim", dim, "x", x, "y", y, "z", z, "facing", facing, "built", built, "note", note);
    }

    public static SaleVenue fromMap(Map<String, Object> m) {
        SaleVenue v = new SaleVenue();
        v.id = Json.str(m, "id", ""); v.name = Json.str(m, "name", "セール会場"); v.description = Json.str(m, "description", "");
        v.enabled = Json.b(m, "enabled", true);
        for (Object o : Json.list(m, "cats")) { Cat c = Trade.catParse(o.toString()); if (c != null) v.cats.add(c); }
        v.minAge = Json.i(m, "minAge", 0); v.maxAge = Json.i(m, "maxAge", 0); v.minWins = Json.i(m, "minWins", 0); v.maxWins = Json.i(m, "maxWins", -1);
        v.minG1 = Json.i(m, "minG1", 0); v.sexRule = Json.str(m, "sexRule", "");
        v.minReserve = Json.l(m, "minReserve", 30_000); v.maxLots = Math.max(1, Json.i(m, "maxLots", 24)); v.lineage = Json.str(m, "lineage", ""); v.wildOnly = Json.b(m, "wildOnly", false);
        List<Integer> sm = new ArrayList<>();
        for (Object o : Json.list(m, "startMinutes")) if (o instanceof Number n) { int k = n.intValue(); if (k >= 0 && k < 1440) sm.add(k); }
        if (m.containsKey("startMinutes")) v.startMinutes = sm;
        v.intervalMin = Math.max(0, Math.min(10080, Json.i(m, "intervalMin", 0))); v.offsetMin = Math.max(0, Math.min(10080, Json.i(m, "offsetMin", 0)));
        v.dayMask = Json.i(m, "dayMask", 0x7F) & 0x7F; v.listingMin = Math.max(1, Json.i(m, "listingMin", 120));
        Object z = m.get("zoneOffsetMin");
        v.zoneOffsetMin = z instanceof Number n ? n.intValue() : Integer.MIN_VALUE;
        v.dim = Json.str(m, "dim", ""); v.x = Json.i(m, "x", 0); v.y = Json.i(m, "y", 0); v.z = Json.i(m, "z", 0);
        v.facing = Json.i(m, "facing", 0); v.built = Json.b(m, "built", false); v.note = Json.str(m, "note", "");
        return v;
    }

    /** 画面用(条件・日程の説明つき)。 */
    public Map<String, Object> view() {
        Map<String, Object> m = new LinkedHashMap<>(toMap());
        m.put("condition", conditionText()); m.put("schedule", scheduleText());
        return m;
    }
}
