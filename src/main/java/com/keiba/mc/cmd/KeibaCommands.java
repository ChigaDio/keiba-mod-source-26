package com.keiba.mc.cmd;

import com.keiba.core.*;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.server.KeibaServer;
import com.keiba.mc.world.TrackBuilder;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * /keiba ... 一般: starter, ranch, ui, watch, wallet / 管理(op2): venue, race, web,
 * reload
 */
public final class KeibaCommands {
    private KeibaCommands() {
    }

    private static final SuggestionProvider<CommandSourceStack> VENUES = SuggestionProviders
            .serverOnly((server, c, b) -> {
                KeibaServer k = KeibaServer.get();
                if (k != null)
                    for (String id : k.data().venues.keySet())
                        b.suggest(id);
                return b.buildFuture();
            });
    private static final SuggestionProvider<CommandSourceStack> TEMPLATES = SuggestionProviders
            .serverOnly((server, c, b) -> {
                for (String id : VenueTemplates.ids())
                    b.suggest(id);
                return b.buildFuture();
            });
    private static final SuggestionProvider<CommandSourceStack> INSTANCES = SuggestionProviders
            .serverOnly((server, c, b) -> {
                KeibaServer k = KeibaServer.get();
                if (k != null)
                    for (RaceInstance i : k.scheduler().all())
                        b.suggest(i.id);
                return b.buildFuture();
            });

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("keiba");
        for (com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> n : SaleCommands.nodes())
            root.then(n);
        d.register(root
                .then(Commands.literal("starter")
                        .executes(c -> starter(c, "FILLY"))
                        .then(Commands.literal("filly").executes(c -> starter(c, "FILLY")))
                        .then(Commands.literal("colt").executes(c -> starter(c, "COLT"))))
                .then(Commands.literal("tablet").executes(KeibaCommands::tablet))
                // 裏パスポートを売る人のチャットの選択肢([買う][やめる])。観客のそばでしか効かない
                .then(Commands.literal("black")
                        .then(Commands.literal("buy")
                                .then(Commands.argument("venue", StringArgument.word())
                                        .executes(KeibaCommands::blackBuy)))
                        .then(Commands.literal("no").executes(c -> {
                            try {
                                c.getSource().getPlayerOrException().sendSystemMessage(Component.literal("§8……そうか。また来い。"));
                            } catch (Exception e) {
                                /* プレイヤーでなければ何もしない */
                            }
                            return 1;
                        })))
                // 地下競馬のイベント: 手を回す・情報を買う(イベントの人のそばでしか効かない)
                .then(Commands.literal("ugev")
                        .then(Commands.literal("bribe").executes(c -> ugev(c, "bribe")))
                        .then(Commands.literal("tip").executes(c -> ugev(c, "tip")))
                        .then(Commands.literal("host").executes(c -> ugev(c, "host"))))
                .then(Commands.literal("binoculars").executes(KeibaCommands::binoculars))
                .then(Commands.literal("help")
                        .executes(c -> helpToggle(c, "toggle"))
                        .then(Commands.literal("on").executes(c -> helpToggle(c, "on")))
                        .then(Commands.literal("off").executes(c -> helpToggle(c, "off"))))
                .then(Commands.literal("admintablet")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(KeibaCommands::adminTablet))
                .then(Commands.literal("ui")
                        .then(Commands.argument("screen", StringArgument.word()).executes(c -> ui(c, ""))
                                .then(Commands.argument("arg", StringArgument.greedyString())
                                        .executes(c -> ui(c, StringArgument.getString(c, "arg"))))))
                .then(Commands.literal("ranch").executes(KeibaCommands::ranchInfo)
                        .then(Commands.literal("build").executes(c -> ranchDo(c, "build", false))
                                .then(Commands.literal("here").executes(c -> ranchDo(c, "build", true))))
                        .then(Commands.literal("upgrade").executes(c -> ranchDo(c, "upgrade", false)))
                        .then(Commands.literal("move").executes(c -> ranchDo(c, "move", false))
                                .then(Commands.literal("here").executes(c -> ranchDo(c, "move", true))))
                        .then(Commands.literal("home").executes(c -> ranchDo(c, "home", false)))
                        .then(Commands.literal("list")
                                .requires(net.minecraft.commands.Commands
                                        .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                                .executes(KeibaCommands::ranchList))
                        .then(Commands.literal("demolish")
                                .requires(net.minecraft.commands.Commands
                                        .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(KeibaCommands::ranchDemolish))))
                .then(Commands.literal("watch")
                        .executes(c -> watch(c, 8, 0))
                        .then(Commands.argument("mode", IntegerArgument.integer(-1, 8)).suggests(Sug.of("-1", "0", "1", "2", "3"))
                                .executes(c -> watch(c, IntegerArgument.getInteger(c, "mode"), 0))
                                .then(Commands.argument("number", IntegerArgument.integer(0, 30))
                                        .executes(c -> watch(c, IntegerArgument.getInteger(c, "mode"),
                                                IntegerArgument.getInteger(c, "number"))))))
                .then(Commands.literal("wallet")
                        .executes(KeibaCommands::wallet)
                        .then(Commands.literal("give")
                                .requires(net.minecraft.commands.Commands
                                        .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", LongArgument.longArg(1))
                                                .executes(KeibaCommands::give)))))
                .then(Commands.literal("web").executes(KeibaCommands::webInfo)
                        .then(Commands.literal("password").executes(KeibaCommands::webPassword))
                        .then(Commands.literal("token")
                                .requires(net.minecraft.commands.Commands
                                        .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                                .executes(KeibaCommands::webToken)))
                .then(Commands.literal("reload")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .executes(KeibaCommands::reload))
                .then(Commands.literal("venue")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("list").executes(KeibaCommands::venueList))
                        .then(Commands.literal("templates").executes(KeibaCommands::templates))
                        .then(Commands.literal("create")
                                .then(Commands.argument("template", StringArgument.word()).suggests(TEMPLATES)
                                        .then(Commands.argument("id", StringArgument.word())
                                                .executes(c -> create(c, ""))
                                                .then(Commands.argument("name", StringArgument.greedyString())
                                                        .executes(c -> create(c,
                                                                StringArgument.getString(c, "name")))))))
                        .then(Commands.literal("generate")
                                .then(Commands.argument("id", StringArgument.word()).suggests(VENUES)
                                        .executes(c -> generate(c, 0))
                                        .then(Commands.argument("rotation", IntegerArgument.integer(0, 3)).executes(
                                                c -> generate(c, IntegerArgument.getInteger(c, "rotation"))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgument.word()).suggests(VENUES)
                                        .executes(KeibaCommands::remove))))
                .then(Commands.literal("underground")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("build")
                                .executes(c -> ugBuild(c, 0))
                                .then(Commands.argument("rotation", IntegerArgument.integer(0, 3))
                                        .executes(c -> ugBuild(c, IntegerArgument.getInteger(c, "rotation"))))))
                .then(Commands.literal("custom")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("build")
                                .executes(c -> customBuild(c, 0))
                                .then(Commands.argument("rotation", IntegerArgument.integer(0, 3))
                                        .executes(c -> customBuild(c, IntegerArgument.getInteger(c, "rotation"))))))
                .then(Commands.literal("race")
                        .requires(net.minecraft.commands.Commands
                                .hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                                        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("list").executes(KeibaCommands::raceList))
                        .then(Commands.literal("info")
                                .then(Commands.argument("instance", StringArgument.word()).suggests(INSTANCES)
                                        .executes(KeibaCommands::raceInfo)))
                        .then(Commands.literal("skip")
                                .then(Commands.argument("instance", StringArgument.word()).suggests(INSTANCES)
                                        .executes(KeibaCommands::raceSkip)))));
    }

    // ------------------------------------------------------------------ 一般

    private static KeibaServer need(CommandContext<CommandSourceStack> c) {
        KeibaServer k = KeibaServer.get();
        if (k == null)
            c.getSource().sendFailure(Component.literal("競馬MODはまだ起動していません"));
        return k;
    }

    private static void say(CommandContext<CommandSourceStack> c, String s) {
        c.getSource().sendSuccess(() -> Component.literal(s), false);
    }

    // ------------------------------------------------------------------ 牧場

    private static int ranchInfo(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            for (String l : k.ranch().siteInfo(p.getStringUUID()))
                say(c, "§6[牧場] §f" + l);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int ranchDo(CommandContext<CommandSourceStack> c, String what, boolean here) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            com.keiba.mc.server.RanchService.Result r;
            switch (what) {
                case "build":
                    r = k.ranch().siteBuild(p, here);
                    break;
                case "upgrade":
                    r = k.ranch().siteUpgrade(p);
                    break;
                case "move":
                    r = k.ranch().siteMove(p, here);
                    break;
                default:
                    r = k.ranch().siteHome(p);
                    break;
            }
            if (r.ok)
                say(c, "§a" + r.message);
            else
                c.getSource().sendFailure(Component.literal(r.message));
            return r.ok ? 1 : 0;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int ranchList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        List<RanchSite> all = k.sites().all();
        say(c, "牧場 " + all.size() + " 件");
        for (RanchSite s : all)
            say(c, "  " + s.ownerName + " Lv" + s.level + " " + s.stateLabel() + " " + s.dim + " " + s.x + "," + s.z);
        return all.size();
    }

    private static int ranchDemolish(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer t = EntityArgument.getPlayer(c, "player");
            com.keiba.mc.server.RanchService.Result r = k.ranch().siteDemolish(t.getStringUUID());
            if (r.ok)
                say(c, "§a" + r.message);
            else
                c.getSource().sendFailure(Component.literal(r.message));
            return r.ok ? 1 : 0;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("エラー: " + e.getMessage()));
            return 0;
        }
    }

    private static int starter(CommandContext<CommandSourceStack> c, String sex) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            RanchService_buy(k, p, sex, c);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static void RanchService_buy(KeibaServer k, ServerPlayer p, String sex,
            CommandContext<CommandSourceStack> c) {
        com.keiba.mc.server.RanchService.Result r = k.ranch().buyStarterFoal(p,
                "COLT".equals(sex) ? Enums.Sex.COLT : Enums.Sex.FILLY);
        if (r.ok)
            say(c, "§a" + r.message);
        else
            c.getSource().sendFailure(Component.literal(r.message));
    }

    /** /keiba tablet: タブレットを持っていなければ渡し、持っていればホーム画面を開く。 */
    /** 観戦ヘルプの表示 ON/OFF。設定は各プレイヤーのクライアント側に保存される。 */
    private static int helpToggle(CommandContext<CommandSourceStack> c, String mode) {
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            // クライアントに「切り替えて」と送る(toggle は現在値を知るクライアント側で決める)
            com.keiba.mc.net.Net.sendHud(p, com.keiba.core.Json.write(
                    java.util.Map.of("helpEnable", mode.equals("on"), "helpMode", mode)));
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return 0;
        }
    }

    /** 観戦双眼鏡を持っていなければ渡す(初回ログインで渡すので、なくしたとき・前から居る人用)。 */
    private static int binoculars(CommandContext<CommandSourceStack> c) {
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                if (p.getInventory().getItem(i).is(com.keiba.mc.item.ModItems.BINOCULARS.get())) {
                    say(c, "§6[競馬] §f観戦双眼鏡はもう持っています。右クリックで観戦できます。");
                    return 1;
                }
            p.getInventory().add(new net.minecraft.world.item.ItemStack(com.keiba.mc.item.ModItems.BINOCULARS.get()));
            say(c, "§6[競馬] §f観戦双眼鏡を渡しました。右クリックで実況カメラの観戦が始まります。");
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("エラー: " + e.getMessage()));
            return 0;
        }
    }

    private static int blackBuy(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            p.sendSystemMessage(Component.literal(k.black().buyPassport(p, StringArgument.getString(c, "venue"))));
            return 1;
        } catch (Exception e) {
            return 0;
        }
    }

    private static int ugev(CommandContext<CommandSourceStack> c, String what) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            p.sendSystemMessage(Component.literal(k.ugEvents().act(p, what)));
            return 1;
        } catch (Exception e) {
            return 0;
        }
    }

    private static int tablet(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            boolean has = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                if (p.getInventory().getItem(i).is(com.keiba.mc.item.ModItems.TABLET.get())) {
                    has = true;
                    break;
                }
            if (has)
                k.ui().open(p, "tablet", "");
            else {
                p.getInventory().add(new net.minecraft.world.item.ItemStack(com.keiba.mc.item.ModItems.TABLET.get()));
                say(c, "§6[競馬] §fタブレットを渡しました。右クリックで開きます。");
            }
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("エラー: " + e.getMessage()));
            return 0;
        }
    }

    /** /keiba admintablet(OP): 管理者タブレットを持っていなければ渡し、持っていれば開く。 */
    private static int adminTablet(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            boolean has = false;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                if (p.getInventory().getItem(i).is(com.keiba.mc.item.ModItems.ADMIN_TABLET.get())) {
                    has = true;
                    break;
                }
            if (has)
                k.ui().open(p, "admin", "");
            else {
                p.getInventory()
                        .add(new net.minecraft.world.item.ItemStack(com.keiba.mc.item.ModItems.ADMIN_TABLET.get()));
                say(c, "§6[競馬] §f管理者タブレットを渡しました。右クリックで開きます。");
            }
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("エラー: " + e.getMessage()));
            return 0;
        }
    }

    private static int ui(CommandContext<CommandSourceStack> c, String arg) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            k.ui().open(c.getSource().getPlayerOrException(), StringArgument.getString(c, "screen"), arg);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("エラー: " + e.getMessage()));
            return 0;
        }
    }

    private static int watch(CommandContext<CommandSourceStack> c, int mode, int number) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            k.director().watch(c.getSource().getPlayerOrException(), "", mode, number);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int wallet(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            say(c, "§6所持金: §f" + k.economy().balance(p.getStringUUID()) + " G");
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int give(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = EntityArgument.getPlayer(c, "player");
            long amt = LongArgument.getLong(c, "amount");
            k.economy().deposit(p.getStringUUID(), amt);
            say(c, p.getName().getString() + " に " + Money.fmt(amt) + " 付与しました");
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("エラー: " + e.getMessage()));
            return 0;
        }
    }

    private static int webInfo(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        c.getSource().sendSuccess(() -> KeibaServer.line("§6[競馬] §fWebマイページ: " + k.myPageUrl(),
                KeibaServer.openBtn("ページを開く", k.myPageUrl()), KeibaServer.copyBtn("アドレスをコピー", k.myPageUrl())), false);
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            String name = p.getGameProfile().name();
            c.getSource().sendSuccess(() -> KeibaServer.line("§7ID: §f" + name, KeibaServer.copyBtn("IDをコピー", name)), false);
            c.getSource().sendSuccess(() -> KeibaServer.line(
                    "§7パスワードは初回ログイン時に表示済みです(忘れたら再発行)。",
                    KeibaServer.runBtn("パスワードを再発行", "/keiba web password", "新しいパスワードを発行して、コピーできるようにします(古いものは使えなくなります)")), false);
        } catch (Exception ignored) {
        }
        return 1;
    }

    private static int webPassword(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            String pw = k.accounts().reset(p.getStringUUID(), p.getGameProfile().name(), k.now());
            say(c, "§6[競馬] §f新しいパスワードを発行しました(古いものは使えなくなります)");
            String name = p.getGameProfile().name();
            final String fpw = pw;
            c.getSource().sendSuccess(() -> KeibaServer.line("§7ID: §f" + name, KeibaServer.copyBtn("IDをコピー", name)), false);
            c.getSource().sendSuccess(() -> KeibaServer.line("§7パスワード: §e" + KeibaServer.MASK + " §7(画面共有・配信でも見えません)", KeibaServer.copyBtn("パスワードをコピー", fpw)), false);
            c.getSource().sendSuccess(() -> KeibaServer.line("§7アドレス: §f" + k.myPageUrl(),
                    KeibaServer.openBtn("ページを開く", k.myPageUrl()), KeibaServer.copyBtn("アドレスをコピー", k.myPageUrl())), false);
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("プレイヤーのみ実行できます"));
            return 0;
        }
    }

    private static int webToken(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        String url = k.adminUrl();
        c.getSource().sendSuccess(() -> KeibaServer.line("§6[競馬] §f管理Web: §7" + k.webBase() + "/?token=" + KeibaServer.MASK,
                KeibaServer.copyBtn("コピー", url), KeibaServer.openBtn("開く", url)), false);
        c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component
                .literal("§7トークンは伏せ字です。[コピー]で本物のアドレスがクリップボードに入ります。知っている人は管理画面に入れるので、他の人に渡さないでください。"), false);
        return 1;
    }

    private static int reload(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        k.data().load();
        say(c, "§aデータ(レース定義・競馬場・種牡馬など)を再読込しました");
        return 1;
    }

    // ------------------------------------------------------------------ 競馬場

    private static int venueList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        for (Venue v : k.data().venues.values())
            say(c, v.id + " : " + v.name + " [" + v.type + "] "
                    + (v.origin != null ? "生成済み @" + v.origin[0] + "," + v.origin[1] + "," + v.origin[2] : "§e未生成")
                    + " ローテ" + v.rotation.size() + "レース");
        return 1;
    }

    private static int templates(CommandContext<CommandSourceStack> c) {
        List<String> l = new ArrayList<>();
        for (VenueTemplates.Template t : VenueTemplates.all().values())
            l.add(t.id + "(" + t.name + ")");
        say(c, String.join(", ", l));
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c, String name) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        String tid = StringArgument.getString(c, "template"), id = StringArgument.getString(c, "id");
        VenueTemplates.Template t = VenueTemplates.get(tid);
        if (t == null) {
            c.getSource().sendFailure(Component.literal("テンプレートがありません: " + tid));
            return 0;
        }
        if (k.data().venues.containsKey(id)) {
            c.getSource().sendFailure(Component.literal("そのIDは既に使われています"));
            return 0;
        }
        Venue v = VenueTemplates.createVenue(t, id, name);
        v.rotation = DefaultRaces.defaultRotation(v.type, k.data().racesList());
        k.data().saveVenue(v);
        say(c, "§a競馬場 " + v.name + " を作成しました。/keiba venue generate " + id + " で今いる場所に建設できます");
        return 1;
    }

    /** /keiba underground build [向き]: 今いる場所の X・Z で、ワールドの最下層に地下競馬場を建てる(高さはプレイヤーの高さに関係なく最下層)。 */
    private static int ugBuild(CommandContext<CommandSourceStack> c, int rot) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        BlockPos pos = BlockPos.containing(c.getSource().getPosition()).below();
        String err = k.buildUnderground(c.getSource().getLevel(), pos, rot,
                s -> c.getSource().sendSystemMessage(Component.literal(s)));
        if (err != null) {
            c.getSource().sendFailure(Component.literal(err));
            return 0;
        }
        return 1;
    }

    /** /keiba custom build [向き]: 今いる場所にカスタム競馬場(内馬場が湖)を建てる。 */
    private static int customBuild(CommandContext<CommandSourceStack> c, int rot) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        BlockPos pos = BlockPos.containing(c.getSource().getPosition()).below();
        String err = k.buildCustom(c.getSource().getLevel(), pos, rot,
                s -> c.getSource().sendSystemMessage(Component.literal(s)));
        if (err != null) {
            c.getSource().sendFailure(Component.literal(err));
            return 0;
        }
        return 1;
    }

    private static int generate(CommandContext<CommandSourceStack> c, int rot) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        Venue v = k.data().venues.get(StringArgument.getString(c, "id"));
        if (v == null) {
            c.getSource().sendFailure(Component.literal("競馬場がありません"));
            return 0;
        }
        if (TrackBuilder.busy()) {
            c.getSource().sendFailure(Component.literal("別の競馬場を生成中です"));
            return 0;
        }
        ServerLevel lv = c.getSource().getLevel();
        BlockPos pos = BlockPos.containing(c.getSource().getPosition()).below();
        TrackBuilder.generate(lv, v, pos, rot, s -> c.getSource().sendSystemMessage(Component.literal(s)), null);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        String id = StringArgument.getString(c, "id");
        com.keiba.core.Venue old = k.data().venues.get(id);
        if (old != null) {
            net.minecraft.server.level.ServerLevel lv = k.levelOf(old);
            if (lv != null)
                com.keiba.mc.world.VisionService.clear(lv, old);
        }
        k.data().deleteVenue(id);
        say(c, "競馬場データ " + id + " を削除しました(建物はワールドに残ります。大型ビジョンの表示は消しました)");
        return 1;
    }

    // ------------------------------------------------------------------ レース

    private static int raceList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        long now = k.now();
        for (RaceInstance i : k.scheduler().all())
            say(c, i.id + " : " + i.raceId + " @" + i.venueId + " " + i.state.label + " 残り"
                    + (k.scheduler().remaining(i, now) / 1000) + "秒 出走" + i.entries.size());
        return 1;
    }

    private static int raceInfo(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        RaceInstance i = k.scheduler().instance(StringArgument.getString(c, "instance"));
        if (i == null) {
            c.getSource().sendFailure(Component.literal("レースがありません"));
            return 0;
        }
        say(c, i.id + " seed=" + i.seed + " 天候=" + i.weather + " 馬場=" + i.ground + " 状態=" + i.state.label);
        for (RaceInstance.Entry e : i.entries)
            say(c, "  " + e.number + "番 " + e.horseId + " " + e.ownerName + (e.com ? " (COM)" : ""));
        return 1;
    }

    /** 現在の段階を即座に終わらせて次へ進める(次の scheduler.tick で遷移)。 */
    private static int raceSkip(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null)
            return 0;
        RaceInstance i = k.scheduler().instance(StringArgument.getString(c, "instance"));
        if (i == null) {
            c.getSource().sendFailure(Component.literal("レースがありません"));
            return 0;
        }
        String before = i.state.label;
        String why = k.scheduler().skipNext(i, k.now());
        if (why != null) {
            c.getSource().sendFailure(Component.literal(why));
            return 0;
        }
        say(c, "§a" + i.id + " の「" + before + "」を飛ばします(数秒で次へ)");
        return 1;
    }
}
