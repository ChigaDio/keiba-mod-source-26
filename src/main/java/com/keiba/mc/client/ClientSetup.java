package com.keiba.mc.client;

import com.keiba.mc.KeibaMod;
import com.keiba.mc.client.render.*;
import com.keiba.mc.client.ui.UiManager;
import com.keiba.mc.entity.ModEntities;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.common.NeoForge;

/** クライアント専用の初期化: レンダラ/レイヤ登録、キー、クライアントコマンド、HUD、カメラ。 */
public final class ClientSetup {
    private ClientSetup() {
    }

    public static final KeyMapping KEY_TERMINAL = new KeyMapping("key.keiba.terminal", InputConstants.KEY_K,
            KeyMapping.Category.MISC);
    public static final KeyMapping KEY_CAMERA = new KeyMapping("key.keiba.camera", InputConstants.KEY_V,
            KeyMapping.Category.MISC);
    public static final KeyMapping KEY_SALE_BID = new KeyMapping("key.keiba.sale_bid", InputConstants.KEY_B,
            KeyMapping.Category.MISC);
    public static final KeyMapping KEY_SALE_UP = new KeyMapping("key.keiba.sale_up", InputConstants.KEY_N,
            KeyMapping.Category.MISC);
    public static final KeyMapping KEY_SALE_UI = new KeyMapping("key.keiba.sale_ui", InputConstants.KEY_G,
            KeyMapping.Category.MISC);
    /** 訓練場のミニゲーム(坂路ダッシュ・ポスト巡りなど)を、走っている最中に強制終了するキー。 */
    public static final KeyMapping KEY_TRAIN_QUIT = new KeyMapping("key.keiba.train_quit", InputConstants.KEY_X,
            KeyMapping.Category.MISC);
    public static final KeyMapping KEY_HUD = new KeyMapping("key.keiba.hud", InputConstants.KEY_H,
            KeyMapping.Category.MISC);

    @EventBusSubscriber(modid = KeibaMod.MOD_ID, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void layers(EntityRenderersEvent.RegisterLayerDefinitions e) {
            e.registerLayerDefinition(KeibaHorseModel.LAYER, KeibaHorseModel::createBodyLayer);
        }

        /**
         * レースの HUD(順位表・実況字幕・観客席のヘルプ)を画面に重ねる。
         * 1.21.1 の RenderGuiEvent.Post は 26.x の NeoForge には無く、これを登録していなかったので HUD が一切出ていなかった。
         * 26.4 は HudLayer(GuiGraphicsExtractor) をレイヤとして登録する。
         */
        @SubscribeEvent
        public static void guiLayers(RegisterHudLayersEvent e) {
            e.registerAboveAll(net.minecraft.resources.Identifier.fromNamespaceAndPath(KeibaMod.MOD_ID, "race_hud"),
                    g -> RaceHud.render(g, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false)));
        }

        /** 観戦の黒帯(シネマスコープ風)。HUD・チャット・画面の「背面」に描くので、既存のUIに重ならない。 */
        @SubscribeEvent
        public static void barLayers(RegisterHudLayersEvent e) {
            e.registerBelowAll(net.minecraft.resources.Identifier.fromNamespaceAndPath(KeibaMod.MOD_ID, "race_bars"),
                    g -> RaceCamera.renderBars(g));
        }

        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent e) {
            e.register(KEY_TERMINAL);
            e.register(KEY_CAMERA);
            e.register(KEY_HUD);
            e.register(KEY_TRAIN_QUIT);
            e.register(KEY_SALE_BID);
            e.register(KEY_SALE_UP);
            e.register(KEY_SALE_UI);
        }
    }

    @EventBusSubscriber(modid = KeibaMod.MOD_ID, value = Dist.CLIENT)
    public static final class GameBus {
        @SubscribeEvent
        public static void tick(ClientTickEvent.Post e) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null)
                return;
            while (KEY_TERMINAL.consumeClick())
                com.keiba.mc.client.ui.ClientActions.open("terminal", "");
            while (KEY_CAMERA.consumeClick())
                RaceCamera.cycle();
            while (KEY_HUD.consumeClick())
                RaceHud.toggle();
            while (KEY_TRAIN_QUIT.consumeClick())   // 訓練の強制終了(走っている最中。画面の種目は Esc で中断)
                com.keiba.mc.client.ui.ClientActions.send("train.quit", "game", "");
            // 席に座ってセールを見ている間: キーで入札 / ボタン画面
            boolean sv = RaceHud.saleVisible();
            while (KEY_SALE_BID.consumeClick())
                if (sv)
                    com.keiba.mc.client.ui.SaleBidScreen.bid(0);
            while (KEY_SALE_UP.consumeClick())
                if (sv)
                    com.keiba.mc.client.ui.SaleBidScreen.bid(10);
            while (KEY_SALE_UI.consumeClick())
                if (sv && mc.gui.screen() == null)
                    mc.setScreenAndShow(new com.keiba.mc.client.ui.SaleBidScreen());
            RaceCamera.tick();
        }

        @SubscribeEvent
        public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
            CoatTextureFactory.clear();
            LookTextureFactory.clear();
            VanillaTextureFactory.clear();
            NpcSkinFactory.clear();
            RaceCamera.reset();
            RaceHud.reset();
        }

        @SubscribeEvent
        public static void commands(RegisterClientCommandsEvent e) {
            e.getDispatcher().register(net.minecraft.commands.Commands.literal("keiba_bars")
                    .then(net.minecraft.commands.Commands.literal("off").executes(c -> { RaceCamera.setBars(0); c.getSource().sendSuccess(() -> Component.literal("観戦の黒帯: なし"), false); return 1; }))
                    .then(net.minecraft.commands.Commands.literal("drama").executes(c -> { RaceCamera.setBars(1); c.getSource().sendSuccess(() -> Component.literal("観戦の黒帯: ドラマカメラのときだけ"), false); return 1; }))
                    .then(net.minecraft.commands.Commands.literal("all").executes(c -> { RaceCamera.setBars(2); c.getSource().sendSuccess(() -> Component.literal("観戦の黒帯: すべてのカメラで出す"), false); return 1; })));
            e.getDispatcher().register(net.minecraft.commands.Commands.literal("keiba_ui")
                    .then(net.minecraft.commands.Commands.literal("help")
                            .executes(c -> {
                                boolean on = RaceHud.setHelp(null);
                                c.getSource().sendSuccess(() -> Component.literal("観戦ヘルプを" + (on ? "表示" : "非表示") + "にしました"), false);
                                return 1;
                            })
                            .then(net.minecraft.commands.Commands.literal("on").executes(c -> {
                                RaceHud.setHelp(true);
                                c.getSource().sendSuccess(() -> Component.literal("観戦ヘルプを表示にしました"), false);
                                return 1;
                            }))
                            .then(net.minecraft.commands.Commands.literal("off").executes(c -> {
                                RaceHud.setHelp(false);
                                c.getSource().sendSuccess(() -> Component.literal("観戦ヘルプを非表示にしました"), false);
                                return 1;
                            })))
                    .then(net.minecraft.commands.Commands.literal("fallback").executes(c -> {
                        UiManager.useApricity = false;
                        c.getSource().sendSuccess(() -> Component.literal("UI: 標準画面(ViewScreen)を使用します"), false);
                        return 1;
                    }))
                    .then(net.minecraft.commands.Commands.literal("apricity").executes(c -> {
                        UiManager.useApricity = true;
                        c.getSource().sendSuccess(() -> Component.literal("UI: ApricityUI を試行します(失敗時は標準画面)"), false);
                        return 1;
                    })));
        }
    }
}
