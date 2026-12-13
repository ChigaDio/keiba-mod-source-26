package com.keiba.core;

import com.keiba.core.Enums.Grade;
import com.keiba.core.RaceDef.VenueType;

import java.util.*;

/**
 * レースの「作り直し」(1度だけ、既存のワールドにも適用)。
 * <ul>
 * <li>実在のレース名をやめて、オリジナルの名前に替える(管理画面で名前を変えていないレースだけ)</li>
 * <li>中央の競馬場は重賞(G1〜G3)だけ。新馬〜条件戦・オープンは地方の競馬場に移す</li>
 * <li>地方の最高格(旧G1)をG2に下げる</li>
 * <li>自動レースは新馬戦・未勝利戦(と、あとから足したマイナーローカル)だけにする(ほかは手動の地方レースにする)</li>
 * <li>称号・三冠を、新しい段階に合わせて足す・名前と説明を直す</li>
 * </ul>
 * 管理画面で手を入れた項目(名前・説明など)は書き換えない。馬が持っている「栄光」の名前は、名前が替わったものだけ付け替える。
 */
public final class RaceRebuild {
    private RaceRebuild() {}

    public static final String META = "racesRebuilt1";

    public static final class Report {
        public int deleted, renamed, moved, deAuto, added, titlesAdded, titlesFixed, crownsFixed, rotationsFixed, horseTitlesFixed;
        @Override public String toString() {
            return "名前変更" + renamed + " / 地方へ移動" + moved + " / 自動をやめた(残した)" + deAuto + " / 削除" + deleted + " / 追加レース" + added + " / 追加異名" + titlesAdded
                    + " / 異名修正" + titlesFixed + " / 三冠修正" + crownsFixed + " / ローテ修正" + rotationsFixed + " / 馬の栄光名" + horseTitlesFixed;
        }
    }

    public static final String META_MINOR = "minorAutosAdded1";

    /** 自動レースのマイナーローカルを、既存のワールドにも1度だけ足す(足したレースの数。適用済みなら -1)。管理画面で消したものは、あとから足し直さない。 */
    public static int applyMinorOnce(GameData d) {
        if (d.store.getMap(Store.NS_META, META_MINOR) != null) return -1;
        int n = 0;
        for (RaceDef r : DefaultRaces.minorLocalAutos()) if (!d.races.containsKey(r.id)) { d.saveRace(r); n++; }
        for (Titles.TitleDef t : DefaultRaces.rebuildTitles()) if (t.id.equals("minor_first") && d.titles.get(t.id) == null) d.saveTitle(t);
        d.store.putMap(Store.NS_META, META_MINOR, Json.map("done", true, "added", n));
        return n;
    }

    /** まだ適用していなければ適用する(適用済みなら null)。 */
    public static Report applyOnce(GameData d) {
        if (d.store.getMap(Store.NS_META, META) != null) return null;
        Report r = apply(d);
        d.store.putMap(Store.NS_META, META, Json.map("done", true));
        return r;
    }

