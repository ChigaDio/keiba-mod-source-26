package com.keiba.mc.cmd;

import com.keiba.core.*;
import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.server.KeibaServer;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * ジョブまわりの管理コマンド。
 * /keiba wild                      野生馬の管理画面(地点の一覧)を開く
 * /keiba wild block                スポーンブロックを手に入れる
 * /keiba wild add [名前]           いる場所に地点を足す(ブロックは置かなくてよい。立っている足もとが地点)
 * /keiba wild fill [地点ID]        足りない馬を、いますぐ出す(省略で全地点)
 * /keiba wild reroll [地点ID]      馬をすべて入れ替える
 * /keiba wild remove <地点ID>      地点を外す
 * /keiba traincenter list|place [名前]|build <ID>|remove <ID>|tp <ID>   ジョブ訓練場
 * /keiba bank list|place small|large [名前]|build <ID>|remove <ID>|tp <ID>   銀行(窓口・地下金庫)
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class JobCommands {
    private JobCommands() {
    }

    /** 入力中の予測変換(Tabで候補が出る): 野生馬の地点・ジョブ訓練場・銀行のID。 */
    private static final SuggestionProvider<CommandSourceStack> WILD = SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null) for (WildSpawn.Point x : k.data().wild.points()) b.suggest(x.id);
        return b.buildFuture();
    });
    private static final SuggestionProvider<CommandSourceStack> TC = SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null) for (TrainCenter.Site x : k.data().train.sites()) b.suggest(x.id);
        return b.buildFuture();
    });
    /** 新しく作る地点・施設の名前の候補(つぎの番号つき)。 */
    private static SuggestionProvider<CommandSourceStack> names(String base, java.util.function.ToIntFunction<KeibaServer> count) {
        return SuggestionProviders.serverOnly((server, c, b) -> {
            KeibaServer k = KeibaServer.get();
            int n = k == null ? 0 : count.applyAsInt(k);
            b.suggest(base + (n + 1));
            b.suggest(base + (n + 2));
            return b.buildFuture();
        });
    }
    private static final SuggestionProvider<CommandSourceStack> WILD_NAMES = names("野生馬の地点", k -> k.data().wild.points().size());
    private static final SuggestionProvider<CommandSourceStack> TC_NAMES = names("訓練場", k -> k.data().train.sites().size());
    private static final SuggestionProvider<CommandSourceStack> BANK_NAMES = names("銀行", k -> k.data().bank.branches().size());
    private static final SuggestionProvider<CommandSourceStack> BANK = SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null) for (Bank.Branch x : k.data().bank.branches()) b.suggest(x.id);
        return b.buildFuture();
    });

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> op(String name) {
        return Commands.literal(name).requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(
                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)));
    }

    public static List<ArgumentBuilder<CommandSourceStack, ?>> nodes() {
        List<ArgumentBuilder<CommandSourceStack, ?>> l = new ArrayList<>();
        l.add(op("wild").executes(JobCommands::wildPanel)
                .then(op("block").executes(JobCommands::wildBlock))
                .then(op("add").executes(c -> wildAdd(c, ""))
                        .then(Commands.argument("name", StringArgument.greedyString()).suggests(WILD_NAMES).executes(c -> wildAdd(c, StringArgument.getString(c, "name")))))
                .then(op("fill").executes(c -> wildFill(c, ""))
                        .then(Commands.argument("id", StringArgument.word()).suggests(WILD).executes(c -> wildFill(c, StringArgument.getString(c, "id")))))
                .then(op("reroll").executes(c -> wildReroll(c, ""))
                        .then(Commands.argument("id", StringArgument.word()).suggests(WILD).executes(c -> wildReroll(c, StringArgument.getString(c, "id")))))
                .then(op("remove").then(Commands.argument("id", StringArgument.word()).suggests(WILD).executes(JobCommands::wildRemove))));
        l.add(op("traincenter").executes(JobCommands::tcList)
                .then(op("list").executes(JobCommands::tcList))
                .then(op("place").executes(c -> tcPlace(c, ""))
                        .then(Commands.argument("name", StringArgument.greedyString()).suggests(TC_NAMES).executes(c -> tcPlace(c, StringArgument.getString(c, "name")))))
                .then(op("build").then(Commands.argument("id", StringArgument.word()).suggests(TC).executes(JobCommands::tcBuild)))
                .then(op("remove").then(Commands.argument("id", StringArgument.word()).suggests(TC).executes(JobCommands::tcRemove)))
                .then(op("tp").then(Commands.argument("id", StringArgument.word()).suggests(TC).executes(JobCommands::tcTp))));
        l.add(op("bank").executes(JobCommands::bkList)
                .then(op("list").executes(JobCommands::bkList))
                .then(op("place")
                        .then(Commands.literal("small").executes(c -> bkPlace(c, "S", ""))
                                .then(Commands.argument("name", StringArgument.greedyString()).suggests(BANK_NAMES).executes(c -> bkPlace(c, "S", StringArgument.getString(c, "name")))))
                        .then(Commands.literal("large").executes(c -> bkPlace(c, "L", ""))
                                .then(Commands.argument("name", StringArgument.greedyString()).suggests(BANK_NAMES).executes(c -> bkPlace(c, "L", StringArgument.getString(c, "name"))))))
                .then(op("build").then(Commands.argument("id", StringArgument.word()).suggests(BANK).executes(JobCommands::bkBuild)))
                .then(op("remove").then(Commands.argument("id", StringArgument.word()).suggests(BANK).executes(JobCommands::bkRemove)))
                .then(op("tp").then(Commands.argument("id", StringArgument.word()).suggests(BANK).executes(JobCommands::bkTp))));
        return l;
    }

    // ------------------------------------------------------------------ 銀行

    private static int bkList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        List<Bank.Branch> l = k.data().bank.branches();
        if (l.isEmpty()) { say(c, "§6[銀行] §f銀行はまだありません。/keiba bank place small|large で、いる場所の前に作ります"); return 1; }
        for (Bank.Branch b : l)
            say(c, "§6[銀行] §f" + b.id + " 「" + b.name + "」" + (b.large() ? "大" : "小") + " Lv" + b.level + " " + b.x + "," + b.y + "," + b.z + " 金庫 " + Money.fmt(b.vault) + (b.built ? "(建築済み)" : b.wantBuild ? "(建築待ち)" : "(場所のみ)"));
        return 1;
    }

    private static int bkPlace(CommandContext<CommandSourceStack> c, String size, String name) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            Direction d = p.getDirection();
            int rot;
            switch (d) {
                case WEST: rot = 1; break;
                case NORTH: rot = 2; break;
                case EAST: rot = 3; break;
                default: rot = 0;
            }
            int x = (int) Math.floor(p.getX()) + d.getStepX() * 4;
            int z = (int) Math.floor(p.getZ()) + d.getStepZ() * 4;
            int y = (int) Math.floor(p.getY());
            Bank.Branch b;
            synchronized (k.ranchLock()) {
                b = k.data().bank.addBranch(name, size, p.level().dimension().identifier().toString(), x, y, z, rot);
            }
            say(c, "§6[銀行] §f" + b.id + " 「" + b.name + "」を登録し、建築を始めます(足もとは整地され、地下も掘ります。数分かかります)");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int bkBuild(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        String id = StringArgument.getString(c, "id");
        if (k.data().bank.branch(id) == null) { fail(c, "その銀行はありません"); return 0; }
        k.data().bank.wantBuild(id);
        say(c, "§6[銀行] §f" + id + " の建て直しを頼みました(敷地内のブロックは置き換わります)");
        return 1;
    }

    private static int bkRemove(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        String id = StringArgument.getString(c, "id");
        boolean ok = k.data().bank.removeBranch(id);
        if (!ok) { fail(c, "その銀行はありません"); return 0; }
        say(c, "§6[銀行] §f" + id + " を登録から外しました(建物は残ります)");
        return 1;
    }

    private static int bkTp(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            Bank.Branch b = k.data().bank.branch(StringArgument.getString(c, "id"));
            if (b == null) { fail(c, "その銀行はありません"); return 0; }
            net.minecraft.server.level.ServerLevel lv = k.server().getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.Identifier.parse(b.dim)));
            if (lv == null) { fail(c, "ディメンションがありません"); return 0; }
            int[] w = BankPlan.world(b.x, b.y, b.z, b.rot, 0, -2, 0);
            p.teleportTo(lv, w[0] + 0.5, w[1] + 1, w[2] + 0.5, java.util.Set.of(), p.getYRot(), 0f, false);
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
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

    // ------------------------------------------------------------------ 野生馬

    private static int wildPanel(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            k.ui().openJob(p, "job:wildadm");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int wildBlock(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            if (!p.getInventory().add(new ItemStack(ModBlocks.WILD_SPAWN_ITEM.get()))) {
                fail(c, "持ち物がいっぱいです");
                return 0;
            }
            say(c, "§6[野生馬] §f馬の出現ブロックを渡しました。置くとそこが地点になります(置けるのは管理者だけ)");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int wildAdd(CommandContext<CommandSourceStack> c, String name) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            WildSpawn.Point pt;
            synchronized (k.ranchLock()) {
                pt = k.data().wild.addPoint(name, p.level().dimension().identifier().toString(),
                        (int) Math.floor(p.getX()), (int) Math.floor(p.getY()) - 1, (int) Math.floor(p.getZ()), k.now());
                k.data().wild.fillNow(pt.id, k.now());
            }
            say(c, "§6[野生馬] §f地点「" + pt.name + "」(" + pt.id + ")を足しました。足もとのブロックがスポーンブロックでないと、見回りで外されます。"
                    + "/keiba wild block でブロックを手に入れて、その場所に置いてください");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int wildFill(CommandContext<CommandSourceStack> c, String id) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        int n = 0;
        synchronized (k.ranchLock()) {
            if (id.isEmpty()) {
                for (WildSpawn.Point p : k.data().wild.points()) n += k.data().wild.fillNow(p.id, k.now());
            } else {
                if (k.data().wild.point(id) == null) { fail(c, "その地点はありません"); return 0; }
                n = k.data().wild.fillNow(id, k.now());
            }
        }
        say(c, "§6[野生馬] §f馬を " + n + "頭、出しました");
        return 1;
    }

    private static int wildReroll(CommandContext<CommandSourceStack> c, String id) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        int n = 0;
        synchronized (k.ranchLock()) {
            if (id.isEmpty()) {
                for (WildSpawn.Point p : k.data().wild.points()) n += k.data().wild.rerollAll(p.id, k.now());
            } else {
                if (k.data().wild.point(id) == null) { fail(c, "その地点はありません"); return 0; }
                n = k.data().wild.rerollAll(id, k.now());
            }
        }
        say(c, "§6[野生馬] §f" + n + "頭を入れ替えました(姿は次の見回りで入れ替わります)");
        return 1;
    }

    private static int wildRemove(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        String id = StringArgument.getString(c, "id");
        boolean ok;
        synchronized (k.ranchLock()) {
            ok = k.data().wild.removePoint(id);
        }
        if (!ok) { fail(c, "その地点はありません"); return 0; }
        say(c, "§6[野生馬] §f地点 " + id + " を外しました(ブロックは残ります)");
        return 1;
    }

    // ------------------------------------------------------------------ ジョブ訓練場

    private static int tcList(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        List<TrainCenter.Site> l = k.data().train.sites();
        if (l.isEmpty()) {
            say(c, "§6[訓練場] §f建物はまだありません。/keiba traincenter place で、いる場所の前に作ります");
            return 1;
        }
        for (TrainCenter.Site s : l)
            say(c, "§6[訓練場] §f" + s.id + " 「" + s.name + "」 " + s.x + "," + s.y + "," + s.z + (s.built ? "(建築済み)" : s.wantBuild ? "(建築待ち)" : "(場所のみ)"));
        return 1;
    }

    private static int tcPlace(CommandContext<CommandSourceStack> c, String name) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            Direction d = p.getDirection();
            int rot;
            switch (d) {
                case WEST: rot = 1; break;
                case NORTH: rot = 2; break;
                case EAST: rot = 3; break;
                default: rot = 0;
            }
            int x = (int) Math.floor(p.getX()) + d.getStepX() * 4;
            int z = (int) Math.floor(p.getZ()) + d.getStepZ() * 4;
            int y = (int) Math.floor(p.getY());
            TrainCenter.Site s;
            synchronized (k.ranchLock()) {
                s = k.data().train.addSite(name, p.level().dimension().identifier().toString(), x, y, z, rot);
            }
            say(c, "§6[訓練場] §f" + s.id + " 「" + s.name + "」を登録し、建築を始めます(足もとは整地されます。数分かかります)");
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }

    private static int tcBuild(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        String id = StringArgument.getString(c, "id");
        boolean ok;
        synchronized (k.ranchLock()) {
            ok = k.data().train.requestBuild(id);
        }
        if (!ok) { fail(c, "その訓練場はありません"); return 0; }
        say(c, "§6[訓練場] §f" + id + " の建て直しを頼みました(敷地内のブロックは置き換わります)");
        return 1;
    }

    private static int tcRemove(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        String id = StringArgument.getString(c, "id");
        boolean ok;
        synchronized (k.ranchLock()) {
            ok = k.data().train.removeSite(id);
        }
        if (!ok) { fail(c, "その訓練場はありません"); return 0; }
        say(c, "§6[訓練場] §f" + id + " を登録から外しました(建物は残ります)");
        return 1;
    }

    private static int tcTp(CommandContext<CommandSourceStack> c) {
        KeibaServer k = need(c);
        if (k == null) return 0;
        try {
            ServerPlayer p = c.getSource().getPlayerOrException();
            TrainCenter.Site s = k.data().train.site(StringArgument.getString(c, "id"));
            if (s == null) { fail(c, "その訓練場はありません"); return 0; }
            net.minecraft.server.level.ServerLevel lv = k.server().getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.Identifier.parse(s.dim)));
            if (lv == null) { fail(c, "ディメンションがありません"); return 0; }
            p.teleportTo(lv, s.x + 0.5, s.y + 1, s.z + 0.5, java.util.Set.of(), p.getYRot(), 0f, false);
            return 1;
        } catch (Exception e) {
            fail(c, "プレイヤーのみ実行できます");
            return 0;
        }
    }
}
