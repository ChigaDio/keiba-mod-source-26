package com.keiba.core;

import com.keiba.core.RaceInstance.State;

import java.util.*;

/**
 * 競馬場の大型ビジョンに映す内容。レース前は出走馬ごとの単勝オッズ(と人気)、レース中は「レース中」、
 * レース後は最終着順(タイム・着差と、単勝などの配当)。描画はしない(ゲーム内の表示側が並べる)。
 * 結果(着順・タイム)は出走表の確定時点で決まっているが、レースが終わる(結果発表)まではぜったいに出さない。
 */
public final class VisionBoard {
    private VisionBoard() {}

    public enum Phase { WAIT, ODDS, RACING, RESULT, IDLE }

    public static final class Board {
        public Phase phase = Phase.IDLE;
        public String title = "", subtitle = "", footer = "";
        public String[] headers = {"", "", "", ""};
        public final List<String[]> rows = new ArrayList<>();
        /** 行ごとの色(#RRGGBB) */
        public final List<String> colors = new ArrayList<>();

        /** 内容が変わったかの判定用 */
        public String signature() {
            StringBuilder sb = new StringBuilder();
            sb.append(phase).append('|').append(title).append('|').append(subtitle).append('|').append(footer).append('|').append(String.join(",", headers));
            for (int i = 0; i < rows.size(); i++) sb.append('|').append(String.join(",", rows.get(i))).append('#').append(colors.get(i));
            return sb.toString();
        }
    }

    public static final String GOLD = "#FFD84D", SILVER = "#E6E9EE", BRONZE = "#E8A468", WHITE = "#FFFFFF", DIM = "#AEB8C2", HOT = "#FF8A80";

    public static String clip(String s, int n) { return s == null ? "" : s.length() <= n ? s : s.substring(0, n - 1) + "…"; }

    public static String clock(double sec) {
        int m = (int) (sec / 60);
        return String.format("%d:%04.1f", m, sec - m * 60);
    }

    /**
     * @param pr          出走表(PREP 以降にある。無ければ null)
     * @param remainingMs 次の状態までの残り(ms)。分からなければ -1
     * @param bettingOpen 馬券を発売中か
     */
    public static Board build(RaceInstance inst, RaceDef def, Venue venue, RaceFactory.Prepared pr, long remainingMs, boolean bettingOpen) {
        Board b = new Board();
        if (inst == null) return b;
        String name = def == null ? "" : def.name;
        b.title = name.isEmpty() ? "" : name + (def.grade == null ? "" : "  " + def.grade.label);
        String vn = venue == null ? "" : venue.name;
        State st = inst.state;
        String cond = pr != null && pr.paper != null ? pr.paper.conditions : "";
        b.subtitle = (vn.isEmpty() ? "" : vn + "  ") + cond;

        boolean resultOut = (st == State.RESULT || st == State.RETURN || st == State.DONE) && inst.finishNumbers.length > 0;
        if (resultOut) {
            b.phase = Phase.RESULT;
            b.headers = new String[]{"着", "番", "馬名", "タイム/着差"};
            Map<Integer, String> names = new HashMap<>();
            for (Entrant e : inst.entrants) names.put(e.number, e.name == null ? "" : e.name);
            double t0 = inst.finishTimes.length > 0 ? inst.finishTimes[0] : 0;
            for (int k = 0; k < inst.finishNumbers.length; k++) {
                int no = inst.finishNumbers[k];
                double t = k < inst.finishTimes.length ? inst.finishTimes[k] : 0;
                b.rows.add(new String[]{String.valueOf(k + 1), String.valueOf(no), clip(names.getOrDefault(no, ""), 8), k == 0 ? clock(t) : String.format("+%.1f", Math.max(0, t - t0))});
                b.colors.add(k == 0 ? GOLD : k == 1 ? SILVER : k == 2 ? BRONZE : WHITE);
            }
            b.subtitle = (vn.isEmpty() ? "" : vn + "  ") + "最終着順";
            b.footer = payoutLine(inst);
            return b;
        }
        if (pr == null || pr.paper == null || pr.pool == null || (st == State.REGISTRATION)) {
            b.phase = Phase.WAIT;
            b.footer = st == State.REGISTRATION ? "出走登録受付中。出走表の確定をお待ちください" : "出走表を準備中です";
            return b;
        }
        // レース前(PREP〜GATE)とレース中: 出走馬ごとの単勝オッズと人気
        b.phase = st == State.RACING ? Phase.RACING : Phase.ODDS;
        b.headers = new String[]{"番", "馬名", "単勝", "人気"};
        double[] win = pr.pool.winOdds();
        List<Newspaper.Entry> es = new ArrayList<>(pr.paper.entries);
        es.sort(Comparator.comparingInt(e -> e.number));
        for (Newspaper.Entry e : es) {
            int i = e.number - 1;
            double o = i >= 0 && i < win.length ? win[i] : 0;
            b.rows.add(new String[]{String.valueOf(e.number), clip(e.name, 8), PaperFace.oddsText(o), e.popularity + "人気"});
            b.colors.add(e.popularity == 1 ? GOLD : e.popularity <= 3 ? WHITE : e.popularity >= es.size() - 1 && es.size() >= 8 ? HOT : DIM);
        }
        if (st == State.RACING) b.footer = "ただいまレース中";
        else if (bettingOpen) b.footer = "単勝オッズ(馬券発売中)" + (remainingMs >= 0 ? "  発走まで約" + Math.max(1, (remainingMs + 59_999) / 60_000) + "分" : "");
        else b.footer = "単勝オッズ(馬券の発売は終了しました)";
        return b;
    }

    /** 配当(100Gあたり)の1行。単勝・馬連・三連単。 */
    static String payoutLine(RaceInstance inst) {
        if (inst.payouts == null || inst.payouts.isEmpty()) return "確定";
        StringBuilder sb = new StringBuilder("確定  ");
        String[][] want = {{"WIN", "単勝"}, {"QUINELLA", "馬連"}, {"TRIFECTA", "三連単"}};
        boolean first = true;
        for (String[] w : want) {
            Map<String, Long> m = inst.payouts.get(w[0]);
            if (m == null || m.isEmpty()) continue;
            long v = m.values().iterator().next();
            if (!first) sb.append("   ");
            first = false;
            sb.append(w[1]).append(' ').append(String.format("%,d", v)).append('G');
        }
        sb.append("(100Gにつき)");
        return sb.toString();
    }
}
