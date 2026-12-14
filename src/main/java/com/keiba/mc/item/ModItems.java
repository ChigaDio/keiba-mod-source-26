package com.keiba.mc.item;

import com.keiba.core.Json;
import com.keiba.core.PaperFace;
import com.keiba.core.TicketFace;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 馬の手帳(自分の馬一覧)と種牡馬名鑑(種付け依頼)。 */
public final class ModItems {
    private ModItems() {
    }

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("keiba");

    private static Item.Properties itemProperties(String name) {
        return new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("keiba", name)));
    }

    public static final class BookItem extends Item {
        private final String screen;

        public BookItem(Properties p, String screen) {
            super(p);
            this.screen = screen;
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                KeibaServer k = KeibaServer.get();
                if (k != null)
                    k.ui().open(sp, screen, "");
            }
            return InteractionResult.SUCCESS_SERVER;
        }
    }

    public static final DeferredItem<Item> HORSE_BOOK = ITEMS.register("horse_book",
            () -> new BookItem(itemProperties("horse_book").stacksTo(1), "stable"));
    /** タブレット: 右クリックでホーム画面を開き、アイコンから各画面(厩舎・ターミナル・セール・売買…)へ進む。 */
    public static final DeferredItem<Item> TABLET = ITEMS.register("tablet",
            () -> new BookItem(itemProperties("tablet").stacksTo(1), "tablet"));
    /** 管理者タブレット: OP(ゲームマスター権限)だけが使える。コマンド一覧・補填・状態確認・掃除。 */
    public static final DeferredItem<Item> ADMIN_TABLET = ITEMS.register("admin_tablet",
            () -> new BookItem(itemProperties("admin_tablet").stacksTo(1), "admin"));
    /** 観戦双眼鏡: 右クリックで実況カメラの観戦が始まる(もう一度右クリックで観戦をやめる)。 */
    public static final class BinocularsItem extends Item {
        public BinocularsItem(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                KeibaServer k = KeibaServer.get();
                if (k != null) {
                    if (k.director().isWatching(sp.getUUID()))
                        k.director().watch(sp, "", -1, 0);
                    else
                        k.director().watch(sp, "", 8, 0);
                }
            }
            return InteractionResult.SUCCESS_SERVER;
        }
    }

    public static final DeferredItem<Item> BINOCULARS = ITEMS.register("binoculars",
            () -> new BinocularsItem(itemProperties("binoculars").stacksTo(1)));
    /**
     * 馬探屋の望遠鏡: 野生の馬のほうを向いて右クリックすると、遠くからようすをのぞき見て、コメントでおおまかな能力がわかる。
     * 使えるのは馬探屋だけ(競馬協会の受付でもらえる)。見える距離・コメントの詳しさは、ランクとスキルで変わる。
     */
    public static final class TelescopeItem extends Item {
        public TelescopeItem(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                KeibaServer k = KeibaServer.get();
                if (k != null && k.wild() != null)
                    k.wild().peek(sp);
            }
            return InteractionResult.SUCCESS_SERVER;
        }
    }

    public static final DeferredItem<Item> TELESCOPE = ITEMS.register("telescope",
            () -> new TelescopeItem(itemProperties("telescope").stacksTo(1)));
    public static final DeferredItem<Item> STUD_BOOK = ITEMS.register("stud_book",
            () -> new BookItem(itemProperties("stud_book").stacksTo(1), "studmarket"));

    /** 馬券。買った馬券1枚につき1個。券面の文字は説明文に入り、右クリックで大きな券面を開く(結果もそのとき更新)。 */
    public static final class TicketItem extends Item {
        public static final String TAG_ID = "keibaTicketId";

        public TicketItem(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack st = player.getItemInHand(hand);
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                KeibaServer k = KeibaServer.get();
                String id = idOf(st);
                if (k != null && !id.isEmpty()) {
                    Map<String, Object> f = TicketFace.lookup(k.data(), id, false);
                    if (f != null)
                        apply(st, f); // 結果(的中・はずれ)を説明文へ反映
                    k.ui().open(sp, "ticket", id);
                }
            }
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }
    }

    /** 競馬新聞。発行した時点の出馬表・印・予想オッズを持つ(レースが終わっても読める)。右クリックで広げて読む。 */
    public static final class PaperItem extends Item {
        public static final String TAG_INST = "keibaPaperInst", TAG_FACE = "keibaPaper";

        public PaperItem(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack st = player.getItemInHand(hand);
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                KeibaServer k = KeibaServer.get();
                Map<String, Object> face = paperFace(st);
                if (k != null && face != null)
                    k.ui().openPaper(sp, face);
            }
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }
    }

    public static final DeferredItem<Item> RACING_PAPER = ITEMS.register("racing_paper",
            () -> new PaperItem(itemProperties("racing_paper").stacksTo(1)));

    public static ItemStack makePaper(Map<String, Object> face) {
        ItemStack st = new ItemStack(RACING_PAPER.get());
        CompoundTag tag = new CompoundTag();
        tag.putString(PaperItem.TAG_INST, PaperFace.instanceId(face));
        tag.putString(PaperItem.TAG_FACE, Json.write(face));
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Style plain = Style.EMPTY.withItalic(false);
        st.set(DataComponents.CUSTOM_NAME, Component.literal("競馬新聞【" + Json.str(face, "raceName", "") + "】")
                .withStyle(plain.withColor(ChatFormatting.YELLOW)));
        List<Component> lore = new ArrayList<>();
        for (String l : PaperFace.lines(face))
            lore.add(Component.literal(l).withStyle(plain.withColor(ChatFormatting.GRAY)));
        lore.add(Component.literal("右クリックで広げて読む").withStyle(plain.withColor(ChatFormatting.DARK_GRAY)));
        st.set(DataComponents.LORE, new ItemLore(lore));
        return st;
    }

    /** 新聞の中身(紙面データ)。新聞でなければ null。 */
    public static Map<String, Object> paperFace(ItemStack st) {
        CustomData cd = st.get(DataComponents.CUSTOM_DATA);
        if (cd == null)
            return null;
        String s = cd.copyTag().getString(PaperItem.TAG_FACE).orElse("");
        if (s.isEmpty())
            return null;
        try {
            return Json.parseObject(s);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 持ち物の新聞が、どのレースのものか(無ければ空)。 */
    public static String paperInst(ItemStack st) {
        CustomData cd = st.get(DataComponents.CUSTOM_DATA);
        return cd == null ? "" : cd.copyTag().getString(PaperItem.TAG_INST).orElse("");
    }

    public static final DeferredItem<Item> BETTING_TICKET = ITEMS.register("betting_ticket",
            () -> new TicketItem(itemProperties("betting_ticket").stacksTo(1)));

    /** 券面データから馬券のアイテムを作る。 */
    public static ItemStack makeTicket(Map<String, Object> face) {
        ItemStack st = new ItemStack(BETTING_TICKET.get());
        CompoundTag tag = new CompoundTag();
        tag.putString(TicketItem.TAG_ID, Json.str(face, "id", ""));
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        apply(st, face);
        return st;
    }

    /** 名前・説明文・見た目(券種ごとの絵)を券面に合わせる。 */
    public static void apply(ItemStack st, Map<String, Object> face) {
        Style plain = Style.EMPTY.withItalic(false);
        st.set(DataComponents.CUSTOM_NAME,
                Component.literal("馬券【" + Json.str(face, "typeLabel", "") + "】" + Json.str(face, "combo", ""))
                        .withStyle(plain.withColor(ChatFormatting.GOLD)));
        List<Component> lore = new ArrayList<>();
        for (String l : TicketFace.lines(face))
            lore.add(Component.literal(l).withStyle(plain.withColor(ChatFormatting.GRAY)));
        lore.add(Component.literal("右クリックで券面を表示").withStyle(plain.withColor(ChatFormatting.DARK_GRAY)));
        st.set(DataComponents.LORE, new ItemLore(lore));
        // 26.4: CustomModelData は floats/flags/strings/colors の4リスト。券種の番号は floats[0] に入れ、
        // assets/keiba/items/betting_ticket.json の range_dispatch(custom_model_data, index 0)で絵柄を切り替える。
        st.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(
                java.util.List.of((float) Json.i(face, "typeIndex", 1)), java.util.List.<Boolean>of(),
                java.util.List.<String>of(), java.util.List.<Integer>of()));
    }

    public static String idOf(ItemStack st) {
        CustomData cd = st.get(DataComponents.CUSTOM_DATA);
        return cd == null ? "" : cd.copyTag().getString(TicketItem.TAG_ID).orElse("");
    }


    // ================================================================ 闇市のアイテム

    public static final String TAG_BLACK = "keibaBlack", TAG_PASSPORT = "keibaPassport";

    /**
     * 特殊アイテム(闇市)。種類はスタックの識別子(TAG_BLACK)で決まり、絵は custom_model_data の文字列(同じ識別子)で切り替わる
     * (assets/keiba/items/special_item.json。tools/gen_black_items.py が自動で作る)。
     * 空中で右クリックすると、使う画面(馬を選ぶ)を開く。馬を直接右クリックすると、その馬に使う(RaceHorseEntity から)。
     */
    public static final class SpecialItem extends Item {
        public SpecialItem(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                KeibaServer k = KeibaServer.get();
                if (k != null)
                    k.ui().open(sp, "black", "");
            }
            return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }
    }

    public static final DeferredItem<Item> SPECIAL_ITEM = ITEMS.register("special_item",
            () -> new SpecialItem(itemProperties("special_item").stacksTo(64)));

    /** 裏パスポート。持ち主(UUID)の名前入りで、持ち主以外には使えない。 */
    public static final DeferredItem<Item> BLACK_PASSPORT = ITEMS.register("black_passport",
            () -> new Item(itemProperties("black_passport").stacksTo(1)));

    /** 特殊アイテムの実物。名前・説明文は、コアのカタログ(画面・Webと同じ文章)から作る。 */
    public static ItemStack makeSpecial(com.keiba.core.SpecialItems.Item it, int count) {
        ItemStack st = new ItemStack(it.kind == com.keiba.core.SpecialItems.Kind.PASSPORT ? BLACK_PASSPORT.get() : SPECIAL_ITEM.get(), Math.max(1, count));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_BLACK, it.id);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Style plain = Style.EMPTY.withItalic(false);
        st.set(DataComponents.CUSTOM_NAME, Component.literal(it.name).withStyle(plain.withColor(it.hostile ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GOLD)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal(it.kind.label + "　ランク" + it.rank).withStyle(plain.withColor(ChatFormatting.DARK_AQUA)));
        // 説明は「効果: ……」の行ごと。ラベルは暗い色、本文は明るい色(注意は黄色)で、長い行は折り返す
        for (String line : it.text.split("\n")) {
            int k = line.indexOf(':');
            boolean lab = k > 0 && k < 8;
            String head = lab ? line.substring(0, k) : "", body = lab ? line.substring(k + 1).trim() : line;
            ChatFormatting bodyColor = head.equals("注意") ? ChatFormatting.YELLOW : ChatFormatting.GRAY;
            boolean first = true;
            for (String part : wrap(body, lab ? 18 : 22)) {
                MutableComponent c = Component.empty();
                if (lab && first)
                    c.append(Component.literal(head + " ").withStyle(plain.withColor(ChatFormatting.DARK_GRAY)));
                else if (lab)
                    c.append(Component.literal("　　").withStyle(plain));
                c.append(Component.literal(part).withStyle(plain.withColor(bodyColor)));
                lore.add(c);
                first = false;
            }
        }
        lore.add(Component.literal(it.hostile ? "出走受付中の他の人の馬を右クリックで使う" : "馬を右クリックで使う").withStyle(plain.withColor(ChatFormatting.DARK_GRAY)));
        st.set(DataComponents.LORE, new ItemLore(lore));
        if (it.kind != com.keiba.core.SpecialItems.Kind.PASSPORT)
            st.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(java.util.List.<Float>of(), java.util.List.<Boolean>of(),
                    java.util.List.of(com.keiba.core.SpecialItems.modelKey(it)), java.util.List.<Integer>of()));
        return st;
    }

    /** 持ち主つきの裏パスポート(再発行のたびに作り直す)。 */
    public static ItemStack makePassport(String ownerUuid, String ownerName) {
        ItemStack st = makeSpecial(com.keiba.core.SpecialItems.passport(), 1);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_BLACK, com.keiba.core.SpecialItems.PASSPORT_ID);
        tag.putString(TAG_PASSPORT, ownerUuid);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Style plain = Style.EMPTY.withItalic(false);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("持ち主: " + ownerName).withStyle(plain.withColor(ChatFormatting.GRAY)));
        lore.add(Component.literal("持ち主以外には使えない").withStyle(plain.withColor(ChatFormatting.DARK_GRAY)));
        st.set(DataComponents.LORE, new ItemLore(lore));
        return st;
    }

    /** スタックが特殊アイテムなら、その識別子(違えば空)。 */
    public static String blackId(ItemStack st) {
        if (st.isEmpty() || (!st.is(SPECIAL_ITEM.get()) && !st.is(BLACK_PASSPORT.get())))
            return "";
        CustomData cd = st.get(DataComponents.CUSTOM_DATA);
        return cd == null ? "" : cd.copyTag().getString(TAG_BLACK).orElse("");
    }

    /** 裏パスポートの持ち主(違えば空)。 */
    public static String passportOwner(ItemStack st) {
        if (st.isEmpty() || !st.is(BLACK_PASSPORT.get()))
            return "";
        CustomData cd = st.get(DataComponents.CUSTOM_DATA);
        return cd == null ? "" : cd.copyTag().getString(TAG_PASSPORT).orElse("");
    }

    private static List<String> wrap(String s, int n) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < s.length()) {
            int e = Math.min(s.length(), i + n);
            if (e < s.length()) { // 句読点のあとで折る(あれば)
                int k = Math.max(s.lastIndexOf('。', e), Math.max(s.lastIndexOf('、', e), s.lastIndexOf('(', e)));
                if (k > i + n / 2) e = k + 1;
            }
            out.add(s.substring(i, e));
            i = e;
        }
        return out;
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }
}
