package com.keiba.mc.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 実況1行。emphasis: 0=通常 1=見せ場 2=決着 3=前から順の読み上げ。 */
public record CommentaryS2C(String text, int emphasis, double raceTimeSec) implements CustomPacketPayload {
    public static final Type<CommentaryS2C> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("keiba", "commentary"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CommentaryS2C> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(1024), CommentaryS2C::text,
            ByteBufCodecs.VAR_INT, CommentaryS2C::emphasis,
            ByteBufCodecs.DOUBLE, CommentaryS2C::raceTimeSec,
            CommentaryS2C::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
