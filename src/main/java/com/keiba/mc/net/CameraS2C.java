package com.keiba.mc.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** レースカメラ。mode: -1=解除 0=自由 1=先頭追従 2=推し馬追従 3=俯瞰 4=ゴール前 5=騎手視点。 */
public record CameraS2C(int mode, int targetEntityId, int horseNumber, String json) implements CustomPacketPayload {
    public static final Type<CameraS2C> TYPE = new Type<>(Identifier.fromNamespaceAndPath("keiba", "camera"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CameraS2C> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CameraS2C::mode,
            ByteBufCodecs.VAR_INT, CameraS2C::targetEntityId,
            ByteBufCodecs.VAR_INT, CameraS2C::horseNumber,
            ByteBufCodecs.stringUtf8(8192), CameraS2C::json,
            CameraS2C::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
