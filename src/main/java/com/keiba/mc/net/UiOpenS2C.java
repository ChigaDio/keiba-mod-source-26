package com.keiba.mc.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** サーバー→クライアント: 画面を開く/更新する。json は画面ごとの view model。 */
public record UiOpenS2C(String screen, String json) implements CustomPacketPayload {
    public static final Type<UiOpenS2C> TYPE = new Type<>(Identifier.fromNamespaceAndPath("keiba", "ui_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UiOpenS2C> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), UiOpenS2C::screen,
            ByteBufCodecs.stringUtf8(1 << 20), UiOpenS2C::json,
            UiOpenS2C::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
