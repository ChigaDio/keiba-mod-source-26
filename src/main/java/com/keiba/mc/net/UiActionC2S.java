package com.keiba.mc.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** クライアント→サーバー: ボタン操作。サーバー側で必ず検証する。 */
public record UiActionC2S(String action, String json) implements CustomPacketPayload {
    public static final Type<UiActionC2S> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("keiba", "ui_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UiActionC2S> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), UiActionC2S::action,
            ByteBufCodecs.stringUtf8(65536), UiActionC2S::json,
            UiActionC2S::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
