package com.keiba.mc.world;

import com.keiba.core.*;
import com.keiba.core.RaceInstance.State;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * 競馬場の大型ビジョン。内馬場の壁に、バニラの「テキスト表示(text_display)」エンティティを重ねて文字を映す。
 * レース前は出走馬ごとの単勝オッズと人気、レース後は最終着順(タイム・着差・配当)。内容は VisionBoard(コア)が決める。
 * 近くにプレイヤーがいるときだけ、内容が変わったときだけ更新する。表示エンティティはコマンド(summon / data modify)で作る。
 */
public final class VisionService {
    private final KeibaServer ks;
    private final Map<String, String> last = new HashMap<>();
    private final Map<String, Long> lastAt = new HashMap<>();
    /** 内容が変わらなくても、これだけ経ったら作り直しを試す(表示が消えていた場合の復旧) */
    private static final long REFRESH_MS = 30_000;
    private static final double RANGE = 128;

    public VisionService(KeibaServer ks) { this.ks = ks; }

    // ------------------------------------------------------------------ 位置と向き

    /** ビジョン前の位置・向き。建築時に spots に保存してある("vision"=壁の手前のブロック、"vision_dir"=壁から観客席へ向く水平方向)。 */
    private static final class Geo {
        double x, y, z;       // 壁の手前の中心(ブロック中心)
        int dx, dz;           // 壁から客席側へ向く向き(単位ベクトル)
        double rx, rz;        // 客席から見て右へ向く向き
        float yaw;
    }

    private static Geo geo(Venue v) {
        int[] p = v.spots.get("vision"), d = v.spots.get("vision_dir");
        if (p == null || p.length < 3 || d == null || d.length < 3) return null;
        Geo g = new Geo();
        g.dx = Integer.signum(d[0]); g.dz = Integer.signum(d[2]);
        if (g.dx == 0 && g.dz == 0) return null;
        g.x = p[0] + 0.5 - g.dx * 0.40; g.y = p[1]; g.z = p[2] + 0.5 - g.dz * 0.40;
        int[] r = VisionLayout.right(g.dx, g.dz);
        g.rx = r[0]; g.rz = r[1];
        g.yaw = VisionLayout.yaw(g.dx, g.dz);
        return g;
    }

    // ------------------------------------------------------------------ 周期処理(1秒ごと)

    public void tick(long now) {
        for (Venue v : ks.data().venues.values()) {
            if (!VenueGeometry.ready(v)) continue;   // 建築の途中・未建設には出さない
            Geo g = geo(v);
            if (g == null) continue;
            ServerLevel lv = ks.levelOf(v);
            if (lv == null || !nearPlayer(lv, g)) continue;
            update(lv, v, g, boardFor(v, now));
        }
    }

    private boolean nearPlayer(ServerLevel lv, Geo g) {
        for (ServerPlayer p : lv.players()) {
            double dx = p.getX() - g.x, dz = p.getZ() - g.z;
            if (Math.abs(p.getY() - g.y) < 80 && dx * dx + dz * dz < RANGE * RANGE) return true;
        }
        return false;
    }

    /** いまビジョンに映すレース: 発走前〜レース中を優先、なければ結果発表中、なければ出走登録中。 */
    VisionBoard.Board boardFor(Venue v, long now) {
        Scheduler sch = ks.scheduler();
        RaceInstance live = null, done = null, reg = null;
        for (RaceInstance i : sch.activeOf(v.id)) {
            if (i.state.ordinal() >= State.PREP.ordinal() && i.state.ordinal() <= State.RACING.ordinal()) { if (live == null) live = i; }
            else if (i.state == State.RESULT || i.state == State.RETURN) { if (done == null || i.openMs > done.openMs) done = i; }
            else if (i.state == State.REGISTRATION) { if (reg == null) reg = i; }
        }
        RaceInstance pick = live != null ? live : done != null ? done : reg;
        if (pick == null) return new VisionBoard.Board();
        RaceDef def = ks.data().races.get(pick.raceId);
        return VisionBoard.build(pick, def, v, sch.prepared(pick.id), sch.remaining(pick, now), sch.bettingOpen(pick, now));
    }

    // ------------------------------------------------------------------ 表示

    private void update(ServerLevel lv, Venue v, Geo g, VisionBoard.Board b) {
        String sig = b.signature();
        long nowMs = System.currentTimeMillis();
        if (sig.equals(last.get(v.id)) && nowMs - lastAt.getOrDefault(v.id, 0L) < REFRESH_MS) return;
        last.put(v.id, sig); lastAt.put(v.id, nowMs);
        String dim = lv.dimension().identifier().toString();
        try {
            // 表示の置き場所のチャンクが読み込まれていないと、summon が黙って失敗する(地下競馬場で何も映らない原因になる)ので、先に読み込む
            lv.getChunk((int) Math.floor(g.x) >> 4, (int) Math.floor(g.z) >> 4);
        } catch (RuntimeException ignored) {
        }
        for (VisionLayout.Slot s : VisionLayout.layout(b)) {
            double x = g.x + g.rx * s.off, z = g.z + g.rz * s.off, y = g.y + s.dy;
            run(VisionLayout.summon(dim, v.id, s.name, x, y, z, s.scale, s.align, g.yaw));
            run(VisionLayout.setText(dim, v.id, s.name, VisionLayout.compSnbt(s.lines, s.colors)));
        }
    }

    private void run(String cmd) {
        MinecraftServer server = ks.server();
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
        } catch (RuntimeException e) {
            // 読み込まれていない場所などでは失敗してよい(次の更新でやり直す)
        }
    }

    /** ビジョンの表示を全部消す(競馬場を作り直すとき)。 */
    public static void clear(ServerLevel lv, Venue v) {
        MinecraftServer server = lv.getServer();
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                    VisionLayout.killAll(lv.dimension().identifier().toString(), v.id));
        } catch (RuntimeException ignored) { }
    }

    /** 全競馬場の表示を作り直させる(再読み込みなどのあと)。 */
    public void forget() { last.clear(); lastAt.clear(); }
}
