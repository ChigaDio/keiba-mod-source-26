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
                        .then(Commands.argument("floor", IntegerArgument.integer(1, BabelPlan.FLOORS)).suggests(Sug.of("1", "2", "3", "4", "5", "6", "7", "13", "21")).executes(BabelCommands::floor)))
                .then(Commands.literal("release")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("room", IntegerArgument.integer(100, 3000)).suggests(Sug.ROOMS).executes(BabelCommands::release)))
                .then(Commands.literal("resetroom")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("room", IntegerArgument.integer(100, 3000)).suggests(Sug.ROOMS).executes(BabelCommands::resetRoom)))
                .then(Commands.literal("kpi")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(BabelCommands::kpi))
                .then(Commands.literal("slots")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(BabelCommands::slots))
                .then(Commands.literal("slot")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("floor", IntegerArgument.integer(2, 3)).suggests(Sug.of("2", "3"))
                                .then(Commands.argument("id", IntegerArgument.integer(1, 24)).suggests(Sug.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24"))
                                        .then(Commands.argument("setting", IntegerArgument.integer(1, 6)).suggests(Sug.of("1", "2", "3", "4", "5", "6")).executes(BabelCommands::slotSet)))))
                .then(Commands.literal("slotall")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("floor", IntegerArgument.integer(0, 3)).suggests(Sug.of("0", "2", "3"))
                                .then(Commands.argument("setting", IntegerArgument.integer(1, 6)).suggests(Sug.of("1", "2", "3", "4", "5", "6")).executes(BabelCommands::slotAll))))
                .then(Commands.literal("chips")
                        .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.argument("player", StringArgument.word()).suggests(Sug.PLAYERS)
                                .then(Commands.argument("count", IntegerArgument.integer(-100000000, 100000000)).suggests(Sug.of("1000", "10000", "-1000")).executes(BabelCommands::chips)))));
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

    private static String yen(long v) { return String.format(java.util.Locale.ROOT, "%,d", v); }

    private static int kpi(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        java.util.Map<String, Object> m;
        synchronized (k.ranchLock()) {
            m = k.trade().babel.casinoKpi(System.currentTimeMillis());
        }
        say(c, "§6[バベル] §fカジノKPI(差枚=お客さん側。マイナスは店の勝ち。枚はチップ)");
        for (String key : new String[]{"normal", "smart"}) {
            java.util.Map<String, Object> s = com.keiba.core.Json.obj(com.keiba.core.Json.obj(m, "slot"), key);
            say(c, "§7" + (key.equals("normal") ? "スロット(2階)" : "スマスロ(3階)") + ": " + com.keiba.core.Json.l(s, "machines", 0) + "台 総回転 " + yen(com.keiba.core.Json.l(s, "games", 0)) + "G 賭け " + yen(com.keiba.core.Json.l(s, "bet", 0))
                    + " 払い戻し " + yen(com.keiba.core.Json.l(s, "out", 0)) + " 差枚 " + yen(com.keiba.core.Json.l(s, "diff", 0)) + " 還元 " + Math.round(com.keiba.core.Json.d(s, "rtp", 0) * 1000) / 10.0 + "% 当り "
                    + com.keiba.core.Json.l(s, "bonuses", 0) + "回 本日 " + yen(com.keiba.core.Json.l(s, "today", 0)) + "G " + yen(com.keiba.core.Json.l(s, "todayDiff", 0)) + "枚");
        }
        for (String key : new String[]{"bj", "rl"}) {
            java.util.Map<String, Object> s = com.keiba.core.Json.obj(m, key);
            say(c, "§7" + (key.equals("bj") ? "ブラックジャック" : "ルーレット") + ": " + yen(com.keiba.core.Json.l(s, "n", 0)) + "回 賭け " + yen(com.keiba.core.Json.l(s, "bet", 0)) + " 払い戻し " + yen(com.keiba.core.Json.l(s, "out", 0))
                    + " 差枚 " + yen(com.keiba.core.Json.l(s, "diff", 0)) + " 還元 " + Math.round(com.keiba.core.Json.d(s, "rtp", 0) * 1000) / 10.0 + "% 最大 " + yen(com.keiba.core.Json.l(s, "max", 0)) + " 勝ち " + com.keiba.core.Json.l(s, "win", 0) + "回");
        }
        return 1;
    }

    private static int slots(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        java.util.List<Object> l;
        synchronized (k.ranchLock()) {
            l = k.trade().babel.slotsView();
        }
        say(c, "§6[バベル] §fスロットの台(階:番号=設定 / 遊んだ数 / 還元率)。設定は /keiba babel slot <階> <番号> <1〜6>");
        StringBuilder sb = new StringBuilder();
        for (Object o : l) {
            java.util.Map<String, Object> m = com.keiba.core.Json.obj0(o);
            sb.append(com.keiba.core.Json.str(m, "key", "")).append("=").append(com.keiba.core.Json.l(m, "setting", 0)).append("(").append(com.keiba.core.Json.l(m, "games", 0)).append("G ")
                    .append(Math.round(com.keiba.core.Json.d(m, "rtp", 0) * 100)).append("%)");
            if (!com.keiba.core.Json.str(m, "occupant", "").isEmpty()) sb.append("[").append(com.keiba.core.Json.str(m, "occupant", "")).append("]");
            sb.append("  ");
            if (sb.length() > 180) { say(c, "§7" + sb); sb.setLength(0); }
        }
        if (sb.length() > 0)
            say(c, "§7" + sb);
        return 1;
    }

    private static int slotSet(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        com.keiba.core.Babel.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().babel.setSlotSetting(IntegerArgument.getInteger(c, "floor") + ":" + IntegerArgument.getInteger(c, "id"), IntegerArgument.getInteger(c, "setting"));
        }
        if (r.ok) say(c, "§6[バベル] §f" + r.msg); else fail(c, r.msg);
        return r.ok ? 1 : 0;
    }

    private static int slotAll(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        com.keiba.core.Babel.Res r;
        synchronized (k.ranchLock()) {
            r = k.trade().babel.setSlotSettingAll(IntegerArgument.getInteger(c, "floor"), IntegerArgument.getInteger(c, "setting"));
        }
        if (r.ok) say(c, "§6[バベル] §f" + r.msg); else fail(c, r.msg);
        return r.ok ? 1 : 0;
    }
}
