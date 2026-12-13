package com.keiba.mc.cmd;

import com.keiba.core.*;
import com.keiba.mc.server.KeibaServer;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * 競馬協会「バベルの塔」のコマンド。
 * 一般: /keiba babel(エレベーターの画面) /keiba babel status
 * 管理(op2): /keiba babel place|build|remove|floor <階>|release <部屋番号>|resetroom <部屋番号>|chips <プレイヤー> <枚数>
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class BabelCommands {
    private BabelCommands() {
    }

    /** /keiba の下に足す。 */
    public static List<ArgumentBuilder<CommandSourceStack, ?>> nodes() {
        List<ArgumentBuilder<CommandSourceStack, ?>> l = new ArrayList<>();
        l.add(Commands.literal("babel").executes(BabelCommands::open)
                .then(Commands.literal("status").executes(BabelCommands::status))
                .then(Commands.literal("place")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(BabelCommands::place))
                .then(Commands.literal("build")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(BabelCommands::build))
                .then(Commands.literal("remove")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(BabelCommands::remove))
                .then(Commands.literal("floor")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("floor", IntegerArgument.integer(1, BabelPlan.FLOORS)).executes(BabelCommands::floor)))
                .then(Commands.literal("release")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("room", IntegerArgument.integer(100, 3000)).executes(BabelCommands::release)))
                .then(Commands.literal("resetroom")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("room", IntegerArgument.integer(100, 3000)).executes(BabelCommands::resetRoom)))
                .then(Commands.literal("chips")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("player", StringArgument.word())
                                .then(Commands.argument("count", IntegerArgument.integer(-100000000, 100000000)).executes(BabelCommands::chips)))));
        return l;
    }

    private static void say(CommandContext<CommandSourceStack> c, String s) {
        c.getSource().sendSuccess(() -> Component.literal(s), false);
    }

    private static void fail(CommandContext<CommandSourceStack> c, String s) {
        c.getSource().sendFailure(Component.literal(s));
    }

    private static KeibaServer need(CommandContext<CommandSourceStack> c) {
        KeibaServer k = KeibaServer.get();
        if (k == null) {
            fail(c, "競馬MODはまだ起動していません");
            return null;
        }
        if (k.trade() == null) {
            fail(c, "取引機能が無効です(コンフィグ trade.enabled)");
            return null;
        }
        return k;
    }

    private static int open(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            if (k.babel() == null || !k.babel().active()) {
                fail(c, "バベルの塔は、まだ建っていません");
                return 0;
            }
            k.ui().open(p, "babel", "lift");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        synchronized (k.ranchLock()) {
            for (String s : (k.babel() == null ? new ArrayList<String>() : k.babel().statusLines()))
                say(c, "§6[バベル] §f" + s);
            try {
                ServerPlayer p = c.getSource().getPlayerOrException();
                java.util.Map<String, Object> st = k.trade().babel.status(p.getStringUUID());
                say(c, "§6[バベル] §fあなた: チップ " + Json.l(st, "chips", 0) + "枚 / 権利書 " + (Json.b(st, "right", false) ? "あり" : "なし") + " / パスポート "
                        + (Json.b(st, "passport", false) ? "あり" : "なし"));
            } catch (Exception ignored) {
            }
        }
        return 1;
    }

    private static int place(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            if (k.babelBuilder() != null && k.babelBuilder().busy()) {
                fail(c, "いま塔の工事中です");
                return 0;
            }
            int x = (int) Math.floor(p.getX()), z = (int) Math.floor(p.getZ()), y = (int) Math.floor(p.getY()) - 1;
            Babel.Res r;
            synchronized (k.ranchLock()) {
                r = k.trade().babel.place(p.level().dimension().identifier().toString(), x, y, z);
            }
            if (!r.ok) {
                fail(c, r.msg);
                return 0;
            }
            say(c, "§6[バベル] §f" + r.msg + "(中心 " + x + "," + y + "," + z + "。敷地は±" + BabelPlan.PAD + "ブロック・高さ約190ブロックです)");
            say(c, "§7問題なければ /keiba babel build で建てます。工事は数分かかり、敷地内のブロックは置き換わります。");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int build(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Babel.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().babel.requestBuild();
        }
        if (!r.ok) {
            fail(c, r.msg);
            return 0;
        }
        say(c, "§6[バベル] §f" + r.msg);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Babel.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().babel.remove();
        }
        com.keiba.mc.world.Protection.invalidate();
        if (k.babel() != null)
            k.babel().invalidate();
        say(c, "§6[バベル] §f" + r.msg + "(建物はワールドに残ります)");
        return 1;
    }

    private static int floor(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            if (k.babel() == null || !k.babel().active()) {
                fail(c, "バベルの塔は、まだ建っていません");
                return 0;
            }
            String[] r = k.babel().teleport(p, "floor:" + IntegerArgument.getInteger(c, "floor"));
            if (r[1].equals("1"))
                say(c, "§6[バベル] §f" + r[0]);
            else
                fail(c, r[0]);
            return r[1].equals("1") ? 1 : 0;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int release(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Babel.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().babel.adminRelease(IntegerArgument.getInteger(c, "room"), k.now());
        }
        if (r.ok)
            say(c, "§6[バベル] §f" + r.msg);
        else
            fail(c, r.msg);
        return r.ok ? 1 : 0;
    }

    private static int resetRoom(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Babel.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().babel.adminResetRoom(IntegerArgument.getInteger(c, "room"));
        }
        if (r.ok)
            say(c, "§6[バベル] §f" + r.msg);
        else
            fail(c, r.msg);
        return r.ok ? 1 : 0;
    }

    private static int chips(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        String name = StringArgument.getString(c, "player");
        String uuid = k.trade().uuidByName(name);
        if (uuid == null || uuid.isEmpty()) {
            fail(c, "そのプレイヤーが見つかりません: " + name);
            return 0;
        }
        long total;
        synchronized (k.ranchLock()) {
            total = k.trade().babel.adminChips(uuid, IntegerArgument.getInteger(c, "count"));
        }
        say(c, "§6[バベル] §f" + name + " のチップ: " + total + "枚");
        return 1;
    }
}
