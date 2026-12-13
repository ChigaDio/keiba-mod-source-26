package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.util.*;

/**
 * カスタムレースの窓口(マイページ・タブレット・受付NPCの画面が共通で使う)。
 * screen: 開催予定の一覧と、自分の馬の出走できる/できない、作成フォームの選択肢。
 * create / cancel / picks / enter / withdraw: 操作。
 */
public final class CustomApi {
    private CustomApi() {}

    public static Map<String, Object> screen(GameData data, Scheduler sch, Economy eco, String uuid, long now) {
        List<Horse> mine = data.horsesOf(uuid);
        List<Object> up = new ArrayList<>();
        for (CustomRaces.Booking b : data.custom.open()) {
            Map<String, Object> v = data.custom.view(sch, b, uuid, now);
            RaceInstance inst = sch.instance(b.instId);
            RaceDef d = data.races.get(b.raceId);
            List<Object> hs = new ArrayList<>();
            boolean open = Boolean.TRUE.equals(v.get("registrationOpen"));
            if (inst != null && d != null) {
                boolean haveEntry = !String.valueOf(v.get("myHorseId")).isEmpty();
                for (Horse h : mine) {
                    if (h.deceased) continue;
                    boolean entered = inst.entryOf(h.id) != null;
                    String why = null;
                    if (entered) why = "登録済み";
                    else if (!open) why = "出走登録は終わりました";
                    else if (haveEntry) why = "カスタムレースには、1人1頭までしか出せません";
                    else if (!d.cpuOk && CpuOwner.isCpu(h.ownerUuid)) why = "このレースはCPUの馬は出走できません";
                    else if (h.registeredRaceId.startsWith("auto-")) why = "自動開催のレースに登録済みです";
                    else if (h.location != Location.FARM && sch.livePhase(h.id) == null) why = "牧場にいません";
                    else why = Eligibility.check(h, d, now, Training.CFG.yearMs);
                    if (why == null) why = sch.timeConflict(h.id, inst, now);
                    List<Object> styles = new ArrayList<>();
                    for (Style s : Style.values()) styles.add(Json.map("style", s.name(), "label", s.label, "apt", h.apt.style(s).name()));
                    RaceInstance.Entry my = inst.entryOf(h.id);
                    hs.add(Json.map("id", h.id, "name", h.name, "ok", why == null, "reason", why == null ? "" : why, "entered", entered,
                            "enteredStyle", my == null ? "" : my.style.name(), "best", h.style == null ? "SENKO" : h.style.name(), "styles", styles));
                }
            }
            v.put("horses", hs);
            if (Boolean.TRUE.equals(v.get("mine"))) v.put("entrantList", data.custom.entrantsView(sch, b));
            up.add(v);
        }
        List<Object> past = new ArrayList<>();
        for (CustomRaces.Booking b : data.custom.all()) {
            if (b.status == CustomRaces.Status.OPEN || !b.hostUuid.equals(uuid)) continue;
            RaceDef d = data.races.get(b.raceId);
            past.add(Json.map("id", b.id, "name", d == null ? b.raceId : d.name, "status", b.status.name(), "why", b.cancelWhy, "startText", CustomRaces.fmtDate(b.startMs)));
        }
        past.sort((x, y) -> String.valueOf(((Map<?, ?>) y).get("id")).compareTo(String.valueOf(((Map<?, ?>) x).get("id"))));
        Venue v = data.venues.get(CustomRaces.VENUE_ID);
        return Json.map("options", CustomRaces.options(), "upcoming", up, "past", past.subList(0, Math.min(5, past.size())), "balance", eco.balance(uuid), "now", now,
                "built", v != null && v.origin != null || TradeSettings.i("cr.requireBuilt") != 1);
    }

    /** 操作。seg[0]=create/cancel/picks。戻りは {ok, message|error, ...}。 */
    public static Map<String, Object> act(GameData data, Scheduler sch, Economy eco, String action, Map<String, Object> in, String uuid, String name, long now) {
        String err;
        String msg = "";
        String id = "";
        switch (action) {
            case "create": {
                String[] r = data.custom.create(sch, uuid, name, CustomRaces.specFrom(in), now);
                err = r[0].isEmpty() ? null : r[0];
                id = r[1];
                RaceDef d = data.races.get(id);
                msg = d == null ? "" : "「" + d.name + "」を予約しました(" + CustomRaces.fmtDate(Json.l(in, "startMs", 0)) + " 発走)。主催料 " + Money.fmt(data.custom.get(id).hostFee) + " を払いました";
                break;
            }
            case "cancel": err = data.custom.cancelByHost(sch, Json.str(in, "id", ""), uuid, now); msg = "レースを取り消しました"; break;
            case "picks": {
                List<String> ids = new ArrayList<>();
                for (Object o : Json.list(in, "horses")) ids.add(String.valueOf(o));
                err = data.custom.setPicks(sch, Json.str(in, "id", ""), uuid, ids);
                msg = "出走させる馬を決めました(定員を超えたとき、この馬たちが先に出走します)";
                break;
            }
            default: return Json.map("ok", false, "error", "そんな操作はありません");
        }
        if (err != null) return Json.map("ok", false, "error", err);
        return Json.map("ok", true, "message", msg, "id", id, "balance", eco.balance(uuid));
    }
}
