package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.Map;

/** サーバーから届いた画面データの受け口。通常はバニラの ViewScreen。 */
public final class UiManager {
    private UiManager() {
    }

    /** true: ApricityUI のHTMLを(利用可能なら)追加で書き出して試す。既定は false(操作はバニラ画面)。 */
    public static boolean useApricity = false;
    private static ViewScreen current;

    public static void clearCurrent(ViewScreen screen) {
        if (screen == null || screen == current)
            current = null;
    }

    public static void onOpen(String screen, String json) {
        Map<String, Object> vm;
        try {
            vm = Json.parseObject(json);
        } catch (RuntimeException e) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (screen.equals("down")) {   // ダウンの専用画面(タブレットではない。閉じられない。サーバーが終わりを知らせたら閉じる)
            boolean active = Json.b(vm, "active", false);
            net.minecraft.client.gui.screens.Screen cur = mc.gui.screen();
            if (cur instanceof DownScreen ds) {
                ds.update(vm);
            } else if (active && (cur == null || cur instanceof ViewScreen || !cur.getClass().getSimpleName().equals("ChatScreen"))) {
                current = null;
                mc.setScreenAndShow(new DownScreen(vm));
            }
            return;
        }
        if (screen.equals("train")) {   // ジョブ訓練場の専用画面(遊び方・ミニゲーム・結果)
            if (mc.gui.screen() instanceof TrainScreen ts) {
                ts.update(vm);
            } else if ("closed".equals(Json.str(vm, "page", ""))) {
                return;   // 強制終了の知らせ。画面はもう閉じている
            } else {
                current = null;
                mc.setScreenAndShow(new TrainScreen(vm));
            }
            return;
        }
        if (useApricity && !screen.equals("livery") && !screen.startsWith("black") && !screen.equals("horsecard") && ApricityBridge.isAvailable()) { // 勝負服の編集は操作が要るのでバニラ画面
            String path = HtmlScreens.write(screen, vm);
            if (path != null && ApricityBridge.openScreen(path))
                return;
        }
        if (screen.equals("bank")) {   // 銀行の受付の専用画面(預け入れ・引き出し・融資・会員ランク)
            if (mc.gui.screen() instanceof BankScreen bs) {
                bs.update(vm);
            } else {
                current = null;
                mc.setScreenAndShow(new BankScreen(vm));
            }
            return;
        }
        if (screen.equals("casino")) {   // カジノは専用の画面(演出つき)
            if (mc.gui.screen() instanceof CasinoScreen cs) {
                cs.update(vm);
            } else {
                current = null;
                mc.setScreenAndShow(new CasinoScreen(vm));
            }
            return;
        }
        if (screen.equals("babel") && Json.b(vm, "close", false) && !(current != null && mc.gui.screen() == current)) // 閉じる指示だけが届いた(もう閉じている)
            return;
        // current は「いま画面に出ているときだけ」有効。閉じ方によっては onClose が呼ばれず current が残るので、
        // 実際に表示中か(mc.gui.screen() == current。26.2 以降 Minecraft#screen は Gui#screen() に移った)を必ず確かめる。これを怠ると、閉じた後に同じ画面を開こうとしても
        // 更新だけして何も表示しない(牧場の受付台が「2回目から開かない」原因)。
        if (current != null && mc.gui.screen() == current && current.screenId().equals(screen)) {
            current.update(vm);
            return;
        }
        current = null;
        current = new ViewScreen(screen, vm);
        mc.setScreenAndShow(current);
    }
}
