package com.keiba.core;

import com.keiba.core.Enums.BetType;
import com.keiba.core.Enums.Grade;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.*;

/**
 * 馬券の「券面」。実際の競馬場の馬券と同じ並び(中央に券種、左に開催日・競馬場・R・2次元コード・レース名・発売所・購入日、
 * 右に買い目と金額、下に通し番号)で、Web(マイページ)とゲーム内(アイテム・券面画面)が同じ中身を描けるように、
 * 表示に必要な文字を全部ここで決める。描画はしない(純粋なデータ)。
 */
public final class TicketFace {
    private TicketFace() {}

    public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");

    /** 券種ごとの券の色(紙の色合い)。実際のJRA馬券の色分けを確認できていないので、見分けやすい色を独自に決めたもの。 */
    public static String color(BetType t) {
        switch (t) {
            case WIN: return "#f6c9d0";
            case PLACE: return "#c9e3f6";
            case QUINELLA: return "#f6e6b8";
            case EXACTA: return "#d8f0c4";
            case WIDE: return "#ddd0f2";
            case TRIO: return "#f8d9bd";
            default: return "#c4ece5";       // 三連単
        }
    }

    /** 券種の番号(アイテムの見た目の切り替え用。1〜7) */
    public static int typeIndex(BetType t) { return t.ordinal() + 1; }

    /** 場内の「R」(第◯レース)。メイン(重賞)は11R、下のクラスほど前のレース。 */
    public static int raceNo(Grade g, long seq) {
        long s = Math.abs(seq);
        switch (g) {
            case G1: case G2: case G3: return 11;
            case OPEN: return 10;
            case LOCAL: return 8 + (int) (s % 2);
            case MINOR_LOCAL: return 6 + (int) (s % 3);
            case COND: return 4 + (int) (s % 3);
            default: return 1 + (int) (s % 3);     // 新馬・未勝利
        }
    }

    /** 開催の回(第◯回) */
    public static int kai(long seq) { return (int) (Math.abs(seq) / 96) + 1; }
    /** 開催の日(◯日目。1〜8) */
    public static int nichi(long seq) { return (int) ((Math.abs(seq) / 12) % 8) + 1; }

    /** 通し番号(12桁・4桁区切り)。馬券のIDから決まる(同じ馬券はいつも同じ番号)。 */
    public static String serial(String id) {
        long h = 1125899906842597L;
        for (int i = 0; i < id.length(); i++) h = 31 * h + id.charAt(i);
        long v = Math.abs(h % 1_000_000_000_000L);
        String s = String.format("%012d", v);
        return s.substring(0, 4) + "-" + s.substring(4, 8) + "-" + s.substring(8, 12);
    }

    public static String pad2(int n) { return n < 10 ? "0" + n : String.valueOf(n); }

    public static String money(long g) { return String.format("%,d", g) + "G"; }

    /**
     * 券面を作る。inst / def / venue は無くてもよい(消えたレースの古い馬券でも、わかる範囲で作る)。
     * withQr=false なら2次元コードの絵(行の文字列)は付けない(一覧の軽量化用)。
     */
    public static Map<String, Object> build(Betting.Ticket t, RaceInstance inst, RaceDef def, Venue venue, boolean withQr) {
        BetType type = t.type;
        long seq = inst == null ? 0 : inst.seq;
        String venueName = venue != null && venue.name != null && !venue.name.isEmpty() ? venue.name : "";
        String venueShort = venueName.replace("競馬場", "");
        Grade grade = def == null ? Grade.COND : def.grade;
        ZonedDateTime when = Instant.ofEpochMilli(t.createdMs).atZone(ZONE);
        String dow = when.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.JAPANESE);
        String date = when.getYear() + "年" + when.getMonthValue() + "月" + when.getDayOfMonth() + "日(" + dow + ")";
        String time = String.format("%02d:%02d", when.getHour(), when.getMinute());

        // 買い目(馬番と、単勝・複勝は馬名)
        Map<Integer, String> names = new HashMap<>();
        if (inst != null) for (Entrant e : inst.entrants) names.put(e.number, e.name == null ? "" : e.name);
        List<Object> picks = new ArrayList<>();
        boolean ordered = type == BetType.EXACTA || type == BetType.TRIFECTA;
        StringBuilder combo = new StringBuilder();
        for (int i = 0; i < t.picks.length; i++) {
            if (i > 0) combo.append(ordered ? "→" : "-");
            combo.append(pad2(t.picks[i]));
            picks.add(Json.map("no", t.picks[i], "name", names.getOrDefault(t.picks[i], "")));
        }
        String horse = (type == BetType.WIN || type == BetType.PLACE) && t.picks.length == 1 ? names.getOrDefault(t.picks[0], "") : "";

