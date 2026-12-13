package com.keiba.mc.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * レースHUD(順位板)。json:
 * {"instance","name","remain","order":[{"n","name","gap","silks"}],"state"}。
 */
public record RaceHudS2C(String json) implements CustomPacketPayload {
    public static final Type<RaceHudS2C> TYPE = new Type<>(Identifier.fromNamespaceAndPath("keiba", "race_hud"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RaceHudS2C> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(16384), RaceHudS2C::json,
            RaceHudS2C::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
