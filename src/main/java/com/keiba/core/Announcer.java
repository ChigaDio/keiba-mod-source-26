package com.keiba.core;

import com.keiba.core.Enums.Ground;
import com.keiba.core.Enums.Weather;

import java.util.ArrayList;
import java.util.List;

/**
 * レース結果(リプレイ)から時刻つきの実況テキストを作る。同じリプレイからは常に同じ実況になる
 * (言い回しの選び方も、レース名・出走馬・走破タイムから決めた専用の乱数で決める。ゲーム全体の乱数は使わない)。
 *
 * 場面: 発走・馬場の状況・出遅れ・隊列・大逃げ・先頭の入れ替わり・かかり・中盤・各コーナー・残り600/400/200/100m・
 * 追い込み・2着争い・スキル発動・ゴール・逆転・接戦(写真判定)・圧勝・プレイヤーの馬・レース全体の振り返り。
 */
public final class Announcer {
    private Announcer() {}

    public static final class Line {
        public final double time;
        public final String text;
        /** 0=通常 1=見せ場 2=決着 */
        public final int emphasis;
        /** 0=場面の実況 1=前から順に位置を読み上げる行(オーダーコール) */
        public final int kind;
        public Line(double time, String text, int emphasis) { this(time, text, emphasis, 0); }
        public Line(double time, String text, int emphasis, int kind) { this.time = time; this.text = text; this.emphasis = emphasis; this.kind = kind; }
    }

