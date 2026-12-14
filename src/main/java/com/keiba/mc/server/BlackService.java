package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.item.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 闇市(裏パスポート・怪しい商店・特殊アイテム)のゲーム内の窓口。ルールそのものはコアの {@link BlackMarket} にあり、
 * ここは「実物のアイテムを渡す/受け取る」「隠し扉」「NPC の会話」「商店の画面」をつなぐだけ。
 * UNVERIFIED: コンパイル・実機確認はこの環境では未実施(26.4 の jar が無いため)。
 */
public final class BlackService {
    private final KeibaServer ks;

    /** 商店に話しかけて開いている間だけ買える(離れる・時間が経つと買えない)。 */
    private static final class Shop {
        String mode, dim;
        double x, y, z;
        long until;
    }

    private final Map<UUID, Shop> shops = new HashMap<>();

    public BlackService(KeibaServer ks) {
        this.ks = ks;
    }

    private BlackMarket bm() {
        return ks.trade() == null ? null : ks.trade().black;
    }

    private long now() {
        return ks.now();
    }

    private static void say(ServerPlayer p, String s) {
        p.sendSystemMessage(Component.literal(s));
    }

    private static void give(ServerPlayer p, ItemStack st) {
        Inventory inv = p.getInventory();
        if (!inv.add(st) && !st.isEmpty())
            p.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    // ================================================================ 見た目の違う観客(パスポートを売る)

    /** 観客に話しかけた。10回(設定)話すと「買うか?」が出て、[買う]を押すと裏パスポートが渡される。 */
    public void talkOdd(ServerPlayer p, String venueId) {
        BlackMarket b = bm();
        if (b == null || !SpecialItems.enabled()) {
            say(p, "§7……");
            return;
        }
        BlackMarket.Talk t = b.talk(p.getStringUUID(), venueId, now());
        if (t.count > 0 && !t.offer && !b.everHad(p.getStringUUID()))
            p.sendSystemMessage(Component.literal("§8" + t.line + " §7(" + t.count + "/" + t.needed + ")"));
        else
            say(p, "§8" + t.line);
        if (t.offer && !b.everHad(p.getStringUUID()))
            p.sendSystemMessage(KeibaServer.line("", KeibaServer.runBtn("買う(" + Money.fmt(t.price) + ")", "/keiba black buy " + venueId, "裏パスポートを買います"),
                    KeibaServer.runBtn("やめる", "/keiba black no", "断ります")));
    }

    /** [買う] を押した。観客のそばにいるときだけ。 */
    public String buyPassport(ServerPlayer p, String venueId) {
        BlackMarket b = bm();
        Venue v = ks.data().venues.get(venueId);
        if (b == null || v == null)
            return "§7……";
        int[] s = v.spots.get("npc_odd");
        ServerLevel lv = ks.levelOf(v);
        if (s == null || p.level() != lv || p.distanceToSqr(s[0] + 0.5, s[1], s[2] + 0.5) > 20 * 20)
            return "§7……話は、あの男のそばでしろ。";
        Res r = res(b.buyPassport(p.getStringUUID(), venueId, now()));
        if (r.ok)
            give(p, ModItems.makePassport(p.getStringUUID(), p.getGameProfile().name()));
        return (r.ok ? "§8" : "§7") + r.message;
    }

    private static final class Res {
        final boolean ok;
        final String message;

        Res(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private static Res res(com.keiba.core.Ranch.Res r) {
        return new Res(r.ok, r.message);
    }

    // ================================================================ 隠し扉

    /** 隠し扉・出口の棚を右クリックした。処理したら true(元の操作は止める)。持っていない人には、何も起こさない・何も出さない。 */
    public boolean doorInteract(ServerPlayer p, BlockPos pos) {
        BlackMarket b = bm();
        if (b == null || !SpecialItems.enabled())
            return false;
        // 競馬場(券売所)
        for (Venue v : ks.data().venues.values()) {
            if (!com.keiba.mc.world.VenueGeometry.ready(v))
                continue;
            ServerLevel lv = ks.levelOf(v);
            if (p.level() != lv)
                continue;
            if (isDoor(v.spots.get("blk_door"), pos)) {
                int[] in = v.spots.get("blk_in");
                return enter(p, b, lv, in);
            }
            if (isDoor(v.spots.get("blk_out"), pos)) {
                return leave(p, lv, v.spots.get("blk_up"));
            }
            if (isDoor(v.spots.get("ug_door"), pos))
                return ugDoor(p, b);
        }
        // セール会場
        if (ks.trade() == null)
            return false;
        for (SaleVenue v : ks.trade().sales.venues()) {
            if (!v.built || !v.placed() || !v.dim.equals(p.level().dimension().identifier().toString()))
                continue;
            ServerLevel lv = (ServerLevel) p.level();
            if (isDoor(SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, "blk_door"), pos))
                return enter(p, b, lv, SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, "blk_in"));
            if (isDoor(SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, "blk_out"), pos))
                return leave(p, lv, SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, "blk_up"));
            if (isDoor(SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, "ug_door"), pos))
                return ugDoor(p, b);
        }
        return false;
    }

    /**
     * 闇市の特別な扉(地下競馬場への入口)。裏パスポートを手に持っていないなら何も起こさない(false)。
     * 持っていて、ランクが足りれば地下競馬場へ。ランクが足りなければ、必要なランクだけを小声で伝える。
     */
    private boolean ugDoor(ServerPlayer p, BlackMarket b) {
        String u = p.getStringUUID();
        if (!hasPassport(p) || !b.everHad(u))
            return false;
        if (!com.keiba.core.Underground.on()) {
            say(p, "§8……この扉は、いまは閉ざされている。");
            return true;
        }
        if (!com.keiba.core.Underground.canVisit(ks.store(), u)) {
            say(p, "§8……お前には、まだ早い。(裏パスポートのランク" + TradeSettings.i("ug.visitRank") + "以上)");
            return true;
        }
        Venue ug = null;
        for (Venue v : ks.data().venues.values())
            if (com.keiba.core.Underground.isVenue(v) && com.keiba.mc.world.VenueGeometry.ready(v))
                ug = v;
        net.minecraft.world.phys.Vec3 at = ug == null ? null : com.keiba.mc.world.VenueGeometry.spot(ug, "ticket");
        ServerLevel lv = ug == null ? null : ks.levelOf(ug);
        if (at == null || lv == null) {
            say(p, "§8……扉の向こうは、まだ造られていない。");
            return true;
        }
        if (p.isPassenger())
            p.stopRiding();
        p.teleportTo(lv, at.x, at.y + 0.1, at.z, Set.of(), p.getYRot(), 0f, false);
        say(p, "§c……ようこそ、地の底へ。");
        return true;
    }

    private static boolean isDoor(int[] s, BlockPos pos) {
        return s != null && s.length >= 3 && s[0] == pos.getX() && s[2] == pos.getZ() && pos.getY() >= s[1] && pos.getY() <= s[1] + 1;
    }

    /** 持ち主の裏パスポートを手に持っているときだけ入れる。 */
    private boolean enter(ServerPlayer p, BlackMarket b, ServerLevel lv, int[] in) {
        if (in == null || !hasPassport(p) || !b.everHad(p.getStringUUID()))
            return false;
        p.teleportTo(lv, in[0] + 0.5, in[1], in[2] + 0.5, Set.of(), p.getYRot(), 0f, false);
        return true;
    }

    private boolean leave(ServerPlayer p, ServerLevel lv, int[] up) {
        if (up == null)
            return false;
        p.teleportTo(lv, up[0] + 0.5, up[1], up[2] + 0.5, Set.of(), p.getYRot(), 0f, false);
        return true;
    }

    /** 持ち主本人の裏パスポートを、どちらかの手に持っているか。 */
    public boolean hasPassport(ServerPlayer p) {
        String me = p.getStringUUID();
        return me.equals(ModItems.passportOwner(p.getMainHandItem())) || me.equals(ModItems.passportOwner(p.getOffhandItem()));
    }

    // ================================================================ 商店

    /** 地下の商人を右クリックした。staffKey は "blk:<場所>:shop"(競馬場・エサ)か "blk:<場所>:saleshop"(セール・特殊アイテム)。 */
    public void interactShop(ServerPlayer p, KeibaNpcEntity npc, String staffKey) {
        BlackMarket b = bm();
        if (b == null || !SpecialItems.enabled() || !b.everHad(p.getStringUUID())) {
            say(p, "§8……");
            return;
        }
        String mode = staffKey.endsWith(":saleshop") ? "sale" : "course";
        Shop s = new Shop();
        s.mode = mode;
        s.dim = p.level().dimension().identifier().toString();
        s.x = npc.getX();
        s.y = npc.getY();
        s.z = npc.getZ();
        s.until = System.currentTimeMillis() + 15 * 60_000L;
        shops.put(p.getUUID(), s);
        ks.ui().open(p, "blackshop", mode);
    }

    private Shop shopOf(ServerPlayer p) {
        Shop s = shops.get(p.getUUID());
        if (s == null)
            return null;
        if (System.currentTimeMillis() > s.until || !s.dim.equals(p.level().dimension().identifier().toString())
                || p.distanceToSqr(s.x, s.y, s.z) > 12 * 12) {
            shops.remove(p.getUUID());
            return null;
        }
        return s;
    }

    // ================================================================ 画面と操作

    /** 闇市の画面。arg が "course"/"sale" のときは商店の品揃え(買える)を足す。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> screen(ServerPlayer p, String arg) {
        com.keiba.web.TradeApi api = ks.tradeApi();
        BlackMarket b = bm();
        if (api == null || b == null)
            return Json.map("error", "闇市は使えません");
        if (!b.everHad(p.getStringUUID()))
            return Json.map("error", "……");
        Object o = api.my("GET", new String[] { "black" }, new HashMap<>(), "", p.getStringUUID(), p.getGameProfile().name(), now());
        Map<String, Object> vm = o instanceof Map ? new LinkedHashMap<>((Map<String, Object>) o) : new LinkedHashMap<>();
        Shop s = ("course".equals(arg) || "sale".equals(arg)) ? shopOf(p) : null;
        String mode = s != null && s.mode.equals(arg) ? arg : "";
        vm.put("mode", mode);
        if (!mode.isEmpty())
            vm.put("shop", b.catalogFor(p.getStringUUID(), mode));
        // 手に持てる実物の数(持ち物から取り出した分)
        vm.put("hasPassport", hasPassportAnywhere(p));
        return vm;
    }

    private boolean hasPassportAnywhere(ServerPlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++)
            if (p.getStringUUID().equals(ModItems.passportOwner(inv.getItem(i))))
                return true;
        return false;
    }

    /** 画面の操作。戻りは {通知, 成功なら "1"}。 */
    public String[] action(ServerPlayer p, String action, Map<String, Object> a) {
        BlackMarket b = bm();
        if (b == null)
            return new String[] { "闇市は使えません", "0" };
        String u = p.getStringUUID();
        long now = now();
        com.keiba.core.Ranch.Res r;
        synchronized (ks.ranchLock()) {
            switch (action) {
                case "black.buy": {
                    Shop s = shopOf(p);
                    if (s == null)
                        return new String[] { "お店の人から離れました。もう一度、話しかけてください", "0" };
                    r = b.buy(u, Json.str(a, "item", ""), Math.max(1, Json.i(a, "n", 1)), s.mode, now);
                    break;
                }
                case "black.use":
                    if (!SpecialItems.useViaUi())
                        return new String[] { SpecialItems.UI_OFF, "0" };
                    r = b.use(u, Json.str(a, "horse", ""), Json.str(a, "item", ""), now, true);
                    break;
                case "black.sab":   // 妨害は、実物を手に持って相手の馬を直接右クリックする(画面からは使えない)
                    return new String[] { SpecialItems.SAB_DIRECT, "0" };
                case "black.rank":
                    r = b.rankUp(u, now);
                    break;
                case "black.out": { // 持ち物 → 実物(手に持って、馬を右クリックして使える)
                    String id = Json.str(a, "item", "");
                    SpecialItems.Item it = SpecialItems.get(id);
                    if (it == null || it.kind == SpecialItems.Kind.PASSPORT)
                        return new String[] { "取り出せません", "0" };
                    int n = Math.max(1, Math.min(64, Json.i(a, "n", 1))), got = 0;
                    for (int i = 0; i < n; i++)
                        if (b.takeOut(u, id).ok)
                            got++;
                    if (got == 0)
                        return new String[] { "持っていません", "0" };
                    give(p, ModItems.makeSpecial(it, got));
                    return new String[] { it.name + "を" + got + "個、取り出しました(手に持って、馬を右クリックで使えます)", "1" };
                }
                case "black.in": { // 手に持った実物 → 持ち物へ(しまう)
                    ItemStack st = p.getMainHandItem();
                    String id = ModItems.blackId(st);
                    SpecialItems.Item it = id.isEmpty() ? null : SpecialItems.get(id);
                    if (it == null || it.kind == SpecialItems.Kind.PASSPORT)
                        return new String[] { "しまいたいアイテムを、メインの手に持ってください", "0" };
                    int n = st.getCount();
                    b.give(u, id, n);
                    st.shrink(n);
                    return new String[] { it.name + "を" + n + "個、持ち物にしまいました", "1" };
                }
                case "black.reissue": {
                    r = b.reissue(u, now);
                    if (r.ok)
                        give(p, ModItems.makePassport(u, p.getGameProfile().name()));
                    break;
                }
                default:
                    return new String[] { "そんな操作はありません", "0" };
            }
        }
        return new String[] { r.message, r.ok ? "1" : "0" };
    }

    /** 馬カードから、持ち物のアイテムを自分の馬に与える。戻りは {通知, 成功なら "1"}。 */
    public String[] giveFromBag(ServerPlayer p, String horseId, String itemId) {
        BlackMarket b = bm();
        if (b == null || !b.everHad(p.getStringUUID()))
            return new String[] { "闇市は使えません", "0" };
        com.keiba.core.Ranch.Res r;
        synchronized (ks.ranchLock()) {
            r = b.use(p.getStringUUID(), horseId, itemId, now(), true);
        }
        return new String[] { r.message, r.ok ? "1" : "0" };
    }

    /** 実物のアイテムを、馬を右クリックして使った(RaceHorseEntity から)。 */
    public void useOnHorse(ServerPlayer p, String horseId, ItemStack held) {
        BlackMarket b = bm();
        String id = ModItems.blackId(held);
        SpecialItems.Item it = id.isEmpty() ? null : SpecialItems.get(id);
        if (b == null || it == null || it.kind == SpecialItems.Kind.PASSPORT || horseId == null || horseId.isEmpty()) {
            return;
        }
        com.keiba.core.Ranch.Res r;
        synchronized (ks.ranchLock()) {
            r = it.kind == SpecialItems.Kind.SABOTAGE ? b.sabotage(p.getStringUUID(), horseId, id, now(), false)
                    : b.use(p.getStringUUID(), horseId, id, now(), false);
        }
        if (r.ok)
            held.shrink(1);
        say(p, (r.ok ? "§d" : "§c") + r.message);
    }

    private int pendTick;

    /** 管理者が付与した裏パスポートを、その人がオンラインのときに渡す。 */
    public boolean deliverPending(ServerPlayer p) {
        BlackMarket b = bm();
        if (b == null || !b.hasPending(p.getStringUUID()))
            return false;
        synchronized (ks.ranchLock()) {
            if (!b.takePending(p.getStringUUID()))
                return false;
        }
        give(p, ModItems.makePassport(p.getStringUUID(), p.getGameProfile().name()));
        say(p, "§d裏パスポートが持ち物に入りました。");
        return true;
    }

    /** 管理者タブレットから: 裏パスポートを付与(補填)する。戻りは {通知, 成功なら "1"}。 */
    public String[] adminGrant(ServerPlayer admin, ServerPlayer target, int rank) {
        BlackMarket b = bm();
        if (b == null)
            return new String[] { "闇市は使えません(取引機能が無効です)", "0" };
        com.keiba.core.Ranch.Res r;
        synchronized (ks.ranchLock()) {
            r = b.adminGrant(target.getStringUUID(), rank, now(), admin.getStringUUID());
        }
        if (!r.ok)
            return new String[] { r.message, "0" };
        deliverPending(target);
        return new String[] { target.getGameProfile().name() + " に: " + r.message, "1" };
    }

    /** 毎秒: 商店から離れた人の掃除。 */
    public void tick() {
        if (++pendTick >= 5) { // 5秒ごとに、付与待ちのパスポートがある人へ渡す
            pendTick = 0;
            for (ServerPlayer p : ks.server().getPlayerList().getPlayers())
                deliverPending(p);
        }
        if (shops.isEmpty())
            return;
        for (UUID id : new ArrayList<>(shops.keySet())) {
            ServerPlayer p = ks.server().getPlayerList().getPlayer(id);
            if (p == null || shopOf(p) == null)
                shops.remove(id);
        }
    }
}
