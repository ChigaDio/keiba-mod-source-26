package com.keiba.core;

import java.util.*;

/**
 * カジノの計算(スロット・ルーレット・ブラックジャック)。お金やチップの出し入れはしない(Babel が行う)。
 * 乱数(Random)は呼び出し側が渡す。払い戻し係数 payoutPct(100=標準)で全体の還元率を上下できる。
 * スロットは Slot、ルーレットはヨーロピアン(0〜36)で約97.3%、ブラックジャックはベーシックストラテジーで約99%。
 */
public final class Casino {
    private Casino() {}

    // スロットは {@link Slot}(台ごとの設定・ボーナス・演出つき)。

    // ================================================================== ルーレット(ヨーロピアン: 0〜36)
    private static final Set<Integer> RED = new HashSet<>(Arrays.asList(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36));
    public static final String[] RL_TYPES = {"straight", "red", "black", "odd", "even", "low", "high", "dozen", "column"};

    public static String rlColor(int n) { return n == 0 ? "green" : RED.contains(n) ? "red" : "black"; }

    public static final class RlBet {
        public final String type; public final int n; public final long amount;
        public RlBet(String type, int n, long amount) { this.type = type; this.n = n; this.amount = amount; }
    }

    static boolean rlWins(RlBet b, int num) {
        switch (b.type) {
            case "straight": return num == b.n;
            case "red": return num != 0 && RED.contains(num);
            case "black": return num != 0 && !RED.contains(num);
            case "odd": return num != 0 && num % 2 == 1;
            case "even": return num != 0 && num % 2 == 0;
            case "low": return num >= 1 && num <= 18;
            case "high": return num >= 19 && num <= 36;
            case "dozen": return num >= 1 && (num - 1) / 12 + 1 == b.n;
            case "column": return num >= 1 && (num - 1) % 3 + 1 == b.n;
            default: return false;
        }
    }

    /** 当たったときの払い戻し倍率(賭け金を含む)。 */
    static int rlMultiple(String type) {
        switch (type) {
            case "straight": return 36;
            case "dozen": case "column": return 3;
            default: return 2;
        }
    }

    public static String rlValidate(RlBet b) {
        boolean known = false;
        for (String t : RL_TYPES) if (t.equals(b.type)) known = true;
        if (!known) return "その賭け方はありません";
        if (b.amount <= 0) return "賭け金が不正です";
        if (b.type.equals("straight") && (b.n < 0 || b.n > 36)) return "数字は0〜36です";
        if ((b.type.equals("dozen") || b.type.equals("column")) && (b.n < 1 || b.n > 3)) return "1〜3を選んでください";
        return null;
    }

    public static final class RlResult {
        public int number; public long totalBet, payout;
        public final List<Object> lines = new ArrayList<>();
        public Map<String, Object> toMap() {
            return Json.map("number", (long) number, "color", rlColor(number), "totalBet", totalBet, "payout", payout, "lines", lines);
        }
    }

    public static RlResult rlSpin(Random rng, List<RlBet> bets, double payoutPct) {
        RlResult r = new RlResult();
        r.number = rng.nextInt(37);
        for (RlBet b : bets) {
            r.totalBet += b.amount;
            long pay = rlWins(b, r.number) ? Math.round(b.amount * rlMultiple(b.type) * payoutPct / 100.0) : 0;
            r.payout += pay;
            r.lines.add(Json.map("type", b.type, "n", (long) b.n, "amount", b.amount, "pay", pay));
        }
        return r;
    }

    // ================================================================== ブラックジャック
    /** カードは 0..51。rank = c / 4 + 1 (1=A, 11=J, 12=Q, 13=K)、suit = c % 4。 */
    public static int rank(int c) { return c / 4 + 1; }
    public static int suit(int c) { return c % 4; }

    public static int total(List<Integer> hand) {
        int sum = 0, aces = 0;
        for (int c : hand) { int r = rank(c); if (r == 1) { aces++; sum += 11; } else sum += Math.min(10, r); }
        while (sum > 21 && aces > 0) { sum -= 10; aces--; }
        return sum;
    }

    static boolean isSoft(List<Integer> hand) {
        int sum = 0, aces = 0;
        for (int c : hand) { int r = rank(c); if (r == 1) { aces++; sum += 11; } else sum += Math.min(10, r); }
        while (sum > 21 && aces > 0) { sum -= 10; aces--; }
        return aces > 0;
    }

    public enum BjState { PLAYER, DONE }
    public enum BjOutcome { NONE, BLACKJACK, WIN, DEALER_BUST, PUSH, BUST, LOSE }

    public static final class Blackjack {
        public final List<Integer> shoe = new ArrayList<>(), player = new ArrayList<>(), dealer = new ArrayList<>();
        public long bet, extra, payout, startedMs;
        public BjState state = BjState.PLAYER; public BjOutcome outcome = BjOutcome.NONE; public boolean doubled;

