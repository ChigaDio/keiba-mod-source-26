package com.keiba.mc.net;

import com.keiba.mc.client.ClientPayloadHandlers;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** ペイロード登録と送信ヘルパ。modEventBus.addListener(Net::register)。 */
public final class Net {
    private Net() {}

    public static final int MAX_C2S_JSON = 64 * 1024;

    public static void register(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar r = e.registrar("1");
        r.playToClient(UiOpenS2C.TYPE, UiOpenS2C.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandlers.ui(p)));
        r.playToClient(CameraS2C.TYPE, CameraS2C.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandlers.camera(p)));
        r.playToClient(CommentaryS2C.TYPE, CommentaryS2C.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandlers.commentary(p)));
        r.playToClient(RaceHudS2C.TYPE, RaceHudS2C.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientPayloadHandlers.hud(p)));
        r.playToServer(UiActionC2S.TYPE, UiActionC2S.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            KeibaServer ks = KeibaServer.get();
            if (ks == null || p.json().length() > MAX_C2S_JSON) return;
            ks.ui().handle(sp, p.action(), p.json());
        }));
    }

    public static void sendUi(ServerPlayer p, String screen, String json) { PacketDistributor.sendToPlayer(p, new UiOpenS2C(screen, json)); }
    public static void sendCamera(ServerPlayer p, int mode, int targetEntityId, int horseNumber, String json) {
        PacketDistributor.sendToPlayer(p, new CameraS2C(mode, targetEntityId, horseNumber, json == null ? "" : json));
    }
    public static void sendCommentary(ServerPlayer p, String text, int emphasis, double raceTimeSec) {
        PacketDistributor.sendToPlayer(p, new CommentaryS2C(text, emphasis, raceTimeSec));
    }
    public static void sendHud(ServerPlayer p, String json) { PacketDistributor.sendToPlayer(p, new RaceHudS2C(json)); }
}
