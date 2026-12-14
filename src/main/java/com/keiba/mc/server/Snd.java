package com.keiba.mc.server;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;

/** 効果音(minecraft: の名前で指定する。見つからなければ鳴らさない)。 */
final class Snd {
    private Snd() {}

    static void play(Level lv, double x, double y, double z, String id, float vol, float pitch) {
        try {
            SoundEvent ev = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse("minecraft:" + id));
            if (ev != null && lv instanceof ServerLevel sl) sl.playSound(null, x, y, z, ev, SoundSource.PLAYERS, vol, pitch);
        } catch (RuntimeException ignored) { }
    }
}
