package com.keiba.core;

import com.keiba.core.Enums.BetType;
import com.keiba.core.Enums.Grade;

import java.util.*;

/** 馬券の券面(文字・R/回/日・通し番号・2次元コード)。 */
public class TicketFaceTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static Betting.Ticket ticket(BetType t, long created, int... picks) {
        Betting.Ticket k = new Betting.Ticket();
        k.id = "inst-12-3-abcd1234"; k.playerId = "u1"; k.playerName = "Steve"; k.raceInstanceId = "inst-12";
        k.type = t; k.picks = picks; k.amount = 1500; k.createdMs = created;
        return k;
    }

    public static void main(String[] args) {
        // ---- R・回・日
        check(TicketFace.raceNo(Grade.G1, 5) == 11 && TicketFace.raceNo(Grade.G2, 77) == 11 && TicketFace.raceNo(Grade.G3, 3) == 11, "重賞はメインの11R");
        boolean order = true;
        for (long s = 0; s < 50; s++) {
            int a = TicketFace.raceNo(Grade.MAIDEN, s), b = TicketFace.raceNo(Grade.COND, s), c = TicketFace.raceNo(Grade.MINOR_LOCAL, s),
                    d = TicketFace.raceNo(Grade.LOCAL, s), e = TicketFace.raceNo(Grade.OPEN, s);
            if (!(a >= 1 && a <= 3 && b >= 4 && b <= 6 && c >= 6 && c <= 8 && d >= 8 && d <= 9 && e == 10)) order = false;
        }
        check(order, "クラスが上がるほど後ろのレース(1〜12Rの範囲)");
        check(TicketFace.nichi(0) == 1 && TicketFace.nichi(12) == 2 && TicketFace.nichi(96) == 1 && TicketFace.kai(96) == 2, "回と日の数え方");
        for (long s = 0; s < 400; s += 7) if (TicketFace.nichi(s) < 1 || TicketFace.nichi(s) > 8) { check(false, "日は1〜8"); break; }

        // ---- 通し番号
        String s1 = TicketFace.serial("abc"), s2 = TicketFace.serial("abc"), s3 = TicketFace.serial("abd");
        check(s1.equals(s2) && !s1.equals(s3) && s1.matches("\\d{4}-\\d{4}-\\d{4}"), "通し番号は12桁・同じ券は同じ番号");

        // ---- 券面(単勝)
        RaceInstance inst = new RaceInstance(); inst.id = "inst-12"; inst.seq = 110;
        for (int i = 1; i <= 8; i++) { Entrant e = new Entrant(); e.number = i; e.name = "ウマ" + i; inst.entrants.add(e); }
        RaceDef def = new RaceDef(); def.id = "derby"; def.name = "日本ダービー"; def.grade = Grade.G1; def.surface = Enums.Surface.TURF; def.distance = 2400;
        Venue v = new Venue(); v.id = "tokyo"; v.name = "東京競馬場";
        long t0 = java.time.ZonedDateTime.of(2026, 12, 3, 17, 57, 0, 0, TicketFace.ZONE).toInstant().toEpochMilli();
        Map<String, Object> f = TicketFace.build(ticket(BetType.WIN, t0, 5), inst, def, v, true);
        check("東京".equals(f.get("venueShort")) && "東京競馬場".equals(f.get("venue")), "競馬場名");
        check(Json.i(f, "raceNo", 0) == 11 && Json.i(f, "kai", 0) == 2 && Json.i(f, "nichi", 0) == 2, "11R・第2回2日(seq=110)");
        check("日本ダービー".equals(f.get("raceName")) && "G1".equals(f.get("grade")) && "芝".equals(f.get("surface")) && Json.i(f, "distance", 0) == 2400, "レース名・芝2400m");
        check("2026年12月3日(木)".equals(f.get("date")) && "17:57".equals(f.get("time")), "購入日時(日本時間・曜日つき): " + f.get("date") + " " + f.get("time"));
        check("05".equals(f.get("combo")) && "ウマ5".equals(f.get("horse")), "単勝は馬番と馬名: " + f.get("combo") + " " + f.get("horse"));
        check("東京競馬場 発売所".equals(f.get("seller")) && Json.str(f, "serial", "").matches("\\d{4}-\\d{4}-\\d{4}"), "発売所・通し番号");
        check("PENDING".equals(f.get("status")) && Json.l(f, "amount", 0) == 1500, "結果待ち・金額");
        List<Object> qr = Json.list(f, "qr");
        check(qr.size() >= 21 && qr.size() <= 29 && ((String) qr.get(0)).length() == qr.size(), "2次元コード(正方形): " + qr.size());
        check(((String) qr.get(0)).startsWith("1111111") && ((String) qr.get(1)).startsWith("1000001"), "2次元コードの左上の位置合わせ印");

        // ---- 文字の行(ゲーム内の説明文)
        List<String> L = TicketFace.lines(f);
        String all = String.join("\n", L);
        check(all.contains("東京  第2回2日  11R") && all.contains("日本ダービー (G1 芝2400m)") && all.contains("【単勝】 05") && all.contains("ウマ5") && all.contains("1,500G")
                && all.contains("2026年12月3日(木) 17:57 発売") && all.contains("結果待ち"), "文字の行に必要な項目が揃う\n" + all);

        // ---- 組み合わせの書き方
        check("03-07".equals(TicketFace.build(ticket(BetType.QUINELLA, t0, 7, 3), inst, def, v, false).get("combo")) == false, "(入力順のまま。整列は買うときに済んでいる)");
        check("03→07→11".equals(TicketFace.build(ticket(BetType.TRIFECTA, t0, 3, 7, 11), inst, def, v, false).get("combo")), "三連単は→");
        check("03→07".equals(TicketFace.build(ticket(BetType.EXACTA, t0, 3, 7), inst, def, v, false).get("combo")), "馬単は→");
        check("03-07".equals(TicketFace.build(ticket(BetType.WIDE, t0, 3, 7), inst, def, v, false).get("combo")), "ワイドは-");
        check("03-07-11".equals(TicketFace.build(ticket(BetType.TRIO, t0, 3, 7, 11), inst, def, v, false).get("combo")), "三連複は-");
        check(TicketFace.build(ticket(BetType.QUINELLA, t0, 3, 7), inst, def, v, false).get("qr") == null, "withQr=false なら2次元コードなし");
        check("".equals(TicketFace.build(ticket(BetType.QUINELLA, t0, 3, 7), inst, def, v, false).get("horse")), "馬連は馬名を行に出さない(2頭の名前は下の行で出る)");
        List<String> q = TicketFace.lines(TicketFace.build(ticket(BetType.QUINELLA, t0, 3, 7), inst, def, v, false));
        check(q.contains("03 ウマ3") && q.contains("07 ウマ7"), "馬連は馬番つきの馬名が並ぶ");

        // ---- 結果
        Betting.Ticket hit = ticket(BetType.WIN, t0, 5); hit.settled = true; hit.payout = 4200;
        Betting.Ticket miss = ticket(BetType.WIN, t0, 5); miss.settled = true; miss.payout = 0;
        check("HIT".equals(TicketFace.build(hit, inst, def, v, false).get("status")) && TicketFace.lines(TicketFace.build(hit, inst, def, v, false)).contains("★的中 払戻 4,200G"), "的中");
        check("MISS".equals(TicketFace.build(miss, inst, def, v, false).get("status")) && TicketFace.lines(TicketFace.build(miss, inst, def, v, false)).contains("はずれ"), "はずれ");

        // ---- 情報が欠けた古い馬券でも落ちない
        Map<String, Object> bare = TicketFace.build(ticket(BetType.TRIO, t0, 1, 2, 3), null, null, null, true);
        check(!TicketFace.lines(bare).isEmpty() && "発売所".equals(bare.get("seller")), "レース・競馬場が消えていても券面を作れる");

        // ---- 券種ごとの色・番号が異なる
        Set<String> cols = new HashSet<>(); Set<Integer> idx = new HashSet<>();
        for (BetType b : BetType.values()) { cols.add(TicketFace.color(b)); idx.add(TicketFace.typeIndex(b)); }
        check(cols.size() == 7 && idx.size() == 7 && Collections.min(idx) == 1 && Collections.max(idx) == 7, "券種ごとに色と番号が違う");

        // ---- 2次元コード: 位置合わせ印・長さの上限・どの券でも作れる
        boolean allQr = true;
        for (BetType b : BetType.values()) {
            int[] p = new int[b.count]; for (int i = 0; i < p.length; i++) p[i] = 16 + i;
            Map<String, Object> ff = TicketFace.build(ticket(b, t0, p), inst, def, v, true);
            if (ff.get("qr") == null) allQr = false;
        }
        check(allQr, "最大の馬番(18頭立ての16〜18番)でも2次元コードが入る");
        boolean thrown = false;
        try { Qr.encode("x".repeat(43)); } catch (IllegalArgumentException e) { thrown = true; }
        check(thrown, "長すぎる文字列は拒否");
        check(Arrays.equals(Qr.rows(Qr.encode("KEIBA/1")), Qr.rows(Qr.encode("KEIBA/1"))), "同じ文字列なら同じ絵");

        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
