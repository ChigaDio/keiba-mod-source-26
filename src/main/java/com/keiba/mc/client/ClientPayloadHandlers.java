package com.keiba.mc.client;

import com.keiba.mc.client.ui.UiManager;
import com.keiba.mc.net.CameraS2C;
import com.keiba.mc.net.CommentaryS2C;
import com.keiba.mc.net.RaceHudS2C;
import com.keiba.mc.net.UiOpenS2C;

/** クライアント側でだけ呼ばれるペイロード処理(サーバー側コードから直接参照しないこと)。 */
public final class ClientPayloadHandlers {
    private ClientPayloadHandlers() {}

    public static void ui(UiOpenS2C p) { UiManager.onOpen(p.screen(), p.json()); }
    public static void camera(CameraS2C p) { RaceCamera.onPacket(p.mode(), p.targetEntityId(), p.horseNumber(), p.json()); }
    public static void commentary(CommentaryS2C p) { RaceHud.onCommentary(p.text(), p.emphasis(), p.raceTimeSec()); }
    public static void hud(RaceHudS2C p) { RaceHud.onHud(p.json()); }
}
