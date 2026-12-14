package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Enums.*;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** 牧場側のゲーム操作の窓口(UI・エンティティ・コマンドから呼ぶ)。すべてサーバー側。入力は信用せず検証する。 */
public final class RanchService {

    public static long starterFoalPrice = 1_500_000;
    public static int emeraldToG = 300_000;
    public static long startingG = 3_000_000;

    public static final class Result {
        public final boolean ok;
        public final String message;

        private Result(boolean ok, String m) {
            this.ok = ok;
            this.message = m == null ? "" : m;
        }

        public static Result ok(String m) {
            return new Result(true, m);
        }

        public static Result fail(String m) {
            return new Result(false, m);
        }

        public String getMessage() {
            return message;
        }
    }

    private final KeibaServer ks;
    private final Map<String, UUID> entityIds = new HashMap<>();
    private final Rng rng = new Rng(System.nanoTime());
    private long lastSlowTick = 0;

    public RanchService(KeibaServer ks) {
        this.ks = ks;
    }

    private GameData data() {
        return ks.data();
    }

    private long now() {
        return ks.now();
    }

    private static String farmPosOf(ServerLevel lv, Vec3 p) {
        return lv.dimension().identifier() + "," + (int) Math.floor(p.x) + "," + (int) Math.floor(p.y) + ","
                + (int) Math.floor(p.z);
    }

    // ------------------------------------------------------------------ ログイン

    public void onLogin(ServerPlayer p) {
        p.sendSystemMessage(
                Component.literal("§6[競馬] §fようこそ!競馬MODへ。§7/keiba ui でメニュー、§f/keiba web password §7でマイページを確認できます。"));
        String id = p.getStringUUID();
        Players.touch(ks.store(), id, p.getGameProfile().name());
        if (ks.store().get(Store.NS_WALLETS, id) == null) {
            ks.economy().deposit(id, startingG);
            try { // 初回ログインでタブレットを渡す(持ち物がいっぱいなら入らないが、/keiba tablet でいつでももらえる)
                p.getInventory().add(new ItemStack(com.keiba.mc.item.ModItems.TABLET.get()));
                p.sendSystemMessage(Component.literal("§6[競馬] §fタブレットを渡しました。右クリックで開き、アイコンから厩舎・レース・セールなどへ進めます。"));
                p.getInventory().add(new ItemStack(com.keiba.mc.item.ModItems.BINOCULARS.get()));
                p.sendSystemMessage(Component.literal("§6[競馬] §f観戦双眼鏡を渡しました。右クリックで実況カメラの観戦が始まります(もう一度でやめる)。"));
            } catch (RuntimeException ignored) {
            }
            p.sendSystemMessage(Component
                    .literal("§6[競馬] §fようこそ!支度金 " + Money.fmt(startingG) + " を受け取りました。/keiba starter で幼駒を迎えられます。"));
        }
        // Webマイページ: 初めてのログインで ID(=ユーザー名)とランダムなパスワードを発行する。パスワードが見られるのはこのときだけ。
        String pw = ks.accounts().provision(id, p.getGameProfile().name(), now());
        if (pw != null) {
            p.sendSystemMessage(Component.literal("§6[競馬] §fWebマイページを作りました。厩舎の管理・出走・馬券がブラウザからできます。"));
            p.sendSystemMessage(KeibaServer.line("§7  アドレス: §f" + ks.myPageUrl(), KeibaServer.openBtn("ページを開く", ks.myPageUrl()),
                    KeibaServer.copyBtn("アドレスをコピー", ks.myPageUrl())));
            final String fname = p.getGameProfile().name(), fpw = pw;
            p.sendSystemMessage(KeibaServer.line("§7  ID: §f" + fname, KeibaServer.copyBtn("IDをコピー", fname)));
            p.sendSystemMessage(KeibaServer.line("§7  パスワード: §e" + KeibaServer.MASK + " §7(画面に出ません)", KeibaServer.copyBtn("パスワードをコピー", fpw)));
            p.sendSystemMessage(Component
                    .literal("§7  パスワードは伏せ字です。[パスワードをコピー]を押して、ログイン欄に貼りつけてください(このとき一度だけ)。変更はマイページの設定から、忘れたときは §f/keiba web password §7で再発行できます。"));
        }
    }

    // ------------------------------------------------------------------ エンティティ管理

