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

        /** 馬鉄屋の作業台(独自の見た目)。馬鉄屋だけが使える。ふつうの作業台から作る。 */
        public static final DeferredBlock<Block> FARRIER_BENCH = BLOCKS.register("farrier_bench",
                        () -> new FarrierBenchBlock(blockProperties("farrier_bench").mapColor(MapColor.WOOD).strength(2.5F)
                                        .sound(BlockSoundSets.METAL).noOcclusion()));
        /** 野生馬のスポーンブロック(管理者が置く)。 */
        public static final DeferredBlock<Block> WILD_SPAWN = BLOCKS.register("wild_spawn",
                        () -> new WildSpawnBlock(blockProperties("wild_spawn").mapColor(MapColor.GRASS).strength(-1.0F, 3600000.0F)
                                        .sound(BlockSoundSets.GRASS).noOcclusion()));
        /** 馬探放牧ブロック(馬探屋がひとり1つ。バベルの受付で受け取る)。壊せるのは置いた人と管理者だけ(Protection)。 */
        public static final DeferredBlock<Block> SCOUT_PADDOCK = BLOCKS.register("scout_paddock",
                        () -> new ScoutPaddockBlock(blockProperties("scout_paddock").mapColor(MapColor.COLOR_YELLOW).strength(1.0F, 3600000.0F)
                                        .sound(BlockSoundSets.WOOD).noOcclusion()));
        /** カジノのスロット台(幅1・高さ2)。建築プランが並べる。 */
        public static final DeferredBlock<Block> SLOT_MACHINE = BLOCKS.register("slot_machine",
                        () -> new SlotMachineBlock(blockProperties("slot_machine").mapColor(MapColor.COLOR_RED).strength(-1.0F, 3600000.0F)
                                        .sound(BlockSoundSets.METAL).noOcclusion()));
        /** ジョブ訓練場の台(受付・ゲート反応・坂路・追い比べ・ポスト・リズム・メニュー判断・馬体チェック・飼葉・成長・ケア)。 */
        public static final DeferredBlock<Block> TRAIN_STATION = BLOCKS.register("train_station",
                        () -> new TrainStationBlock(blockProperties("train_station").mapColor(MapColor.COLOR_BLUE).strength(-1.0F, 3600000.0F)
                                        .sound(BlockSoundSets.METAL).noOcclusion().lightLevel(s -> s.getValue(TrainStationBlock.LIT) ? 12 : 4)));

        public static final DeferredItem<BlockItem> FARRIER_BENCH_ITEM = ITEMS.registerSimpleBlockItem("farrier_bench", FARRIER_BENCH);
        public static final DeferredItem<BlockItem> WILD_SPAWN_ITEM = ITEMS.registerSimpleBlockItem("wild_spawn", WILD_SPAWN);
        public static final DeferredItem<BlockItem> SCOUT_PADDOCK_ITEM = ITEMS.registerSimpleBlockItem("scout_paddock", SCOUT_PADDOCK);
        public static final DeferredItem<BlockItem> SLOT_MACHINE_ITEM = ITEMS.registerSimpleBlockItem("slot_machine", SLOT_MACHINE);
        public static final DeferredItem<BlockItem> TRAIN_STATION_ITEM = ITEMS.registerSimpleBlockItem("train_station", TRAIN_STATION);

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
