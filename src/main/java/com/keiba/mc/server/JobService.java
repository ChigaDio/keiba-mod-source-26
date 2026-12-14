package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Jobs.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * ジョブ(獣医・調教師・騎手・馬鉄屋・馬探屋)のゲーム側。画面(ジョブ手帳)・特訓・能力アイテム・獣医のダウンの進行を受け持つ。
 * 計算と判定は com.keiba.core の {@link Jobs} / {@link JobDowns}。ここは体力・見た目・画面・近さだけ。
 * 画面は競馬協会と同じ「パネル」(screen id "babel")で、arg が "job" で始まるものがこちら。操作は "babel.job.*"。
 */
public final class JobService {
    private final KeibaServer ks;
    /** この人は、次に死んだらダウンにせず、ふつうに死なせる(諦めた・時間切れ) */
    private final Set<UUID> letDie = new HashSet<>();
    private long lastTick;

    public JobService(KeibaServer ks) { this.ks = ks; }

    private GameData data() { return ks.data(); }
    private static String uid(ServerPlayer p) { return p.getStringUUID(); }

    // ------------------------------------------------------------------ パネル部品(競馬協会と同じ形)

    private static Map<String, Object> h(String t) { return Json.map("t", "h", "text", t); }
    private static Map<String, Object> p(String t) { return Json.map("t", "p", "text", t); }
    private static Map<String, Object> dim(String t) { return Json.map("t", "dim", "text", t); }
    private static Map<String, Object> kv(String k, String v) { return Json.map("t", "kv", "k", k, "v", v); }
    /** ブロックやボタンにアイコン(PixelIcons の名前)をつける。 */
    private static Map<String, Object> ic(Map<String, Object> b, String icon) { b.put("ic", icon); return b; }
    private static String jobIcon(Job j) {
        switch (j) { case VET: return "j_vet"; case TRAINER: return "j_trainer"; case JOCKEY: return "j_jockey"; case FARRIER: return "j_farrier"; default: return "j_scout"; }
    }
    private static String gearIcon(GearKind k) {
        switch (k) { case SHOE_TURF: return "g_turf"; case SHOE_DIRT: return "g_dirt"; case SHOE_WET: return "g_wet"; case BIT: return "g_bit"; case SADDLE: return "g_saddle"; default: break; }
        switch (k.slot) { case "shoe": return "g_shoe"; case "bit": return "g_bit"; case "saddle": return "g_saddle"; case "face": return "g_face"; case "leg": return "g_leg"; case "body": return "g_body"; default: return "g_charm"; }
    }
    private static String trainIcon(Training.Kind k) {
        switch (k) { case SPEED: return "t_speed"; case STAMINA: return "t_stamina"; case POWER: return "t_power"; case WIT: return "t_wit"; case FLEX: return "t_flex"; default: return "t_rest"; }
    }
    private static Map<String, Object> gap() { return Json.map("t", "gap"); }
    @SafeVarargs
    private static Map<String, Object> btns(Map<String, Object>... items) { return Json.map("t", "btns", "items", new ArrayList<Object>(Arrays.asList((Object[]) items))); }
    private static Map<String, Object> btn(String label, String action, Object... args) { return Json.map("label", label, "action", action, "args", Json.map(args), "on", true); }
    private static Map<String, Object> off(Map<String, Object> b, String note) { b.put("on", false); b.put("note", note); return b; }
    private static Map<String, Object> color(Map<String, Object> b, String c) { b.put("color", c); return b; }
    private static Map<String, Object> view(String label, String arg) { return btn(label, "babel.view", "arg", arg); }
    private static Map<String, Object> panel(String title, List<Object> blocks) { return Json.map("title", title, "blocks", blocks); }
    private static Map<String, Object> res(String msg, boolean ok, String nextArg) { return Json.map("msg", msg, "ok", ok, "next", "babel", "nextArg", nextArg); }

    // ------------------------------------------------------------------ 画面

    public Map<String, Object> screen(ServerPlayer pl, String arg) {
        Jobs j = data().jobs;
        String me = uid(pl);
        if (data().downs.isDown(me)) return downScreen(pl);
        if (!Jobs.enabled()) return panel("ジョブ手帳", new ArrayList<>(List.of(p("ジョブは、いまお休み中です。"))));
        String[] a = arg == null ? new String[]{"job"} : arg.split(":");
        if (a.length > 1 && a[1].equals("wildadm")) return ks.wild().adminScreen(pl, arg);   // 野生馬の地点(管理者)
        Profile pr = j.profile(me);
        if (pr == null || pr.job == null) {
            if (a.length > 1 && (a[1].equals("train") || a[1].equals("trainplay"))) return ks.train().screen(pl, arg);
            return joinScreen(me);
        }
        if (a.length > 1 && (a[1].equals("train") || a[1].equals("trainplay"))) return ks.train().screen(pl, arg);
        if (a.length > 1 && a[1].equals("skills")) return skillsScreen(pl, pr);
        if (a.length > 1 && a[1].equals("bench") && pr.job == Job.FARRIER) return smithScreen(pl, pr, true);
        if (a.length > 2 && a[1].equals("wild") && pr.job == Job.SCOUT) return ks.wild().captureScreen(pl, a[2]);
        if (a.length > 1 && a[1].equals("paddock") && pr.job == Job.SCOUT) return ks.paddock().screen(pl);
        if (a.length > 2 && a[1].equals("wildscope") && pr.job == Job.SCOUT) return ks.wild().scopeScreen(pl, a[2]);
        if (a.length > 1 && a[1].equals("vet") && pr.job == Job.VET) return vetScreen(pl, pr);
        if (a.length > 1 && a[1].equals("smith") && pr.job == Job.FARRIER) return smithScreen(pl, pr, false);
        if (a.length > 1 && a[1].equals("scout") && pr.job == Job.SCOUT) return scoutScreen(pl, pr);
        if (a.length > 1 && a[1].equals("care") && pr.job == Job.TRAINER) return careScreen(pl, pr);
        if (a.length > 1 && a[1].equals("board")) return boardScreen(pl, pr);
        if (a.length > 1 && a[1].equals("fac")) return facScreen(pl, pr);
        if (a.length > 1 && a[1].equals("fair")) return fairScreen(pl, pr);
        return homeScreen(pl, pr);
    }

