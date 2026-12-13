package com.keiba.core;

import java.util.ArrayList;
import java.util.List;

/** レース結果とリプレイ(各フレームの位置)。同じ入力+シードなら完全に同じものが再生成される。 */
public final class RaceResult {
    public static final int FPS = 15;
    /** 表示用の時間倍率。内部計算の基本速度(20m/s)ではタイムが短すぎるので、実況・タイム表示・実時間の再生はこれを掛ける(2000mで約2分)。 */
    public static double timeScale() { return TradeSettings.get("race.timeScale"); }

    public static final class Event {
        public final double time;
        public final int horse;      // 馬のインデックス(-1=全体)
        public final String kind;    // SKILL / KAKARI / CALM / SPURT / BLOCKED / LEAD / FINISH / START_LATE
        public final String text;
        public Event(double time, int horse, String kind, String text) {
            this.time = time; this.horse = horse; this.kind = kind; this.text = text;
        }
    }

    public int n;
    public int distance;
    /** ペース指数(+ハイペース/-スロー)。出走した脚質の編成から決まる */
    public double pace;

    public String paceLabel() { return pace > 0.45 ? "ハイペース" : pace < -0.45 ? "スローペース" : "平均ペース"; }
    /** 着順(0始まりの馬インデックスを1着から並べる) */
    public int[] order;
    /** 各馬の着順(1始まり) */
    public int[] rank;
    /** 各馬のゴール時刻[s] */
    public double[] finishTime;
    /** 1着との差[s] */
    public double[] margin;
    /** 各馬のフレームごとの進行距離(スタートからの距離, 内ラチ基準)[m] */
    public float[][] pos;
    /** 各馬のフレームごとの内ラチからの距離[m] */
    public float[][] lane;
    /** 各馬のフレームごとの速度[m/s] */
    public float[][] speed;
    public int frames;
    public List<Event> events = new ArrayList<>();
    /** 各馬の通過順位(1/4・2/4・3/4・ゴール)の記録 */
    public int[][] passing;
    /** 各馬の上がり3F[s](ゴール前600m)。取れなければ NaN。 */
    public double[] last3f;

    public double winnerTime() { return finishTime[order[0]]; }

    public int horseAtRank(int r) { return order[r - 1]; }

    /** 時刻 t[s] の補間位置。 */
    public double posAt(int h, double t) {
        double f = t * FPS;
        int i = (int) Math.floor(f);
        if (i < 0) return pos[h][0];
        if (i >= frames - 1) return pos[h][frames - 1];
        double a = f - i;
        return pos[h][i] * (1 - a) + pos[h][i + 1] * a;
    }

    /** 時刻 t[s] 時点の順位(1始まり)。 */
    public int rankAt(int h, double t) {
        double p = posAt(h, t);
        int r = 1;
        for (int k = 0; k < n; k++) if (k != h && posAt(k, t) > p) r++;
        return r;
    }

    /** 実時間での再生時間(秒)。 */
    public double realDuration() { return duration() * timeScale(); }

    public double duration() { return (frames - 1) / (double) FPS; }
}
