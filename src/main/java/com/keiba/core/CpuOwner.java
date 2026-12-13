package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * コンピューター馬主(CPU馬主)。管理サイトで作り、能力・特徴・好み・金持ち度・冠名・牧場を決める。
 * 馬の持ち主としては "cpu:<id>" というUUIDで現れる(財布・馬の ownerUuid)。
 */
public final class CpuOwner {
    public static final String PREFIX = "cpu:";

    /** 馬の区分。所有上限はそれぞれ別に数える。 */
    public enum Cat {
        FOAL("幼駒"), RACER("競走馬"), STALLION("牡馬(種牡馬)"), MARE("繁殖牝馬");
        public final String label;
        Cat(String l) { label = l; }
    }

    public String id = "";
    public String name = "名無しの馬主";
    /** 冠名(馬の名前の頭につく。例「メイショウ」) */
    public String crown = "";
    public String ranchName = "";
    public boolean enabled = true;

    // ---- 馬主としての能力(0〜100)
    /** 目利き: 馬の能力・価値を見抜く力。低いと価値を見誤る */
    public int eye = 50;
    /** 判断力: 引退・入れ替え・出走の判断の上手さ */
    public int judge = 50;
    /** 配合知識: 種牡馬の選び方・幼駒の質 */
    public int breed = 50;
    /** 交渉力: 売値・入札の上手さ */
    public int trade = 50;
    /** 金持ち度 */
    public int wealth = 50;
    /** 牧場の規模(1〜5)。訓練の効きと、迎える幼駒の質に効く */
    public int ranchLevel = 2;

    // ---- 特徴(性格)
    /** 愛着: 強い馬・好きな馬を手放さない */
    public int attachment = 50;
    /** 売却性向: セールに出しやすい */
    public int seller = 50;
    /** セールへの積極性 */
    public int activity = 50;
    /** 冒険心: 高額でも強気に入札・高い種付け料も払う */
    public int risk = 50;

    // ---- 好きな馬
    public List<String> favLines = new ArrayList<>();
    public List<Style> favStyles = new ArrayList<>();
    /** 好きな馬場(null=こだわらない) */
    public Surface favSurface;
    public DistanceType favDistance;
    public Growth favGrowth;
    /** 好きな毛色の名前(部分一致。空=こだわらない) */
    public String favCoat = "";
    /** 好きなスキル(スキルID。持っている/因子で受け継ぐ馬を好む) */
    public List<String> favSkills = new ArrayList<>();

    /** 生産施設牧場の設定(null なら普通のコンピューター馬主)。 */
    public FarmProfile farm;
    public boolean isFarm() { return farm != null; }

    /** 所有上限の上書き(0=全体設定) */
    public int capOverride = 0;
    /** メモ(管理者用) */
    public String note = "";

    // ---- 状態(自動で変わる)
    public long createdMs;
    public long lastBreedDay = -1;
    public long incomeMs;
    public List<String> log = new ArrayList<>();

    public String uuid() { return PREFIX + id; }

    public static boolean isCpu(String ownerUuid) { return ownerUuid != null && ownerUuid.startsWith(PREFIX); }

    public int cap() { return farm != null ? farm.cap() : capOverride > 0 ? capOverride : TradeSettings.i("cpu.cap"); }

    public static int clamp100(int v) { return Math.max(0, Math.min(100, v)); }

    public void clampAll() {
        eye = clamp100(eye); judge = clamp100(judge); breed = clamp100(breed); trade = clamp100(trade); wealth = clamp100(wealth);
        attachment = clamp100(attachment); seller = clamp100(seller); activity = clamp100(activity); risk = clamp100(risk);
        ranchLevel = Math.max(1, Math.min(5, ranchLevel));
        if (capOverride < 0) capOverride = 0;
        if (crown == null) crown = "";
        if (favCoat == null) favCoat = "";
        if (favSkills == null) favSkills = new ArrayList<>();
        if (farm != null) farm.clampAll();
    }

    public void addLog(long nowMs, String text) {
        log.add(0, nowMs + "|" + text);
        while (log.size() > 60) log.remove(log.size() - 1);
    }

    /** 能力の総評(管理画面・ログ用の短い説明)。 */
    public String summary() {
        return "目利き" + eye + " 判断" + judge + " 配合" + breed + " 交渉" + trade + " 金持ち" + wealth + " 牧場Lv" + ranchLevel;
    }

    public Map<String, Object> toMap() {
        List<Object> st = new ArrayList<>();
        for (Style s : favStyles) st.add(s.name());
        Map<String, Object> m = Json.map("id", id, "name", name, "crown", crown, "ranchName", ranchName, "enabled", enabled,
                "eye", eye, "judge", judge, "breed", breed, "trade", trade, "wealth", wealth, "ranchLevel", ranchLevel,
                "attachment", attachment, "seller", seller, "activity", activity, "risk", risk,
                "favLines", new ArrayList<Object>(favLines), "favStyles", st,
                "favSurface", favSurface == null ? "" : favSurface.name(), "favDistance", favDistance == null ? "" : favDistance.name(),
                "favGrowth", favGrowth == null ? "" : favGrowth.name(), "favCoat", favCoat,
                "capOverride", capOverride, "note", note, "createdMs", createdMs, "lastBreedDay", lastBreedDay, "incomeMs", incomeMs,
                "log", new ArrayList<Object>(log), "favSkills", new ArrayList<Object>(favSkills));
        if (farm != null) m.put("farm", farm.toMap());
        return m;
    }