    private Map<String, Object> joinScreen(String me) {
        Jobs j = data().jobs;
        List<Object> bl = new ArrayList<>();
        bl.add(p("メインは馬主、ジョブはサブです。ひとつだけ就けます。ランクは1〜5。仕事をこなすと経験値が入り、ランクが上がります。"));
        Map<String, Object> mv0 = j.myView(me, ks.now());
        bl.add(kv("ジョブチェンジ", "きょうはあと " + Json.l(mv0, "changeLeft", 0) + " / " + Json.l(mv0, "changeMax", 0) + "回(毎朝" + Json.l(mv0, "resetHour", 5) + "時に戻る)"));
        bl.add(kv("登録料", Money.fmt(TradeSettings.l("job.joinFee"))));
        Profile old = j.profile(me);
        bl.add(gap());
        for (Job job : Job.values()) {
            bl.add(ic(h(job.label), jobIcon(job)));
            bl.add(dim(job.desc));
            boolean had = old != null && old.past.containsKey(job.name());
            bl.add(btns(btn(had ? job.label + "に戻る(ランクと能力はそのまま)" : job.label + "になる", "babel.job.join", "job", job.name())));
        }
        bl.add(gap());
        bl.add(dim("契約(調教師・騎手)の申し込みは、マイページの「ジョブ」からも行えます。"));
        bl.add(btns(btn("閉じる", "babel.job.close")));
        return panel("ジョブ手帳", bl);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> homeScreen(ServerPlayer pl, Profile pr) {
        Jobs j = data().jobs;
        String me = uid(pl);
        long now = ks.now();
        Map<String, Object> mv = (Map<String, Object>) j.myView(me, now).get("me");
        List<Object> bl = new ArrayList<>();
        bl.add(ic(h(pr.job.label + "  ランク" + pr.rank + "「" + Jobs.RANK_NAME[pr.rank] + "」"), jobIcon(pr.job)));
        long next = pr.rank >= Jobs.MAX_RANK ? 0 : Jobs.xpFor(pr.rank + 1);
        bl.add(kv("経験値", pr.rank >= Jobs.MAX_RANK ? pr.xp + "(最高ランク)" : pr.xp + " / " + next));
        bl.add(kv("スキルポイント", String.valueOf(pr.points)));
        if (pr.job == Job.VET) {
            bl.add(kv("医療費(1回)", Money.fmt(Jobs.vetFee(pr.rank))));
            bl.add(kv("蘇生にかかる時間", String.format("%.1f秒", j.reviveSecondsOf(me, pr.skills.contains("v_fast"), now))));
            int calls = data().downs.calls().size();
            bl.add(btns(view("呼び出しを見る" + (calls > 0 ? "(" + calls + "件)" : ""), "job:vet")));
            bl.add(dim("倒れている人(光って見えます)に近づいて、右クリック。顔を向け続けると診察が進み、終わると蘇生します。"));
        }
        if (pr.job == Job.JOCKEY) bl.add(kv("戦績(騎乗)", pr.rides + "戦 " + pr.rideWins + "勝 3着内" + pr.rideTop3));
        if (pr.job == Job.TRAINER) bl.add(kv("戦績(預かった馬)", pr.trainRuns + "戦 " + pr.trainWins + "勝"));
        { int fl = data().fac.level(me, pr.job);
          bl.add(kv(JobFacility.nameOf(pr.job), "レベル " + fl + " / " + JobFacility.maxLevel()));
          for (Object o : Json.list(data().fair.viewOf(me, now), "active")) {
              Map<String, Object> f = (Map<String, Object>) o;
              if (Json.b(f, "mine", false)) { bl.add(ic(h(Json.str(f, "icon", "") + " " + Json.str(f, "label", "") + " 開催中(あと" + Json.l(f, "leftMin", 0) + "分)"), jobIcon(pr.job))); bl.add(dim(Json.str(f, "summary", "") + "  あなた " + Json.l(f, "my", 0) + "pt")); }
          }
          bl.add(btns(ic(view("施設を見る・強化する", "job:fac"), jobIcon(pr.job)), ic(view("ジョブフェス", "job:fair"), "trophy"))); }
        if (pr.job == Job.FARRIER || pr.job == Job.SCOUT) bl.add(btns(ic(view("依頼ボード(他の人の依頼を引き受ける)", "job:board"), "scroll")));
        if (pr.job == Job.FARRIER) bl.add(btns(ic(view("装備を作る・直す", "job:smith"), "g_shoe")));
        if (pr.job == Job.SCOUT) bl.add(btns(ic(view("野生の馬を探す・捕まえる", "job:scout"), "j_scout")));
        if (pr.job == Job.TRAINER) bl.add(btns(ic(view("預かった馬を調教する", "job:care"), "t_power")));
        bl.add(dim("ジョブチェンジは1日 " + Json.l(j.myView(me, now), "changeMax", 0) + "回まで(きょうはあと " + Json.l(j.myView(me, now), "changeLeft", 0) + "回)。"));
        if (!pr.stats.isEmpty()) {
            bl.add(gap());
            bl.add(h("能力(いまのランクの上限 " + Jobs.statCap(pr.rank) + ")"));
            long wait = Json.l(mv, "specialWaitMin", 0);
            for (String k : pr.job.stats) {
                int v = pr.stats.getOrDefault(k, 0);
                bl.add(kv(Jobs.STAT_LABEL.getOrDefault(k, k), String.valueOf(v)));
                Map<String, Object> b = btn("特訓(" + Money.fmt(Jobs.specialCost(v)) + ")", "babel.job.special", "stat", k);
                if (wait > 0) off(b, "あと" + wait + "分");
                else if (v >= Jobs.statCap(pr.rank)) off(b, "上限です");
                bl.add(btns(b));
            }
            bl.add(dim("能力アイテムは、手に持って「使う」を押します。"));
            List<Map<String, Object>> its = new ArrayList<>();
            for (ItemDef i : Jobs.itemsOf(pr.job)) its.add(dim(ItemNames.ja(i.mc) + " → " + Jobs.STAT_LABEL.getOrDefault(i.stat, i.stat) + " +" + i.gain + "(ランク" + i.minRank + "から)"));
            bl.addAll(its);
            bl.add(btns(btn("手に持ったアイテムを使う", "babel.job.item")));
        }
        { List<SkillDef> sk = Jobs.skillsOf(pr.job);
          int have = 0; for (SkillDef sd : sk) if (pr.skills.contains(sd.id)) have++;
          bl.add(gap());
          bl.add(btns(ic(view("スキル(" + have + " / " + sk.size() + "・残り" + pr.points + "pt)", "job:skills"), jobIcon(pr.job)))); }
        if (pr.job == Job.JOCKEY || pr.job == Job.TRAINER) bl.add(btns(ic(view("ジョブ訓練場(ミニゲームで能力アップ)", "job:train"), "k_gym")));
        // 返事待ちの契約
        List<Object> pend = new ArrayList<>();
        for (Contract c : j.contractsOf(me)) {
            Map<String, Object> cv = j.contractView(c, me);
            if (!Json.b(cv, "canAccept", false)) continue;
            pend.add(p((c.type == CType.TRAINER ? "調教" : "主戦騎手") + "の契約(" + Json.str(cv, "horse", "") + ") 相手: " + Json.str(cv, c.owner.equals(me) ? "proName" : "ownerName", "") + " 条件: " + Json.str(cv, c.state == CState.ACTIVE ? "pendingText" : "valueText", "")));
            pend.add(btns(color(btn("承認する", "babel.job.acpt", "id", c.id), "green"), btn("断る", "babel.job.decl", "id", c.id)));
        }
        if (!pend.isEmpty()) { bl.add(gap()); bl.add(h("返事を待っている契約")); bl.addAll(pend); }
        bl.add(gap());
        bl.add(btns(btn("ジョブを辞める", "babel.job.leave"), btn("閉じる", "babel.job.close")));
        return panel("ジョブ手帳 " + pr.job.label, bl);
    }

    private Map<String, Object> skillsScreen(ServerPlayer pl, Profile pr) {
        List<Object> bl = new ArrayList<>();
        List<SkillDef> sk = Jobs.skillsOf(pr.job);
        bl.add(p("ランクが上がるとスキルポイントがもらえます。前提のスキルを覚えてから、次のスキルへ進みます。すべては覚えきれないので、どれを選ぶかを決めましょう。"));
        bl.add(kv("スキルポイント", String.valueOf(pr.points)));
        Map<String, String> names = new HashMap<>();
        for (SkillDef s : sk) names.put(s.id, s.name);
        for (SkillDef s : sk) {
            boolean have = pr.skills.contains(s.id);
            bl.add(ic(p((have ? "✔ " : "") + s.name + "  (ランク" + s.minRank + "〜 / " + s.cost + "pt" + (s.req.isEmpty() ? "" : " / 前提: " + names.getOrDefault(s.req, s.req)) + ")"), jobIcon(pr.job)));
            bl.add(dim(s.desc));
            if (!have) {
                Map<String, Object> b = btn("覚える", "babel.job.skill", "id", s.id);
                if (pr.rank < s.minRank) off(b, "ランク" + s.minRank + "から");
                else if (!s.req.isEmpty() && !pr.skills.contains(s.req)) off(b, "先に「" + names.getOrDefault(s.req, s.req) + "」");
                else if (pr.points < s.cost) off(b, "ポイント不足");
                bl.add(btns(b));
            }
        }
        bl.add(gap());
        bl.add(btns(btn("スキルを振り直す(" + Money.fmt(TradeSettings.l("job.skill.resetFee")) + ")", "babel.job.skillreset"), view("ジョブ手帳へ", "job")));
        return panel("スキル " + pr.job.label, bl);
    }

    private String where(ServerPlayer from, JobDowns.Down d) {
        String dimNow = ((ServerLevel) from.level()).dimension().identifier().toString();
        String pos = (int) d.x + ", " + (int) d.y + ", " + (int) d.z;
        if (!dimNow.equals(d.dim)) return pos + "(別のディメンション: " + d.dim + ")";
        double dist = Math.sqrt(from.distanceToSqr(d.x, d.y, d.z));
        return pos + "(距離 " + Math.round(dist) + "m)";
    }

    private Map<String, Object> vetScreen(ServerPlayer pl, Profile pr) {
        String me = uid(pl);
        List<Object> bl = new ArrayList<>();
        bl.add(p("倒れて助けを呼んでいる人です。受けると、場所と距離がわかります。近づいて、本人を右クリックして診察します(顔を向け続けると蘇生)。"));
        List<JobDowns.Down> calls = new ArrayList<>(data().downs.calls());
        for (JobDowns.Down d : data().downs.all()) if (d.vet.equals(me) && calls.stream().noneMatch(c -> c.uuid.equals(d.uuid))) calls.add(d);
        if (calls.isEmpty()) bl.add(dim("いま、呼び出しはありません。"));
        long now = ks.now();
        for (JobDowns.Down d : calls) {
            bl.add(h(d.name + " さん"));
            bl.add(kv("場所", where(pl, d)));
            bl.add(kv("残り時間", data().downs.remainingSec(d.uuid, now) + "秒"));
            if (d.vet.equals(me)) bl.add(btns(btn("向かうのをやめる", "babel.job.release", "patient", d.uuid)));
            else bl.add(btns(color(btn("呼び出しを受ける", "babel.job.accept", "patient", d.uuid), "green")));
        }
        bl.add(gap());
        bl.add(btns(view("更新", "job:vet"), view("ジョブ手帳へ", "job")));
        return panel("獣医の呼び出し", bl);
    }

    // ------------------------------------------------------------------ 馬鉄屋・馬探屋・調教師

    private static String idOf(ItemStack st) { return BuiltInRegistries.ITEM.getKey(st.getItem()).toString(); }

    private static int have(ServerPlayer pl, String id) {
        int n = 0;
        net.minecraft.world.entity.player.Inventory inv = pl.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) { ItemStack st = inv.getItem(i); if (!st.isEmpty() && idOf(st).equals(id)) n += st.getCount(); }
        return n;
    }

