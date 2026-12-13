package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;

/** 管理者のセール進行スキップ(受付を締め切る・競りを今始める・この馬を進める・全部終える)の自己テスト。 */
public class SaleSkipTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long T0 = TradeTests.T0;

    static Sales.Event open(TradeTests.Env e) {
        TradeSettings.set("sales.presentSec", 30); TradeSettings.set("sales.bidSec", 60); TradeSettings.set("sales.resultSec", 30);
        TradeSettings.set("sales.receiveSec", 60); TradeSettings.set("sales.minLots", 1); TradeSettings.set("cpu.foreignFoalChance", 0);
        TradeSettings.set("cpu.minKeepFoal", 2); TradeSettings.set("cpu.sellBase", 1.0);
        e.sales.load(T0);
        TradeTests.venue(e, "foal", Cat.FOAL);
        for (int i = 0; i < 5; i++) { CpuOwner o = TradeTests.cpu(e, "買い手" + i, 70 + i * 5, T0); o.activity = 100; o.seller = 90; e.cpus.save(e.cpus.get(o.id), false, T0); e.eco.setBalance(o.uuid(), 500_000L * Money.K); }
        e.cpus.invalidate();
        check(e.sales.openNow("foal", 10, T0).ok, "セールを開く");
        return e.sales.activeAt("foal");
    }

    public static void main(String[] a) throws Exception {
        TradeTests.Env e = TradeTests.env();
        Sales.Event ev = open(e);
        int n = ev.lots.size();
        check(ev.state == Sales.State.LISTING && n >= 2, "受付中で、CPUの出品が2頭以上 (" + n + ")");
        long t = T0 + 1000;
        check(!e.sales.skip("nothing", "receiving", t).ok, "存在しないセールはスキップできない");
        check(!e.sales.skip(ev.id, "lot", t).ok, "競りが始まる前に『この馬を進める』はできない");
        check(!e.sales.skip(ev.id, "bogus", t).ok, "知らない種類は断る");
        check(e.sales.skip(ev.id, "receiving", t).ok && ev.state == Sales.State.RECEIVING, "受付を締め切ると搬入中になる");
        check(!e.sales.skip(ev.id, "receiving", t + 1).ok, "二度は締め切れない");
        for (Sales.Lot l : ev.lots) check(e.data.horse(l.horseId).location == Enums.Location.SALE, "搬入で馬が会場へ移る");
        check(e.sales.skip(ev.id, "auction", t + 2000).ok && ev.state == Sales.State.AUCTION && ev.cur == 0 && ev.phase == Sales.Phase.PRESENT, "競りをいま始めると1頭目の紹介");
        check(!e.sales.skip(ev.id, "auction", t + 2001).ok, "競りが始まったあとは『いま始める』は断る");
        check(e.sales.skip(ev.id, "lot", t + 3000).ok && ev.phase == Sales.Phase.BID, "紹介を飛ばして競りへ");
        check(e.sales.skip(ev.id, "lot", t + 4000).ok && ev.phase == Sales.Phase.RESULT, "競りの途中でこの馬を即決着");
        Sales.Lot first = ev.lots.get(0);
        check(first.status == Sales.LotStatus.SOLD || first.status == Sales.LotStatus.UNSOLD, "決着した馬は売れたか売れ残りになる (" + first.status + ")");
        check(e.data.horse(first.horseId).saleRef.isEmpty(), "決着した馬に出品中の印が残らない");
        if (n >= 2) {
            check(e.sales.skip(ev.id, "lot", t + 5000).ok && ev.cur == 1 && ev.phase == Sales.Phase.PRESENT, "結果を飛ばして次の馬の紹介");
            check(e.sales.skip(ev.id, "finish", t + 6000).ok && ev.state == Sales.State.DONE, "残りを全部飛ばして終了");
            for (Sales.Lot l : ev.lots) {
                Horse h = e.data.horse(l.horseId);
                check(h == null || h.saleRef.isEmpty(), "終了後に出品中の印が残らない: " + l.horseName);
                check(l.status != Sales.LotStatus.LISTED, "終了後にLISTEDの馬が残らない");
            }
        }
        check(!e.sales.skip(ev.id, "lot", t + 7000).ok, "終わったセールはスキップできない");
        // 出品が少なすぎると、締め切り・開始を断る(中止になってしまうため)
        TradeTests.Env e2 = TradeTests.env();
        TradeSettings.set("sales.minLots", 99);
        e2.sales.load(T0);
        TradeTests.venue(e2, "mare", Cat.MARE);
        check(e2.sales.openNow("mare", 10, T0).ok, "別のセールを開く");
        Sales.Event ev2 = e2.sales.activeAt("mare");
        check(!e2.sales.skip(ev2.id, "receiving", T0 + 1000).ok && ev2.state == Sales.State.LISTING, "出品が少ないときは締め切りを断る");
        check(!e2.sales.skip(ev2.id, "auction", T0 + 1000).ok && ev2.state == Sales.State.LISTING, "出品が少ないときは競りの開始を断る");
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
