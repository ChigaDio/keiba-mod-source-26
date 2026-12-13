package com.keiba.web;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;

/** 放送風の観戦ビュー(broadcast.js): 配布物の同期・読み込み・着差の読み・順位の計算(node があれば実行)。 */
public class BroadcastTests {
    static int pass, fail;
    static final String ROOT = System.getProperty("keiba.src", Files.exists(Path.of("src/main")) ? "." : "/home/claude/keiba-mod");
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static String read(String p) throws Exception { return Files.readString(Path.of(ROOT, p)); }

    public static void main(String[] a) throws Exception {
        String src = read("client/src/broadcast.js");
        check(src.equals(read("src/main/resources/web/broadcast.js")), "配信用の broadcast.js が client/src と同じ");
        check(read("src/main/resources/web/my/index.html").contains("../broadcast.js"), "マイページが broadcast.js を読む");
        check(read("src/main/resources/web/my/my.js").contains("KeibaBroadcast.mount"), "マイページの観戦で使う");
        check(read("client/src/viewer.jsx").contains("KeibaBroadcast.mount"), "視聴者ページの観戦で使う");
        check(read("client/src/main.jsx").contains("./broadcast.js"), "画面に組み込む");
        String bundle = read("src/main/resources/web/app/app.js");
        check(bundle.contains("KeibaBroadcast"), "同梱の画面に入っている");
        check(src.contains("先頭集団") && src.contains("全頭") && src.contains("先頭アップ"), "カメラの切り替え3種");
        check(src.contains("重なり"), "重なりをほどく処理がある");

        // node があれば実際に動かす
        Process pr = null;
        try { pr = new ProcessBuilder("node", "--version").redirectErrorStream(true).start(); pr.waitFor(5, TimeUnit.SECONDS); } catch (Exception e) { pr = null; }
        if (pr != null && pr.exitValue() == 0) {
            String js = "const B=require('" + ROOT.replace("\\", "/") + "/client/src/broadcast.js');"
                    + "const L=B.lengthsText;const out=[L(0.1),L(0.4),L(0.8),L(1.2),L(2.4),L(3.6),L(6),L(30)].join('|');"
                    + "const hs=[1,2,3].map((n,i)=>({number:n,gate:n,name:'h'+n,finish:20-i,pos:Array.from({length:100},(_,f)=>Math.round((10+i*2)*f/4*10)),lane:Array.from({length:100},()=>100)}));"
                    + "const rp={timeScale:1,fps:4,distance:1000,horses:hs};const s=B.snapshot(rp,5);"
                    + "console.log(out+'#'+s.map(o=>o.h.number+':'+o.rank).join(',')+'#'+B.snapshot(rp,30).map(o=>o.h.number).join(','));";
            Process p = new ProcessBuilder("node", "-e", js).redirectErrorStream(true).start();
            String o = new String(p.getInputStream().readAllBytes()).trim();
            p.waitFor(10, TimeUnit.SECONDS);
            String[] parts = o.split("#");
            check(parts.length == 3 && parts[0].equals("ハナ|アタマ|クビ|1/2|1馬身|1 1/2|2 1/2|13馬身"), "着差の読み: " + o);
            check(parts.length == 3 && parts[1].startsWith("3:1"), "途中の順位は進んでいる馬が上: " + o);
            check(parts.length == 3 && parts[2].equals("3,2,1"), "ゴール後はゴールした順(速い馬が先): " + o);
        } else System.out.println("  (node が無いので動作確認は省略)");
        System.out.println("BroadcastTests: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
