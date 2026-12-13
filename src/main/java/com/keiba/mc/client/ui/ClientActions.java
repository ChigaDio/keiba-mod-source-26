package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import com.keiba.mc.net.UiActionC2S;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.Map;

/** クライアント→サーバーの操作送信。 */
public final class ClientActions {
    private ClientActions() {
    }

    public static void send(String action, Map<String, Object> args) {
        ClientPacketDistributor.sendToServer(new UiActionC2S(action, Json.write(args)));
    }

    public static void send(String action, Object... kv) {
        send(action, Json.map(kv));
    }

    public static void open(String screen, String arg) {
        send("open", "screen", screen, "arg", arg);
    }
}
