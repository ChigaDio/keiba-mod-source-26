package com.keiba.core;

import java.util.*;

/** 標準のエサ(52種)の整合性と、効果・価格のバランス。 */
public class FeedPackTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) {
        Map<String, Training.Feed> fs = Training.FEEDS;
        check(fs.size() >= 50, "エサが50種類以上: " + fs.size());
        check(FeedPack.count() + 10 == fs.size(), "追加分に重複がない");
        Set<String> labels = new HashSet<>();
        boolean allPrice = true, idsOk = true, kindOk = true, labelOk = true, effOk = true;
        int[] perKind = new int[7];
        for (Training.Feed f : fs.values()) {
            Long price = Ranch.feedPrice(f.id);
            if (price == null || price <= 0) { allPrice = false; System.out.println("  価格なし: " + f.id); }
            if (!f.id.matches("minecraft:[a-z_]+")) idsOk = false;
            if (f.buffKind < -1 || f.buffKind > 5) kindOk = false; else perKind[f.buffKind + 1]++;
            if (f.label == null || f.label.isBlank() || !labels.add(f.label)) { labelOk = false; System.out.println("  ラベル重複/空: " + f.id); }
            if (f.fatigue < 0 || f.health < 0 || f.fullness <= 0 || f.mood < 0 || f.mood > 2) effOk = false;
            if ((f.buffKind >= 0) != (f.buffMs > 0) || (f.buffKind >= 0 && (f.buffMul <= 1.0 || f.buffMul > 1.6))) { effOk = false; System.out.println("  バフ設定が不正: " + f.id); }
        }
        check(allPrice, "全てのエサに値段がある(ショップで買える)");
        check(idsOk, "IDは minecraft:xxx 形式");
        check(kindOk && labelOk, "バフ種類が範囲内・ラベルが重複しない");
        check(effOk, "効果の値が正しい範囲(倍率1.0超〜1.6・時間つき)");
        for (int k = 0; k <= 5; k++) check(perKind[k + 1] >= 5, "訓練効果の種類 " + (k == 5 ? "全般" : Stats.NAMES[k]) + " のエサが5種類以上: " + perKind[k + 1]);
        check(perKind[0] >= 10, "バフ無しのエサ(回復・ごきげん)が10種類以上: " + perKind[0]);

        // 値段が高いほど効果が大きい: バフの「(倍率-1) × 分」と価格の相関を見る
        List<double[]> pts = new ArrayList<>();
        for (Training.Feed f : fs.values()) if (f.buffKind >= 0) pts.add(new double[]{Ranch.feedPrice(f.id), (f.buffMul - 1) * f.buffMs / 60_000.0});
        double mp = pts.stream().mapToDouble(p -> p[0]).average().orElse(0), me = pts.stream().mapToDouble(p -> p[1]).average().orElse(0), sxy = 0, sxx = 0, syy = 0;
        for (double[] p : pts) { sxy += (p[0] - mp) * (p[1] - me); sxx += (p[0] - mp) * (p[0] - mp); syy += (p[1] - me) * (p[1] - me); }
        double r = sxy / Math.sqrt(sxx * syy);
        check(r > 0.6, "高いエサほどバフが大きい(相関 " + String.format("%.2f", r) + ")");
        // 最も安いバフ付きエサでも、コスパが他の10倍を超えない(安すぎる抜け道が無い)
        double best = 0, worst = 1e9;
        for (double[] p : pts) { if (p[0] > 1000) continue; double v = p[1] / p[0]; best = Math.max(best, v); worst = Math.min(worst, v); }
        check(best / worst < 8, "コスパの差が極端でない(最大/最小 " + String.format("%.1f", best / worst) + ")");

        // 実際に与えて効果が出る
        long now = 1_000_000_000L;
        int applied = 0;
        for (Training.Feed f : fs.values()) {
            Horse h = StarterHorses.foal(2000, Enums.Sex.COLT, now - 3 * Training.CFG.yearMs, "h-f", new SkillLibrary());
            h.fatigue = 50; h.fullness = 0; h.health = 50; h.mood = 0; h.lastFeedMs = 0;
            check(Training.canFeed(h, f, now) == null, f.id + " を与えられる");
            String msg = Training.feed(h, f, now);
            boolean ok = h.fatigue == Math.max(0, 50 - f.fatigue) && h.fullness == f.fullness && msg.contains(f.label) && (f.buffKind < 0 || (h.buffKind == f.buffKind && h.buffUntilMs == now + f.buffMs));
            if (ok) applied++;
        }
        check(applied == fs.size(), "全てのエサで効果が反映される " + applied + "/" + fs.size());
        System.out.println("エサ " + fs.size() + "種 (バフ無し" + perKind[0] + " / スピード" + perKind[1] + " スタミナ" + perKind[2] + " パワー" + perKind[3] + " 賢さ" + perKind[4] + " 柔軟" + perKind[5] + " 全般" + perKind[6] + ")");
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
