package com.keiba.core;

import com.keiba.core.Enums.Apt;
import com.keiba.core.Enums.DistanceType;
import com.keiba.core.Enums.Style;
import com.keiba.core.Enums.Surface;

import java.util.Map;

/** 馬場・距離・脚質の適性。 */
public final class Aptitudes {
    public Apt turf = Apt.A, dirt = Apt.C;
    public Apt sprint = Apt.C, mile = Apt.A, middle = Apt.A, longD = Apt.C;
    public Apt nige = Apt.C, senko = Apt.A, sashi = Apt.A, oikomi = Apt.C;

    public Aptitudes copy() {
        Aptitudes a = new Aptitudes();
        a.turf = turf; a.dirt = dirt; a.sprint = sprint; a.mile = mile; a.middle = middle; a.longD = longD;
        a.nige = nige; a.senko = senko; a.sashi = sashi; a.oikomi = oikomi;
        return a;
    }

    public static Aptitudes all(Apt a) {
        Aptitudes x = new Aptitudes();
        x.turf = x.dirt = x.sprint = x.mile = x.middle = x.longD = x.nige = x.senko = x.sashi = x.oikomi = a;
        return x;
    }

    public Apt surface(Surface s) { return s == Surface.TURF ? turf : dirt; }

    public Apt distance(DistanceType d) {
        switch (d) { case SPRINT: return sprint; case MILE: return mile; case MIDDLE: return middle; default: return longD; }
    }

    public Apt style(Style s) {
        switch (s) { case NIGE: return nige; case SENKO: return senko; case SASHI: return sashi; default: return oikomi; }
    }

    /** 最も適性の高い脚質を返す(同率なら 先行>差し>逃げ>追込)。 */
    public Style bestStyle() {
        Style[] order = {Style.SENKO, Style.SASHI, Style.NIGE, Style.OIKOMI};
        Style best = order[0];
        for (Style s : order) if (style(s).ordinal() < style(best).ordinal()) best = s;
        return best;
    }

    public Map<String, Object> toMap() {
        return Json.map("turf", turf.name(), "dirt", dirt.name(), "sprint", sprint.name(), "mile", mile.name(),
                "middle", middle.name(), "long", longD.name(), "nige", nige.name(), "senko", senko.name(),
                "sashi", sashi.name(), "oikomi", oikomi.name());
    }

    public static Aptitudes fromMap(Map<String, Object> m) {
        Aptitudes a = new Aptitudes();
        a.turf = Apt.parse(Json.str(m, "turf", null), a.turf);
        a.dirt = Apt.parse(Json.str(m, "dirt", null), a.dirt);
        a.sprint = Apt.parse(Json.str(m, "sprint", null), a.sprint);
        a.mile = Apt.parse(Json.str(m, "mile", null), a.mile);
        a.middle = Apt.parse(Json.str(m, "middle", null), a.middle);
        a.longD = Apt.parse(Json.str(m, "long", null), a.longD);
        a.nige = Apt.parse(Json.str(m, "nige", null), a.nige);
        a.senko = Apt.parse(Json.str(m, "senko", null), a.senko);
        a.sashi = Apt.parse(Json.str(m, "sashi", null), a.sashi);
        a.oikomi = Apt.parse(Json.str(m, "oikomi", null), a.oikomi);
        return a;
    }
}
