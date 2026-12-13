package com.keiba.core;

import java.util.*;

/** 株: 値段は最低値・最大値を必ず守る・動きの種類・ローソク足・売買と手数料・消したときの返金・見本の銘柄。 */
public class StocksTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static Map<String, Object> in(Object... kv) { return Json.map(kv); }

    public static void main(String[] args) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-stock"));
        Economy eco = new Economy(store);
        Stocks st = new Stocks(store, eco, new Random(42));
        long T0 = 1_800_000_000_000L;
        st.load(T0);

        // ---------- 作成の検証
        try { st.save(in("name", "", "min", 100L, "max", 200L), T0); check(false, "名前なしは不可"); } catch (IllegalArgumentException e) { check(true, ""); }
        try { st.save(in("name", "A", "min", 500L, "max", 400L), T0); check(false, "最大<最低は不可"); } catch (IllegalArgumentException e) { check(true, ""); }
        try { st.save(in("name", "A", "min", 0L, "max", 400L), T0); check(false, "最低0は不可"); } catch (IllegalArgumentException e) { check(true, ""); }
        try { st.save(in("name", "A", "min", 100L, "max", 400L, "intervalMin", 0L), T0); check(false, "間隔0は不可"); } catch (IllegalArgumentException e) { check(true, ""); }
        try { st.save(in("name", "A", "min", 100L, "max", 400L, "kind", "ABS", "moveAbs", 0L), T0); check(false, "定額0は不可"); } catch (IllegalArgumentException e) { check(true, ""); }
        check(st.list().isEmpty(), "失敗した作成は残らない");

        // ---------- 定額(±100G)・定率(±10%)・両方 — どれも最低値・最大値を超えない
        Stocks.Def a = st.save(in("name", "定額株", "code", "ABS1", "price", 1000L, "min", 800L, "max", 1300L, "kind", "ABS", "moveAbs", 100L, "intervalMin", 60L, "backfill", 0L), T0);
        Stocks.Def p = st.save(in("name", "定率株", "code", "PCT1", "price", 5000L, "min", 3000L, "max", 9000L, "kind", "PCT", "movePct", 10.0, "intervalMin", 60L, "backfill", 0L, "spikePct", 20.0), T0);
        Stocks.Def b = st.save(in("name", "混合株", "code", "BOTH", "price", 300L, "min", 100L, "max", 700L, "kind", "BOTH", "moveAbs", 30L, "movePct", 8.0, "intervalMin", 30L, "backfill", 0L), T0);
        check(a.code.equals("ABS1") && !a.id.isEmpty(), "コード・ID");
        long prev = a.price; boolean movedAbs = false, maxAbs = true;
        long prevP = p.price; boolean pctOk = true;
        for (int i = 1; i <= 3000; i++) {
            long t = T0 + i * 1000L;
            long x = st.step(a.id, t), y = st.step(p.id, t), z = st.step(b.id, t);
            if (x < 800 || x > 1300 || y < 3000 || y > 9000 || z < 100 || z > 700) { check(false, "範囲外 " + x + "/" + y + "/" + z); break; }
            if (x != prev) movedAbs = true;
            if (Math.abs(x - prev) > 300) maxAbs = false;             // 急騰でも3倍=300G以内
            if (Math.abs(y - prevP) > Math.round(prevP * 0.30) + 1 && y != 3000 && y != 9000) pctOk = false;   // 急騰でも3倍=30%以内
            prev = x; prevP = y;
        }
        check(movedAbs, "値段は動く");
        check(maxAbs, "定額の動きは上限(急騰でも3倍)以内");
        check(pctOk, "定率の動きは上限(急騰でも3倍)以内");

        // 通常は ±100G を超えない(急騰0%)
        Stocks.Def q = st.save(in("name", "安定株", "price", 1000L, "min", 500L, "max", 1500L, "kind", "ABS", "moveAbs", 100L, "spikePct", 0.0, "backfill", 0L), T0);
        long pv = q.price; boolean within = true; Set<Long> seen = new HashSet<>();
        for (int i = 1; i <= 800; i++) { long x = st.step(q.id, T0 + i); if (Math.abs(x - pv) > 100) within = false; seen.add(x - pv); pv = x; }
        check(within, "定額100Gなら、1回の動きは100G以内");
        check(seen.size() > 20, "動き幅にばらつき: " + seen.size());

        // 端に張り付かない(引き戻し)
        Stocks.Def e = st.save(in("name", "端株", "price", 100L, "min", 100L, "max", 200L, "kind", "ABS", "moveAbs", 10L, "pull", 0.5, "backfill", 0L), T0);
        long hi = 0; for (int i = 1; i <= 400; i++) hi = Math.max(hi, st.step(e.id, T0 + i));
        check(hi > 120, "最低値から離れる: " + hi);

        // 価格を直接決める・範囲に収める
        check(st.setPrice(a.id, 99999L, T0 + 5000) == 1300L, "最大値に収まる");
        check(st.setPrice(a.id, 1L, T0 + 5001) == 800L, "最低値に収まる");
        check(st.setPrice("zzz", 10, T0) == -1, "ない銘柄");

        // ---------- ローソク足
        Stocks.Def c = st.save(in("name", "チャート株", "price", 2000L, "min", 1000L, "max", 4000L, "kind", "PCT", "movePct", 4.0, "intervalMin", 60L, "backfill", 96L), T0);
        List<Stocks.Candle> h = st.history(c.id, 600, 1);
        check(h.size() == 96, "過去のローソク足を作る: " + h.size());
        boolean okc = true; long lastT = 0;
        for (Stocks.Candle k : h) {
            if (k.h < Math.max(k.o, k.c) || k.l > Math.min(k.o, k.c) || k.h > 4000 || k.l < 1000 || k.t < lastT || k.v <= 0) okc = false;
            lastT = k.t;
        }
        check(okc, "高値・安値が始値・終値を含み、範囲内・時刻順・出来高あり");
        check(h.get(h.size() - 1).c == c.price, "最新の終値=いまの値段");
        for (int i = 1; i < h.size(); i++) if (h.get(i).o != h.get(i - 1).c) { check(false, "足がつながる " + i); break; }
        check(st.history(c.id, 600, 4).size() == 24, "4本まとめ: " + st.history(c.id, 600, 4).size());
        check(st.history(c.id, 10, 1).size() == 10, "本数の指定");

        // ---------- tick: 間隔が来たら動く・まとめて追いつく
        Stocks.Def t1 = st.save(in("name", "時計株", "price", 2000L, "min", 1000L, "max", 4000L, "kind", "PCT", "movePct", 4.0, "intervalMin", 60L, "backfill", 0L), T0);
        st.tick(T0 + 30 * 60_000L);
        check(st.history(t1.id, 99, 1).isEmpty(), "間隔の前は動かない");
        st.tick(T0 + 61 * 60_000L);
        check(st.history(t1.id, 99, 1).size() == 1, "1時間後に1回動く");
        st.tick(T0 + 61 * 60_000L + 5000);
        check(st.history(t1.id, 99, 1).size() == 1, "同じ時刻では2回動かない");
        st.tick(T0 + 200L * 3600_000L);
        int cnt = st.history(t1.id, 600, 1).size();
        check(cnt > 1 && cnt <= 1 + TradeSettings.i("stock.catchup"), "長い停止のあとは追いつく回数に上限: " + cnt);
        Stocks.Def t1b = st.get(t1.id);
        check(t1b.nextMs > T0 + 200L * 3600_000L, "次の予定は先");

        // ---------- 売買
        String u = "viewer:taro", pl = "uuid-player";
        eco.setBalance(u, 1_000_000); eco.setBalance(pl, 5_000_000_000L);
        st.setPrice(a.id, 1000L, T0 + 9000);
        Stocks.Res r = st.buy(u, "taro", a.id, 100, T0 + 10_000);
        check(r.ok && r.price == 1000 && r.fee == 300 && r.total == 100_300, "買う: 手数料0.3% " + r.message);
        check(eco.balance(u) == 1_000_000 - 100_300, "残高が減る");
        check(!st.buy(u, "taro", a.id, 0, T0).ok && !st.buy(u, "taro", a.id, 20000, T0).ok, "0株・上限超えは不可");
        check(!st.buy(u, "taro", a.id, 5000, T0).ok && eco.balance(u) == 1_000_000 - 100_300, "お金が足りないと買えない・残高は変わらない");
        check(!st.buy(u, "taro", "nope", 1, T0).ok, "ない銘柄");
        st.buy(u, "taro", a.id, 100, T0 + 10_001);
        Map<String, Object> pf = st.portfolio(u, T0 + 10_002);
        check(Json.l(pf, "cost", 0) == 200_600 && ((List<?>) pf.get("items")).size() == 1, "平均で持つ: cost=" + pf.get("cost"));
        st.setPrice(a.id, 1200L, T0 + 11_000);
        pf = st.portfolio(u, T0 + 11_001);
        check(Json.l(pf, "value", 0) == 240_000 && Json.l(pf, "pl", 0) == 240_000 - 200_600, "評価額と含み損益");
        Stocks.Res s1 = st.sell(u, "taro", a.id, 50, T0 + 12_000);
        check(s1.ok && s1.fee == 180 && s1.total == 60_000 - 180, "売る: 手数料 " + s1.message);
        check(s1.pl == (60_000 - 180) - 50_150, "実現損益 " + s1.pl);
        check(!st.sell(u, "taro", a.id, 999, T0).ok && !st.sell(pl, "p", a.id, 1, T0).ok, "持っている数より多くは売れない・持たない株は売れない");
        Stocks.Res s2 = st.sell(u, "taro", a.id, 150, T0 + 12_001);
        check(s2.ok, "全部売る");
        pf = st.portfolio(u, T0 + 12_002);
        check(((List<?>) pf.get("items")).isEmpty() && Json.l(pf, "realized", 0) != 0, "持ち株が空・実現損益は残る");
        // 手数料ぶん往復では必ず損(値段が同じなら)
        st.setPrice(a.id, 1000L, T0 + 13_000);
        long before = eco.balance(pl);
        st.buy(pl, "p", a.id, 1000, T0 + 13_001); st.sell(pl, "p", a.id, 1000, T0 + 13_002);
        check(eco.balance(pl) < before, "同じ値段の往復は手数料ぶん損");
        // プレイヤー(億単位)も買える
        Stocks.Res big = st.buy(pl, "p", p.id, 10000, T0 + 14_000);
        check(big.ok, "プレイヤーは大量に買える: " + big.message);
        // 売買の記録・出来高
        List<Object> tape = st.tape(a.id, 10);
        check(!tape.isEmpty() && Json.str(Json.obj0(tape.get(0)), "side", "").length() == 1, "売買の記録");
        // 停止中は売買不可
        TradeSettings.set("stock.enabled", 0);
        check(!st.buy(u, "taro", a.id, 1, T0).ok, "停止中は買えない");
        long was = st.history(t1.id, 600, 1).size(); st.tick(T0 + 400L * 3600_000L);
        check(st.history(t1.id, 600, 1).size() == was, "停止中は動かない");
        TradeSettings.set("stock.enabled", 1);
        // 銘柄の無効化: 一覧(ログインあり)に出ない
        Map<String, Object> ed = new LinkedHashMap<>(a.toMap()); ed.put("enabled", false);
        st.save(ed, T0 + 15_000);
        check(!st.buy(u, "taro", a.id, 1, T0).ok, "無効な銘柄は買えない");
        ed.put("enabled", true); st.save(ed, T0 + 15_001);

        // ---------- 消す: 持っている人に返金
        st.setPrice(p.id, 5000L, T0 + 16_000);
        long bal = eco.balance(pl);
        int n = st.delete(p.id);
        check(n == 1 && eco.balance(pl) == bal + 5000L * 10000, "消すと買い取り返金 " + (eco.balance(pl) - bal));
        check(st.get(p.id) == null && st.history(p.id, 10, 1).isEmpty() && st.delete(p.id) == -1, "銘柄とチャートが消える");

        // ---------- 名前・コードの重複
        try { st.save(in("name", "定額株", "min", 1L, "max", 10L), T0); check(false, "同名は不可"); } catch (IllegalArgumentException x) { check(true, ""); }
        Stocks.Def dup = st.save(in("name", "新株", "code", "ABS1", "min", 1L, "max", 10L, "backfill", 0L), T0);
        check(!dup.code.equals("ABS1") && dup.code.length() >= 2, "コードが重なれば付け替える: " + dup.code);
        try { Map<String, Object> m2 = new LinkedHashMap<>(dup.toMap()); m2.put("code", "ABS1"); st.save(m2, T0); check(false, "コードの重複"); } catch (IllegalArgumentException x) { check(true, ""); }
        // HTML文字は落とす
        Stocks.Def xs = st.save(in("name", "<b>悪い</b>\"名前", "min", 1L, "max", 10L, "backfill", 0L), T0);
        check(!xs.name.contains("<") && !xs.name.contains("\""), "記号を除く: " + xs.name);

        // ---------- 見本の銘柄(1回だけ)
        Store s2st = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-stock2"));
        Stocks sd = new Stocks(s2st, new Economy(s2st), new Random(1));
        sd.load(T0);
        int k = sd.seedDefaults(T0);
        check(k == 6 && sd.list().size() == 6, "見本は6銘柄: " + k);
        check(sd.seedDefaults(T0) == 0, "2回目は作らない");
        boolean sane = true;
        for (Stocks.Def d : sd.list()) {
            if (d.price < d.min || d.price > d.max || sd.history(d.id, 999, 1).size() != 96) sane = false;
        }
        check(sane, "見本の値段は範囲内で、チャートがある");
        sd.delete(sd.list().get(0).id);
        Stocks sd2 = new Stocks(s2st, new Economy(s2st), new Random(1));
        sd2.load(T0);
        check(sd2.list().size() == 5 && sd2.seedDefaults(T0) == 0, "消した見本は復活しない・再読み込みで残る");

        // ---------- 一覧・詳細
        Map<String, Object> l = sd2.list(null, T0 + 1000);
        check(((List<?>) l.get("items")).size() == 5 && Json.d(l, "feePct", -1) == 0.3, "一覧");
        Map<String, Object> row = Json.obj0(((List<?>) l.get("items")).get(0));
        check(row.containsKey("spark") && row.containsKey("chgPct") && row.containsKey("hi24") && Json.l(row, "min", 0) > 0, "行の項目");
        Map<String, Object> dt = sd2.detail(Json.str(row, "id", ""), null, 50, 1, T0 + 1000);
        check(((List<?>) dt.get("candles")).size() == 50 && dt.containsKey("tape"), "詳細");
        check(sd2.detail("zzz", null, 5, 1, T0) == null, "ない銘柄の詳細");

        // ---------- 上場(牧場・馬主の株式会社)
        {
            TradeSettings.reset();
            Store cst = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-co"));
            Economy ceco = new Economy(cst);
            Stocks cs = new Stocks(cst, ceco, new Random(7));
            cs.load(T0);
            final long[] val = {2_000_000_000L, 2, 300_000_000L, 5, 1};   // 評価額20億・2頭・賞金3億・5勝・G1が1回
            cs.valuer = who -> who.equals("owner-a") ? val.clone() : new long[]{500_000_000L, 0, 0, 0, 0};
            ceco.deposit("owner-a", 5_000_000_000L); ceco.deposit("fan", 1_000_000_000L); ceco.deposit("fan2", 1_000_000_000L);
            try { cs.listCompany("poor", "貧乏", in("name", "無馬牧場", "code", "NONE"), T0); check(false, "馬がいないと上場できない"); } catch (IllegalArgumentException ce) { check(ce.getMessage().contains("頭"), "馬が足りない"); }
            try { cs.listCompany("owner-a", "オーナーA", in("name", "桜牧場", "code", "x"), T0); check(false, "コードは2文字以上"); } catch (IllegalArgumentException ce) { check(true, ""); }
            long b0 = ceco.balance("owner-a");
            Stocks.Def co = cs.listCompany("owner-a", "オーナーA", in("name", "桜ホース株式会社", "code", "sakr", "desc", "春に強い牧場", "dividendPct", 99.0), T0);
            check(co.code.equals("SAKR") && co.isCompany() && co.sector.equals(Stocks.SECTOR_CO), "コードは大文字にそろう・上場企業");
            check(b0 - ceco.balance("owner-a") == TradeSettings.l("list.fee"), "上場手数料が引かれる");
            check(co.dividendPct == TradeSettings.get("list.dividendMax"), "配当率は上限まで");
            check(co.price == Math.round(2_000_000_000L / (double) TradeSettings.l("list.shares")), "最初の株価=評価額÷発行株数: " + co.price);
            check(cs.history(co.id, 999, 1).size() > 10, "過去のチャートもできる");
            try { cs.listCompany("owner-a", "オーナーA", in("name", "別会社", "code", "OTHR"), T0); check(false, "1人1社"); } catch (IllegalArgumentException ce) { check(true, ""); }
            ceco.deposit("owner-b", 5_000_000_000L);
            cs.valuer = who -> who.equals("owner-a") ? val.clone() : new long[]{900_000_000L, 1, 0, 0, 0};
            try { cs.listCompany("owner-b", "B", in("name", "別会社", "code", "sakr"), T0); check(false, "コード重複は不可"); } catch (IllegalArgumentException ce) { check(ce.getMessage().contains("コード"), "コード重複"); }
            try { cs.listCompany("owner-b", "B", in("name", "桜ホース株式会社", "code", "BBBB"), T0); check(false, "名前重複は不可"); } catch (IllegalArgumentException ce) { check(ce.getMessage().contains("名前"), "名前重複"); }
            // 名前・コードの変更は間隔を空ける。説明と配当率は自由
            try { cs.updateCompany("owner-a", in("name", "桜新社", "code", "SAKU"), T0 + 1000); check(false, "すぐには変えられない"); } catch (IllegalArgumentException ce) { check(ce.getMessage().contains("時間"), "変更の間隔"); }
            cs.updateCompany("owner-a", in("desc", "新しい説明", "dividendPct", 10.0), T0 + 1000);
            check(cs.companyOf("owner-a").dividendPct == 10 && cs.companyOf("owner-a").desc.equals("新しい説明"), "配当率と説明は変えられる");
            long later = T0 + TradeSettings.l("list.renameHours") * 3600_000L + 1;
            Stocks.Def nc = cs.updateCompany("owner-a", in("name", "桜新社", "code", "saku"), later);
            check(nc.name.equals("桜新社") && nc.code.equals("SAKU"), "時間がたてば名前とコードを変えられる");
            // 株価は評価額に近づく(1回ごとの上限つき)
            val[0] = 4_000_000_000L;
            long p0 = nc.price; boolean cap = true;
            for (int i = 1; i <= 80; i++) {
                long pBefore = cs.get(nc.id).price;
                long now2 = cs.step(nc.id, later + i * 1000L);
                if (Math.abs(now2 - pBefore) > pBefore * TradeSettings.get("list.maxMovePct") / 100.0 + 1) cap = false;
            }
            long target = Math.round(4_000_000_000L / (double) TradeSettings.l("list.shares"));
            check(cap, "1回の動きは上限以内");
            check(cs.get(nc.id).price > p0 && Math.abs(cs.get(nc.id).price - target) < target * 0.12, "株価は評価額に追いつく " + p0 + "→" + cs.get(nc.id).price + " (目標 " + target + ")");
            // オーナーは自分の会社の株を売買できない
            check(!cs.buy("owner-a", "A", nc.id, 10, later).ok, "オーナーは自社株を買えない");
            // 配当: 賞金の配当率ぶんを、株数に応じて配る
            check(cs.buy("fan", "ファン", nc.id, 300, later).ok && cs.buy("fan2", "ファン2", nc.id, 100, later).ok, "株を買う");
            long fanB = ceco.balance("fan"), fan2B = ceco.balance("fan2"), ownB = ceco.balance("owner-a");
            long paid = cs.dividend("owner-a", 100_000_000L, later + 5);
            check(paid == 10_000_000L - 1 || paid == 10_000_000L || (paid > 9_999_000L && paid <= 10_000_000L), "配当の合計は賞金の10%: " + paid);
            check(ceco.balance("fan") - fanB == paid * 3 / 4 || Math.abs((ceco.balance("fan") - fanB) - paid * 3 / 4) <= 1, "300株ぶん(3/4)");
            check(ceco.balance("fan2") - fan2B > 0 && ownB - ceco.balance("owner-a") == paid, "オーナーの財布から出る");
            check(Json.l(cs.portfolio("fan", later).get("items") instanceof List<?> li && !li.isEmpty() ? Json.obj0(li.get(0)) : new LinkedHashMap<>(), "div", 0) == ceco.balance("fan") - fanB, "持ち株に配当の累計が出る");
            check(cs.dividend("nobody", 1_000_000L, later) == 0, "上場していない人には配当なし");
            ceco.withdraw("owner-a", ceco.balance("owner-a"));
            check(cs.dividend("owner-a", 100_000_000L, later) == 0, "オーナーのお金が足りないときは配らない");
            // 一覧に会社の情報・上場をやめると株を買い取る
            Map<String, Object> cv = cs.companyView("owner-a", later);
            check(Json.b(cv, "listed", false) && Json.l(cv, "holders", 0) == 2 && Json.l(cv, "heldShares", 0) == 400, "会社の画面: 株主2人・400株");
            check(Json.obj0(((List<?>) cs.list(null, later).get("items")).get(0)).containsKey("company"), "一覧に会社の情報");
            long fb = ceco.balance("fan");
            check(cs.delistCompany("owner-a") == 2 && ceco.balance("fan") - fb == Money.mul(300, nc.price) || ceco.balance("fan") > fb, "上場をやめると株を買い取る");
            check(cs.companyOf("owner-a") == null && cst.getMap(Stocks.NS_HOLDERS, nc.id) == null, "会社と株主の控えが消える");
            check(cs.delistCompany("owner-a") == -1, "上場していなければ-1");
        }

        System.out.println("StocksTests: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
