package com.keiba.mc.server;

import com.keiba.core.McBridge;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * ファンレターの贈り物・請求書のアイテムのための、プレイヤーの持ち物への橋渡し。
 * Webのスレッドから呼ばれても、サーバースレッドで実行して結果を待つ。持ち物は「ホットバー+メイン(36スロット)」だけを見る(防具・オフハンドは使わない)。
 * UNVERIFIED: 26.4の実機で未確認(構文のみ検査)。Inventory#getItem / ItemStack#isSameItemSameComponents などの名前が違えばここを直す。
 */
public final class McItems implements McBridge {
    private static final int MAIN = 36;
    private final MinecraftServer server;

    public McItems(MinecraftServer server) { this.server = server; }

    private <T> T main(Supplier<T> s, T fallback) {
        try {
            if (server.isSameThread()) return s.get();
            return server.submit(s).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            return fallback;
        }
    }

    private ServerPlayer player(String uuid) {
        try { return server.getPlayerList().getPlayer(UUID.fromString(uuid)); } catch (RuntimeException e) { return null; }
    }

    private static Item item(String id) {
        try {
            Identifier rl = Identifier.tryParse(id);
            if (rl == null) return null;
            Optional<Item> o = BuiltInRegistries.ITEM.getOptional(rl);
            return o.isPresent() && o.get() != Items.AIR ? o.get() : null;
        } catch (RuntimeException e) { return null; }
    }

    @Override
    public boolean online(String uuid) { return main(() -> player(uuid) != null, false); }

    /** 空きの見積もり: 同じアイテムの足し込める分+空きスロットに、全部入るか。 */
    private static boolean fits(Inventory inv, List<Stack> items) {
        int[] room = new int[items.size()];
        int empty = 0;
        // 足し込める余地
        for (int i = 0; i < MAIN; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) { empty++; continue; }
            for (int k = 0; k < items.size(); k++) {
                Item it = item(items.get(k).id);
                if (it != null && s.is(it) && s.getCount() < s.getMaxStackSize() && !s.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)) room[k] += s.getMaxStackSize() - s.getCount();
            }
        }
        for (int k = 0; k < items.size(); k++) {
            Item it = item(items.get(k).id);
            if (it == null) return false;
            int need = items.get(k).n - room[k];
            if (need <= 0) continue;
            int max = Math.max(1, new ItemStack(it).getMaxStackSize());
            int slots = (need + max - 1) / max;
            if (slots > empty) return false;
            empty -= slots;
        }
        return true;
    }

    @Override
    public String canGive(String uuid, List<Stack> items) {
        return main(() -> {
            ServerPlayer p = player(uuid);
            if (p == null) return "ゲームにいません";
            for (Stack s : items) if (item(s.id) == null) return "存在しないアイテムです: " + s.id;
            return fits(p.getInventory(), items) ? null : "持ち物に空きがありません";
        }, "持ち物を確認できませんでした");
    }

    @Override
    public String give(String uuid, List<Stack> items) {
        return main(() -> {
            ServerPlayer p = player(uuid);
            if (p == null) return "ゲームにいません";
            for (Stack s : items) if (item(s.id) == null) return "存在しないアイテムです: " + s.id;
            if (!fits(p.getInventory(), items)) return "持ち物に空きがありません";
            for (Stack s : items) {
                Item it = item(s.id);
                int left = s.n, max = Math.max(1, new ItemStack(it).getMaxStackSize());
                while (left > 0) {
                    int n = Math.min(max, left);
                    ItemStack st = new ItemStack(it, n);
                    if (!p.getInventory().add(st) && !st.isEmpty()) p.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);   // 事前に確認済み。万一あふれたら足もとへ
                    left -= n;
                }
            }
            return null;
        }, "持ち物に入れられませんでした");
    }

    @Override
    public int count(String uuid, String itemId) {
        return main(() -> {
            ServerPlayer p = player(uuid);
            Item it = item(itemId);
            if (p == null || it == null) return -1;
            int c = 0;
            for (int i = 0; i < MAIN; i++) { ItemStack s = p.getInventory().getItem(i); if (!s.isEmpty() && s.is(it)) c += s.getCount(); }
            return c;
        }, -1);
    }

    @Override
    public String take(String uuid, List<Stack> items) {
        return main(() -> {
            ServerPlayer p = player(uuid);
            if (p == null) return "ゲームにいません";
            Map<String, Integer> need = new LinkedHashMap<>();
            for (Stack s : items) need.merge(s.id, s.n, Integer::sum);
            for (Map.Entry<String, Integer> e : need.entrySet()) if (count(uuid, e.getKey()) < e.getValue()) return "持ち物が足りません: " + e.getKey();
            for (Map.Entry<String, Integer> e : need.entrySet()) {
                Item it = item(e.getKey());
                int left = e.getValue();
                for (int i = 0; i < MAIN && left > 0; i++) {
                    ItemStack s = p.getInventory().getItem(i);
                    if (s.isEmpty() || !s.is(it)) continue;
                    int n = Math.min(left, s.getCount());
                    s.shrink(n);
                    left -= n;
                }
            }
            return null;
        }, "持ち物を取り上げられませんでした");
    }

    /** アイテム名の索引(id → 表示名)。最初に1回だけ作って使い回す(26.4 の Item#getName は ItemStack を受け取る)。 */
    private volatile Map<String, String> nameIndex;

    private Map<String, String> names() {
        Map<String, String> m = nameIndex;
        if (m != null) return m;
        synchronized (this) {
            if (nameIndex != null) return nameIndex;
            Map<String, String> n = new java.util.LinkedHashMap<>();
            for (Item it : BuiltInRegistries.ITEM) {
                if (it == Items.AIR) continue;
                String id = BuiltInRegistries.ITEM.getKey(it).toString();
                String nm;
                try { nm = it.getName(it.getDefaultInstance()).getString(); } catch (RuntimeException e) { nm = id; }
                n.put(id, nm == null || nm.isEmpty() ? id : nm);
            }
            nameIndex = n;
            return n;
        }
    }

    @Override
    public String nameOf(String itemId) {
        Item it = item(itemId);
        if (it == null) return null;
        String nm = names().get(BuiltInRegistries.ITEM.getKey(it).toString());
        return nm == null ? itemId : nm;
    }

    @Override
    public List<String[]> search(String query, int limit) {
        List<String[]> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return out;
        for (Map.Entry<String, String> e : names().entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).contains(q) || e.getValue().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(new String[] { e.getKey(), e.getValue() });
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    @Override
    public List<String> nearby(String uuid) {
        return main(() -> {
            List<String> out = new ArrayList<>();
            ServerPlayer me = player(uuid);
            if (me == null) return out;
            for (ServerPlayer o : server.getPlayerList().getPlayers())
                if (o != me && o.level() == me.level() && o.distanceToSqr(me) <= 32.0 * 32.0) out.add(o.getStringUUID());
            return out;
        }, new ArrayList<>());
    }
}
