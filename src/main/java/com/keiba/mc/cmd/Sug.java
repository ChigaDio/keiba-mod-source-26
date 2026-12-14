package com.keiba.mc.cmd;

import com.keiba.mc.server.KeibaServer;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.server.level.ServerPlayer;

/** チャットの入力中に Tab で出る候補(予測変換)の共通部品。 */
final class Sug {
    private Sug() {
    }

    /** いまサーバーにいるプレイヤーの名前。 */
    static final SuggestionProvider<CommandSourceStack> PLAYERS = SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null && k.server() != null)
            for (ServerPlayer p : k.server().getPlayerList().getPlayers())
                b.suggest(p.getGameProfile().name());
        return b.buildFuture();
    });

    /** 換金所のID。 */
    static final SuggestionProvider<CommandSourceStack> SHOPS = SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null && k.trade() != null)
            for (com.keiba.core.Exchange.Shop s : k.trade().exchange.shops())
                b.suggest(s.id);
        return b.buildFuture();
    });

    /** 誰かが借りている部屋の番号。 */
    static final SuggestionProvider<CommandSourceStack> ROOMS = SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null && k.trade() != null)
            for (int n : k.trade().babel.occupiedRooms())
                b.suggest(String.valueOf(n));
        return b.buildFuture();
    });

    /** 決まった候補(数字や言葉)。 */
    static SuggestionProvider<CommandSourceStack> of(String... values) {
        return SuggestionProviders.serverOnly((server, c, b) -> {
            for (String v : values)
                b.suggest(v);
            return b.buildFuture();
        });
    }
}
