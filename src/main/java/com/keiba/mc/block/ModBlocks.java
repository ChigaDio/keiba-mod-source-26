package com.keiba.mc.block;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 競馬場用ブロック。コース舗装は装飾ブロック(バニラ素材でも置ける)、端末・券売機は右クリックでUIが開く。 */
public final class ModBlocks {
        private ModBlocks() {
        }

        public static final String MOD_ID = "keiba";

        public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
        public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);

        private static BlockBehaviour.Properties blockProperties(String name) {
                return BlockBehaviour.Properties.of()
                                .setId(ResourceKey.create(Registries.BLOCK,
                                                Identifier.fromNamespaceAndPath(MOD_ID, name)));
        }

        public static final DeferredBlock<Block> TRACK_TURF = BLOCKS.register("track_turf",
                        () -> new Block(blockProperties("track_turf").mapColor(MapColor.GRASS).strength(0.6F)
                                        .sound(BlockSoundSets.GRASS)));
        public static final DeferredBlock<Block> TRACK_DIRT = BLOCKS.register("track_dirt",
                        () -> new Block(blockProperties("track_dirt").mapColor(MapColor.DIRT).strength(0.6F)
                                        .sound(BlockSoundSets.GRAVEL)));
        public static final DeferredBlock<Block> START_GATE = BLOCKS.register("start_gate",
                        () -> new Block(blockProperties("start_gate").mapColor(MapColor.METAL).strength(2.0F)
                                        .sound(BlockSoundSets.METAL).noOcclusion()));
        public static final DeferredBlock<Block> TERMINAL = BLOCKS.register("terminal",
                        () -> new UiBlock(blockProperties("terminal").mapColor(MapColor.COLOR_BLACK).strength(-1.0F, 3600000.0F)
                                        .sound(BlockSoundSets.METAL).noOcclusion(), "terminal"));
        public static final DeferredBlock<Block> TICKET_MACHINE = BLOCKS.register("ticket_machine",
                        () -> new UiBlock(blockProperties("ticket_machine").mapColor(MapColor.COLOR_RED).strength(-1.0F, 3600000.0F)
                                        .sound(BlockSoundSets.METAL).noOcclusion(), "betting"));

        public static final DeferredBlock<Block> NEWSPAPER_STAND = BLOCKS.register("newspaper_stand",
                        () -> new NewspaperStandBlock(blockProperties("newspaper_stand").mapColor(MapColor.WOOD).strength(-1.0F, 3600000.0F).sound(BlockSoundSets.WOOD).noOcclusion()));

        public static final DeferredBlock<Block> RANCH_DESK = BLOCKS.register("ranch_desk",
                        () -> new UiBlock(
                                        blockProperties("ranch_desk").mapColor(MapColor.WOOD).strength(-1.0F, 3600000.0F)
                                                        .sound(BlockSoundSets.WOOD).noOcclusion(),
                                        "ranch", Block.box(0, 0, 1, 16, 13, 15)));

        public static final DeferredItem<BlockItem> TRACK_TURF_ITEM = ITEMS.registerSimpleBlockItem("track_turf",
                        TRACK_TURF);
        public static final DeferredItem<BlockItem> TRACK_DIRT_ITEM = ITEMS.registerSimpleBlockItem("track_dirt",
                        TRACK_DIRT);
        public static final DeferredItem<BlockItem> START_GATE_ITEM = ITEMS.registerSimpleBlockItem("start_gate",
                        START_GATE);
        public static final DeferredItem<BlockItem> TERMINAL_ITEM = ITEMS.registerSimpleBlockItem("terminal", TERMINAL);
        public static final DeferredItem<BlockItem> TICKET_MACHINE_ITEM = ITEMS
                        .registerSimpleBlockItem("ticket_machine", TICKET_MACHINE);

        public static final DeferredItem<BlockItem> NEWSPAPER_STAND_ITEM = ITEMS
                        .registerSimpleBlockItem("newspaper_stand", NEWSPAPER_STAND);

        public static final DeferredItem<BlockItem> RANCH_DESK_ITEM = ITEMS.registerSimpleBlockItem("ranch_desk",
                        RANCH_DESK);

        public static void register(IEventBus bus) {
                BLOCKS.register(bus);
                ITEMS.register(bus);
        }
}