    /** 材料をそろえて持ち物から取り除く(足りなければ何も取らず false)。 */
    private static boolean takeAll(ServerPlayer pl, Map<String, Integer> need) {
        for (Map.Entry<String, Integer> e : need.entrySet()) if (have(pl, e.getKey()) < e.getValue()) return false;
        net.minecraft.world.entity.player.Inventory inv = pl.getInventory();
        for (Map.Entry<String, Integer> e : need.entrySet()) {
            int left = e.getValue();
            for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
                ItemStack st = inv.getItem(i);
                if (st.isEmpty() || !idOf(st).equals(e.getKey())) continue;
                int n = Math.min(left, st.getCount());
                st.shrink(n); left -= n;
            }
        }
        return true;
    }

    private static String matText(Map<String, Integer> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : m.entrySet()) sb.append(sb.length() == 0 ? "" : "・").append(ItemNames.ja(e.getKey())).append("×").append(e.getValue());
        return sb.toString();
    }

    private boolean benchOnly() { return TradeSettings.i("job.gear.benchOnly") != 0; }

    /** 作業台のそばにいるか(右クリックした作業台がまだあり、近くにいる)。 */
    private boolean atBench(ServerPlayer pl) {
        if (!benchOnly()) return true;
        long[] at = benchAt.get(pl.getUUID());
        if (at == null) return false;
        ServerLevel lv = (ServerLevel) pl.level();
        if (at[3] != lv.dimension().identifier().toString().hashCode()) return false;
        net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos((int) at[0], (int) at[1], (int) at[2]);
        if (pl.distanceToSqr(bp.getX() + 0.5, bp.getY() + 0.5, bp.getZ() + 0.5) > 8 * 8) return false;
        return lv.getBlockState(bp).is(com.keiba.mc.block.ModBlocks.FARRIER_BENCH.get());
    }
    private final Map<UUID, long[]> benchAt = new HashMap<>();

    /** 馬鉄屋の作業台を右クリックした(FarrierBenchBlock から)。馬鉄屋だけが開ける。 */
    public void benchUse(ServerPlayer pl, net.minecraft.core.BlockPos pos) {
        long now = ks.now();
        Profile pr = data().jobs.profile(uid(pl));
        if (!Jobs.enabled() || pr == null || pr.job != Job.FARRIER) {
            ks.bars().toast(pl.getUUID(), "§7馬鉄屋のための作業台です。馬鉄屋のジョブに就いている人だけが使えます", now);
            return;
        }
        ServerLevel lv = (ServerLevel) pl.level();
        benchAt.put(pl.getUUID(), new long[]{pos.getX(), pos.getY(), pos.getZ(), lv.dimension().identifier().toString().hashCode()});
        ks.ui().openJob(pl, "job:bench");
    }

    /** ジョブ訓練場の台を右クリックした(TrainStationBlock から)。 */
    public void trainClick(ServerPlayer pl, ServerLevel lv, net.minecraft.core.BlockPos pos) { ks.train().click(pl, lv, pos); }

    private Map<String, Object> smithScreen(ServerPlayer pl, Profile pr, boolean bench) {
        String me = uid(pl);
        JobCraft c = data().craft;
        boolean save = pr.skills.contains("f_save");
        boolean can = bench || !benchOnly();
        boolean art = data().jobs.sk(me, "art") > 0;
        List<Object> bl = new ArrayList<>();
        bl.add(p("材料と加工代(" + Money.fmt(Jobs.gearCraftCost(pr.rank)) + ")で、馬の装備を作ります。" + (can ? "" : "作れるのは、馬鉄屋の作業台(ふつうの作業台から作れます)の前だけです。") + "作った装備は、マイページの「ジョブ」→「装備」で店に並べたり、馬に着けたりできます。"));
        bl.add(kv("持てる装備", c.gearsOf(me).size() + " / " + c.maxHeld(me)));
        String[] slotName = {"shoe", "蹄鉄", "bit", "ハミ", "saddle", "鞍", "face", "顔まわり", "leg", "脚まわり", "body", "体まわり", "charm", "お守り・飾り"};
        for (int si = 0; si < slotName.length; si += 2) {
            boolean head = false;
            for (GearKind k : GearKind.values()) {
                if (!k.slot.equals(slotName[si])) continue;
                if (!head) { bl.add(gap()); bl.add(h("【" + slotName[si + 1] + "】"));  head = true; }
                Map<String, Integer> need = JobCraft.materials(k, save);
                bl.add(ic(p(k.label + "  (効果 +" + Math.round(Jobs.gearEffect(pr.rank) * (1 + data().jobs.sk(me, "eff")) * 1000) / 10.0 + "%" + (k.minRank > 1 ? " / ランク" + k.minRank + "から" : "") + ")"), gearIcon(k)));
                bl.add(dim(k.desc + "  材料: " + matText(need)));
                Map<String, Object> b = btn("作る", "babel.job.craft", "kind", k.name());
                if (!can) off(b, "作業台で");
                else if (pr.rank < k.minRank) off(b, "ランク" + k.minRank + "から");
                else if (k.art() && !art) off(b, "スキル「細工の技」が必要");
                else for (Map.Entry<String, Integer> e : need.entrySet()) if (have(pl, e.getKey()) < e.getValue()) { off(b, ItemNames.ja(e.getKey()) + "が足りません"); break; }
                bl.add(btns(b));
            }
        }
        List<JobCraft.Gear> mine = c.gearsOf(me);
        boolean any = false;
        for (JobCraft.Gear g : mine) if (g.dur < g.maxDur) {
            if (!any) { bl.add(gap()); bl.add(h("傷んだ装備(自分で直す)")); any = true; }
            bl.add(ic(p(g.kind.label + "  耐久 " + Math.round(g.dur) + " / " + g.maxDur), gearIcon(g.kind)));
            bl.add(btns(btn("直す(" + Money.fmt(c.repairQuote(g.id, me)) + ")", "babel.job.repair", "id", g.id)));
        }
        bl.add(gap());
        bl.add(btns(view("更新", bench ? "job:bench" : "job:smith"), view("ジョブ手帳へ", "job")));
        return panel(bench ? "馬鉄屋の作業台" : "装備づくり", bl);
    }

    private Map<String, Object> scoutScreen(ServerPlayer pl, Profile pr) {
        String me = uid(pl);
        long now = ks.now();
        JobScout s = data().scout;
        List<Object> bl = new ArrayList<>();
        bl.add(p("野生の馬は、マイクラの世界に出ます(管理者が置いた「野生馬のスポーンブロック」のまわり)。望遠鏡で遠くからようすを見て、近づいて右クリックで捕まえます。望遠鏡は競馬協会の受付でもらえます(馬探屋だけが使えます)。"));
        bl.add(kv("望遠鏡で見える距離", Math.round(s.scopeRange(me)) + "m"));
        bl.add(kv("捕まえられる距離", Math.round(s.captureRange(me)) + "m"));
        bl.add(kv("捕まえるときの道具代", Money.fmt(s.captureCost(me, now))));
        List<Object> cv = s.caughtView(me, now);
        bl.add(kv("持っている馬", cv.size() + " / " + s.capacity(me) + "頭"));
        bl.add(gap());
        bl.add(h("捕まえた馬"));
        if (cv.isEmpty()) bl.add(dim("まだ捕まえた馬がいません。"));
        for (Object o : cv) {
            @SuppressWarnings("unchecked") Map<String, Object> w = (Map<String, Object>) o;
            bl.add(ic(p(Json.str(w, "sexLabel", "") + " " + Json.str(w, "age", "") + "歳 " + Json.str(w, "coat", "") + " " + Json.str(w, "styleLabel", "") + " " + Json.str(w, "lineage", "")
                    + (Json.str(w, "rank", "").isEmpty() ? "" : " 素質「" + Json.str(w, "rank", "") + "」")), "horse"));
            Map<String, Object> rb = btn("逃がす", "babel.job.release", "horse", Json.str(w, "id", ""));
            if (!Json.b(w, "canRelease", false)) off(rb, Json.str(w, "releaseNote", ""));
            bl.add(btns(color(rb, "red")));
        }
        bl.add(dim("売る・セリに出すのは、タブレットの「セール」「売買サイト」か、マイページからできます(捕まえた馬は、野生馬専用のセリにも出せます)。"));
        bl.add(gap());
        bl.add(btns(view("更新", "job:scout"), view("ジョブ手帳へ", "job")));
        return panel("野生の馬(馬探屋)", bl);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> boardScreen(ServerPlayer pl, Profile pr) {
        String me = uid(pl);
        long now = ks.now();
        Map<String, Object> bv = data().board.viewOf(me, now);
        List<Object> bl = new ArrayList<>();
        bl.add(p("馬主が出した依頼を引き受けて、報酬を受け取ります(手数料 " + Json.l(bv, "feePct", 0) + "%)。依頼を出すのは、マイページの「ジョブ→依頼ボード」からです。"));
        List<Object> open = Json.list(bv, "open");
        if (open.isEmpty()) bl.add(dim("いま引き受けられる依頼はありません。"));
        for (Object o : open) {
            Map<String, Object> r = (Map<String, Object>) o;
            bl.add(gap());
            bl.add(ic(h(Json.str(r, "what", "") + (Json.l(r, "minRank", 1) > 1 ? "(ランク" + Json.l(r, "minRank", 1) + "以上)" : "")), "GEAR".equals(Json.str(r, "type", "")) ? "g_shoe" : "j_scout"));
            bl.add(kv("依頼主", Json.str(r, "owner", "") + (Json.b(r, "npc", false) ? "(街の依頼)" : " さん") + (Json.b(r, "toMe", false) ? "  ★あなたへ指名" : "")));
            bl.add(kv("受け取り", Money.fmt(Json.l(r, "pay", 0)) + "  あと" + Json.l(r, "leftMin", 0) / 60 + "時間"));
            String rid = Json.str(r, "id", "");
            if (!Json.b(r, "canTake", false)) { bl.add(dim("ランクが足りません。")); continue; }
            if ("APPRAISE".equals(Json.str(r, "type", ""))) { bl.add(btns(color(btn("鑑定して引き受ける", "babel.job.bdapp", "id", rid), "green"))); continue; }
            if ("HUNT".equals(Json.str(r, "type", ""))) { bl.add(btns(color(btn("条件に合う馬を渡して引き受ける", "babel.job.bdhunt", "id", rid), "green"))); bl.add(dim("捕まえた馬のうち、条件に合う中で素質の低い馬から渡します(選びたいときはマイページから)。")); continue; }
            boolean any = false;
            for (JobCraft.Gear g : data().craft.gearsOf(me)) {
                if (!g.horseId.isEmpty() || g.broken() || !g.kind.name().equals(Json.str(r, "kind", "")) || g.makerRank < Json.l(r, "minRank", 1)) continue;
                any = true;
                bl.add(btns(ic(btn("納める: " + g.kind.label + " ランク" + g.makerRank + "作・耐久" + Math.round(g.dur), "babel.job.bdgear", "id", rid, "gear", g.id), gearIcon(g.kind))));
            }
            if (!any) bl.add(dim("条件に合う装備を持っていません(「装備を作る」で作れます)。"));
        }
        bl.add(gap());
        bl.add(btns(view("更新", "job:board"), view("ジョブ手帳へ", "job")));
        return panel("依頼ボード", bl);
    }

    /** ジョブ施設: 自分のジョブの施設レベルと効果、強化ボタン。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> facScreen(ServerPlayer pl, Profile pr) {
        String me = uid(pl);
        List<Object> bl = new ArrayList<>();
        bl.add(p("お金を払って専用施設のレベルを上げると、そのジョブで働くときの効果が上がります(レベルNにはランクN以上が必要)。施設はジョブを辞めても残ります。"));
        for (Object o : data().fac.viewOf(me)) {
            Map<String, Object> f = (Map<String, Object>) o;
            bl.add(gap());
            bl.add(ic(h(Json.str(f, "name", "") + "  レベル " + Json.l(f, "level", 0) + " / " + Json.l(f, "max", 0) + "(" + Json.str(f, "jobLabel", "") + ")"), Json.str(f, "icon", "j_vet")));
            for (Object e : Json.list(f, "effects")) bl.add(dim("・" + e));
            if (f.containsKey("nextCost")) {
                StringBuilder nx = new StringBuilder();
                for (Object e : Json.list(f, "nextEffects")) nx.append(nx.length() > 0 ? "・" : "").append(e);
                bl.add(dim("次のレベル: " + nx));
                if (Json.b(f, "canUpgrade", false)) bl.add(btns(color(btn("強化する(" + Money.fmt(Json.l(f, "nextCost", 0)) + ")", "babel.job.facup", "job", Json.str(f, "job", "")), "green")));
                else bl.add(dim(Json.str(f, "reason", "")));
            }
        }
        bl.add(gap());
        bl.add(btns(view("更新", "job:fac"), view("ジョブ手帳へ", "job")));
        return panel("ジョブ施設", bl);
    }

    /** ジョブフェス: 開催中のミニイベントと、次の予定、最近の結果。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> fairScreen(ServerPlayer pl, Profile pr) {
        String me = uid(pl);
        Map<String, Object> fv = data().fair.viewOf(me, ks.now());
        List<Object> bl = new ArrayList<>();
        bl.add(p("ジョブごとに定期的に開くミニイベントです。期間中は経験値ボーナスと専用の効果が効き、仕事をした分がポイントになって、終わると上位3人が表彰されます。"));
        List<Object> act = Json.list(fv, "active");
        if (act.isEmpty()) bl.add(dim("いま開催中のフェスはありません。"));
        for (Object o : act) {
            Map<String, Object> f = (Map<String, Object>) o;
            bl.add(gap());
            bl.add(ic(h(Json.str(f, "icon", "") + " " + Json.str(f, "label", "") + "(" + Json.str(f, "jobLabel", "") + ")  あと" + Json.l(f, "leftMin", 0) + "分"), jobIcon(Job.of(Json.str(f, "job", "")) == null ? pr.job : Job.of(Json.str(f, "job", "")))));
            bl.add(dim(Json.str(f, "summary", "")));
            if (Json.b(f, "mine", false)) bl.add(kv("あなたのポイント", Json.l(f, "my", 0) + "pt" + (Json.l(f, "myRank", 0) > 0 ? "(" + Json.l(f, "myRank", 0) + "位)" : "") + "  経験値 +" + Math.round(Json.d(f, "xpPct", 0)) + "%"));
            for (Object t : Json.list(f, "top")) { Map<String, Object> tm = (Map<String, Object>) t; bl.add(kv(Json.l(tm, "rank", 0) + "位  " + Json.str(tm, "name", ""), Json.l(tm, "pts", 0) + "pt")); }
        }
        bl.add(gap());
        bl.add(h("次のフェス"));
        for (Object o : Json.list(fv, "next")) { Map<String, Object> n = (Map<String, Object>) o; long m = Json.l(n, "inMin", -1); bl.add(kv(Json.str(n, "icon", "") + " " + Json.str(n, "label", "") + "(" + Json.str(n, "jobLabel", "") + ")", m < 0 ? "まもなく" : "約" + m + "分後")); }
        bl.add(gap());
        bl.add(btns(view("更新", "job:fair"), view("ジョブ手帳へ", "job")));
        return panel("ジョブフェス", bl);
    }

    private Map<String, Object> careScreen(ServerPlayer pl, Profile pr) {
        String me = uid(pl);
        List<Object> bl = new ArrayList<>();
        bl.add(p("預かっている馬を調教します。牧場の設備は馬主のものを使います。やるたびに経験値が入ります。エサは、マイページの「ジョブ」からあげられます。"));
        boolean any = false;
        for (Contract c : data().jobs.contractsOf(me)) {
            if (c.state != CState.ACTIVE || c.type != CType.TRAINER || !c.pro.equals(me)) continue;
            Horse hh = data().horse(c.horseId);
            if (hh == null) continue;
            any = true;
            bl.add(gap());
            bl.add(ic(h(hh.name + "  (馬主 " + Players.nameOf(data(), c.owner) + ")"), "horse"));
            List<Map<String, Object>> row = new ArrayList<>();
            for (Training.Kind k : Training.Kind.values()) row.add(ic(btn(k.label, "babel.job.train", "horse", hh.id, "kind", k.name()), trainIcon(k)));
            for (int i = 0; i < row.size(); i += 3) bl.add(btns(row.subList(i, Math.min(row.size(), i + 3)).toArray(new Map[0])));
        }
        if (!any) bl.add(dim("預かっている馬はいません。"));
        bl.add(gap());
        bl.add(btns(view("ジョブ手帳へ", "job")));
        return panel("預かった馬", bl);
    }

    private Map<String, Object> downScreen(ServerPlayer pl) {
        String me = uid(pl);
        JobDowns.Down d = data().downs.get(me);
        List<Object> bl = new ArrayList<>();
        long left = data().downs.remainingSec(me, ks.now());
        bl.add(h("倒れています"));
        bl.add(p("動けません。獣医に助けを求めるか、諦めるか選んでください。獣医が近くに来て、あなたを右クリックして診察すると、起き上がれます。"));
        bl.add(kv("残り時間", left + "秒(過ぎると、ふつうの死亡になります)"));
        if (d != null && !d.vet.isEmpty()) bl.add(p("獣医の " + d.vetName + " さんが向かっています。"));
        else if (d != null && d.calledMs > 0) bl.add(p("獣医に知らせました。受けてくれるのを待っています。"));
        bl.add(gap());
        bl.add(btns(color(btn("獣医を呼ぶ", "babel.job.call"), "green"), color(btn("諦める(ふつうの死亡)", "babel.job.giveup"), "red")));
        bl.add(dim("トーテムを持っていれば、倒れる前に使われて、その場で起き上がります。"));
        return panel("ダウン", bl);
    }

    // ------------------------------------------------------------------ 操作

    public Map<String, Object> action(ServerPlayer pl, String action, Map<String, Object> a) {
        Jobs j = data().jobs;
        String me = uid(pl);
        long now = ks.now();
        String act = action.startsWith("babel.job.") ? action.substring("babel.job.".length()) : action;
        if (data().downs.isDown(me) && !act.equals("call") && !act.equals("giveup")) return res("", true, "job");
        switch (act) {
            case "close": return Json.map("msg", "", "ok", true, "next", "!close", "nextArg", "");
            case "join": { Res r = j.join(me, Job.of(Json.str(a, "job", "")), now); return res(r.msg, r.ok, "job"); }
            case "leave": { Res r = j.leave(me, now); return res(r.msg, r.ok, "job"); }
            case "special": { Res r = j.specialTrain(me, Json.str(a, "stat", ""), new Rng(now ^ me.hashCode()), now); return res(r.msg, r.ok, "job"); }
            case "skill": { Res r = j.learnSkill(me, Json.str(a, "id", "")); return res(r.msg, r.ok, "job"); }
            case "acpt": { Res r = j.accept(Json.str(a, "id", ""), me, now); return res(r.msg, r.ok, "job"); }
            case "decl": { Res r = j.decline(Json.str(a, "id", ""), me, now); return res(r.msg, r.ok, "job"); }
            case "item": return useHeldItem(pl);
            case "skillreset": { Res r = j.resetSkills(me); return res(r.msg, r.ok, "job:skills"); }
            case "craft": {
                Profile pr = j.profile(me);
                GearKind k; try { k = GearKind.valueOf(Json.str(a, "kind", "")); } catch (IllegalArgumentException e) { return res("その装備はありません", false, "job:smith"); }
                if (pr == null || pr.job != Job.FARRIER) return res("馬鉄屋だけが作れます", false, "job");
                String back = atBench(pl) && benchOnly() ? "job:bench" : "job:smith";
                if (benchOnly() && !atBench(pl)) return res("装備は、馬鉄屋の作業台の前でしか作れません", false, "job:smith");
                Map<String, Integer> need = JobCraft.materials(k, pr.skills.contains("f_save"));
                for (Map.Entry<String, Integer> e : need.entrySet()) if (have(pl, e.getKey()) < e.getValue()) return res(ItemNames.ja(e.getKey()) + "が足りません(" + matText(need) + ")", false, back);
                Res r = data().craft.craft(me, k, now);
                if (r.ok) { takeAll(pl, need); Snd.play(pl.level(), pl.getX(), pl.getY(), pl.getZ(), "block.anvil.use", 0.6F, 1.2F); }   // 上で足りることを確かめてあるので、ここは必ず取れる
                return res(r.msg, r.ok, back);
            }
            case "repair": { Res r = data().craft.repair(me, Json.str(a, "id", ""), me, now); return res(r.msg, r.ok, atBench(pl) && benchOnly() ? "job:bench" : "job:smith"); }
            case "bdapp": { Res r = data().board.fulfillAppraise(me, Json.str(a, "id", ""), now); return res(r.msg, r.ok, "job:board"); }
            case "bdhunt": {   // 条件に合う中で、素質が低い馬から渡す
                JobBoard.Req rq = data().board.get(Json.str(a, "id", ""));
                if (rq == null) return res("その依頼はありません", false, "job:board");
                Horse pick = null;
                for (Horse h : data().horsesOf(me)) {
                    if (h.deceased || !h.caught || !h.saleRef.isEmpty() || !h.clubId.isEmpty()) continue;
                    if (JobBoard.huntCheck(h, rq.sex, rq.style, rq.growth, rq.minQ) != null) continue;
                    if (pick == null || h.wildQ < pick.wildQ) pick = h;
                }
                if (pick == null) return res("条件に合う、捕まえた馬がいません", false, "job:board");
                Res r = data().board.fulfillHunt(me, rq.id, pick.id, now);
                return res(r.msg, r.ok, "job:board");
            }
            case "facup": { Res r = data().fac.upgrade(me, Job.of(Json.str(a, "job", "")), now); return res(r.msg, r.ok, "job:fac"); }
            case "bdgear": { Res r = data().board.fulfillGear(me, Json.str(a, "id", ""), Json.str(a, "gear", ""), now); return res(r.msg, r.ok, "job:board"); }
            case "capture": return ks.wild().captureAction(pl, Json.str(a, "id", ""));
            case "release": {
                String hid = Json.str(a, "horse", "");
                if (hid.isEmpty()) { data().downs.release(me, Json.str(a, "patient", "")); return res("向かうのをやめました", true, "job:vet"); }
                Res r = data().scout.release(me, hid, now);
                if (r.ok) ks.ranch().despawnEntity(hid);
                return res(r.msg, r.ok, "job:scout");
            }
            case "wfill": case "wreroll": case "wdel": case "wadd": case "wov": case "wovclr": return ks.wild().adminAction(pl, act, a);
            case "pdr": case "pdgather": return ks.paddock().action(pl, act, a);
            case "tg": case "tabort": case "tclose": return ks.train().action(pl, act, a);
            case "train": {
                Training.Kind k; try { k = Training.Kind.valueOf(Json.str(a, "kind", "")); } catch (IllegalArgumentException e) { return res("その訓練はありません", false, "job:care"); }
                Ranch.Res r; Ranch core = ks.web() == null ? null : ks.web().ranch();
                if (core == null) return res("Webの機能が動いていないため、いまは調教できません", false, "job:care");
                synchronized (core) { r = core.trainBy(me, Json.str(a, "horse", ""), k, now); }
                return res(r.message, r.ok, "job:care");
            }
            case "call": return call(pl);
            case "giveup": return giveUp(pl);
            case "accept": return acceptCall(pl, Json.str(a, "patient", ""));
            default: return res("そのボタンは使えません", false, "job");
        }
    }

    private Map<String, Object> useHeldItem(ServerPlayer pl) {
        ItemStack st = pl.getMainHandItem();
        if (st == null || st.isEmpty()) return res("手にアイテムを持ってください", false, "job");
        String id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
        Res r = data().jobs.useItem(uid(pl), id, st.getCount(), ks.now());
        if (!r.ok) return res(r.msg, false, "job");
        try { st.shrink(Integer.parseInt(r.id)); } catch (RuntimeException e) { /* 数が読めないときは減らさない */ }
        return res(r.msg, true, "job");
    }

    // ------------------------------------------------------------------ ダウン(獣医)

    private List<String> onlineVets() {
        List<String> l = new ArrayList<>();
        for (ServerPlayer o : ks.server().getPlayerList().getPlayers()) if (data().jobs.is(uid(o), Job.VET) && !data().downs.isDown(uid(o))) l.add(uid(o));
        return l;
    }

    // ------------------------------------------------------------------ ダウンの専用画面(タブレットは使わない)

    private final Map<String, Long> downPushed = new HashMap<>();
    private long downEv;

    /** ダウンの専用画面(DownScreen)へ、いまの状態を送る。倒れていなければ「終わり」を送って画面を閉じさせる。 */
    public void pushDown(ServerPlayer pl, String msg, boolean ok) {
        String me = uid(pl);
        long now = ks.now();
        JobDowns.Down d = data().downs.get(me);
        Map<String, Object> vm = new LinkedHashMap<>();
        if (d == null) {
            vm.put("active", false);
            downPushed.remove(me);
        } else {
            vm.put("active", true);
            vm.put("leftMs", data().downs.remainingMs(me, now));
            vm.put("totalMs", data().downs.totalMs(me));
            vm.put("called", d.calledMs > 0);
            vm.put("vet", d.vetName);
            vm.put("vetsOnline", (long) onlineVets().size());
            vm.put("msg", msg == null ? "" : msg);
            vm.put("ok", ok);
            vm.put("evN", ++downEv);
            downPushed.put(me, now);
        }
        ks.ui().push(pl, "down", vm);
    }

    /** ダウン画面の操作(獣医を呼ぶ・諦める)。ほかの操作は受けない。 */
    public void downAction(ServerPlayer pl, String act) {
        String me = uid(pl);
        if (!data().downs.isDown(me)) { pushDown(pl, "", true); return; }
        if (act.equals("giveup")) { dieNormally(pl); pushDown(pl, "", true); return; }
        if (act.equals("call")) {
            long now = ks.now();
            Res r = data().downs.call(me, onlineVets(), now);
            if (r.ok) for (String v : onlineVets()) data().log.add(v, "job", "🚑 " + pl.getGameProfile().name() + " さんが倒れて、助けを呼んでいます(ジョブ手帳→呼び出しを見る)", now);
            pushDown(pl, r.msg, r.ok);
            return;
        }
        pushDown(pl, "", true);   // 状態の取り直し
    }

    private Map<String, Object> call(ServerPlayer pl) {
        String me = uid(pl);
        long now = ks.now();
        Res r = data().downs.call(me, onlineVets(), now);
        if (r.ok) {
            for (String v : onlineVets()) data().log.add(v, "job", "🚑 " + pl.getGameProfile().name() + " さんが倒れて、助けを呼んでいます(ジョブ手帳→呼び出しを見る)", now);
            return res(r.msg, true, "job");
        }
        return res(r.msg, false, "job");
    }

    private Map<String, Object> giveUp(ServerPlayer pl) {
        dieNormally(pl);
        return Json.map("msg", "", "ok", true, "next", "!close", "nextArg", "");
    }

    private Map<String, Object> acceptCall(ServerPlayer pl, String patient) {
        long now = ks.now();
        Res r = data().downs.accept(uid(pl), patient, now);
        if (!r.ok) return res(r.msg, false, "job:vet");
        JobDowns.Down d = data().downs.get(patient);
        if (d != null) {
            data().log.add(uid(pl), "job", "🚑 " + d.name + " さんの場所: " + where(pl, d), now);
            data().log.add(patient, "job", "🚑 獣医の " + Players.nameOf(data(), uid(pl)) + " さんが向かっています", now);
        }
        return res(r.msg, true, "job:vet");
    }

    /** ダウンをやめて、ふつうに死なせる(諦めた・時間切れ)。 */
    public void dieNormally(ServerPlayer pl) {
        data().downs.remove(uid(pl));
        letDie.add(pl.getUUID());
        pl.removeEffect(MobEffects.SLOWNESS);
        pl.kill((ServerLevel) pl.level());
    }

    /** 死ぬとき: ダウンにするか(true)、ふつうに死なせるか(false)。環境の死(溶岩・窒息・奈落など)はふつうの死。 */
    public boolean shouldDown(ServerPlayer pl) {
        if (!JobDowns.enabled()) return false;
        if (letDie.remove(pl.getUUID())) return false;
        if (pl.isCreative() || pl.isSpectator()) return false;
        return !data().downs.isDown(uid(pl));
    }

    public void downNow(ServerPlayer pl) {
        long now = ks.now();
        pl.setHealth(1.0F);
        pl.clearFire();
        pl.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20 * 30, 6, true, false));
        pl.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 20 * 30, 3, true, false));
        data().downs.start(uid(pl), pl.getGameProfile().name(), ((ServerLevel) pl.level()).dimension().identifier().toString(), pl.getX(), pl.getY(), pl.getZ(), now);
        data().log.add(uid(pl), "job", "倒れました。獣医を呼ぶか、諦めるか選んでください", now);
        ks.bank().onFall(pl); ks.bank().markPenalized(pl);   // 倒れたときに所持金の一部を落とす(諦めて死んでも二重には取らない)
        pushDown(pl, "", true);   // 専用のダウン画面(タブレットではない。閉じられない)
    }

    /** 倒れた人の中から、環境などで死んだ・ログアウトした人を片づける。 */
    public void forget(ServerPlayer pl) {
        data().downs.remove(uid(pl));
        downPushed.remove(uid(pl));
        letDie.remove(pl.getUUID());
        treats.remove(uid(pl)); treats.values().removeIf(t -> t.patient.equals(uid(pl)));
        ks.train().forget(pl);
    }

    public boolean isDown(ServerPlayer pl) { return data().downs.isDown(uid(pl)); }

    /** 0.5秒ごと: ダウンの維持・時間切れ・蘇生の長押し。 */
    public void tick(long now) {
        if (lastTick == 0) lastTick = now;
        double dt = Math.min(2.0, (now - lastTick) / 1000.0);
        lastTick = now;
        try { ks.train().tick(now); } catch (RuntimeException e) { /* 訓練場の進行の失敗で、ほかを止めない */ }
        JobDowns dn = data().downs;
        List<JobDowns.Down> all = dn.all();
        if (all.isEmpty()) { treats.clear(); return; }
        Map<String, ServerPlayer> online = new HashMap<>();
        for (ServerPlayer o : ks.server().getPlayerList().getPlayers()) online.put(uid(o), o);
        for (JobDowns.Down d : dn.takeExpired(now)) {   // 時間切れ → ふつうの死亡
            ServerPlayer pl = online.get(d.uuid);
            if (pl != null) { downPushed.remove(d.uuid); try { pushDown(pl, "", true); } catch (RuntimeException e) { /* 画面を閉じる知らせの失敗で死亡を止めない */ } letDie.add(pl.getUUID()); pl.removeEffect(MobEffects.SLOWNESS); pl.kill((ServerLevel) pl.level()); }
        }
        for (JobDowns.Down d : all) {
            ServerPlayer pt = online.get(d.uuid);
            if (pt == null) { dn.remove(d.uuid); continue; }
            if (!dn.isDown(d.uuid)) continue;
            if (pt.getHealth() > 1.5F) pt.setHealth(1.0F);
            pt.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 6, true, false));
            pt.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, true, false));   // 倒れている人は光って見える(獣医が見つけやすい)
            dn.update(d.uuid, pt.getX(), pt.getY(), pt.getZ());
            // 2秒ごとに画面へ状態を送り直す(秒数のずれ直し。画面が何かの拍子に消えていたら、これで開き直る)
            if (now - downPushed.getOrDefault(d.uuid, 0L) >= 2000L) { try { pushDown(pt, "", true); } catch (RuntimeException e) { /* 次の回に */ } }
        }
        tickTreatments(online, dt, now);
    }

    // ------------------------------------------------------------------ 診察(倒れた人を右クリックして、顔を向け続ける)

    private static final class Treat {
        final String patient; double progress, away; long startMs;
        Treat(String p, long now) { patient = p; startMs = now; }
    }
    private final Map<String, Treat> treats = new HashMap<>();

    /** 獣医がこの患者に届く距離。 */
    private double vetRange(String vet) { return TradeSettings.get("job.vet.range") + data().jobs.sk(vet, "range"); }

    private boolean reach(ServerPlayer vet, ServerPlayer pt) {
        if (!vet.level().dimension().equals(pt.level().dimension())) return false;
        double r = vetRange(uid(vet));
        return vet.distanceToSqr(pt) <= r * r;
    }

    /** 獣医が倒れた人を見ているか(視線が患者の方を向いている)。 */
    private static boolean looking(ServerPlayer vet, ServerPlayer pt) {
        net.minecraft.world.phys.Vec3 eye = vet.getEyePosition();
        net.minecraft.world.phys.Vec3 to = pt.position().add(0, pt.getBbHeight() * 0.5, 0).subtract(eye);
        double len = to.length();
        if (len < 0.8) return true;
        return vet.getLookAngle().dot(to.scale(1.0 / len)) >= 0.72;
    }

    /** 倒れた人を右クリックしたとき(JobEvents から)。診察を始める。 */
    public void treatClick(ServerPlayer vet, ServerPlayer pt) {
        long now = ks.now();
        String v = uid(vet), pu = uid(pt);
        if (!JobDowns.enabled() || !data().downs.isDown(pu)) return;
        if (data().downs.isDown(v)) return;
        Res c = data().downs.canRevive(v, pu);
        if (!c.ok) { ks.bars().toast(vet.getUUID(), "§c" + c.msg, now); return; }
        if (!reach(vet, pt)) { ks.bars().toast(vet.getUUID(), "§cもう少し近づいてください", now); return; }
        Treat cur = treats.get(v);
        if (cur != null && cur.patient.equals(pu)) { ks.bars().toast(vet.getUUID(), "§e診察中です。顔を向けたまま、そのままで", now); return; }
        treats.put(v, new Treat(pu, now));
        Res st = data().downs.stabilize(v, pu);
        String note = st.msg.isEmpty() ? "" : "(" + st.msg + ")";
        ks.bars().toast(vet.getUUID(), "§e診察を始めました。顔を向け続けてください" + note, now);
        ks.bars().toast(pt.getUUID(), "§a獣医の " + vet.getGameProfile().name() + " さんが診てくれています", now);
        Snd.play(pt.level(), pt.getX(), pt.getY(), pt.getZ(), "block.amethyst_block.chime", 0.8F, 1.2F);
    }

    private void tickTreatments(Map<String, ServerPlayer> online, double dt, long now) {
        if (treats.isEmpty()) return;
        for (Iterator<Map.Entry<String, Treat>> it = treats.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Treat> e = it.next();
            Treat t = e.getValue();
            ServerPlayer vet = online.get(e.getKey()), pt = online.get(t.patient);
            if (vet == null || pt == null || !data().downs.isDown(t.patient) || data().downs.isDown(e.getKey()) || !data().jobs.is(e.getKey(), Job.VET)) { it.remove(); continue; }
            boolean ok = reach(vet, pt) && looking(vet, pt);
            if (!ok) {
                t.away += dt;
                if (t.away > 2.0) { ks.bars().toast(vet.getUUID(), "§c診察が途切れました。もう一度、患者を右クリックしてください", now); it.remove(); continue; }
                ks.bars().toast(vet.getUUID(), "§c患者に顔を向けて、近づいてください", now);
                continue;
            }
            t.away = 0;
            double need = data().jobs.reviveSecondsOf(e.getKey(), data().jobs.has(e.getKey(), "v_fast"), now);
            t.progress += dt;
            int pct = (int) Math.min(100, Math.round(t.progress / need * 100));
            int bars = pct / 10;
            String bar = "§a" + "▮".repeat(bars) + "§7" + "▯".repeat(10 - bars);
            ks.bars().toast(vet.getUUID(), "§e診察中 " + bar + " §e" + pct + "%", now);
            ks.bars().toast(pt.getUUID(), "§a獣医が診てくれています " + pct + "%", now);
            ((ServerLevel) pt.level()).sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, pt.getX(), pt.getY() + 1.0, pt.getZ(), 3, 0.35, 0.4, 0.35, 0.0);
            if (t.progress >= need) { it.remove(); revive(vet, pt, now); }
        }
    }

    private void revive(ServerPlayer vet, ServerPlayer pt, long now) {
        Res r = data().downs.revive(uid(vet), uid(pt), now);
        treats.values().removeIf(t -> t.patient.equals(uid(pt)));
        if (r.ok) ks.bank().forget(pt);   // 起き上がったら、次に倒れたときはまた没収
        if (!r.ok) { ks.bars().toast(vet.getUUID(), "§c" + r.msg, now); return; }
        double frac = 0.4;
        try { frac = Integer.parseInt(r.id) / 100.0; } catch (RuntimeException e) { /* 既定の4割 */ }
        pt.removeEffect(MobEffects.SLOWNESS);
        pt.removeEffect(MobEffects.WEAKNESS);
        pt.removeEffect(MobEffects.GLOWING);
        try { pushDown(pt, "", true); } catch (RuntimeException e) { /* 画面を閉じる知らせの失敗で蘇生を止めない */ }
        // 獣医のスキルによる、蘇生のあとの手当て
        { String vu = uid(vet); Jobs jj = data().jobs;
          int regen = (int) Math.round(jj.sk(vu, "regen")), absorb = (int) Math.round(jj.sk(vu, "absorb")), res = (int) Math.round(jj.sk(vu, "res"));
          if (regen > 0) pt.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * regen, 1, false, true));
          if (absorb > 0) pt.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 20 * absorb, 1, false, true));
          if (res > 0) pt.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 20 * res, 0, false, true)); }
        pt.setHealth((float) Math.max(2.0, pt.getMaxHealth() * frac));
        ks.bars().toast(pt.getUUID(), "§a獣医の " + vet.getGameProfile().name() + " さんに助けてもらいました", now);
        ks.bars().toast(vet.getUUID(), "§a" + pt.getGameProfile().name() + " さんを助けました", now);
    }
}