    public RaceHorseEntity entityOf(String horseId) {
        UUID u = entityIds.get(horseId);
        if (u != null) {
            for (ServerLevel lv : ks.server().getAllLevels()) {
                Entity e = lv.getEntity(u);
                if (e instanceof RaceHorseEntity rh && !rh.isRemoved())
                    return rh;
            }
            entityIds.remove(horseId);
        }
        // UNVERIFIED: ServerLevel#getAllEntities() (Iterable<Entity>)。再起動後の再発見用。
        for (ServerLevel lv : ks.server().getAllLevels()) {
            for (Entity e : lv.getAllEntities()) {
                if (e instanceof RaceHorseEntity rh && horseId.equals(rh.getHorseId()) && !rh.isRemoved()) {
                    entityIds.put(horseId, rh.getUUID());
                    return rh;
                }
            }
        }
        return null;
    }

    public RaceHorseEntity spawnEntity(ServerLevel lv, Horse h, Vec3 pos) {
        RaceHorseEntity e = entityOf(h.id);
        if (e != null && e.level() == lv) {
            e.teleportTo(pos.x, pos.y, pos.z);
        } else {
            if (e != null)
                e.discard();
            e = ModEntities.RACE_HORSE.get().create(lv,
                    net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if (e == null)
                return null;
            e.setPos(pos.x, pos.y, pos.z);
            e.bindHorse(h);
            lv.addFreshEntity(e);
        }
        e.bindHorse(h);
        entityIds.put(h.id, e.getUUID());
        return e;
    }

    public void despawnEntity(String horseId) {
        RaceHorseEntity e = entityOf(horseId);
        if (e != null)
            e.discard();
        entityIds.remove(horseId);
    }

    // ------------------------------------------------------------------ 取得・検証の補助

    private Horse owned(ServerPlayer p, Horse h) {
        if (h == null)
            return null;
        Horse cur = data().horse(h.id);
        return cur != null && p.getStringUUID().equals(cur.ownerUuid) ? cur : null;
    }

    private String awayCheck(Horse h) {
        if (!h.registeredRaceId.isEmpty() && h.location != Location.FARM)
            return "レースに出走中のため操作できません";
        return null;
    }

    // ------------------------------------------------------------------ 入手

    public Result buyStarterFoal(ServerPlayer p, Sex sex) {
        try {
            long count = data().horsesOf(p.getStringUUID()).size();
            if (count >= 30)
                return Result.fail("所有できる馬は30頭までです");
            if (!ks.economy().withdraw(p.getStringUUID(), starterFoalPrice))
                return Result.fail("所持金が足りません(" + Money.fmt(starterFoalPrice) + ")");
            String id = "h-" + Long.toHexString(rng.nextLong() & 0xFFFFFFFFFFFFL);
            Horse h = StarterHorses.foal(rng.nextLong(), sex,
                    Ops.rewind(now(), Math.round(TradeSettings.get("starter.foalAgeYears") * Training.CFG.yearMs)), id,
                    data().skills);
            h.ownerUuid = p.getStringUUID();
            h.ownerName = p.getGameProfile().name();
            ServerLevel lv = (ServerLevel) p.level();
            Vec3 pos = p.position().add(p.getLookAngle().multiply(2, 0, 2));
            RanchSite home = ks.sites().get(p.getStringUUID());
            if (home != null && home.built() && home.placed()) {
                ServerLevel hl = siteLevel(home);
                Vec3 yard = siteSpot(home, "yard");
                if (hl != null && yard != null) {
                    lv = hl;
                    pos = yard;
                } // 牧場があれば、牧場の庭へ迎える
            }
            h.farmPos = farmPosOf(lv, pos);
            data().saveHorse(h);
            com.keiba.mc.world.Protection.invalidate();
            spawnEntity(lv, h, pos);
            return Result.ok("幼駒「" + h.name + "」(" + sex.label + ")を迎えました。名前は馬の画面から変えられます。");
        } catch (RuntimeException e) {
            return Result.fail("失敗しました: " + e);
        }
    }

    /** 野生から捕まえた馬など、すでに保存した馬を、持ち主の牧場の庭(なければ本人のそば)に迎える。 */
    public void placeNewHorse(ServerPlayer p, Horse h) {
        ServerLevel lv = (ServerLevel) p.level();
        Vec3 pos = p.position().add(p.getLookAngle().multiply(2, 0, 2));
        RanchSite home = ks.sites().get(p.getStringUUID());
        if (home != null && home.built() && home.placed()) {
            ServerLevel hl = siteLevel(home);
            Vec3 yard = siteSpot(home, "yard");
            if (hl != null && yard != null) { lv = hl; pos = yard; }
        }
        h.farmPos = farmPosOf(lv, pos);
        data().saveHorse(h);
        com.keiba.mc.world.Protection.invalidate();
        spawnEntity(lv, h, pos);
    }

    // ------------------------------------------------------------------ 育成

    public Result train(ServerPlayer p, Horse hh, Training.Kind k) {
        try {
            Horse h = owned(p, hh);
            if (h == null)
                return Result.fail("あなたの馬ではありません");
            String away = awayCheck(h);
            if (away != null)
                return Result.fail(away);
            long now = now();
            Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs));
            Farm farm = Farm.load(ks.store(), p.getStringUUID());
            double lv = k == Training.Kind.REST ? farm.level(Farm.Facility.PADDOCK) : farm.effectiveLevel(k.stat);
            Training.Result r = Training.train(h, k, lv, null, now, new Rng(rng.nextLong()));
            if (!r.ok) {
                data().saveHorse(h);
                return Result.fail(r.message);
            }
            data().saveHorse(h);
            StringBuilder sb = new StringBuilder(k.label).append("完了。");
            for (int i = 0; i < 5; i++)
                if (r.gains[i] > 0)
                    sb.append(Stats.NAMES[i]).append("+").append(r.gains[i]).append(" ");
            if (r.skillPointsGained > 0)
                sb.append("SP+").append(r.skillPointsGained).append(" ");
            if (r.injured)
                sb.append("…怪我をしてしまった!");
            if (!r.message.isEmpty())
                sb.append(r.message);
            return Result.ok(sb.toString().trim());
        } catch (RuntimeException e) {
            return Result.fail("失敗しました: " + e);
        }
    }

    /** 獣医に診てもらう(有料)。怪我の療養短縮・健康と疲労の回復。 */
    public Result vet(ServerPlayer p, Horse hh) {
        try {
            Horse h = owned(p, hh);
            if (h == null)
                return Result.fail("あなたの馬ではありません");
            String away = awayCheck(h);
            if (away != null)
                return Result.fail(away);
            long now = now();
            Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs));
            String why = Training.canVet(h, now);
            if (why != null)
                return Result.fail(why);
            long fee = Training.vetFee(h, now);
            if (!ks.economy().withdraw(p.getStringUUID(), fee))
                return Result.fail("診察料(" + Money.fmt(fee) + ")が足りません");
            String msg = Training.vet(h, now, new Rng(rng.nextLong()));
            data().saveHorse(h);
            return Result.ok(msg + "(診察料 " + Money.fmt(fee) + ")");
        } catch (RuntimeException e) {
            return Result.fail("失敗しました: " + e);
        }
    }

    /** 牧場施設のレベルを1つ上げる。 */
    public Result upgradeFacility(ServerPlayer p, String facilityName) {
        try {
            Farm.Facility f;
            try {
                f = Farm.Facility.valueOf(facilityName);
            } catch (RuntimeException e) {
                return Result.fail("そんな施設はありません");
            }
            Farm farm = Farm.load(ks.store(), p.getStringUUID());
            farm.ownerName = p.getGameProfile().name();
            String err = farm.upgrade(f, ks.economy());
            if (err != null)
                return Result.fail(err);
            farm.save(ks.store());
            return Result.ok(f.label + "をレベル" + farm.level(f) + "に強化しました");
        } catch (RuntimeException e) {
            return Result.fail("失敗しました: " + e);
        }
    }

    public Result feed(ServerPlayer p, Horse hh, ItemStack stack) {
        try {
            Horse h = owned(p, hh);
            if (h == null)
                return Result.fail("あなたの馬ではありません");
            String away = awayCheck(h);
            if (away != null)
                return Result.fail(away);
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            Training.Feed f = Training.FEEDS.get(id);
            long now = now();
            Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs));
            String why = Training.canFeed(h, f, now);
            if (why != null)
                return Result.fail(why);
            String msg = Training.feed(h, f, now);
            if (!p.getAbilities().instabuild)
                stack.shrink(1);
            data().saveHorse(h);
            return Result.ok(msg);
        } catch (RuntimeException e) {
            return Result.fail("失敗しました: " + e);
        }
    }

    public Result rename(ServerPlayer p, Horse hh, String name) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        if (name == null)
            return Result.fail("名前が空です");
        name = name.trim();
        if (name.length() < 1 || name.length() > 12)
            return Result.fail("名前は1〜12文字にしてください");
        if (name.chars().anyMatch(c -> c < 32 || c == '§' || c == '\\' || c == '"' || c == '<' || c == '>'))
            return Result.fail("使えない文字が含まれています");
        boolean free = h.name == null || h.name.isEmpty() || h.name.equals("名無し") || h.name.equals("無名の仔馬")
                || h.runs == 0 && !h.renamed;
        if (!free && !ks.economy().withdraw(p.getStringUUID(), Ranch.renameFee()))
            return Result.fail("改名には" + Money.fmt(Ranch.renameFee()) + "かかります");
        h.name = name;
        h.renamed = true;
        data().saveHorse(h);
        RaceHorseEntity e = entityOf(h.id);
        if (e != null)
            e.setHorseName(name);
        return Result.ok("「" + name + "」に決まりました" + (free ? "" : "(" + Money.fmt(Ranch.renameFee()) + ")"));
    }

    public Result learnSkill(ServerPlayer p, Horse hh, String skillId) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        Skill s = data().skills.get(skillId);
        if (s == null)
            return Result.fail("そのスキルはありません");
        if (s.isUnique())
            return Result.fail("固有スキルは習得できません");
        if (h.skills.contains(skillId))
            return Result.fail("すでに習得しています");
        int cost = h.hints.contains(skillId) ? (int) Math.ceil(s.cost * 0.8) : s.cost;
        if (h.skillPoints < cost)
            return Result.fail("スキルポイントが足りません(必要 " + cost + " / 所持 " + h.skillPoints + ")");
        h.skillPoints -= cost;
        h.skills.add(skillId);
        data().saveHorse(h);
        return Result.ok(s.name + "を習得しました!(SP -" + cost + ")");
    }

    /** 幼駒をいますぐ競走馬(2歳)にする。 */
    public Result debut(ServerPlayer p, Horse hh) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        String why = Lifecycle.debut(h, System.currentTimeMillis(), Training.CFG.yearMs);
        if (why != null)
            return Result.fail(why);
        data().saveHorse(h);
        return Result.ok(h.name + "は競走馬(2歳)になりました。レースに登録できます。");
    }

    public Result retire(ServerPlayer p, Horse hh) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        if (h.retired)
            return Result.fail("すでに引退しています");
        if (!h.registeredRaceId.isEmpty())
            return Result.fail("レースに登録中は引退できません");
        Lifecycle.retire(h);
        data().saveHorse(h);
        return Result.ok(h.name + "は現役を引退しました。種付け(繁殖)ができるようになりました。");
    }

    // ------------------------------------------------------------------ 種付け

    public Result registerStud(ServerPlayer p, Horse hh, long fee, boolean available) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        if (fee < 0 || fee > 10_000_000)
            return Result.fail("種付け料が不正です");
        String why = Lifecycle.registerStud(h, fee, available);
        if (why != null)
            return Result.fail(why);
        data().saveHorse(h);
        return Result.ok(available ? h.name + "を種牡馬として公開しました(種付け料 " + Money.fmt(fee) + ")" : h.name + "の種牡馬公開を止めました");
    }

    public Result breed(ServerPlayer p, Horse mareIn, String sireRef, boolean sireIsTemplate) {
        try {
            Horse mare = owned(p, mareIn);
            if (mare == null)
                return Result.fail("繁殖牝馬はあなたの馬である必要があります");
            long now = now();
            Horse stud;
            long fee;
            String studOwner = "";
            boolean hidden = false;
            if (sireIsTemplate) {
                StallionDef sd = data().stallions.get(sireRef);
                if (sd == null)
                    return Result.fail("その種牡馬はいません");
                stud = sd.toHorse();
                fee = sd.fee;
            } else {
                stud = data().horse(sireRef);
                if (stud == null)
                    return Result.fail("その種牡馬はいません");
                boolean mine = p.getStringUUID().equals(stud.ownerUuid);
                if (!mine && !stud.studAvailable)
                    return Result.fail("その馬は種牡馬として公開されていません");
                if (!mine) {
                    String deny = FarmRules.studDeny(p.getStringUUID(), stud, now);
                    if (deny != null)
                        return Result.fail(deny);
                }
                fee = mine ? 0 : FarmRules.studFee(p.getStringUUID(), stud);
                studOwner = stud.ownerUuid;
                if (mine && !stud.studAvailable) {
                    stud.studAvailable = true;
                    hidden = true;
                } // 自分の馬は非公開でも使える(保存前に戻す)
            }
            String why = Breeding.validate(mare, stud, now, sireIsTemplate);
            if (why != null)
                return Result.fail(why);
            if (fee > 0 && !ks.economy().withdraw(p.getStringUUID(), fee))
                return Result.fail("種付け料(" + Money.fmt(fee) + ")が足りません");
            Breeding.Result r = Breeding.breed(mare, stud, sireIsTemplate, fee, now, rng.nextLong(),
                    Ranch.breedLuck(data().store, p.getStringUUID()));
            if (!r.ok) {
                if (fee > 0)
                    ks.economy().deposit(p.getStringUUID(), fee);
                return Result.fail(r.message);
            }
            if (fee > 0 && !studOwner.isEmpty())
                ks.economy().deposit(studOwner, fee);
            data().saveHorse(mare);
            if (!sireIsTemplate) {
                if (hidden)
                    stud.studAvailable = false;
                data().saveHorse(stud);
                if (!p.getStringUUID().equals(stud.ownerUuid))
                    FarmRules.onStud(p.getStringUUID(), stud, fee, now);
            }
            return Result.ok(r.message + (fee > 0 ? "(種付け料 " + Money.fmt(fee) + ")" : ""));
        } catch (RuntimeException e) {
            return Result.fail("失敗しました: " + e);
        }
    }

    // ------------------------------------------------------------------ レース・馬券

    public Result enterRace(ServerPlayer p, String instanceId, Horse hh, Style style) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        String err = instanceId.startsWith("auto-")
                ? (ks.autoRaces() == null ? "自動レースは動いていません"
                        : ks.autoRaces().register(instanceId, p.getStringUUID(), p.getGameProfile().name(), h, style, now()))
                : ks.scheduler().register(instanceId, p.getStringUUID(), p.getGameProfile().name(), h, style, now());
        return err == null ? Result.ok(h.name + "を登録しました(" + style.label + ")") : Result.fail(err);
    }

    public Result cancelEntry(ServerPlayer p, String instanceId, Horse hh) {
        Horse h = owned(p, hh);
        if (h == null)
            return Result.fail("あなたの馬ではありません");
        String err = instanceId.startsWith("auto-")
                ? (ks.autoRaces() == null ? "自動レースは動いていません" : ks.autoRaces().cancel(instanceId, p.getStringUUID(), h.id, now()))
                : ks.scheduler().cancel(instanceId, p.getStringUUID(), h.id);
        return err == null ? Result.ok("登録を取り消しました") : Result.fail(err);
    }

    public Result buyTicket(ServerPlayer p, String instanceId, BetType t, int[] picks, long amount) {
        String err = ks.scheduler().buy(instanceId, p.getStringUUID(), p.getGameProfile().name(), t, picks, amount,
                now());
        if (err != null)
            return Result.fail(err);
        giveTicketItem(p, instanceId, t, picks, amount);
        return Result.ok("馬券を購入しました(" + Money.fmt(amount) + ")。持ち物に馬券が入りました");
    }

    /** 買った馬券をアイテムにして渡す(持ち物がいっぱいなら足元に落とす)。失敗しても購入自体は有効。 */
    private void giveTicketItem(ServerPlayer p, String instanceId, BetType t, int[] picks, long amount) {
        try {
            Betting.Ticket mine = null;
            for (Betting.Ticket x : ks.scheduler().ticketsOf(instanceId))
                if (x.playerId.equals(p.getStringUUID()) && x.type == t && x.amount == amount
                        && Arrays.equals(x.picks, picks)
                        && (mine == null || x.createdMs >= mine.createdMs))
                    mine = x;
            if (mine == null)
                return;
            Map<String, Object> face = TicketFace.lookup(ks.data(), mine.id, false);
            if (face == null)
                return;
            net.minecraft.world.item.ItemStack st = com.keiba.mc.item.ModItems.makeTicket(face);
            if (!p.getInventory().add(st))
                p.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
        } catch (RuntimeException e) {
            // 券面アイテムが作れなくても、馬券はWeb・タブレットで見られる
        }
    }

    // ------------------------------------------------------------------ 両替

    public Result exchange(ServerPlayer p, boolean emeraldToG, int count) {
        if (count <= 0 || count > 100_000)
            return Result.fail("数量が不正です");
        String id = p.getStringUUID();
        if (emeraldToG) {
            int have = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (s.is(Items.EMERALD))
                    have += s.getCount();
            }
            if (have < count)
                return Result.fail("エメラルドが足りません(所持 " + have + ")");
            int left = count;
            for (int i = 0; i < p.getInventory().getContainerSize() && left > 0; i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (s.is(Items.EMERALD)) {
                    int take = Math.min(left, s.getCount());
                    s.shrink(take);
                    left -= take;
                }
            }
            long g = (long) count * Math.max(1, RanchService.emeraldToG);
            ks.economy().deposit(id, g);
            return Result.ok("エメラルド " + count + "個を " + Money.fmt(g) + " に両替しました");
        } else {
            long g = (long) count * Math.max(1, RanchService.emeraldToG);
            if (!ks.economy().withdraw(id, g))
                return Result.fail(Money.fmt(g) + " が必要です");
            ItemStack out = new ItemStack(Items.EMERALD, count);
            if (!p.getInventory().add(out))
                p.drop(out, false, net.minecraft.util.Prediction.SERVER_ONLY);
            return Result.ok(Money.fmt(g) + " をエメラルド " + count + "個に両替しました");
        }
    }

    // ------------------------------------------------------------------ 定期処理

    /** 1秒ごと(KeibaServer から)。重い処理は10秒に1回。 */
    public void tick(long now) {
        if (now - lastSlowTick < 10_000)
            return;
        lastSlowTick = now;
        Life.sweep(data(), now, Training.CFG.yearMs, (uuid, msg) -> notifyOwner(uuid, "§6[競馬] §f" + msg)); // 寿命・年齢による引退/死亡
        // 全馬を毎回 Horse に作り直さない: 牧場にいる(実体のある)馬と、出産の時期が来たプレイヤーの馬だけを見る
        Map<String, RaceHorseEntity> live = new HashMap<>();   // 世界にいる馬の実体を1回だけ数える(馬ごとに全実体を探さない)
        for (ServerLevel lv : ks.server().getAllLevels()) {
            for (Entity en : lv.getAllEntities()) {
                if (en instanceof RaceHorseEntity rh && !rh.isRemoved() && !rh.getHorseId().isEmpty() && !WildService.isWildId(rh.getHorseId())) {   // 野生馬(wd…)は WildService の持ち物。ここで「記録なし」として消さない
                    live.put(rh.getHorseId(), rh);
                    entityIds.put(rh.getHorseId(), rh.getUUID());
                }
            }
        }
        Set<String> candSet = new LinkedHashSet<>(entityIds.keySet());
        candSet.addAll(live.keySet());
        List<String> cand = new ArrayList<>(candSet);
        data().eachRaw((rid, rm) -> {
            long pu = Json.l(rm, "pregnantUntil", 0);
            if (pu > 0 && now >= pu && !CpuOwner.isCpu(Json.str(rm, "ownerUuid", "")) && !entityIds.containsKey(rid))
                cand.add(rid);
        });
        for (String candId : cand) {
            if (WildService.isWildId(candId)) { entityIds.remove(candId); continue; }
            Horse h = data().horse(candId);
            if (h == null) { // 記録が消された馬(亡くなって整理された馬など)の実体は取り除く
                RaceHorseEntity ge = live.get(candId);
                if (ge != null && !ge.isRaceScript())
                    ge.discard();
                entityIds.remove(candId);
                continue;
            }
            boolean changed = false;
            if (h.pregnantUntilMs > 0 && now >= h.pregnantUntilMs && !CpuOwner.isCpu(h.ownerUuid)) { // コンピューター馬主の出産は
                                                                                                     // CpuOwners が行う
                String foalId = "h-" + Long.toHexString(rng.nextLong() & 0xFFFFFFFFFFFFL);
                Horse foal = Breeding.deliverIfDue(h, now, data().skills, foalId);
                if (foal != null) {
                    foal.name = "無名の仔馬";
                    foal.farmPos = h.farmPos;
                    data().saveHorse(foal);
                    data().records.announceBirth(h, foal, now);
                    changed = true;
                    spawnFoal(h, foal);
                }
            }
            if (changed)
                data().saveHorse(h);
            if (h.deceased) { // 寿命で亡くなった馬は牧場から姿を消す
                UUID du = entityIds.remove(h.id);
                if (du != null)
                    for (ServerLevel lv : ks.server().getAllLevels()) {
                        Entity de = lv.getEntity(du);
                        if (de != null)
                            de.discard();
                    }
                continue;
            }
            RaceHorseEntity e = live.get(h.id);
            if (e != null && !e.isRaceScript()) {
                double age = h.ageYears(now, Training.CFG.yearMs);
                e.setAgeYears((float) age);
                float sc = (float) Lifecycle.bodyScale(age);
                if (Math.abs(e.getBodyScale() - sc) > 0.01f)
                    e.setBodyScale(sc);
            }
        }
    }

    private void spawnFoal(Horse mare, Horse foal) {
        RaceHorseEntity me = entityOf(mare.id);
        if (me != null && me.level() instanceof ServerLevel lv)
            spawnEntity(lv, foal, me.position().add(1.5, 0, 0));
        notifyOwner(mare.ownerUuid, "§6[競馬] §f" + mare.name + "に仔馬が生まれました!(" + foal.sex.label + ")");
    }

    // ------------------------------------------------------------------
    // 牧場(建設・改築・引っ越し・帰る)
    // 注文は RanchSites に積み、実際の建築は RanchBuilder が行う。1人1つまで。

    private ServerLevel siteLevel(RanchSite s) {
        try {
            return ks.server()
                    .getLevel(net.minecraft.resources.ResourceKey.create(
                            net.minecraft.core.registries.Registries.DIMENSION,
                            net.minecraft.resources.Identifier.parse(s.dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 牧場の基準点(yard/door/home/gate)の世界座標。 */
    public Vec3 siteSpot(RanchSite s, String key) {
        int[] l = RanchBlueprint.build(s.appearance()).spot1(key);
        if (l == null || !s.placed())
            return null;
        int[] w = s.world(l[0], l[1], l[2]);
        return new Vec3(w[0] + 0.5, w[1], w[2] + 0.5);
    }

    /** 向いている向きから、牧場の門がこちら(プレイヤー側)を向く回転(0〜3)。 */
    private static int rotFor(ServerPlayer p) {
        switch (p.getDirection()) {
            case SOUTH:
                return 2;
            case WEST:
                return 3;
            case EAST:
                return 1;
            default:
                return 0;
        }
    }

    /** 「ここに」建てるときの中心(いまの向きの前方、牧場の奥行きの半分+余白だけ先)。 */
    private int[] hereCenter(ServerPlayer p, int level) {
        int ahead = RanchBlueprint.depth(level) / 2 + 6;
        net.minecraft.core.Direction d = p.getDirection();
        // プレイヤーが立っているブロックのXZ。BlockPosは足元ブロックに対応する。
        int x = (int) Math.floor(p.getX());
        int z = (int) Math.floor(p.getZ());
        return new int[] { x + d.getStepX() * ahead, z + d.getStepZ() * ahead };
    }

    public Result siteBuild(ServerPlayer p, boolean here) {
        if (!KeibaConfig.RANCH_BUILD_ENABLED.get())
            return Result.fail("牧場の建築は現在無効です");
        String dim = p.level().dimension().identifier().toString();
        int[] c = here ? hereCenter(p, 1) : null;
        Integer groundY = here ? p.getBlockY() - 1 : null;
        Ranch.Res r = ks.sites().requestBuild(p.getStringUUID(), p.getGameProfile().name(),
                here ? dim : "minecraft:overworld",
                c == null ? null : c[0], c == null ? null : c[1], groundY,
                here ? rotFor(p) : 0, now());
        return r.ok ? Result.ok(r.message) : Result.fail(r.message);
    }

    public Result siteUpgrade(ServerPlayer p) {
        return siteUpgrade(p, false);
    }

    /** expandOnly=true なら、建物はそのまま土地だけ広げる。 */
    public Result siteUpgrade(ServerPlayer p, boolean expandOnly) {
        if (!KeibaConfig.RANCH_BUILD_ENABLED.get())
            return Result.fail("牧場の建築は現在無効です");
        Ranch.Res r = ks.sites().requestUpgrade(p.getStringUUID(), now(), expandOnly);
        return r.ok ? Result.ok(r.message) : Result.fail(r.message);
    }

    public Result siteMove(ServerPlayer p, boolean here) {
        if (!KeibaConfig.RANCH_BUILD_ENABLED.get())
            return Result.fail("牧場の建築は現在無効です");
        RanchSite cur = ks.sites().get(p.getStringUUID());
        int lv = cur == null ? 1 : cur.level;
        String dim = here ? p.level().dimension().identifier().toString()
                : (cur == null ? "minecraft:overworld" : cur.dim);
        int[] c = here ? hereCenter(p, lv) : null;
        Ranch.Res r = ks.sites().requestMove(p.getStringUUID(), dim, c == null ? null : c[0], c == null ? null : c[1],
                here ? rotFor(p) : (cur == null ? 0 : cur.rot), now());
        return r.ok ? Result.ok(r.message) : Result.fail(r.message);
    }

    /** 管理者: 牧場を取り壊す。 */
    public Result siteDemolish(String uuid) {
        Ranch.Res r = ks.sites().requestDemolish(uuid, now());
        return r.ok ? Result.ok(r.message) : Result.fail(r.message);
    }

    /** 自分の牧場の玄関へ戻る。 */
    public Result siteHome(ServerPlayer p) {
        RanchSite s = ks.sites().get(p.getStringUUID());
        if (s == null)
            return Result.fail("まだ牧場がありません。/keiba ranch build で建てられます");
        if (!s.built() || !s.placed())
            return Result.fail("牧場は工事中です。完成をお待ちください");
        ServerLevel lv = siteLevel(s);
        Vec3 at = siteSpot(s, "home");
        if (lv == null || at == null)
            return Result.fail("牧場の場所が分かりません");
        p.teleportTo(lv, at.x, at.y, at.z, java.util.Set.of(), p.getYRot(), p.getXRot(), false);
        return Result.ok("牧場へ戻りました");
    }

    /** 牧場の状態を数行の文章にする(コマンド・画面用)。 */
    public List<String> siteInfo(String uuid) {
        List<String> l = new ArrayList<>();
        RanchSite s = ks.sites().get(uuid);
        if (s == null) {
            l.add("まだ牧場がありません。/keiba ranch build で自動で建てられます(ひとり1つまで)");
            return l;
        }
        int lv = RanchBlueprint.clamp(s.level);
        l.add("牧場 Lv" + lv + "「" + RanchBlueprint.NAMES[lv] + "」 状態: " + s.stateLabel()
                + (s.pending() ? "(まもなく建ちます)" : ""));
        l.add("場所: " + s.dim + " " + s.x + ", " + s.z + "  広さ " + RanchBlueprint.width(lv) + "×"
                + RanchBlueprint.depth(lv) + "  馬房 " + RanchBlueprint.STALLS[lv] + "  放牧場 "
                + RanchBlueprint.PADDOCKS[lv]);
        if (s.level < RanchBlueprint.MAX_LEVEL)
            l.add("次の改築: Lv" + (s.level + 1) + " " + Money.fmt(RanchBlueprint.costTo(s.level + 1))
                    + " (/keiba ranch upgrade)");
        long left = RanchSites.moveLeftMs(s, now());
        l.add("引っ越し: " + (left > 0 ? "あと " + Training.waitText(left) : "できます") + "(" + Money.fmt(RanchSites.moveFee)
                + "、/keiba ranch move)");
        if (!s.message.isEmpty())
            l.add("お知らせ: " + s.message);
        return l;
    }

    public void notifyOwner(String uuid, String msg) {
        try {
            ServerPlayer sp = ks.server().getPlayerList().getPlayer(UUID.fromString(uuid));
            if (sp != null)
                sp.sendSystemMessage(Component.literal(msg));
        } catch (IllegalArgumentException ignored) {
        }
    }
}
