package com.keiba.mc.server;

import com.keiba.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * ゲーム側の「荒らし対策」と「全体通知」の実行役。判定そのもの(ChatGuard / GriefGuard)は com.keiba.core にあり、
 * ここはそれをサーバーに繋ぐだけ: 全体通知の配信、管理画面からのキック/BANの実行、ログイン時の記録。
 * 管理Web(WebAdmin)が動いていない環境でも、チャット・破壊の対策は自前の判定器で動く。
 */
public final class AbuseService {
    private final MinecraftServer server;
    private final Store store;
    private final Broadcasts broadcasts;
    private final Moderation moderation;
    private final ChatGuard chat;
    private final GriefGuard grief;
    /** 通知をどこまで配ったか(プレイヤーごと)。再起動しても二重に配らないよう保存する。 */
    private final Map<String, Long> seen = new HashMap<>();
    private static final String SEEN = "bcgame";

    public AbuseService(MinecraftServer server, GameData data, com.keiba.web.WebAdmin web) {
        this.server = server; this.store = data.store;
        this.broadcasts = web != null ? web.broadcasts() : new Broadcasts(data.store);
        this.moderation = web != null ? web.moderation() : new Moderation();
        this.chat = web != null ? web.chatGuard() : new ChatGuard(data.store);
        this.grief = web != null ? web.griefGuard() : new GriefGuard(data.store);
        Map<String, Object> m = data.store.getMap(Store.NS_META, SEEN);
        if (m != null) for (Map.Entry<String, Object> e : m.entrySet()) if (e.getValue() instanceof Number n) seen.put(e.getKey(), n.longValue());
    }

    public ChatGuard chat() { return chat; }
    public GriefGuard grief() { return grief; }

    /** 1秒おきに呼ぶ。 */
    public void tick(long now) {
        for (Moderation.Action a : moderation.drain(now)) {
            try { run(a); } catch (Throwable t) { /* 1件の失敗で止めない */ }
        }
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        if (online.isEmpty()) return;
        List<Map<String, Object>> news = broadcasts.gameSince(0, now);
        if (news.isEmpty()) return;
        boolean changed = false;
        for (ServerPlayer p : online) changed |= deliver(p, news);
        if (changed) save();
    }

    /** ログインした人に、まだ見ていない通知(期限内)を届ける。 */
    public void onLogin(ServerPlayer p, long now) {
        chat.noteJoin(p.getStringUUID(), now);
        grief.noteJoin(p.getStringUUID(), now);
        List<Map<String, Object>> news = broadcasts.gameSince(0, now);
        if (!news.isEmpty() && deliver(p, news)) save();
    }

    /** 新しい通知を、古い順に最大3件届ける。届けたら true。 */
    private boolean deliver(ServerPlayer p, List<Map<String, Object>> news) {
        String id = p.getStringUUID();
        long last = seen.getOrDefault(id, 0L);
        List<Map<String, Object>> fresh = new ArrayList<>();
        for (Map<String, Object> m : news) if (Json.l(m, "id", 0) > last) fresh.add(m);
        if (fresh.isEmpty()) return false;
        for (Map<String, Object> m : fresh.subList(Math.max(0, fresh.size() - 3), fresh.size())) send(p, m);
        seen.put(id, Json.l(fresh.get(fresh.size() - 1), "id", last));
        return true;
    }

    private static final Map<String, String> COLOR = Map.of("info", "§b", "event", "§6", "warn", "§c", "maint", "§7");

    private void send(ServerPlayer p, Map<String, Object> m) {
        String kind = Json.str(m, "kind", "info"), title = Json.str(m, "title", ""), text = Json.str(m, "text", "");
        String label = Broadcasts.KINDS.getOrDefault(kind, "お知らせ"), c = COLOR.getOrDefault(kind, "§b");
        p.sendSystemMessage(Component.literal(c + "§l[" + label + "] §r" + (title.isEmpty() ? "" : "§e" + title + " §r") + text.replace("\n", " ")));
        p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 100, 20));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(c + (title.isEmpty() ? label : title))));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("§f" + (text.length() > 60 ? text.substring(0, 60) + "…" : text.replace("\n", " ")))));
    }

    private void save() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : seen.entrySet()) m.put(e.getKey(), e.getValue());
        store.putMap(Store.NS_META, SEEN, m);
    }

    /** 管理画面からのキック/BAN/解除。名前は Moderation 側で [A-Za-z0-9_]{1,16} に検査済み。 */
    private void run(Moderation.Action a) {
        String reason = a.reason.isEmpty() ? "管理者による処置" : a.reason;
        String cmd = switch (a.type) {
            case "kick" -> "kick " + a.name + " " + reason;
            case "ban" -> "ban " + a.name + " " + reason;
            case "pardon" -> "pardon " + a.name;
            default -> null;
        };
        if (cmd != null) server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), cmd);
    }

    /** 判定結果に従って、本人に伝える/キックする。 */
    public static void apply(ServerPlayer p, String tell, boolean kick) {
        if (kick) { p.connection.disconnect(Component.literal(tell.isEmpty() ? "荒らし対策のためキックされました" : tell)); return; }
        if (!tell.isEmpty()) p.sendSystemMessage(Component.literal("§c" + tell));
    }
}