    private static String[] cat(String[] a, String[] b) {
        String[] r = new String[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length); System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static String nm(List<Entrant> f, int i) { return f.get(i).name; }

    /** 言い回しの候補から1つ選ぶ({0}={1}...は fmt で置き換える)。 */
    private static String say(Rng v, String[] options, Object... args) {
        String s = options[v.nextInt(options.length)];
        for (int i = 0; i < args.length; i++) s = s.replace("{" + i + "}", String.valueOf(args[i]));
        return s;
    }

    /** 言い回しの数(テスト用)。 */
    public static int phraseCount() {
        return OPEN.length + GROUND_BAD.length + RAIN.length + SNOW.length + FORM.length + BIG_ESCAPE.length + SWAP.length + KAKARI.length
                + MID.length + C3.length + C4.length + R600.length + R400.length + R200.length + R100.length + SURGE.length + PLACE_FIGHT.length
                + SKILL.length + GOAL.length + COMEBACK.length + PHOTO.length + RESULT.length + RESULT_BIG.length + OWNER_WIN.length
                + OWNER_RUN.length + REVIEW_HIGH.length + REVIEW_SLOW.length + REVIEW_MID.length + MARGIN_ALL + CallPack.MARGIN_EXTRA.length
                + CallPack.ORDER_INTRO.length + CallPack.ORDER_FIRST.length + CallPack.ORDER_NEXT.length + CallPack.ORDER_MID.length + CallPack.ORDER_REAR.length
                + CallPack.ORDER_LAST.length + CallPack.ORDER_FINAL.length;
    }

    private static final String[] OPEN_BASE = {
        "さあ{0}、{1}頭がゲートに収まりました…スタートしました!",
        "{2}{3}m、{0}。態勢完了…スタートしました!",
        "各馬ゲートイン。{0}、{1}頭立て…いま、スタートです!",
        "{0}の発走です。{1}頭、ゲートが開きました!",
        "ゲートが開いた!{0}、{1}頭が一斉に飛び出します!",
        "さあ始まります{0}!{1}頭が揃ってスタートしました。"};
    private static final String[] GROUND_BAD_BASE = {
        "{0}の{1}コース。脚元には注意が必要です。", "馬場は{0}。力のいる状態になっています。", "{0}馬場です。時計のかかるレースになりそうです。"};
    private static final String[] RAIN_BASE = {"雨の中のレースになりました。", "雨が降っています。馬場の変化にも注目です。", "傘の花が揺れるスタンドを背に、各馬が走ります。"};
    private static final String[] SNOW_BASE = {"雪の舞う中のレースです。", "降雪の中、各馬が真っ白な息を吐いて走ります。"};
    private static final String[] FORM_BASE = {
        "先頭は{0}、{1}。隊列が決まりました。", "ハナを切ったのは{0}。{1}が続きます。", "{0}がハナに立ちました。2番手は{1}。",
        "隊列が落ち着いてきました。先頭は{0}、{1}がつけています。", "{0}が先頭、すぐ後ろに{1}。レースが落ち着きました。"};
    private static final String[] BIG_ESCAPE_BASE = {
        "{0}が大逃げ!後続との差がぐんぐん開きます!", "ぐんぐん飛ばす{0}!大逃げの形になりました!", "{0}だけが別の流れ、大逃げを打っています!"};
    private static final String[] SWAP_BASE = {
        "先頭が入れ替わりました! {0}が先頭に立つ!", "{0}が前に出た!先頭交代です!", "ここで{0}がハナを奪いました!", "{0}、一気に先頭へ!"};
    private static final String[] KAKARI_BASE = {
        "{0}、行きたがっています!かかり気味!", "{0}は折り合いがつきません。かかっています!", "{0}が前へ行きたがる!鞍上が抑えます!"};
    private static final String[] MID_BASE = {
        "レースは中盤。先頭は{0}、最後方は{1}。", "半分を過ぎました。先頭{0}、{1}は最後方で脚をためています。", "向こう正面。先頭は{0}、後方の{1}がじっと待ちます。"};
    private static final String[] C3_BASE = {
        "3コーナーを回って、先頭は{0}。後続も動き出します。", "3コーナーに入る!先頭は{0}、後ろも仕掛けを窺います。", "3コーナー、{0}が先頭のまま。じわじわと後続が差を詰める。"};
    private static final String[] C4_BASE = {
        "4コーナー回って直線!先頭は{0}、{1}", "最後の直線に向きました!先頭{0}、{1}", "4コーナーを回った!先頭は{0}、{1}"};
    private static final String[] R600_BASE = {
        "残り600mを切りました。各馬、スパートの態勢。", "残り600m。ここから各馬、ムチが入ります。", "さあ残り600mを切って、ここから勝負どころです!"};
    private static final String[] R400_BASE = {
        "残り400m!先頭は{0}。{1}", "400mの標識を通過!先頭は{0}。{1}", "残り400m、先頭{0}!{1}"};
    private static final String[] R200_BASE = {
        "残り200mを切った!{0}先頭。{1}", "ラスト200m!{0}が先頭。{1}", "残り200m!先頭は{0}。{1}"};
    private static final String[] R100_BASE = {
        "{0}リードを保つか。{1}", "あと100m!{0}がリード。{1}", "{0}が粘る、粘る!{1}"};
    private static final String[] SURGE_BASE = {
        "{0}、外から一気に押し上げてくる!", "{0}が凄い脚!後方から追い込んでくる!", "大外から{0}!ものすごい勢いです!", "{0}が猛然と追い込む!"};
    private static final String[] PLACE_FIGHT_BASE = {
        "2着争いは{0}と{1}!", "後ろから{0}、{1}も来ている!2着争い!", "{0}と{1}が並んでゴールへ!"};
    private static final String[] SKILL_BASE = {"{0}が仕掛けた!", "{0}、ここでスパートに入った!", "{0}がグンと伸びる!", "{0}の脚色が違う!"};
    private static final String[] GOAL_BASE = {"{0}ゴールイン!!", "{0}、先頭でゴールを駆け抜けた!!", "ゴール!!勝ったのは{0}!!", "{0}が1着でゴール板を通過!!"};
    private static final String[] COMEBACK_BASE = {
        "{0}が差し切った!!逆転です!", "直線で先頭が入れ替わった!{0}が届いた!", "ゴール前でとらえた!{0}の差し切り勝ちです!"};
    private static final String[] PHOTO_BASE = {
        "2着争いは写真判定になりそうです。1着は{0}、わずかにハナ差。", "ゴール前は大接戦!写真判定です。1着は{0}か。", "ほとんど並んでゴール!写真判定です。{0}が前に出ているようです。"};
    private static final String[] RESULT_BASE = {"1着は{0}、2着{1}{2}。{3}", "勝ったのは{0}。2着は{1}{2}。{3}", "{0}が優勝!2着に{1}{2}。{3}"};
    private static final String[] RESULT_BIG_BASE = {
        "圧勝!{0}が大きく突き放しました。2着は{1}{2}。", "強い!{0}が後続を寄せつけませんでした。2着{1}{2}。", "{0}の独壇場!大差をつけて2着は{1}{2}。"};
    private static final String[] OWNER_WIN_BASE = {
        "{0}さんの{1}が勝ちました!おめでとうございます!", "オーナーの{0}さんも大喜び!{1}、見事な勝利です!", "{0}さんの愛馬{1}、堂々の勝利!"};
    private static final String[] OWNER_RUN_BASE = {
        "{0}さんの{1}は現在{2}番手です。", "ここで、{0}さんの{1}は{2}番手。応援しましょう!", "{0}さんの{1}、{2}番手で直線に向きました。"};
    private static final String[] REVIEW_HIGH_BASE = {
        "ハイペースの流れでしたが、最後は{0}が抜け出しました。", "前が速くなったレース。{0}の末脚が光りました。", "速い流れを後方から、{0}が上手く運びました。"};
    private static final String[] REVIEW_SLOW_BASE = {
        "スローペースの前残りの展開でした。{0}が上手く運びました。", "ゆったりとした流れ。{0}がしっかり抜け出しました。", "ペースが上がらない中、{0}が堂々と先頭でした。"};
    private static final String[] REVIEW_MID_BASE = {
        "平均的なペース。{0}が力どおりの強さを見せました。", "流れは淀みなく、{0}がきっちり勝ちきりました。", "実力どおりの決着。{0}の勝利です。"};
    /** 着差の言い回し(段階ごと)。 */
    private static final String[][] MARGIN = {
        {"着差はハナ差!", "ハナ差の接戦でした!"},
        {"着差はクビ差。", "クビ差の勝負でした。"},
        {"着差はアタマ〜1/2馬身。", "わずか半馬身ほどの差。"},
        {"着差は1馬身ほど。", "1馬身ほどの差をつけました。"},
        {"2〜3馬身の着差。", "2馬身以上の着差をつけての勝利。"},
        {"圧勝!大きく突き放しました。", "文字どおりの圧勝でした。"}};
    private static final int MARGIN_ALL = 12;   // MARGIN の言い回しの合計(6段階×2)

    private static final String[] OPEN = cat(OPEN_BASE, CallPack.OPEN);
    private static final String[] GROUND_BAD = cat(GROUND_BAD_BASE, CallPack.GROUND_BAD);
    private static final String[] RAIN = cat(RAIN_BASE, CallPack.RAIN);
    private static final String[] SNOW = cat(SNOW_BASE, CallPack.SNOW);
    private static final String[] FORM = cat(FORM_BASE, CallPack.FORM);
    private static final String[] BIG_ESCAPE = cat(BIG_ESCAPE_BASE, CallPack.BIG_ESCAPE);
    private static final String[] SWAP = cat(SWAP_BASE, CallPack.SWAP);
    private static final String[] KAKARI = cat(KAKARI_BASE, CallPack.KAKARI);
    private static final String[] MID = cat(MID_BASE, CallPack.MID);
    private static final String[] C3 = cat(C3_BASE, CallPack.C3);
    private static final String[] C4 = cat(C4_BASE, CallPack.C4);
    private static final String[] R600 = cat(R600_BASE, CallPack.R600);
    private static final String[] R400 = cat(R400_BASE, CallPack.R400);
    private static final String[] R200 = cat(R200_BASE, CallPack.R200);
    private static final String[] R100 = cat(R100_BASE, CallPack.R100);
    private static final String[] SURGE = cat(SURGE_BASE, CallPack.SURGE);
    private static final String[] PLACE_FIGHT = cat(PLACE_FIGHT_BASE, CallPack.PLACE_FIGHT);
    private static final String[] SKILL = cat(SKILL_BASE, CallPack.SKILL);
    private static final String[] GOAL = cat(GOAL_BASE, CallPack.GOAL);
    private static final String[] COMEBACK = cat(COMEBACK_BASE, CallPack.COMEBACK);
    private static final String[] PHOTO = cat(PHOTO_BASE, CallPack.PHOTO);
    private static final String[] RESULT = cat(RESULT_BASE, CallPack.RESULT);
    private static final String[] RESULT_BIG = cat(RESULT_BIG_BASE, CallPack.RESULT_BIG);
    private static final String[] OWNER_WIN = cat(OWNER_WIN_BASE, CallPack.OWNER_WIN);
    private static final String[] OWNER_RUN = cat(OWNER_RUN_BASE, CallPack.OWNER_RUN);
    private static final String[] REVIEW_HIGH = cat(REVIEW_HIGH_BASE, CallPack.REVIEW_HIGH);
    private static final String[] REVIEW_SLOW = cat(REVIEW_SLOW_BASE, CallPack.REVIEW_SLOW);
    private static final String[] REVIEW_MID = cat(REVIEW_MID_BASE, CallPack.REVIEW_MID);

    public static List<Line> generate(RaceResult r, List<Entrant> field, String raceName, RaceSpec spec) {
        List<Line> out = new ArrayList<>();
        int n = r.n;
        double D = r.distance;
        // 言い回しを決める専用の乱数(同じレースなら毎回同じ)
        long seed = 0x9E3779B97F4A7C15L ^ raceName.hashCode() * 31L ^ n * 1000003L ^ Double.doubleToLongBits(r.winnerTime());
        for (Entrant e : field) seed = seed * 131 + e.name.hashCode();
        Rng v = new Rng(seed);

        out.add(new Line(0.0, say(v, OPEN, raceName, n, spec.surface().label, spec.distance), 1));
        for (RaceResult.Event e : r.events) if (e.kind.equals("START_LATE")) out.add(new Line(Math.max(0.5, e.time + 0.8), e.text, 0));
        if (spec.weather == Weather.RAIN) out.add(new Line(1.2, say(v, RAIN), 0));
        else if (spec.weather == Weather.SNOW) out.add(new Line(1.2, say(v, SNOW), 0));
        else if (spec.ground != Ground.GOOD) out.add(new Line(1.2, say(v, GROUND_BAD, spec.ground.label, spec.surface().label), 0));

        double dur = r.winnerTime();
        boolean[] said = new boolean[16];
        int lastLeader = -1;
        double lastLeadSay = -10;
        double step = 0.5;
        int[] ord600 = null;
        int[] kakariSaid = new int[1];
        // 前から順に位置を読み上げる(オーダーコール): 道中5回は全頭、残り320mでは上位6頭
        final double[] CALL_AT = {0.12, 0.30, 0.48, 0.66, 0.80};
        boolean[] called = new boolean[CALL_AT.length + 1];
        for (double t = 1.0; t < dur + 0.001; t += step) {
            int[] ord = orderAt(r, t);
            int leader = ord[0];
            double leadPos = r.posAt(leader, t);
            double frac = leadPos / D;
            double remain = D - leadPos;
            for (int ci = 0; ci < CALL_AT.length; ci++) {
                if (!called[ci] && frac >= CALL_AT[ci] && t > 3.0 && remain > 330) {
                    called[ci] = true;
                    orderCall(out, v, r, field, t + 0.7, ord, n, true);
                }
            }
            if (!called[CALL_AT.length] && remain <= 320 && remain > 210) {
                called[CALL_AT.length] = true;
                orderCall(out, v, r, field, t + 0.2, ord, Math.min(6, n), true);
            }
            if (frac >= 0.0 && !said[0] && t > 4.0) {
                said[0] = true;
                out.add(new Line(t, say(v, FORM, nm(field, leader), n > 1 ? nm(field, ord[1]) : "後続"), 0));
            }
            // 大逃げ: 2番手に大きく差をつけているとき(1回だけ)
            if (!said[8] && n > 2 && frac > 0.25 && frac < 0.8 && r.posAt(leader, t) - r.posAt(ord[1], t) > 45) {
                said[8] = true;
                out.add(new Line(t, say(v, BIG_ESCAPE, nm(field, leader)), 1));
            }
            if (leader != lastLeader && t > 5.0 && t - lastLeadSay > 4.0 && lastLeader >= 0 && frac < 0.97) {
                out.add(new Line(t, say(v, SWAP, nm(field, leader)), 1));
                lastLeadSay = t;
            }
            lastLeader = leader;
            if (frac >= 0.5 && !said[1]) {
                said[1] = true;
                out.add(new Line(t, say(v, MID, nm(field, leader), nm(field, ord[n - 1])), 0));
            }
            int cn = spec.course.cornerNo(spec.course.startU(spec.distance) + leadPos);
            if (cn == 3 && !said[2] && frac > 0.3 && frac < 0.9) {
                said[2] = true;
                out.add(new Line(t, say(v, C3, nm(field, leader)), 0));
            }
            if (cn == 4 && !said[3] && frac > 0.4 && frac < 0.95) {
                said[3] = true;
                String chase = n > 2 ? nm(field, ord[1]) + "、" + nm(field, ord[2]) + "が追う。" : n > 1 ? nm(field, ord[1]) + "が追う。" : "";
                out.add(new Line(t, say(v, C4, nm(field, leader), chase).trim(), 1));
                // 自分(プレイヤー)の馬の位置
                for (int k = 0; k < n; k++) {
                    int h = ord[k];
                    Entrant e = field.get(h);
                    if (e.player && e.ownerName != null && !e.ownerName.isEmpty() && k >= 3) {
                        out.add(new Line(t + 0.8, say(v, OWNER_RUN, e.ownerName, e.name, k + 1), 0));
                        break;
                    }
                }
            }
            if (remain <= 600 && !said[4]) {
                said[4] = true;
                ord600 = ord.clone();
                out.add(new Line(t, say(v, R600), 0));
            }
            if (remain <= 400 && !said[5]) {
                said[5] = true;
                int chaser = -1; double best = 0;
                for (int k = 3; k < n; k++) {
                    int h = ord[k];
                    double sp = r.speed[h][Math.min(r.frames - 1, (int) (t * RaceResult.FPS))];
                    if (sp > best) { best = sp; chaser = h; }
                }
                String extra = chaser >= 0 ? "後方から" + nm(field, chaser) + "が猛然と追い込んでくる!" : "";
                out.add(new Line(t, say(v, R400, nm(field, leader), extra).trim(), 1));
            }
            if (remain <= 200 && !said[6]) {
                said[6] = true;
                // 600mからいちばん順位を上げた馬(上位に来ているとき)
                int surge = -1, gain = 3;
                if (ord600 != null) {
                    for (int k = 0; k < n; k++) {
                        int h = ord[k];
                        int before = 0;
                        for (int q = 0; q < ord600.length; q++) if (ord600[q] == h) before = q;
                        if (before - k >= gain && k <= 4) { gain = before - k; surge = h; }
                    }
                }
                out.add(new Line(t, say(v, R200, nm(field, ord[0]), n > 1 ? nm(field, ord[1]) + "も並んで来た!" : "").trim(), 1));
                if (surge >= 0 && surge != ord[0]) out.add(new Line(t + 0.4, say(v, SURGE, nm(field, surge)), 1));
            }
            if (remain <= 100 && !said[7]) {
                said[7] = true;
                out.add(new Line(t, say(v, R100, nm(field, ord[0]), n > 1 ? nm(field, ord[1]) + "が詰め寄る!" : "").trim(), 1));
                if (n > 3) out.add(new Line(t + 0.4, say(v, PLACE_FIGHT, nm(field, ord[2]), nm(field, ord[3])), 0));
            }
        }
        // かかり: 馬ごとに1回、全体で2回まで
        for (RaceResult.Event e : r.events) {
            if (!e.kind.equals("KAKARI") || e.horse < 0 || kakariSaid[0] >= 2) continue;
            if (e.time < 2.0 || r.posAt(e.horse, e.time) / D > 0.8) continue;
            out.add(new Line(e.time + 0.3, say(v, KAKARI, nm(field, e.horse)), 0));
            kakariSaid[0]++;
        }
        // スキル発動は多すぎるので見せ場だけ(終盤、上位に絡む馬)
        double lastSkillSay = -10;
        for (RaceResult.Event e : r.events) {
            if (!e.kind.equals("SKILL") || e.horse < 0) continue;
            double frac = r.posAt(e.horse, e.time) / D;
            if (frac < 0.6 || e.time - lastSkillSay < 3.0) continue;
            if (r.rankAt(e.horse, e.time) > 5) continue;
            out.add(new Line(e.time, say(v, SKILL, nm(field, e.horse)), 0));
            lastSkillSay = e.time;
        }
        // 決着
        int w = r.order[0];
        double m12 = n > 1 ? r.margin[r.order[1]] : 9;
        boolean closeFinish = m12 < 0.05;
        String w1 = nm(field, w);
        double t0 = r.finishTime[w];
        // 残り200mで先頭にいなかった馬が勝ったら「逆転」
        double t200 = r.finishTime[w];
        for (double t = 1.0; t < dur + 0.001; t += 0.25) if (D - r.posAt(w, t) <= 200) { t200 = t; break; }
        boolean comeback = n > 1 && orderAt(r, t200)[0] != w;
        out.add(new Line(t0, say(v, GOAL, w1), 2));
        if (comeback) out.add(new Line(t0 + 0.5, say(v, COMEBACK, w1), 2));
        if (closeFinish && n > 1) out.add(new Line(t0 + 1.5, say(v, PHOTO, w1), 2));
        else if (n > 1) {
            String third = n > 2 ? "、3着" + nm(field, r.order[2]) : "";
            if (m12 >= 1.2) out.add(new Line(t0 + 1.5, say(v, RESULT_BIG, w1, nm(field, r.order[1]), third), 2));
            else out.add(new Line(t0 + 1.5, say(v, RESULT, w1, nm(field, r.order[1]), third, marginText(m12, v)), 2));
        }
        Entrant we = field.get(w);
        if (we.player && we.ownerName != null && !we.ownerName.isEmpty()) out.add(new Line(t0 + 2.6, say(v, OWNER_WIN, we.ownerName, w1), 2));
        String[] review = r.pace > 0.45 ? REVIEW_HIGH : r.pace < -0.45 ? REVIEW_SLOW : REVIEW_MID;
        out.add(new Line(t0 + 3.6, say(v, review, w1), 0));
        out.sort((a, b) -> Double.compare(a.time, b.time));
        return out;
    }


    /** 馬身(約2.4m)で表した差の言い方。 */
    static String gapText(double meters) {
        double b = meters / 2.4;
        if (b < 0.3) return "鼻面を並べて";
        if (b < 0.7) return "半馬身差で";
        if (b < 1.4) return "1馬身差で";
        if (b < 2.4) return "2馬身差で";
        if (b < 3.4) return "3馬身差で";
        if (b < 5) return "4馬身ほど離れて";
        if (b < 8) return "6馬身ほど離れて";
        if (b < 12) return "10馬身ほど離れて";
        return "大きく離れて";
    }

    /**
     * 前から順に「先頭は○○、1馬身差で2番手に○○…最後方は○○」と読み上げる行を作る。
     * limit が頭数より小さいときは、上位 limit 頭だけ(終盤用)。行は2.4秒ほど(シミュレーション時間)で順に出る。
     */
    static void orderCall(List<Line> out, Rng v, RaceResult r, List<Entrant> f, double t, int[] ord, int limit, boolean intro) {
        ord = orderAt(r, t);   // 読み上げる時刻の順位で並べ直す
        int n = ord.length;
        if (n < 2) return;
        double[] pos = new double[n];
        for (int k = 0; k < n; k++) pos[k] = r.posAt(ord[k], t);
        List<String> lines = new ArrayList<>();
        if (intro) lines.add(say(v, limit < n ? CallPack.ORDER_FINAL : CallPack.ORDER_INTRO));
        int show = Math.min(n, limit);
        int front = Math.min(show, limit < n ? 6 : 5);
        StringBuilder sb = new StringBuilder(say(v, CallPack.ORDER_FIRST, nm(f, ord[0])));
        for (int k = 1; k < front; k++) {
            sb.append(say(v, CallPack.ORDER_NEXT, gapText(pos[k - 1] - pos[k]), k + 1, nm(f, ord[k])));
            if (k == 2 && front > 3) { lines.add(sb.toString()); sb = new StringBuilder(); }
        }
        if (sb.length() > 0) lines.add(sb.toString());
        if (show >= n && n > front) {
            // 中団・後方: 最後方の1頭は別に読む
            int lastK = n - 1;
            int k = front;
            boolean firstChunk = true;
            while (k < lastK) {
                int end = Math.min(lastK, k + 4);
                StringBuilder m = new StringBuilder(say(v, firstChunk ? CallPack.ORDER_MID : CallPack.ORDER_REAR));
                for (int q = k; q < end; q++) m.append(q + 1).append("番手").append(nm(f, ord[q])).append(q + 1 < end ? "、" : "。");
                lines.add(m.toString());
                firstChunk = false; k = end;
            }
            String last = say(v, CallPack.ORDER_LAST, nm(f, ord[lastK]));
            double gap = pos[lastK - 1] - pos[lastK];
            lines.add((gap / 2.4 >= 10 ? "離れて、" : "") + last);
        }
        double tt = t;
        for (String l : lines) { out.add(new Line(tt, l, 0, 1)); tt += 0.8; }
    }

    static String marginText(double m, Rng v) {
        int k = m < 0.03 ? 0 : m < 0.08 ? 1 : m < 0.20 ? 2 : m < 0.50 ? 3 : m < 1.20 ? 4 : 5;
        int i = v.nextInt(MARGIN[k].length + 1);
        return i < MARGIN[k].length ? MARGIN[k][i] : CallPack.MARGIN_EXTRA[k];
    }

    static String marginText(double m) { return MARGIN[m < 0.03 ? 0 : m < 0.08 ? 1 : m < 0.20 ? 2 : m < 0.50 ? 3 : m < 1.20 ? 4 : 5][0]; }

    static int[] orderAt(RaceResult r, double t) {
        int n = r.n;
        Integer[] idx = new Integer[n];
        double[] p = new double[n];
        for (int i = 0; i < n; i++) { idx[i] = i; p[i] = r.posAt(i, t); }
        java.util.Arrays.sort(idx, (a, b) -> {
            int c = Double.compare(p[b], p[a]);
            return c != 0 ? c : Integer.compare(a, b);
        });
        int[] o = new int[n];
        for (int i = 0; i < n; i++) o[i] = idx[i];
        return o;
    }
}
