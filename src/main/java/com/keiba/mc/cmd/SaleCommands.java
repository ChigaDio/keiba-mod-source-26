package com.keiba.mc.cmd;

import com.keiba.core.*;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.commands.suggestions.SuggestionProviders;

import java.util.ArrayList;
import java.util.List;

/**
 * セール・売買・コンピューター馬主のコマンド。
 * 一般: /keiba sale(セールの画面) /keiba market(売買サイト)
 * 管理(op2): /keiba sale list|place|build|unplace|open|cancel|tp /keiba cpu
 * list|run(全員の判断を今すぐ)
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class SaleCommands {
    private SaleCommands() {
    }

    private static final SuggestionProvider<CommandSourceStack> VENUES = SuggestionProviders
            .serverOnly((server, c, b) -> {
                KeibaServer k = KeibaServer.get();
                if (k != null && k.trade() != null)
                    for (SaleVenue v : k.trade().sales.venues())
                        b.suggest(v.id);
                return b.buildFuture();
            });
    private static final SuggestionProvider<CommandSourceStack> FARMS = SuggestionProviders
            .serverOnly((server, c, b) -> {
                KeibaServer k = KeibaServer.get();
                if (k != null && k.trade() != null)
                    for (CpuOwner o : k.trade().farms.list())
                        b.suggest(o.id);
                return b.buildFuture();
            });
    private static final SuggestionProvider<CommandSourceStack> EVENTS = SuggestionProviders
            .serverOnly((server, c, b) -> {
                KeibaServer k = KeibaServer.get();
                if (k != null && k.trade() != null)
                    for (Sales.Event e : k.trade().sales.activeEvents())
                        b.suggest(e.id);
                return b.buildFuture();
            });

    /** /keiba sale ... と /keiba market と /keiba cpu ... をまとめて返す(/keiba の下に足す)。 */
    public static List<ArgumentBuilder<CommandSourceStack, ?>> nodes() {
        List<ArgumentBuilder<CommandSourceStack, ?>> l = new ArrayList<>();
        l.add(Commands.literal("sale").executes(c -> ui(c, "sales"))
                .then(Commands.literal("list")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(SaleCommands::list))
                .then(Commands.literal("place")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("venue", StringArgument.word()).suggests(VENUES)
                                .executes(c -> place(c, false))))
                .then(Commands.literal("build")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("venue", StringArgument.word()).suggests(VENUES)
                                .executes(c -> place(c, true))))
                .then(Commands.literal("unplace")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("venue", StringArgument.word()).suggests(VENUES)
                                .executes(SaleCommands::unplace)))
                .then(Commands.literal("open")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("venue", StringArgument.word()).suggests(VENUES)
                                .executes(c -> open(c, 10))
                                .then(Commands.argument("minutes", IntegerArgument.integer(0, 1440)).suggests(Sug.of("5", "10", "30", "60"))
                                        .executes(c -> open(c, IntegerArgument.getInteger(c, "minutes"))))))
                .then(Commands.literal("cancel")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("event", StringArgument.word()).suggests(EVENTS)
                                .executes(SaleCommands::cancel)))
                .then(Commands.literal("tp")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("venue", StringArgument.word()).suggests(VENUES)
                                .executes(SaleCommands::tp))));
        l.add(Commands.literal("market").executes(c -> ui(c, "market")));
        l.add(Commands.literal("farm").executes(c -> ui(c, "pfarms"))
                .then(Commands.literal("list")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(SaleCommands::farmList))
                .then(Commands.literal("add")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("name", StringArgument.word()).executes(c -> farmAdd(c, ""))
                                .then(Commands.argument("crown", StringArgument.word())
                                        .executes(c -> farmAdd(c, StringArgument.getString(c, "crown"))))))
                .then(Commands.literal("place")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .executes(c -> farmPlace(c, false))))
                .then(Commands.literal("build")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .executes(c -> farmPlace(c, true))))
                .then(Commands.literal("unplace")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .executes(SaleCommands::farmUnplace)))
                .then(Commands.literal("delete")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .executes(SaleCommands::farmDelete)))
                .then(Commands.literal("tp")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .executes(SaleCommands::farmTp)))
                .then(Commands.literal("run")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .executes(SaleCommands::farmRun)))
                .then(Commands.literal("friend")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("farm", StringArgument.word()).suggests(FARMS)
                                .then(Commands.argument("player", StringArgument.word()).suggests(Sug.PLAYERS)
                                        .then(Commands.argument("points", IntegerArgument.integer(-100000, 100000)).suggests(Sug.of("10", "50", "100"))
                                                .executes(SaleCommands::farmFriend))))));
        l.add(Commands.literal("exchange").executes(SaleCommands::exchangeRates)
                .then(Commands.literal("rates").executes(SaleCommands::exchangeRates))
                .then(Commands.literal("list")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(SaleCommands::exchangeList))
                .then(Commands.literal("place")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(c -> exchangePlace(c, "換金所")))
                .then(Commands.literal("remove")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("id", StringArgument.word()).suggests(Sug.SHOPS)
                                .executes(SaleCommands::exchangeRemove))));
        l.add(Commands.literal("cpu")
                .requires(net.minecraft.commands.Commands
                        .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                .then(Commands.literal("list").executes(SaleCommands::cpuList))
                .then(Commands.literal("run").executes(SaleCommands::cpuRun)));
        l.addAll(BabelCommands.nodes());
        l.addAll(JobCommands.nodes());
        return l;
    }

    private static void say(CommandContext<CommandSourceStack> c, String s) {
        c.getSource().sendSuccess(() -> Component.literal(s), false);
    }

    private static KeibaServer need(CommandContext<CommandSourceStack> c) {
        KeibaServer k = KeibaServer.get();
        if (k == null)
            c.getSource().sendFailure(Component.literal("競馬MODはまだ起動していません"));
        else if (k.trade() == null) {
            c.getSource().sendFailure(Component.literal("取引機能が無効です(コンフィグ trade.enabled)"));
            return null;
        }
        return k;
    }

    // ---- 換金所
    private static int exchangeRates(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        String uuid = null;
        try {
            uuid = c.getSource().getPlayerOrException().getStringUUID();
        } catch (Exception ignored) {
        }
        java.util.Map<String, Object> v;
        synchronized (k.ranchLock()) {
            v = k.trade().exchange.view(uuid, k.now());
        }
        StringBuilder sb = new StringBuilder("§6[換金所] §f今日のレート: ");
        for (Object o : (List<?>) v.get("rates")) {
            java.util.Map<?, ?> r = (java.util.Map<?, ?>) o;
            sb.append(r.get("label")).append(' ').append(r.get("yours")).append("G  ");
        }
        say(c, sb.toString().trim() + "§7(手数料" + v.get("feePct") + "%)。換金は、換金所の両替商に話しかけてください");
        return 1;
    }

    private static int exchangeList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        for (Exchange.Shop s : k.trade().exchange.shops())
            say(c, s.id + " : " + s.name + " "
                    + (s.placed
                            ? s.dim + " " + s.x + "," + s.y + "," + s.z
                                    + (s.built ? "(建築済み)" : s.buildRequested ? "(建築待ち)" : "(場所のみ)")
                            : "未設置"));
        return 1;
    }

    private static int exchangePlace(CommandContext<CommandSourceStack> c, String name) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            if (k.exchangeBuilder() != null && k.exchangeBuilder().busy()) {
                c.getSource().sendFailure(Component.literal("別の換金所を工事中です"));
                return 0;
            }
            Direction d = p.getDirection();
            int rot;
            switch (d) {
                case WEST:
                    rot = 1;
                    break;
                case NORTH:
                    rot = 2;
                    break;
                case EAST:
                    rot = 3;
                    break;
                default:
                    rot = 0;
            }
            Exchange.Shop s = new Exchange.Shop();
            s.name = name;
            s.dim = p.level().dimension().identifier().toString();
            s.x = (int) Math.floor(p.getX()) + d.getStepX() * 4;
            s.z = (int) Math.floor(p.getZ()) + d.getStepZ() * 4;
            s.y = (int) Math.floor(p.getY());
            s.rot = rot;
            s.placed = true;
            s.buildRequested = true;
            synchronized (k.ranchLock()) {
                k.trade().exchange.saveShop(s);
            }
            c.getSource().sendSuccess(
                    () -> Component.literal("§6[換金所] §f" + s.id + " を登録し、建築を始めます(幅約17・奥行き約18ブロック。足もとは整地されます)"), true);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int exchangeRemove(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        synchronized (k.ranchLock()) {
            k.trade().exchange.deleteShop(StringArgument.getString(c, "id"));
        }
        com.keiba.mc.world.Protection.invalidate();
        say(c, "換金所の登録を消しました(建物はワールドに残ります)");
        return 1;
    }

    private static int ui(CommandContext<CommandSourceStack> c, String screen) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            k.ui().open(c.getSource().getPlayerOrException(), screen, "");
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        long now = k.now();
        for (SaleVenue v : k.trade().sales.venues()) {
            Sales.Event e = k.trade().sales.activeAt(v.id);
            String where = v.placed() ? v.dim + " " + v.x + "," + v.y + "," + v.z + (v.built ? "(建築済み)" : "(未建築)")
                    : "未設置";
            String st = e == null ? "次回 " + (v.nextStart(now) > 0
                    ? new java.text.SimpleDateFormat("M/d H:mm").format(new java.util.Date(v.nextStart(now)))
                    : "未定") : e.state.name() + " " + e.lots.size() + "頭 (" + e.id + ")";
            c.getSource().sendSuccess(
                    () -> Component.literal("§6" + v.id + " §f" + v.name + " §7" + where + " / " + st), false);
        }
        return 1;
    }

    private static int place(CommandContext<CommandSourceStack> c, boolean build) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            SaleVenue v = k.trade().sales.venue(StringArgument.getString(c, "venue"));
            if (v == null) {
                c.getSource().sendFailure(Component.literal("その会場はありません"));
                return 0;
            }
            if (k.hallBuilder().busy()) {
                c.getSource().sendFailure(Component.literal("別の会場を工事中です"));
                return 0;
            }
            Direction d = p.getDirection();
            int rot;
            switch (d) {
                case WEST:
                    rot = 1;
                    break;
                case NORTH:
                    rot = 2;
                    break;
                case EAST:
                    rot = 3;
                    break;
                default:
                    rot = 0;
            }
            // 向いている方向へ会場が伸びる。入口の前庭(7ブロック)ぶん先を原点にする
            v.dim = p.level().dimension().identifier().toString();
            v.x = (int) Math.floor(p.getX()) + d.getStepX() * 9;
            v.z = (int) Math.floor(p.getZ()) + d.getStepZ() * 9;
            v.y = (int) Math.floor(p.getY());
            v.facing = rot;
            v.built = false;
            k.trade().sales.saveVenue(v);
            if (!build) {
                c.getSource().sendSuccess(
                        () -> Component.literal("§6[セール] §f「" + v.name + "」の場所を決めました。建てるには /keiba sale build " + v.id),
                        false);
                return 1;
            }
            String err = k.hallBuilder().request(v.id);
            if (err != null) {
                c.getSource().sendFailure(Component.literal(err));
                return 0;
            }
            c.getSource().sendSuccess(
                    () -> Component
                            .literal("§6[セール] §f「" + v.name + "」の建築を始めます(奥行き約65・幅約45ブロック。数十秒かかります)。足もとの地面は整地されます。"),
                    true);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int unplace(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        SaleVenue v = k.trade().sales.venue(StringArgument.getString(c, "venue"));
        if (v == null) {
            c.getSource().sendFailure(Component.literal("その会場はありません"));
            return 0;
        }
        v.dim = "";
        v.built = false;
        k.trade().sales.saveVenue(v);
        com.keiba.mc.world.Protection.invalidate();
        c.getSource().sendSuccess(() -> Component.literal("§6[セール] §f場所の設定を外しました(建物は残ります。Webのセールはそのまま動きます)"), true);
        return 1;
    }

    private static int open(CommandContext<CommandSourceStack> c, int minutes) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Ranch.Res r = k.trade().sales.openNow(StringArgument.getString(c, "venue"), minutes, k.now());
        if (!r.ok) {
            c.getSource().sendFailure(Component.literal(r.message));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal("§6[セール] §f" + r.message), true);
        return 1;
    }

    private static int cancel(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Ranch.Res r = k.trade().sales.cancelEvent(StringArgument.getString(c, "event"), k.now());
        if (!r.ok) {
            c.getSource().sendFailure(Component.literal(r.message));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal("§6[セール] §f" + r.message), true);
        return 1;
    }

    private static int tp(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            SaleVenue v = k.trade().sales.venue(StringArgument.getString(c, "venue"));
            if (v == null || !v.built) {
                c.getSource().sendFailure(Component.literal("その会場はまだ建っていません"));
                return 0;
            }
            int[] w = SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, "door");
            net.minecraft.server.level.ServerLevel lv = k.server()
                    .getLevel(net.minecraft.resources.ResourceKey.create(
                            net.minecraft.core.registries.Registries.DIMENSION,
                            net.minecraft.resources.Identifier.parse(v.dim)));
            if (lv == null) {
                c.getSource().sendFailure(Component.literal("ディメンションがありません"));
                return 0;
            }
            p.teleportTo(lv, w[0] + 0.5, w[1], w[2] + 0.5, java.util.Set.of(), (float) Math
                    .toDegrees(Math.atan2(-SaleHallPlan.forward(v.facing)[0], SaleHallPlan.forward(v.facing)[1])), 0f,
                    false);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int cpuList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        for (CpuOwner o : k.trade().cpus.list()) {
            java.util.Map<String, Object> n = k.trade().cpus.counts(o, k.now());
            c.getSource()
                    .sendSuccess(() -> Component.literal("§6" + o.id + " §f" + o.name + " §7(" + o.crown + ") 幼駒"
                            + n.get("FOAL") + " 競走馬" + n.get("RACER") + " 牡馬" + n.get("STALLION") + " 繁殖牝馬"
                            + n.get("MARE") + " / " + k.economy().balance(o.uuid()) + "G"), false);
        }
        return 1;
    }

    private static int cpuRun(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        synchronized (k.ranchLock()) {
            k.trade().cpus.runSlotNow(k.now());
        }
        c.getSource().sendSuccess(() -> Component.literal("§6[CPU馬主] §f全員の成長・引退の判断を実行しました"), true);
        return 1;
    }

    // ------------------------------------------------------------------ 生産牧場

    private static CpuOwner farmArg(CommandContext<CommandSourceStack> c, KeibaServer k) {
        CpuOwner o = k.trade().farms.get(StringArgument.getString(c, "farm"));
        if (o == null)
            c.getSource().sendFailure(Component.literal("その牧場はありません(/keiba farm list)"));
        return o;
    }

    private static int farmList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        long now = k.now();
        for (CpuOwner o : k.trade().farms.list()) {
            java.util.Map<String, Object> n = k.trade().cpus.counts(o, now);
            String where = o.farm.placed
                    ? o.farm.dim + " " + o.farm.x + "," + o.farm.y + "," + o.farm.z
                            + (o.farm.built ? "(建築済み)" : o.farm.buildRequested ? "(建築待ち)" : "(場所のみ)")
                    : "未設置";
            c.getSource()
                    .sendSuccess(() -> Component.literal("§6" + o.id + " §f" + o.ranchName + " §7牧場主 " + o.name
                            + " / 幼駒" + n.get("FOAL") + " 競走馬" + n.get("RACER") + " 牡馬" + n.get("STALLION") + " 繁殖牝馬"
                            + n.get("MARE") + " / " + k.economy().balance(o.uuid()) + "G / " + where), false);
        }
        if (k.trade().farms.list().isEmpty())
            c.getSource().sendSuccess(() -> Component.literal("§6[生産牧場] §fまだありません。/keiba farm add <名前> で作れます"), false);
        return 1;
    }

    private static int farmAdd(CommandContext<CommandSourceStack> c, String crown) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        String name = StringArgument.getString(c, "name");
        java.util.Map<String, Object> m = Json.map("name", name, "crown",
                crown.isEmpty() ? name.substring(0, Math.min(3, name.length())) : crown, "enabled", true,
                "eye", 60, "judge", 60, "breed", 60, "trade", 60, "wealth", 60, "ranchLevel", 3, "attachment", 40,
                "seller", 70, "activity", 60, "risk", 50, "farm", new FarmProfile().toMap());
        CpuOwner o;
        synchronized (k.ranchLock()) {
            o = k.trade().cpus.save(CpuOwner.fromMap(m), true, k.now());
        }
        c.getSource().sendSuccess(() -> Component.literal("§6[生産牧場] §f「" + o.ranchName + "」(" + o.id
                + ")を作りました。建てるには /keiba farm build " + o.id + "。細かい設定はWeb管理画面の「生産牧場」で"), true);
        return 1;
    }

    private static int farmPlace(CommandContext<CommandSourceStack> c, boolean build) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            CpuOwner o = farmArg(c, k);
            if (o == null)
                return 0;
            if (build && k.farmBuilder() != null && k.farmBuilder().busy()) {
                c.getSource().sendFailure(Component.literal("別の牧場を工事中です"));
                return 0;
            }
            Direction d = p.getDirection();
            int rot;
            switch (d) {
                case WEST:
                    rot = 1;
                    break;
                case NORTH:
                    rot = 2;
                    break;
                case EAST:
                    rot = 3;
                    break;
                default:
                    rot = 0;
            }
            int x = (int) Math.floor(p.getX()) + d.getStepX() * 6, z = (int) Math.floor(p.getZ()) + d.getStepZ() * 6,
                    y = (int) Math.floor(p.getY());
            Ranch.Res r;
            synchronized (k.ranchLock()) {
                r = k.trade().farms.placeSite(o.id, p.level().dimension().identifier().toString(), x, y, z, rot, build);
            }
            if (!r.ok) {
                c.getSource().sendFailure(Component.literal(r.message));
                return 0;
            }
            c.getSource()
                    .sendSuccess(
                            () -> Component.literal("§6[生産牧場] §f" + r.message
                                    + (build ? "(幅約37・奥行き約45ブロック。足もとの地面は整地されます)" : " 建てるには /keiba farm build " + o.id)),
                            true);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int farmUnplace(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        CpuOwner o = farmArg(c, k);
        if (o == null)
            return 0;
        if (k.farmStage() != null)
            k.farmStage().clear(o);
        Ranch.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().farms.unplaceSite(o.id);
        }
        com.keiba.mc.world.Protection.invalidate();
        c.getSource().sendSuccess(() -> Component.literal("§6[生産牧場] §f" + r.message), true);
        return 1;
    }

    private static int farmDelete(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        CpuOwner o = farmArg(c, k);
        if (o == null)
            return 0;
        if (k.farmStage() != null)
            k.farmStage().clear(o);
        Ranch.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().farms.delete(o.id, k.now());
        }
        com.keiba.mc.world.Protection.invalidate();
        c.getSource().sendSuccess(() -> Component.literal("§6[生産牧場] §f" + r.message + "(建物は残ります)"), true);
        return 1;
    }

    private static int farmTp(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            CpuOwner o = farmArg(c, k);
            if (o == null)
                return 0;
            if (!o.farm.placed) {
                c.getSource().sendFailure(Component.literal("その牧場はまだ場所が決まっていません"));
                return 0;
            }
            int[] w = FarmPlan.spotWorld(o.farm.x, o.farm.y, o.farm.z, o.farm.rot, "door");
            net.minecraft.server.level.ServerLevel lv = k.server()
                    .getLevel(net.minecraft.resources.ResourceKey.create(
                            net.minecraft.core.registries.Registries.DIMENSION,
                            net.minecraft.resources.Identifier.parse(o.farm.dim)));
            if (lv == null) {
                c.getSource().sendFailure(Component.literal("ディメンションがありません"));
                return 0;
            }
            p.teleportTo(lv, w[0] + 0.5, w[1], w[2] + 0.5, java.util.Set.of(), FarmPlan.yawToBack(o.farm.rot), 0f,
                    false);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int farmRun(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        CpuOwner o = farmArg(c, k);
        if (o == null)
            return 0;
        int gen, bred;
        synchronized (k.ranchLock()) {
            gen = k.trade().farms.generateNow(o.id, k.now());
            bred = k.trade().farms.breedNow(o.id, k.now());
        }
        c.getSource().sendSuccess(() -> Component.literal("§6[生産牧場] §f不足分の生成 " + gen + "頭、種付け " + bred + "頭"), true);
        return 1;
    }

    private static int farmFriend(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        CpuOwner o = farmArg(c, k);
        if (o == null)
            return 0;
        String name = StringArgument.getString(c, "player");
        String uuid = k.trade().uuidByName(name);
        if (uuid == null || uuid.isEmpty()) {
            c.getSource().sendFailure(Component.literal("そのプレイヤーが見つかりません(一度ゲームに入った名前)"));
            return 0;
        }
        synchronized (k.ranchLock()) {
            k.trade().farms.addPoints(uuid, o.id, IntegerArgument.getInteger(c, "points"), k.now());
        }
        c.getSource().sendSuccess(
                () -> Component.literal("§6[生産牧場] §f" + name + "の友好度: " + Math.round(k.trade().farms.points(uuid, o.id))
                        + "(" + ProducerFarms.levelLabel(k.trade().farms.level(uuid, o.id)) + ")"),
                true);
        return 1;
    }
}
