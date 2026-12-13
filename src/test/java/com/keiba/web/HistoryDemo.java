package com.keiba.web;

import com.keiba.core.*;
import java.nio.file.Files;
import java.util.*;

/** 目で見て確かめる用: 物語の章がそろった馬を1頭入れた状態で、公開ページを起動したままにする(java ... HistoryDemo [ポート])。 */
public class HistoryDemo {
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-hd"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, "demo-token", a.length > 0 ? Integer.parseInt(a[0]) : 8777);
        web.start();
        long Y = Training.CFG.yearMs, now = System.currentTimeMillis();
        Horse h = new Horse(); h.id = "demo-1"; h.name = "サクラハルカゼ"; h.sex = Enums.Sex.FILLY; h.sireName = "ブルーホライゾン"; h.damName = "ミズノセレナーデ"; h.ownerName = "春風オーナー"; h.breederName = "ひだまり牧場";
        h.lineage = "ホライゾン系"; h.growth = Enums.Growth.NORMAL;
        h.birthMs = now - 8 * Y; h.retired = true; h.hallOfFameMs = now - Y / 2; h.offspringWins = 7; h.offspringG1 = 1;
        h.runs = 18; h.wins = 7; h.seconds = 3; h.thirds = 2; h.g1Wins = 2; h.earnings = 1_850_000_000L; h.titles.add("春風の女王"); h.titles.add("ターフの舞姫");
        long t = h.birthMs + 2 * Y;
        int[][] plan = {{0, 6, 5}, {3, 2, 4}, {0, 5, 8}, {0, 7, 8}, {1, 2, 3}, {1, 1, 1}, {1, 1, 1}, {1, 1, 2}, {2, 12, 9}, {0, 4, 6}, {0, 3, 5}, {2, 3, 4}, {1, 1, 14}, {1, 2, 2}, {1, 1, 3}, {2, 1, 1}, {0, 5, 4}, {0, 6, 8}};
        String[] names = {"新馬戦", "未勝利戦", "若駒S", "あやめ賞", "フラワーC", "桜花賞", "オークス", "秋華賞", "エリザベス女王杯", "有馬記念", "京都記念", "大阪杯", "宝塚記念", "天皇賞(秋)", "ジャパンC", "ヴィクトリアM", "安田記念", "ラストS"};
        String[] gr = {"COND", "COND", "COND", "G3", "G2", "G1", "G1", "G1", "G1", "G1", "G2", "G1", "G1", "G1", "G1", "G1", "G1", "G3"};
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < plan.length; i++) {
            t += Y / 5;
            int rank = plan[i][1];
            if (i == 11) { h.noteInjury(t - Y / 12, t - Y / 20); }
            items.add(0, Json.map("instance", "i" + i, "race", names[i], "grade", gr[i], "gradeLabel", gr[i], "ms", t, "venue", "東京競馬場", "surface", "芝", "distance", 1600 + 200 * (i % 5), "name", h.name,
                    "rank", rank, "field", 16, "time", 95.5, "margin", rank == 1 ? 1.1 : 0.5, "last3f", 34.4, "pop", plan[i][2], "odds", 1.5 + plan[i][2] * 2.1, "style", "差し", "prize", 5000));
        }
        data.saveHorse(h);
        store.putMap(Records.NS_HORSE, h.id, Json.map("items", items));
        System.out.println("READY http://127.0.0.1:" + web.port() + "/history/#/h/demo-1");
        Thread.sleep(Long.MAX_VALUE);
    }
}
