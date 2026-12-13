package com.keiba.mc.server;

import com.keiba.core.GameLog;
import com.keiba.core.Json;
import com.keiba.mc.net.Net;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * 左下に出る消えていくログ(ファンレター・請求書・今後の通知)を、新しい分だけプレイヤーの画面へ送る。
 * 描画はクライアントの RaceHud が行う。1秒ごとに KeibaServer から呼ぶ。
 */
public final class LogPusher {
    private final KeibaServer ks;
    private final Map<UUID, Long> sent = new HashMap<>();

    public LogPusher(KeibaServer ks) { this.ks = ks; }

    public void tick() {
        long now = ks.now();
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            online.add(p.getUUID());
            long last = sent.getOrDefault(p.getUUID(), 0L);
            List<GameLog.Entry> es = ks.data().log.since(p.getStringUUID(), last, now);
            if (es.isEmpty()) continue;
            for (GameLog.Entry e : es.subList(Math.max(0, es.size() - 4), es.size()))
                Net.sendHud(p, Json.write(Json.map("log", Json.map("kind", e.kind, "text", e.text))));
            sent.put(p.getUUID(), es.get(es.size() - 1).id);
        }
        sent.keySet().retainAll(online);
    }
}