    public static CpuOwner fromMap(Map<String, Object> m) {
        CpuOwner o = new CpuOwner();
        o.id = Json.str(m, "id", ""); o.name = Json.str(m, "name", "名無しの馬主"); o.crown = Json.str(m, "crown", "");
        o.ranchName = Json.str(m, "ranchName", ""); o.enabled = Json.b(m, "enabled", true);
        o.eye = Json.i(m, "eye", 50); o.judge = Json.i(m, "judge", 50); o.breed = Json.i(m, "breed", 50); o.trade = Json.i(m, "trade", 50);
        o.wealth = Json.i(m, "wealth", 50); o.ranchLevel = Json.i(m, "ranchLevel", 2);
        o.attachment = Json.i(m, "attachment", 50); o.seller = Json.i(m, "seller", 50); o.activity = Json.i(m, "activity", 50); o.risk = Json.i(m, "risk", 50);
        for (Object x : Json.list(m, "favLines")) if (!x.toString().trim().isEmpty()) o.favLines.add(x.toString().trim());
        for (Object x : Json.list(m, "favStyles")) {
            try { o.favStyles.add(Style.valueOf(x.toString())); } catch (IllegalArgumentException ignored) { }
        }
        String fs = Json.str(m, "favSurface", ""); if (!fs.isEmpty()) try { o.favSurface = Surface.valueOf(fs); } catch (IllegalArgumentException ignored) { }
        String fd = Json.str(m, "favDistance", ""); if (!fd.isEmpty()) try { o.favDistance = DistanceType.valueOf(fd); } catch (IllegalArgumentException ignored) { }
        String fg = Json.str(m, "favGrowth", ""); if (!fg.isEmpty()) try { o.favGrowth = Growth.valueOf(fg); } catch (IllegalArgumentException ignored) { }
        o.favCoat = Json.str(m, "favCoat", "");
        o.capOverride = Json.i(m, "capOverride", 0); o.note = Json.str(m, "note", "");
        o.createdMs = Json.l(m, "createdMs", 0); o.lastBreedDay = Json.l(m, "lastBreedDay", -1); o.incomeMs = Json.l(m, "incomeMs", 0);
        for (Object x : Json.list(m, "log")) o.log.add(x.toString());
        for (Object x : Json.list(m, "favSkills")) if (!x.toString().trim().isEmpty()) o.favSkills.add(x.toString().trim());
        if (m.get("farm") instanceof Map) o.farm = FarmProfile.fromMap(Json.obj(m, "farm"));
        o.clampAll();
        return o;
    }

    /** この馬が何に当たるか。亡くなった・所有者でない馬は null。 */
    public static Cat catOf(Horse h, long nowMs, long yearMs) {
        if (h.deceased) return null;
        if (!h.retired) return h.ageYears(nowMs, yearMs) < 2.0 ? Cat.FOAL : Cat.RACER;
        if (h.sex == Sex.COLT) return Cat.STALLION;
        if (h.sex == Sex.FILLY) return Cat.MARE;
        return null; // セン馬の引退馬は繁殖に使えない
    }

    /** catOf と同じ判定を、保存された項目(Map)から行う(Horse を作らないので速い)。 */
    public static Cat catOfRaw(Map<String, Object> m, long nowMs, long yearMs) {
        if (Json.b(m, "deceased", false)) return null;
        if (!Json.b(m, "retired", false)) return Ops.elapsed(Json.l(m, "birthMs", 0), nowMs) / (double) yearMs < 2.0 ? Cat.FOAL : Cat.RACER;
        String sex = Json.str(m, "sex", "");
        if (sex.equals(Sex.COLT.name())) return Cat.STALLION;
        if (sex.equals(Sex.FILLY.name())) return Cat.MARE;
        return null;
    }

    /** 好みに合う度合い(0〜1)。系統・脚質・馬場・距離・成長型・毛色が合うほど高い。 */
    public double taste(Horse h) {
        double s = 0; int n = 0;
        if (!favLines.isEmpty()) {
            n++;
            String ln = h.lineage == null ? "" : h.lineage;
            for (String f : favLines) if (!f.isEmpty() && (ln.contains(f) || h.sireName.contains(f) || h.name.contains(f))) { s += 1; break; }
        }
        if (!favStyles.isEmpty()) { n++; if (favStyles.contains(h.apt.bestStyle())) s += 1; }
        if (favSurface != null) { n++; if (h.apt.surface(favSurface).ordinal() <= h.apt.surface(favSurface == Surface.TURF ? Surface.DIRT : Surface.TURF).ordinal()) s += 1; }
        if (favDistance != null) {
            n++;
            int best = 9; for (DistanceType d : DistanceType.values()) best = Math.min(best, h.apt.distance(d).ordinal());
            if (h.apt.distance(favDistance).ordinal() <= best) s += 1;
        }
        if (favGrowth != null) { n++; s += h.growth == favGrowth ? 1 : Math.abs(h.growth.ordinal() - favGrowth.ordinal()) == 1 ? 0.5 : 0; }
        if (!favCoat.isEmpty()) { n++; if (h.coat != null && h.coat.describe().contains(favCoat)) s += 1; }
        if (!favSkills.isEmpty()) {
            n++;
            boolean has = false;
            for (String k : favSkills) {
                if (h.skills.contains(k)) { has = true; break; }
                for (Horse.Factor f : h.factors) if (k.equals(f.skillId)) { has = true; break; }
                if (has) break;
            }
            if (has) s += 1;
        }
        return n == 0 ? 0.0 : s / n;
    }
}
