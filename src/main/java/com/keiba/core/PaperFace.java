package com.keiba.core;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * 競馬新聞の紙面データ(アイテムに持たせる写し)。発行した時点の出馬表・印・予想オッズ・人気・コメントを1つにまとめる。
 * レースが終わって出走表が消えても、持っている新聞はそのまま読める。描画はしない(ゲーム内の画面・説明文が使う)。
 */
public final class PaperFace {
    private PaperFace() {}

    public static final String TITLE = "競馬新聞";

    public static String oddsText(double o) {
        if (o <= 0) return "-";
        return o >= 100 ? String.format("%.0f", o) : String.format("%.1f", o);
    }

    /** 出走表が確定していれば紙面を作る。未確定なら null。 */
    public static Map<String, Object> build(RaceFactory.Prepared pr, long nowMs) {
        if (pr == null || pr.paper == null || pr.field == null || pr.inst == null) return null;
        Newspaper.Paper pa = pr.paper;
        double[] win = pr.pool == null ? new double[pr.field.size()] : pr.pool.winOdds();
        double[] plc = pr.pool == null ? new double[pr.field.size()] : pr.pool.placeOddsLow();
        Map<Integer, Entrant> byNo = new HashMap<>();
        for (Entrant e : pr.field) byNo.put(e.number, e);
        List<Object> es = new ArrayList<>();
        for (Newspaper.Entry e : pa.entries) {
            int i = e.number - 1;
            Entrant en = byNo.get(e.number);
            es.add(Json.map("number", e.number, "gate", e.gate, "cloth", Livery.SaddleCloth.color(e.gate), "mark", e.mark, "name", e.name,
                    "sexAge", e.sexAge, "jockey", e.jockey, "style", e.styleLabel == null ? "" : e.styleLabel, "pop", e.popularity,
                    "winProb", Math.round(e.winProb * 1000) / 10.0,
                    "winOdds", i >= 0 && i < win.length ? win[i] : 0, "placeOdds", i >= 0 && i < plc.length ? plc[i] : 0,
                    "player", en != null && en.player, "comment", e.comment == null ? "" : e.comment));
        }
        // 紙面は人気順(印の順)ではなく馬番順に並べる(本物の馬柱と同じ)。
        es.sort(Comparator.comparingInt(o -> Json.i(Json.obj0(o), "number", 0)));
        ZonedDateTime when = Instant.ofEpochMilli(nowMs).atZone(TicketFace.ZONE);
        String dow = when.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, Locale.JAPANESE);
        String venue = pr.venue == null ? pa.venueName : pr.venue.name;
        long seq = pr.inst.seq;
        return Json.map("id", pr.inst.id, "title", TITLE,
                "raceName", pa.raceName, "grade", pr.def == null ? "" : pr.def.grade.label, "venue", venue == null ? "" : venue,
                "venueShort", venue == null ? "" : venue.replace("競馬場", ""),
                "kai", TicketFace.kai(seq), "nichi", TicketFace.nichi(seq), "raceNo", pr.def == null ? 11 : TicketFace.raceNo(pr.def.grade, seq),
                "conditions", pa.conditions, "headline", pa.headline, "pace", pa.paceForecast, "trackNote", pa.trackNote,
                "date", when.getYear() + "年" + when.getMonthValue() + "月" + when.getDayOfMonth() + "日(" + dow + ")",
                "time", String.format("%02d:%02d", when.getHour(), when.getMinute()),
                "oddsNote", "オッズは" + String.format("%02d:%02d", when.getHour(), when.getMinute()) + "時点の予想(発売中は変わります)",
                "entries", es);
    }

    /** 説明文用の短い行(見出し・人気上位5頭とオッズ)。 */
    public static List<String> lines(Map<String, Object> f) {
        List<String> out = new ArrayList<>();
        String v = Json.str(f, "venueShort", "");
        out.add((v.isEmpty() ? "" : v + " ") + "第" + Json.i(f, "kai", 1) + "回" + Json.i(f, "nichi", 1) + "日 " + Json.i(f, "raceNo", 1) + "R");
        out.add(Json.str(f, "raceName", "") + " (" + Json.str(f, "grade", "") + ")");
        out.add(Json.str(f, "conditions", ""));
        String hl = Json.str(f, "headline", "");
        if (!hl.isEmpty()) out.add(hl);
        List<Map<String, Object>> top = new ArrayList<>();
        for (Object o : Json.list(f, "entries")) top.add(Json.obj0(o));
        top.sort(Comparator.comparingInt(m -> Json.i(m, "pop", 99)));
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            Map<String, Object> m = top.get(i);
            out.add(Json.str(m, "mark", "") + " " + TicketFace.pad2(Json.i(m, "number", 0)) + " " + Json.str(m, "name", "") + "  " + oddsText(Json.d(m, "winOdds", 0)) + "倍");
        }
        out.add(Json.str(f, "date", "") + " " + Json.str(f, "time", "") + " 発行");
        return out;
    }

    /** 持っている新聞が何のレースのものか(同じレースの新聞を2部渡さないための判定用)。 */
    public static String instanceId(Map<String, Object> f) { return Json.str(f, "id", ""); }

    /** 単勝オッズが載っているか(テスト・表示判定用) */
    public static boolean hasOdds(Map<String, Object> f) {
        for (Object o : Json.list(f, "entries")) if (Json.d(Json.obj0(o), "winOdds", 0) > 0) return true;
        return false;
    }

}