        String status = !t.settled ? "PENDING" : t.payout > 0 ? "HIT" : "MISS";
        String serial = serial(t.id == null ? "" : t.id);
        String payload = "KEIBA/" + serial.replace("-", "") + "/" + type.ordinal() + "/" + combo.toString().replace("→", ">");
        Map<String, Object> f = Json.map(
                "id", t.id == null ? "" : t.id,
                "type", type.name(), "typeLabel", type.label, "typeIndex", typeIndex(type), "color", color(type),
                "venue", venueName, "venueShort", venueShort,
                "kai", kai(seq), "nichi", nichi(seq), "raceNo", raceNo(grade, seq),
                "raceName", def == null ? "" : def.name, "grade", grade.label,
                "surface", def == null ? "" : def.surface == Enums.Surface.TURF ? "芝" : "ダート", "distance", def == null ? 0 : def.distance,
                "date", date, "time", time,
                "seller", (venueName.isEmpty() ? "" : venueShort + "競馬場 ") + "発売所",
                "serial", serial, "player", t.playerName == null ? "" : t.playerName,
                "combo", combo.toString(), "horse", horse, "picks", picks,
                "amount", t.amount, "unit", Betting.unit(), "status", status, "payout", t.payout);
        if (withQr) {
            try { f.put("qr", Arrays.asList((Object[]) Qr.rows(Qr.encode(payload)))); }
            catch (IllegalArgumentException e) { /* 長すぎるときは付けない */ }
        }
        return f;
    }

    /** 馬券IDから、今の状態(結果待ち/的中/はずれ)つきの券面を作る。記録が無ければ null。 */
    public static Map<String, Object> lookup(GameData data, String id, boolean withQr) {
        if (id == null || id.isEmpty()) return null;
        Map<String, Object> m = data.store.getMap(Store.NS_TICKETS, id);
        if (m == null) return null;
        Betting.Ticket t = Betting.Ticket.fromMap(m);
        Map<String, Object> im = data.store.getMap(Store.NS_INSTANCES, t.raceInstanceId);
        RaceInstance inst = im == null ? null : RaceInstance.fromMap(im);
        RaceDef def = inst == null ? null : data.races.get(inst.raceId);
        Venue v = inst == null ? null : data.venues.get(inst.venueId);
        return build(t, inst, def, v, withQr);
    }

    /** 券面を文字の行にしたもの(アイテムの説明文・チャット表示用)。 */
    public static List<String> lines(Map<String, Object> f) {
        List<String> out = new ArrayList<>();
        String venue = Json.str(f, "venueShort", "");
        String head = (venue.isEmpty() ? "" : venue + "  ") + "第" + Json.i(f, "kai", 1) + "回" + Json.i(f, "nichi", 1) + "日  " + Json.i(f, "raceNo", 1) + "R";
        out.add(head);
        String rn = Json.str(f, "raceName", "");
        if (!rn.isEmpty()) {
            String cond = Json.str(f, "surface", "") + (Json.i(f, "distance", 0) > 0 ? Json.i(f, "distance", 0) + "m" : "");
            out.add(rn + " (" + Json.str(f, "grade", "") + (cond.isEmpty() ? "" : " " + cond) + ")");
        }
        out.add("【" + Json.str(f, "typeLabel", "") + "】 " + Json.str(f, "combo", ""));
        String horse = Json.str(f, "horse", "");
        if (!horse.isEmpty()) out.add(horse);
        else {
            List<String> ns = new ArrayList<>();
            for (Object o : Json.list(f, "picks")) {
                Map<String, Object> p = Json.obj0(o);
                String n = Json.str(p, "name", "");
                if (!n.isEmpty()) ns.add(pad2(Json.i(p, "no", 0)) + " " + n);
            }
            out.addAll(ns);
        }
        out.add(money(Json.l(f, "amount", 0)));
        out.add(Json.str(f, "date", "") + " " + Json.str(f, "time", "") + " 発売");
        out.add(Json.str(f, "seller", "") + "  No." + Json.str(f, "serial", ""));
        String st = Json.str(f, "status", "PENDING");
        out.add(st.equals("HIT") ? "★的中 払戻 " + money(Json.l(f, "payout", 0)) : st.equals("MISS") ? "はずれ" : "結果待ち(払戻は自動で口座へ)");
        return out;
    }
}
