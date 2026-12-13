package com.keiba.core;

import java.util.*;

/** カジノの計算(スロット・ルーレット・ブラックジャック)の自己テスト。 */
public class CasinoTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("CasinoTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() {
        // ---- スロット
        check(Math.abs(Casino.slotRtp() - 0.95) < 0.01, "スロットの理論還元率は約95%: " + Casino.slotRtp());
        check(Casino.slotMult(0, 0, 0) == 500 && Casino.slotMult(6, 6, 6) == 8 && Casino.slotMult(5, 5, 5) == 12, "揃いの倍率");
        check(Casino.slotMult(5, 1, 2) == 0.4 && Casino.slotMult(5, 5, 2) == 2.0 && Casino.slotMult(1, 2, 3) == 0, "さくらんぼ");
        Random r = new Random(7);
        long bet = 0, pay = 0; int n = 400_000;
        for (int i = 0; i < n; i++) { Casino.SlotResult s = Casino.spin(r, 100, 100); bet += 100; pay += s.payout; }
        double rtp = pay / (double) bet;
        check(rtp > 0.88 && rtp < 1.02, "スロット試行の還元率: " + rtp);
        long pay2 = 0; r = new Random(7);
        for (int i = 0; i < 100_000; i++) pay2 += Casino.spin(r, 100, 50).payout;
        check(pay2 < pay / 2.0 * 1.2 && pay2 > 0, "払い戻し係数50%で半分ほどになる");
        Casino.SlotResult big = null;
        for (int i = 0; i < 2_000_000 && big == null; i++) { Casino.SlotResult s = Casino.spin(r, 10, 100); if (s.big) big = s; }
        check(big != null && big.payout >= 500 && big.toMap().containsKey("reels"), "大当たりの形");

        // ---- ルーレット
        check("green".equals(Casino.rlColor(0)) && "red".equals(Casino.rlColor(1)) && "black".equals(Casino.rlColor(2)) && "red".equals(Casino.rlColor(36)), "色");
        int reds = 0; for (int i = 1; i <= 36; i++) if ("red".equals(Casino.rlColor(i))) reds++;
        check(reds == 18, "赤は18個");
        check(Casino.rlWins(new Casino.RlBet("dozen", 2, 1), 13) && !Casino.rlWins(new Casino.RlBet("dozen", 2, 1), 12) && Casino.rlWins(new Casino.RlBet("column", 3, 1), 36)
                && !Casino.rlWins(new Casino.RlBet("red", 0, 1), 0) && !Casino.rlWins(new Casino.RlBet("low", 0, 1), 0) && Casino.rlWins(new Casino.RlBet("straight", 17, 1), 17), "賭けの当たり判定");
        check(Casino.rlMultiple("straight") == 36 && Casino.rlMultiple("dozen") == 3 && Casino.rlMultiple("red") == 2, "倍率");
        check(Casino.rlValidate(new Casino.RlBet("straight", 37, 5)) != null && Casino.rlValidate(new Casino.RlBet("dozen", 4, 5)) != null && Casino.rlValidate(new Casino.RlBet("foo", 0, 5)) != null
                && Casino.rlValidate(new Casino.RlBet("red", 0, 0)) != null && Casino.rlValidate(new Casino.RlBet("red", 0, 5)) == null, "賭けの検証");
        long rb = 0, rp = 0; r = new Random(11);
        for (int i = 0; i < 200_000; i++) {
            Casino.RlResult res = Casino.rlSpin(r, Arrays.asList(new Casino.RlBet("red", 0, 100), new Casino.RlBet("straight", 7, 10)), 100);
            rb += res.totalBet; rp += res.payout;
        }
        check(Math.abs(rp / (double) rb - 36.0 / 37.0) < 0.03, "ルーレットの還元率は約97%: " + rp / (double) rb);
        Casino.RlResult one = Casino.rlSpin(new Random(3), Arrays.asList(new Casino.RlBet("straight", 0, 10), new Casino.RlBet("red", 0, 10), new Casino.RlBet("black", 0, 10)), 100);
        check(one.totalBet == 30 && one.lines.size() == 3 && (one.number == 0 ? one.payout == 360 : one.payout == 20), "全賭けの精算");

        // ---- ブラックジャック
        check(Casino.total(Arrays.asList(0, 4)) == 13 && Casino.total(Arrays.asList(0, 36)) == 21 && Casino.total(Arrays.asList(0, 4, 8)) == 16 && Casino.total(Arrays.asList(36, 40, 44)) == 30, "合計(A=1/11)");
        check(Casino.isSoft(Arrays.asList(0, 20)) && !Casino.isSoft(Arrays.asList(0, 20, 40)), "ソフトハンド");
        int bjs = 0, wins = 0, busts = 0, pushes = 0, games = 20_000; long stake = 0, back = 0;
        r = new Random(5);
        for (int i = 0; i < games; i++) {
            Casino.Blackjack g = new Casino.Blackjack();
            g.deal(r, 100, 100, 0);
            while (!g.over()) { if (Casino.total(g.player) < 17) g.hit(r, 100); else g.stand(r, 100); }
            stake += g.bet + g.extra; back += g.payout;
            switch (g.outcome) {
                case BLACKJACK: bjs++; check(g.payout == 250, "BJは2.5倍"); break;
                case WIN: case DEALER_BUST: wins++; check(g.payout == 200, "勝ちは2倍"); break;
                case PUSH: pushes++; check(g.payout == 100, "引き分けは返金"); break;
                case BUST: busts++; check(g.payout == 0, "バーストは0"); break;
                default: check(g.payout == 0, "負けは0");
            }
            check(g.dealer.size() >= 2 && (g.outcome == Casino.BjOutcome.BLACKJACK || g.outcome == Casino.BjOutcome.BUST || Casino.total(g.dealer) >= 17 || (g.outcome == Casino.BjOutcome.LOSE && g.dealer.size() == 2)), "ディーラーは17以上まで引く");
        }
        check(bjs > 300 && bjs < 1200 && wins > 5000 && busts > 1000, "結果の分布: bj=" + bjs + " win=" + wins + " bust=" + busts);
        check(back / (double) stake > 0.85 && back / (double) stake < 1.0, "17で止まる戦略の還元率: " + back / (double) stake);
        // 隠し札・保存
        Casino.Blackjack g = new Casino.Blackjack();
        r = new Random(21);
        do { g = new Casino.Blackjack(); g.deal(r, 50, 100, 1234L); } while (g.over());
        Map<String, Object> view = g.toMap();
        check(((List<?>) view.get("dealer")).get(1).equals(-1L) && !((List<?>) view.get("dealer")).get(0).equals(-1L) && g.canDouble(), "進行中は伏せ札を見せない・ダブルできる");
        Casino.Blackjack g2 = Casino.Blackjack.load(g.save());
        check(g2.player.equals(g.player) && g2.dealer.equals(g.dealer) && g2.shoe.equals(g.shoe) && g2.bet == 50 && g2.startedMs == 1234L && !g2.over(), "保存と復元");
        g2.doubleDown(r, 100);
        check(g2.over() && g2.extra == 50 && g2.player.size() == 3 && (g2.payout == 0 || g2.payout == 100 || g2.payout == 200), "ダブルダウン: 1枚だけ引いて終わる");
        check(!g2.canDouble(), "終わったらダブルできない");
        // 山札が尽きない
        Casino.Blackjack gg = new Casino.Blackjack(); gg.deal(r, 10, 100, 0);
        for (int i = 0; i < 300 && !gg.over(); i++) gg.hit(r, 100);
        check(gg.over(), "引き続けても終わる(21かバースト)");
        // 払い戻し係数
        int found = 0;
        for (int i = 0; i < 2000 && found < 1; i++) { Casino.Blackjack b = new Casino.Blackjack(); b.deal(new Random(i), 100, 50, 0); if (b.outcome == Casino.BjOutcome.BLACKJACK) { check(b.payout == 125, "係数50%でBJは125"); found++; } }
        check(found == 1, "BJの例が見つかった");
    }
}
