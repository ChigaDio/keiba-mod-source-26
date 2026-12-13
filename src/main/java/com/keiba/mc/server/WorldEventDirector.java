package com.keiba.mc.server;

import com.keiba.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * 世界イベント(地下の悪魔の侵略など)の演出。始まったとき・終わったときに、オンラインの全員へタイトル・サブタイトル・音・チャットを出す。
 * 侵略の間は、ときどき空に雷鳴・地面から煙が立つ(だれにでも見える。ブロックは壊さない)。開催の通し番号の変化を見て動く。
 */
public final class WorldEventDirector {
    private final KeibaServer ks;
    private long lastSeq;
    private String lastLabel = "", lastIcon = "";
    private WorldEvents.Kind lastKind;
    private int fxTick;
    private boolean started;

    public WorldEventDirector(KeibaServer ks) { this.ks = ks; }

    private void sound(ServerPlayer p, String id, float vol, float pitch) {
        String n = p.getGameProfile().name();
        if (!n.matches("[A-Za-z0-9_]{1,16}")) return;
        try {
            ks.server().getCommands().performPrefixedCommand(ks.server().createCommandSourceStack(), "playsound " + id + " master " + n + " ~ ~ ~ " + vol + " " + pitch);
        } catch (RuntimeException e) { /* 音が出ないだけ */ }
    }

    private static String color(WorldEvents.Kind k) {
        switch (k) {
            case INVASION: return "§c";
            case PRIZE_FEST: return "§6";
            case BREEDING_BOOM: return "§d";
            default: return "§a";
        }
    }

    /** KeibaServer から1秒ごとに呼ぶ。 */
    public void tick(long now) {
        WorldEvents w = ks.data().world;
        long seq = w.currentSeq(now);
        WorldEvents.Kind k = w.activeKind(now);
        if (!started) { started = true; lastSeq = seq; lastKind = k; return; }   // 起動時にすでに開催中のイベントは、演出しない
        if (seq != lastSeq) {
            if (seq != 0 && k != null) begin(k, w, now);
            else if (lastSeq != 0 && lastKind != null) finish(lastKind);
            lastSeq = seq; lastKind = k;
        }
        fxTick++;
        if (k == WorldEvents.Kind.INVASION && (fxTick % 5) == 0) ambient();
    }

    private void begin(WorldEvents.Kind k, WorldEvents w, long now) {
        Map<String, Object> a = Json.obj(w.view(now), "active");
        String col = color(k);
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 25));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(col + "§l" + k.icon + " " + k.label)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("§f" + k.summary)));
            p.sendSystemMessage(Component.literal(col + "§l[世界イベント] §r" + k.icon + k.label + "が始まりました(約" + Json.l(a, "durMin", 60) + "分間)"));
            for (Object o : Json.list(a, "lines")) p.sendSystemMessage(Component.literal("§7  ・" + o));
            switch (k) {
                case INVASION -> { sound(p, "minecraft:entity.wither.spawn", 0.7f, 0.7f); sound(p, "minecraft:entity.lightning_bolt.thunder", 1.0f, 0.6f); sound(p, "minecraft:event.raid.horn", 0.8f, 0.8f); }
                case PRIZE_FEST -> { sound(p, "minecraft:ui.toast.challenge_complete", 1.0f, 1.0f); sound(p, "minecraft:entity.player.levelup", 1.0f, 1.1f); }
                case BREEDING_BOOM -> sound(p, "minecraft:entity.horse.gallop", 0.9f, 1.2f);
                case FEED_SALE -> sound(p, "minecraft:entity.villager.celebrate", 1.0f, 1.0f);
            }
        }
        // 開始のニュース(ティッカー)の文もチャットに流す
        List<Object> news = ks.data().news.list(1, false);
        if (!news.isEmpty() && news.get(0) instanceof Map) {
            @SuppressWarnings("unchecked") String t = String.valueOf(((Map<String, Object>) news.get(0)).get("text"));
            for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) p.sendSystemMessage(Component.literal("§e" + t));
        }
    }

    private void finish(WorldEvents.Kind k) {
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            p.sendSystemMessage(Component.literal(color(k) + "§l[世界イベント] §r" + k.icon + k.label + "が終わりました"));
            sound(p, "minecraft:block.bell.use", 0.7f, 1.0f);
        }
    }

    /** 侵略の間の飾り: 各プレイヤーの近くの地面から、ときどき煙と火の粉。 */
    private void ambient() {
        Random r = new Random(fxTick);
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            if (r.nextInt(3) != 0) continue;
            if (!(p.level() instanceof ServerLevel lv)) continue;
            double x = p.getX() + (r.nextDouble() - 0.5) * 16, z = p.getZ() + (r.nextDouble() - 0.5) * 16;
            lv.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, p.getY() + 0.2, z, 6, 0.4, 0.1, 0.4, 0.02);
            lv.sendParticles(ParticleTypes.LARGE_SMOKE, x, p.getY() + 0.3, z, 3, 0.4, 0.2, 0.4, 0.01);
        }
    }
}