    public static synchronized Report apply(GameData d) {
        Report rep = new Report();
        Map<String, String> oldNames = DefaultRaces.oldRaceNames(), oldGlory = DefaultRaces.oldGlories();
        List<RaceDef> defaults = new ArrayList<>(DefaultRaces.all());
        defaults.addAll(DefaultRaces.autoRaces());
        Set<String> newIds = new HashSet<>();
        for (RaceDef n : DefaultRaces.rebuildRaces()) newIds.add(n.id);
        Set<String> toLocal = new LinkedHashSet<>(), deAutoed = new LinkedHashSet<>(), added = new LinkedHashSet<>();
        for (RaceDef def : defaults) {
            RaceDef e = d.races.get(def.id);
            if (e == null) {
                if (newIds.contains(def.id)) { d.saveRace(def); added.add(def.id); rep.added++; }
                continue;
            }
            boolean ch = false;
            String on = oldNames.get(def.id);
            if (on != null && on.equals(e.name)) { e.name = def.name; ch = true; rep.renamed++; }
            String og = oldGlory.get(def.id);
            if (og != null && og.equals(e.gloryTitle)) { e.gloryTitle = def.gloryTitle; ch = true; }
            if (DefaultRaces.MOVED_TO_LOCAL.contains(def.id) && e.venueType == VenueType.CENTRAL) { e.venueType = VenueType.LOCAL; ch = true; toLocal.add(def.id); rep.moved++; }
            if (def.id.equals("local_g1_final") && e.grade == Grade.G1) { e.grade = Grade.G2; ch = true; }
            if (ch) d.saveRace(e);
        }
        int deleted = 0;
        for (String id : DefaultRaces.DE_AUTOED) {
            RaceDef e = d.races.get(id);
            if (e == null || !e.auto) continue;
            if (DefaultRaces.DE_AUTOED_NAMES.get(id).equals(e.name)) {   // 手を入れていない初期の自動レースは、自動レースが新馬・未勝利だけになったので削除する(出走登録は自動で取り消される)
                d.deleteRace(id); deleted++; continue;
            }
            e.auto = false;   // 手を入れてあるものは、手動の地方レースとして残す
            if (e.description != null && e.description.startsWith("結果だけ自動処理のレース")) e.description = "地方で行われる手動のレース。出走登録をして、開催を待ちます。";
            d.saveRace(e); deAutoed.add(id); rep.deAuto++;
        }
        rep.deleted = deleted;
        for (Venue v : d.venues.values()) {   // 消したレースが開催順に残っていれば外す
            if (v.rotation.removeIf(id -> id.startsWith("auto_") && !d.races.containsKey(id))) { d.saveVenue(v); rep.rotationsFixed++; }
        }
        // ---- 競馬場のローテーション ----
        for (Venue v : new ArrayList<>(d.venues.values())) {
            if (v.rotation.isEmpty()) continue;
            boolean ch = false;
            if (v.type != VenueType.LOCAL) for (String id : toLocal) if (v.rotation.remove(id)) ch = true;
            if (v.type == VenueType.LOCAL) {
                for (String id : toLocal) if (!v.rotation.contains(id)) { v.rotation.add(id); ch = true; }
                for (String id : deAutoed) if (!v.rotation.contains(id)) { v.rotation.add(id); ch = true; }
            }
            for (String id : added) { RaceDef x = d.races.get(id); if (x != null && x.venueType == v.type && !v.rotation.contains(id)) { v.rotation.add(id); ch = true; } }
            if (ch) { d.saveVenue(v); rep.rotationsFixed++; }
        }
        // ---- 異名(称号)・三冠 ----
        for (Titles.TitleDef n : DefaultRaces.rebuildTitles()) {
            Titles.TitleDef e = d.titles.get(n.id);
            if (e == null) { d.saveTitle(n); rep.titlesAdded++; }
        }
        Titles.TitleDef hero = d.titles.get("local_hero");
        if (hero != null && "地方G1を勝った".equals(hero.description)) { hero.description = "地方の頂点(覇道杯)を勝った"; d.saveTitle(hero); rep.titlesFixed++; }
        Set<String> oldWords = new HashSet<>(oldNames.values()); oldWords.addAll(oldGlory.values());
        Map<String, RaceDef> byId = new HashMap<>(); for (RaceDef x : defaults) byId.put(x.id, x);
        for (Titles.CrownDef n : DefaultRaces.crowns()) {
            Titles.CrownDef e = d.crowns.get(n.id);
            if (e == null) { if (n.id.equals("world_double")) { d.saveCrown(n); rep.crownsFixed++; } continue; }
            boolean ch = false;
            if (mentions(e.description, oldWords)) { e.description = n.description; ch = true; }
            if (ch) { d.saveCrown(e); rep.crownsFixed++; }
        }
        // ---- 馬が持っている栄光の名前を、名前が替わったものだけ付け替える ----
        Map<String, String> glorySwap = new HashMap<>();
        for (Map.Entry<String, String> en : oldGlory.entrySet()) {
            RaceDef def = byId.get(en.getKey()), cur = d.races.get(en.getKey());
            if (def != null && cur != null && cur.gloryTitle.equals(def.gloryTitle) && !def.gloryTitle.isEmpty() && !def.gloryTitle.equals(en.getValue())) glorySwap.put(en.getValue(), def.gloryTitle);
        }
        if (!glorySwap.isEmpty()) {
            for (String id : d.store.ids(Store.NS_HORSES)) {
                Map<String, Object> m = d.store.getMap(Store.NS_HORSES, id);
                if (m == null || !(m.get("titles") instanceof List<?> tl)) continue;
                List<Object> out = new ArrayList<>(); boolean ch = false;
                for (Object o : tl) { String s = String.valueOf(o); String ns = glorySwap.get(s); if (ns != null) { s = ns; ch = true; } if (!out.contains(s)) out.add(s); }
                if (ch) { m.put("titles", out); d.store.putMap(Store.NS_HORSES, id, m); rep.horseTitlesFixed++; }
            }
        }
        return rep;
    }

    private static boolean mentions(String s, Set<String> words) {
        if (s == null) return false;
        for (String w : words) if (!w.isEmpty() && s.contains(w)) return true;
        return false;
    }
}