        private int draw(Random rng) {
            if (shoe.size() < 12) { shoe.clear(); for (int d = 0; d < 4; d++) for (int c = 0; c < 52; c++) shoe.add(c); Collections.shuffle(shoe, rng); }
            return shoe.remove(shoe.size() - 1);
        }

        public boolean over() { return state == BjState.DONE; }
        public boolean canDouble() { return state == BjState.PLAYER && player.size() == 2 && !doubled; }

        /** 配る。ブラックジャックなら、その場で終わる。 */
        public void deal(Random rng, long bet, double pct, long now) {
            this.bet = bet; this.startedMs = now;
            for (int d = 0; d < 4; d++) for (int c = 0; c < 52; c++) shoe.add(c);
            Collections.shuffle(shoe, rng);
            player.add(draw(rng)); dealer.add(draw(rng)); player.add(draw(rng)); dealer.add(draw(rng));
            boolean pbj = total(player) == 21, dbj = total(dealer) == 21;
            if (pbj || dbj) {
                if (pbj && dbj) finish(BjOutcome.PUSH, pct); else if (pbj) finish(BjOutcome.BLACKJACK, pct); else finish(BjOutcome.LOSE, pct);
            }
        }

        public void hit(Random rng, double pct) {
            if (state != BjState.PLAYER) return;
            player.add(draw(rng));
            int t = total(player);
            if (t > 21) finish(BjOutcome.BUST, pct);
            else if (t == 21) stand(rng, pct);
        }

        public void stand(Random rng, double pct) {
            if (state != BjState.PLAYER) return;
            while (total(dealer) < 17) dealer.add(draw(rng));
            int p = total(player), d = total(dealer);
            if (d > 21) finish(BjOutcome.DEALER_BUST, pct);
            else if (p > d) finish(BjOutcome.WIN, pct);
            else if (p == d) finish(BjOutcome.PUSH, pct);
            else finish(BjOutcome.LOSE, pct);
        }

        /** 賭け金と同じだけ足して、1枚だけ引いて勝負する。 */
        public void doubleDown(Random rng, double pct) {
            if (!canDouble()) return;
            extra = bet; doubled = true;
            player.add(draw(rng));
            if (total(player) > 21) finish(BjOutcome.BUST, pct); else stand(rng, pct);
        }

        private void finish(BjOutcome o, double pct) {
            state = BjState.DONE; outcome = o;
            long stake = bet + extra;
            switch (o) {
                case BLACKJACK: payout = Math.round(bet * 2.5 * pct / 100.0); break;
                case WIN: case DEALER_BUST: payout = Math.round(stake * 2.0 * pct / 100.0); break;
                case PUSH: payout = stake; break;
                default: payout = 0;
            }
        }

        public Map<String, Object> toMap() {
            List<Object> pl = new ArrayList<>(), dl = new ArrayList<>();
            for (int c : player) pl.add((long) c);
            for (int i = 0; i < dealer.size(); i++) dl.add((long) (state == BjState.PLAYER && i == 1 ? -1 : dealer.get(i)));
            return Json.map("player", pl, "dealer", dl, "playerTotal", (long) total(player),
                    "dealerTotal", (long) (state == BjState.PLAYER ? total(dealer.subList(0, 1)) : total(dealer)),
                    "bet", bet, "extra", extra, "state", state.name(), "outcome", outcome.name(), "payout", payout,
                    "canDouble", canDouble(), "soft", isSoft(player), "doubled", doubled);
        }

        private static List<Object> longs(List<Integer> l) { List<Object> r = new ArrayList<>(); for (int c : l) r.add((long) c); return r; }

        public Map<String, Object> save() {
            return Json.map("shoe", longs(shoe), "player", longs(player), "dealer", longs(dealer), "bet", bet, "extra", extra, "payout", payout,
                    "state", state.name(), "outcome", outcome.name(), "doubled", doubled, "startedMs", startedMs);
        }

        private static void fill(List<Integer> to, Object o) { to.clear(); if (o instanceof List) for (Object x : (List<?>) o) to.add(((Number) x).intValue()); }

        public static Blackjack load(Map<String, Object> m) {
            Blackjack g = new Blackjack();
            fill(g.shoe, m.get("shoe")); fill(g.player, m.get("player")); fill(g.dealer, m.get("dealer"));
            g.bet = Json.l(m, "bet", 0); g.extra = Json.l(m, "extra", 0); g.payout = Json.l(m, "payout", 0); g.startedMs = Json.l(m, "startedMs", 0);
            g.state = Json.en(m, "state", BjState.class, BjState.PLAYER); g.outcome = Json.en(m, "outcome", BjOutcome.class, BjOutcome.NONE);
            g.doubled = Json.b(m, "doubled", false);
            return g;
        }
    }
}
