package com.keiba.mc.world;

import com.keiba.mc.server.JobService;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * 獣医のダウン状態のゲーム側の入口。サバイバルの人が死ぬとき、死亡の代わりに「ダウン」にする(トーテムは、その前に
 * ふつうに働く)。溶岩・火・溺れ・窒息・奈落・飢えなどの環境の死は、ふつうに死ぬ。ダウン中はほとんどのダメージを受けない。
 * 判定の本体は com.keiba.core の JobDowns、体力・画面は JobService。
 */
public final class JobEvents {
    private static JobService svc() {
        KeibaServer k = KeibaServer.get();
        return k == null ? null : k.jobs();
    }

    /** ダウンにせず、ふつうに死ぬ原因(環境の死)。 */
    private static boolean environmental(DamageSource s) {
        return s.is(DamageTypes.LAVA) || s.is(DamageTypes.IN_FIRE) || s.is(DamageTypes.ON_FIRE) || s.is(DamageTypes.DROWN)
                || s.is(DamageTypes.IN_WALL) || s.is(DamageTypes.FELL_OUT_OF_WORLD) || s.is(DamageTypes.GENERIC_KILL)
                || s.is(DamageTypes.STARVE) || s.is(DamageTypes.FREEZE) || s.is(DamageTypes.OUTSIDE_BORDER);
    }

    /** 死んだときの所持金の没収(ダウンで済ませていれば二重には取らない)。 */
    private static void bankDeath(ServerPlayer p) {
        KeibaServer k = KeibaServer.get();
        if (k != null) k.bank().onDeathNormal(p);
    }

    /** トーテムが使われなかった死。ここでダウンにする(トーテムは LivingDeathEvent より前に使われる)。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        JobService s = svc();
        if (s == null) return;
        if (s.isDown(p)) {   // ダウン中に環境で死んだ・時間切れ・諦めた: そのまま死ぬ(所持金はダウンのときに済んでいる)
            bankDeath(p);
            s.forget(p);
            return;
        }
        if (environmental(e.getSource())) { bankDeath(p); s.forget(p); return; }
        if (!s.shouldDown(p)) { bankDeath(p); return; }
        e.setCanceled(true);
        s.downNow(p);
    }

    /** ダウン中は、環境のダメージ以外は受けない(モンスターに倒されきらない)。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDamage(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        JobService s = svc();
        if (s == null || !s.isDown(p)) return;
        if (environmental(e.getSource())) return;
        e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        JobService s = svc();
        if (s != null) s.forget(p);
    }

    // ダウン中は、ブロック・アイテムの操作ができない
    private static boolean blocked(PlayerInteractEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return false;
        JobService s = svc();
        return s != null && s.isDown(p);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onRightBlock(PlayerInteractEvent.RightClickBlock e) { if (blocked(e)) e.setCanceled(true); }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onRightItem(PlayerInteractEvent.RightClickItem e) { if (blocked(e)) e.setCanceled(true); }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLeftBlock(PlayerInteractEvent.LeftClickBlock e) { if (blocked(e)) e.setCanceled(true); }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEntity(PlayerInteractEvent.EntityInteract e) {
        if (blocked(e)) { e.setCanceled(true); return; }
        // 獣医が、倒れている人を右クリックする: 診察を始める
        if (e.getTarget() instanceof ServerPlayer pt && e.getEntity() instanceof ServerPlayer vet && e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
            JobService s = svc();
            if (s != null && s.isDown(pt)) { s.treatClick(vet, pt); e.setCanceled(true); }
        }
    }
}
