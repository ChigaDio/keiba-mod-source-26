package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Enums.*;
import com.keiba.mc.net.Net;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * 画面ごとの view model(JSON)を組み立てて送り、クライアントからの操作(UiActionC2S)を処理する。
 * クライアントは信用しない。所有・金額・状態はすべてここと RanchService / Scheduler で検証する。
 */
public final class UiService {
    private final KeibaServer ks;
    private final Map<UUID, Long> lastAction = new HashMap<>();
    private final AdminService admin;
    private final TeleportService tp;

    public UiService(KeibaServer ks) { this.ks = ks; this.admin = new AdminService(ks); this.tp = new TeleportService(ks); }

    private GameData data() { return ks.data(); }
    private long now() { return ks.now(); }

    // ================================================================== open

    public void open(ServerPlayer p, String screen, String arg) {
        if (screen.equals("admin") && !AdminService.isAdmin(p)) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§c管理者タブレットはOP(ゲームマスター権限)だけが使えます"));
            return;
        }
        Players.touch(ks.store(), p.getStringUUID(), p.getGameProfile().name());
        ks.data().kpi.log("ui_open", p.getStringUUID(), p.getGameProfile().name(), null, 0, screen, "mc", now());
        send(p, screen, arg, null, true);
    }

    /** 画面からの操作を行動ログへ(出走・馬券は Scheduler 側で記録するのでここでは記録しない)。 */
    private void logAction(ServerPlayer p, String action, Horse h, Map<String, Object> a, RanchService.Result r) {
        if (!r.ok) return;
        String type;
        String detail = "";
        switch (action) {
            case "train": type = "REST".equals(Json.str(a, "kind", "REST")) ? "rest" : "train"; detail = Json.str(a, "kind", ""); break;
            case "feed": type = "feed"; detail = Json.str(a, "item", ""); break;
            case "vet": type = "vet"; break;
            case "farm.upgrade": type = "upgrade"; detail = Json.str(a, "facility", ""); break;
            case "rename": type = "rename"; detail = Json.str(a, "name", ""); break;
            case "retire": type = "retire"; break;
            case "skill.learn": type = "learn_skill"; detail = Json.str(a, "skill", ""); break;
            case "stud.register": type = "stud_set"; detail = Json.b(a, "available", true) ? "公開" : "非公開"; break;
            case "breed": type = "breed"; detail = Json.str(a, "mare", "") + " x " + Json.str(a, "sire", ""); break;
            case "starter": type = "horse_get"; detail = Json.str(a, "sex", ""); break;
            case "exchange": type = "exchange"; detail = Json.b(a, "toG", true) ? "エメラルド→G" : "G→エメラルド"; break;
            default: return;
        }
        ks.data().kpi.log(type, p.getStringUUID(), p.getGameProfile().name(), h == null ? null : h.id, action.equals("exchange") ? Json.i(a, "count", 0) : 0, detail, "mc", now());
    }

    /** 組み立て済みの view model をそのまま送る(カジノの結果など)。 */
    public void push(ServerPlayer p, String screen, Map<String, Object> vm) {
        vm.put("screen", screen);
        Net.sendUi(p, screen, Json.write(vm));
    }

    /** ジョブ手帳・ダウンの画面を、サーバーの側から開く。 */
    public void openJob(ServerPlayer p, String arg) { send(p, "babel", arg, null, true); }

    private void send(ServerPlayer p, String screen, String arg, String toast, boolean ok) {
        Map<String, Object> vm;
        try {
            vm = build(p, screen, arg == null ? "" : arg);
        } catch (RuntimeException e) {
            vm = Json.map("error", "画面を作れませんでした: " + e);
        }
        vm.put("screen", screen); vm.put("arg", arg == null ? "" : arg);
        vm.put("wallet", ks.economy().balance(p.getStringUUID()));
        if (toast != null) { vm.put("toast", toast); vm.put("ok", ok); }
        Net.sendUi(p, screen, Json.write(vm));
    }

    private Map<String, Object> build(ServerPlayer p, String screen, String arg) {
        switch (screen) {
            case "horse": return horseScreen(p, arg);
            case "horsecard": return horseCardScreen(p, arg);
            case "stable": return stableScreen(p);
            case "training": return trainingScreen(p, arg);
            case "breeding": return breedingScreen(p, arg);
            case "studmarket": return studMarketScreen(p);
            case "race_entry": return raceEntryScreen(p, arg);
            case "betting": return bettingScreen(p, arg);
            case "ticket": {
                Map<String, Object> f = TicketFace.lookup(data(), arg, true);
                return f == null ? Json.map("error", "この馬券の記録が見つかりません") : Json.map("face", f);
            }
            case "paddock": return paddockScreen(p, arg);
            case "newspaper": return newspaperScreen(p.getStringUUID(), arg);
            case "paper": return paperVm(paperViews.get(p.getStringUUID()));
            case "wallet": return Json.map("rate", RanchService.emeraldToG, "starterPrice", RanchService.starterFoalPrice);
            case "tablet": return tabletScreen(p);
            case "black": case "blackshop": return ks.black().screen(p, arg);
            case "admin":
                if (!AdminService.isAdmin(p)) throw new IllegalStateException("管理者権限(OP)が必要です");
                return admin.screen(p, arg);
            case "terminal": return terminalScreen(p.getStringUUID());
            case "custom": {   // カスタムレース(受付NPC・タブレット)
                Map<String, Object> cu = com.keiba.web.CustomApi.screen(data(), ks.scheduler(), ks.economy(), p.getStringUUID(), ks.now());
                cu.put("wallet", cu.get("balance"));
                return cu;
            }
            case "teleport": return tp.screen(p);
            case "bank": synchronized (ks.ranchLock()) { return ks.bank().counterVm(p, arg); }   // 銀行の受付の専用画面
            case "babel":
                if (arg != null && arg.startsWith("job")) return ks.jobs().screen(p, arg);   // ジョブ手帳(塔がなくても開ける)
                if (arg != null && arg.startsWith("bank")) return ks.bank().screen(p, arg);   // 銀行(窓口・タブレット・金庫の扉)
                if (arg != null && arg.startsWith("gang")) return ks.gang().screen(p, arg);   // 組織(タブレット)
                if (ks.babel() == null) throw new IllegalStateException("バベルの塔は使えません");
                return ks.babel().screen(p, arg);
            case "casino":
                if (ks.babel() == null) throw new IllegalStateException("カジノは使えません");
                return ks.babel().casinoScreen(p, arg);
            case "tipster": return ks.tipsters().screen(p, arg);
            case "results": return resultsScreen();
            case "betlog": return betLogScreen(p);
            case "farm": return farmScreen(p);
            case "ranch": case "ranchbuild": return ranchScreen(p);
            case "help": return Json.map("sections", com.keiba.core.HelpGuide.sections());
            case "event": {
                Map<String, Object> ev = new LinkedHashMap<>(data().world.adminView(now()));
                ev.remove("kinds");
                if (Underground.canSee(ks.store(), p.getStringUUID())) // 闇開催人への依頼は、裏パスポートを持つ人にだけ見せる
                    ev.put("host", data().world.hostState(p.getStringUUID(), now()));
                return ev;
            }
            case "livery": return Livery.screen(data(), p.getStringUUID(), p.getGameProfile().name());
            case "letters": return com.keiba.web.PostalApi.letters(data(), p.getStringUUID(), p.getGameProfile().name(), now());
            case "invoice": {   // arg: "p|<名前>" 相手さがし / "i|<語>" アイテムさがし
                Map<String, Object> iv = com.keiba.web.PostalApi.invoices(data(), ks.economy(), p.getStringUUID(), now());
                int bar = arg.indexOf('|');
                if (bar > 0) iv.put("found", com.keiba.web.PostalApi.search(data(), p.getStringUUID(), arg.startsWith("p") ? "player" : "item", arg.substring(bar + 1), now()).get("items"));
                iv.put("foundKind", bar > 0 ? arg.substring(0, bar) : "");
                return iv;
            }
            case "ranking": case "leaderboard": return rankingScreen();
            case "sales": return trade(p, "GET", "sales", null, "");
            case "sale": {
                Map<String, Object> m = trade(p, "GET", "sales/" + arg, null, "");
                Sales.Event e = ks.trade() == null ? null : ks.trade().sales.get(arg);
                m.put("canBid", e != null && ks.stage() != null && ks.stage().isSeated(p, e.venueId));
                return m;
            }
            case "market": return trade(p, "GET", "market", null, "");
            case "pfarms": return trade(p, "GET", "farms", null, "");
            case "pfarm": return trade(p, "GET", "farms/" + arg, null, "");
            default: throw new IllegalArgumentException("未知の画面: " + screen);
        }
    }

    // ================================================================== 共通部品

    static String grade(int v) {
        if (v >= 1100) return "S"; if (v >= 900) return "A"; if (v >= 700) return "B"; if (v >= 550) return "C";
        if (v >= 400) return "D"; if (v >= 300) return "E"; if (v >= 200) return "F"; return "G";
    }

    /** 亡くなった馬を除いた、プレイヤーの馬。 */
    private List<Horse> living(ServerPlayer p) {
        List<Horse> l = data().horsesOf(p.getStringUUID());
        l.removeIf(h -> h.deceased);
        return l;
    }

    private Map<String, Object> brief(Horse h) {
        long now = now();
        double age = h.ageYears(now, Training.CFG.yearMs);
        return Json.map("id", h.id, "name", h.name, "sex", h.sex.label, "age", Math.round(age * 10) / 10.0, "stage", h.stage(now, Training.CFG.yearMs).name(),
                "retired", h.retired, "wins", h.wins, "runs", h.runs, "earnings", h.earnings, "coat", h.coat == null ? "" : h.coat.japaneseName(),
                "bodyColor", h.coat == null ? 0x8B5A2B : h.coat.bodyColor(), "registered", h.registeredRaceId, "location", h.location.name(),
                "total", h.stats.total(), "style", h.style == null ? "" : h.style.label, "studAvailable", h.studAvailable, "studFee", h.studFee,
                "canDebut", Lifecycle.debutBlock(h, now, Training.CFG.yearMs) == null, "pregnant", h.pregnantUntilMs > 0, "sp", h.skillPoints, "lifespan", Math.round(h.lifespanYears() * 10) / 10.0, "deceased", h.deceased);
    }

    private Map<String, Object> full(Horse h) {
        long now = now();
        Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs));
        Map<String, Object> m = brief(h);
        List<Object> stats = new ArrayList<>();
        for (int i = 0; i < 5; i++) stats.add(Json.map("name", Stats.NAMES[i], "value", h.stats.get(i), "potential", h.potential.get(i), "grade", grade(h.stats.get(i))));
        m.put("stats", stats);
        Aptitudes a = h.apt;
        m.put("apt", Json.map("turf", a.turf.name(), "dirt", a.dirt.name(), "sprint", a.sprint.name(), "mile", a.mile.name(), "middle", a.middle.name(),
                "long", a.longD.name(), "nige", a.nige.name(), "senko", a.senko.name(), "sashi", a.sashi.name(), "oikomi", a.oikomi.name()));
        List<Object> sk = new ArrayList<>();
        for (String id : h.skills) { Skill s = data().skills.get(id); if (s != null) sk.add(Json.map("id", id, "name", s.name, "desc", s.description, "rarity", s.rarity.name(), "icon", s.iconKind())); }
        m.put("skills", sk);
        List<Object> learn = new ArrayList<>();
        for (Skill s : data().skills.all()) {
            if (s.isUnique() || h.skills.contains(s.id)) continue;
            boolean hint = h.hints.contains(s.id);
            learn.add(Json.map("id", s.id, "name", s.name, "desc", s.description, "cost", hint ? (int) Math.ceil(s.cost * 0.8) : s.cost, "hint", hint, "rarity", s.rarity.name(), "icon", s.iconKind()));
        }
        learn.sort((x, y) -> Boolean.compare((Boolean) ((Map<?, ?>) y).get("hint"), (Boolean) ((Map<?, ?>) x).get("hint")));
        m.put("learnable", learn);
        m.put("mood", h.mood); m.put("fatigue", h.fatigue); m.put("health", h.health); m.put("fullness", h.fullness);
        m.put("titles", new ArrayList<Object>(h.titles)); m.put("nickname", h.nickname);
        List<Object> ped = new ArrayList<>();
        for (int i = 1; i < 32; i++) { String x = h.ped == null || i >= h.ped.length || h.ped[i] == null ? "" : h.ped[i]; ped.add(Genetics.pedName(x)); }
        m.put("pedigree", ped);
        m.put("sire", h.sireName); m.put("dam", h.damName);
        m.put("injured", h.isInjured(now)); m.put("coatDesc", h.coat == null ? "" : h.coat.describe());
        List<Object> fac = new ArrayList<>();
        for (Horse.Factor f : h.factors) fac.add(Json.map("label", f.label(), "stars", f.stars));
        m.put("factors", fac);
        m.put("temper", h.temper.name()); m.put("temperLabel", h.temper.label);
        m.put("growth", h.growth.name()); m.put("growthLabel", h.growth.label);
        m.put("g1Wins", h.g1Wins); m.put("hallOfFame", h.hallOfFameMs > 0);
        m.put("bloodNote", h.bloodNote == null ? "" : h.bloodNote); m.put("frailty", Math.round(h.frailty * 100) / 100.0);
        m.put("lastVetMs", h.lastVetMs); m.put("vetFee", Training.vetFee(h, now));
        String vetWhy = Training.canVet(h, now);
        m.put("vetBlocked", vetWhy == null ? "" : vetWhy);
        m.put("pregnantUntil", h.pregnantUntilMs); m.put("pregnantSire", h.pregnantSireName);
        m.put("offspringWins", h.offspringWins); m.put("offspringG1", h.offspringG1); m.put("studCount", h.studCount);
        return m;
    }

    private Horse mine(ServerPlayer p, String id) {
        Horse h = data().horse(id);
        return h != null && p.getStringUUID().equals(h.ownerUuid) ? h : null;
    }

    // ================================================================== 各画面

    private Map<String, Object> horseScreen(ServerPlayer p, String id) {
        Horse h = data().horse(id);
        if (h == null) throw new IllegalArgumentException("馬が見つかりません");
        if (!p.getStringUUID().equals(h.ownerUuid)) return HorseCard.foreign(data(), h, p.getStringUUID(), now());   // 他の人の馬は、牧場レベルの見立てだけ
        Map<String, Object> m = full(h);
        m.put("mine", true);
        m.put("owner", h.ownerName);
        return m;
    }

    /** 馬を右クリックしたときの「馬カード」。自分の馬=能力と評価+エサ・アイテム / 他の馬=見立てコメントだけ。 */
    private Map<String, Object> horseCardScreen(ServerPlayer p, String id) {
        Horse h = data().horse(id);
        if (h == null) throw new IllegalArgumentException("馬が見つかりません");
        String u = p.getStringUUID();
        long now = now();
        if (!u.equals(h.ownerUuid)) return HorseCard.foreign(data(), h, u, now);
        Map<String, Object> m = HorseCard.own(data(), h, now);
        List<Object> feeds = new ArrayList<>();
        for (Training.Feed f : Training.FEEDS.values()) {
            int have = countItem(p, f.id);
            if (have <= 0) continue;
            feeds.add(Json.map("item", f.id, "icon", f.iconKind(), "label", f.label, "have", have, "text", BlackConfig.feedText(f), "premium", Ranch.isPremiumFeed(f.id)));
        }
        feeds.sort((x, y) -> Boolean.compare(Json.b((Map<String, Object>) y, "premium", false), Json.b((Map<String, Object>) x, "premium", false)));
        m.put("feeds", feeds);
        long fcd = Math.max(0, Training.CFG.feedCooldownMs - (now - h.lastFeedMs));
        m.put("feedCooldownMs", fcd);
        m.put("feedBlocked", h.fullness >= 90 ? "もうお腹いっぱいのようです" : fcd > 0 ? "エサのクールタイム中です" : "");
        BlackMarket bm = ks.trade() == null ? null : ks.trade().black;
        boolean passport = bm != null && SpecialItems.enabled() && bm.everHad(u);
        m.put("passport", passport);
        m.put("items", passport ? bm.bagFor(u, h.id, now) : new ArrayList<Object>());
        return m;
    }

    private Map<String, Object> stableScreen(ServerPlayer p) {
        List<Object> l = new ArrayList<>();
        List<Horse> hs = living(p);
        hs.sort(Comparator.comparingLong((Horse h) -> -h.birthMs));
        for (Horse h : hs) l.add(brief(h));
        return Json.map("horses", l, "starterPrice", RanchService.starterFoalPrice);
    }

    private int countItem(ServerPlayer p, String itemId) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(itemId)) n += s.getCount();
        }
        return n;
    }

    private Map<String, Object> trainingScreen(ServerPlayer p, String id) {
        Horse h = mine(p, id);
        if (h == null) throw new IllegalArgumentException("あなたの馬ではありません");
        Map<String, Object> m = full(h);
        long now = now();
        Farm farm = Farm.load(ks.store(), p.getStringUUID());
        List<Object> kinds = new ArrayList<>();
        for (Training.Kind k : Training.Kind.values()) {
            String why = Training.canTrain(h, k, now);
            double lvl = k == Training.Kind.REST ? farm.level(Farm.Facility.PADDOCK) : farm.effectiveLevel(k.stat);
            kinds.add(Json.map("id", k.name(), "label", k.label, "stat", k.stat, "blocked", why == null ? "" : why,
                    "level", Math.round(lvl * 10) / 10.0, "cap", Math.round(Farm.capFor(lvl) * 100)));
        }
        m.put("kinds", kinds);
        List<Object> feeds = new ArrayList<>();
        for (Training.Feed f : Training.FEEDS.values())
            feeds.add(Json.map("item", f.id, "icon", f.iconKind(), "label", f.label, "have", countItem(p, f.id), "fatigue", f.fatigue, "mood", f.mood, "buffKind", f.buffKind, "buffMul", f.buffMul));
        m.put("feeds", feeds);
        m.put("cooldownMs", Math.max(0, Training.CFG.cooldownMs - (now - h.lastTrainMs)));
        m.put("restCooldownMs", Math.max(0, Training.CFG.restCooldownMs - (now - h.lastRestMs)));
        m.put("feedCooldownMs", Math.max(0, Training.CFG.feedCooldownMs - (now - h.lastFeedMs)));
        // この馬に合う、登録受付中のレース(マイページ・タブレット・右クリックの画面で同じものを出す)
        List<Object> rec = new ArrayList<>();
        try {
            for (RaceRecommend.Rec r : RaceRecommend.pick(data(), ks.scheduler(), ks.autoRaces() == null ? null : ks.autoRaces().openInstances(), h, p.getStringUUID(), now, 4))
                rec.add(RaceRecommend.toMap(r, now));
        } catch (RuntimeException e) {
            // おすすめが出せなくても、訓練の画面は開く
        }
        m.put("recommend", rec);
        m.put("bestStyle", h.style == null ? "SENKO" : h.style.name());
        m.put("registeredRace", h.registeredRaceId);
        m.put("buff", h.buffKind >= 0 && now < h.buffUntilMs ? (h.buffKind == 5 ? "全般" : Stats.NAMES[h.buffKind]) + " x" + h.buffMul : "");
        return m;
    }

    private Map<String, Object> studRow(Horse stud, Horse mare, boolean template, StallionDef sd, long fee, String owner) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", template ? sd.id : stud.id); r.put("template", template); r.put("name", stud.name); r.put("fee", fee); r.put("owner", owner);
        r.put("lineage", stud.lineage); r.put("temper", stud.temper.label); r.put("growth", stud.growth.label); r.put("g1Wins", stud.g1Wins); r.put("coat", stud.coat == null ? "" : stud.coat.japaneseName());
        r.put("potential", stud.potential.toMap()); r.put("wins", stud.wins); r.put("offspringWins", stud.offspringWins); r.put("offspringG1", stud.offspringG1);
        r.put("rating", Math.round(Genetics.studRating(stud)));
        r.put("skills", new ArrayList<Object>(stud.skills));
        if (mare != null) {
            Horse tmp = new Horse();
            tmp.ped = Genetics.buildPedigree(tmp, stud, mare);
            double F = Genetics.inbreedingCoefficient(tmp.ped);
            Genetics.PairReport pr = Genetics.pairReport(stud, mare);
            r.put("inbreed", Math.round(F * 1000) / 10.0);
            double rvs = Breeding.rivalStrength(stud, mare);
            r.put("rivalBlood", Math.round(rvs * 100) / 100.0);
            r.put("conception", Math.round(Math.min(0.95, Genetics.conceptionRate(stud, mare, F, pr.conceptionBonus) + (rvs > 0 ? RivalBonus.conceptionBonus(rvs) : 0)) * 100));
            r.put("pairSummary", pr.summary());
            r.put("nick", pr.nick); r.put("miracle", pr.miracle); r.put("outbreed", pr.outbreed);
            r.put("potentialMul", Math.round(pr.potentialMul * 1000) / 1000.0);
            String why = Breeding.validate(mare, stud, now(), template);
            r.put("blocked", why == null ? "" : why);
        }
        return r;
    }

    private Map<String, Object> breedingScreen(ServerPlayer p, String mareId) {
        List<Object> mares = new ArrayList<>();
        Horse sel = null;
        for (Horse h : living(p)) {
            if (h.sex == Sex.FILLY && h.retired) {
                mares.add(brief(h));
                if (h.id.equals(mareId) || sel == null && mareId.isEmpty()) sel = h;
            }
        }
        List<Object> sires = new ArrayList<>();
        for (StallionDef sd : data().stallions.values()) sires.add(studRow(sd.toHorse(), sel, true, sd, sd.fee, "ブック"));
        for (Horse h : data().allHorses()) {
            if (h.sex != Sex.COLT || !h.retired) continue;
            boolean own = p.getStringUUID().equals(h.ownerUuid);
            if (!own && !h.studAvailable) continue;
            sires.add(studRow(h, sel, false, null, own ? 0 : FarmRules.studFee(p.getStringUUID(), h), own ? "あなた" : h.ownerName));
        }
        return Json.map("mares", mares, "selected", sel == null ? "" : sel.id, "sires", sires);
    }

    private Map<String, Object> studMarketScreen(ServerPlayer p) {
        List<Object> pub = new ArrayList<>(), mine = new ArrayList<>();
        for (Horse h : data().allHorses()) {
            if (h.sex != Sex.COLT || !h.retired) continue;
            if (h.studAvailable) pub.add(studRow(h, null, false, null, FarmRules.studFee(p.getStringUUID(), h), h.ownerName));
            if (p.getStringUUID().equals(h.ownerUuid)) mine.add(Json.map("horse", brief(h), "suggested", Genetics.suggestedStudFee(h)));
        }
        return Json.map("public", pub, "mine", mine);
    }

    private Map<String, Object> raceEntryScreen(ServerPlayer p, String instArg) {
        List<Object> races = new ArrayList<>();
        long now = now();
        List<Horse> mine = living(p);
        for (RaceInstance inst : ks.scheduler().all()) {
            if (inst.state != RaceInstance.State.REGISTRATION) continue;
            if (!instArg.isEmpty() && !inst.id.equals(instArg)) continue;
            RaceDef d = data().races.get(inst.raceId);
            Venue v = data().venues.get(inst.venueId);
            if (d == null || v == null) continue;
            if (Underground.isRace(d) && !Underground.canSee(ks.store(), p.getStringUUID())) continue;   // 裏パスポートが無い人には、地下のレースは出さない
            String ugBlk = Underground.isRace(d) ? Underground.entryBlock(ks.store(), p.getStringUUID()) : null;
            List<Object> hs = new ArrayList<>();
            for (Horse h : mine) {
                boolean entered = inst.entryOf(h.id) != null;
                String why = entered ? "登録済み"
                        : ugBlk != null ? ugBlk : h.registeredRaceId.startsWith("auto-") ? "自動開催のレースに登録済み"
                        : h.location != Location.FARM && ks.scheduler().livePhase(h.id) == null ? "牧場にいません" : Eligibility.check(h, d, now, Training.CFG.yearMs);
                if (why == null) {
                    boolean oneMore = false;
                    if (!d.customId.isEmpty()) for (RaceInstance.Entry en : inst.entries) if (!en.com && p.getStringUUID().equals(en.ownerUuid)) oneMore = true;
                    why = oneMore ? "カスタムレースには、1人1頭までしか出せません" : ks.scheduler().timeConflict(h.id, inst, now);   // 同じ時間帯の別のレースに出ていないか
                }
                List<Object> styles = new ArrayList<>();
                for (Style s : Style.values()) styles.add(Json.map("style", s.name(), "label", s.label, "apt", h.apt.style(s).name()));
                hs.add(Json.map("id", h.id, "name", h.name, "ok", why == null, "reason", why == null ? "" : why, "entered", entered,
                        "surfaceApt", h.apt.surface(d.surface).name(), "distApt", h.apt.distance(DistanceType.of(d.distance)).name(),
                        "best", h.style == null ? "SENKO" : h.style.name(), "styles", styles));
            }
            races.add(Json.map("instance", inst.id, "race", d.name, "jp", data().jackpot.infoOr(d), "grade", d.grade.name(), "venue", v.name, "type", v.type.name(), "surface", d.surface.label, "distance", d.distance,
                    "age", d.ageRule.label, "prize", d.prize, "fee", d.entryFee, "remainingMs", ks.scheduler().remaining(inst, now), "entries", inst.playerEntryCount(), "max", d.maxField,
                    "desc", d.description, "glory", d.gloryTitle, "horses", hs,
                    "entrantList", com.keiba.web.RaceInfo.entrantsOf(data(), inst, p.getStringUUID())));
        }
        // 自動開催のレース(新馬戦・未勝利など)。締め切りまで登録できる
        if (ks.autoRaces() != null)
            for (RaceInstance inst : ks.autoRaces().openInstances()) {
                if (!instArg.isEmpty() && !inst.id.equals(instArg))
                    continue;
                RaceDef d = data().races.get(inst.raceId);
                if (d == null)
                    continue;
                List<Object> hs = new ArrayList<>();
                for (Horse h : mine) {
                    boolean entered = h.registeredRaceId.equals(inst.id);
                    String why = entered ? "登録済み" : !h.registeredRaceId.isEmpty() ? "他のレースに登録済み"
                            : h.location != Location.FARM ? "牧場にいません" : Eligibility.check(h, d, now, Training.CFG.yearMs);
                    List<Object> styles = new ArrayList<>();
                    for (Style s : Style.values()) styles.add(Json.map("style", s.name(), "label", s.label, "apt", h.apt.style(s).name()));
                    hs.add(Json.map("id", h.id, "name", h.name, "ok", why == null, "reason", why == null ? "" : why, "entered", entered,
                            "surfaceApt", h.apt.surface(d.surface).name(), "distApt", h.apt.distance(DistanceType.of(d.distance)).name(),
                            "best", h.style == null ? "SENKO" : h.style.name(), "styles", styles));
                }
                races.add(Json.map("instance", inst.id, "race", d.name, "grade", d.grade.name(), "venue", "自動開催", "type", "AUTO", "surface", d.surface.label,
                        "distance", d.distance, "age", d.ageRule.label, "prize", d.prize, "fee", d.entryFee, "remainingMs", Math.max(0, inst.closeMs - now),
                        "entries", inst.playerEntryCount(), "max", d.maxField, "desc", d.description, "glory", d.gloryTitle, "horses", hs,
                        "entrantList", com.keiba.web.RaceInfo.entrantsOf(data(), inst, p.getStringUUID())));
            }
        return Json.map("races", races);
    }

    private Map<String, Object> bettingScreen(ServerPlayer p, String instId) {
        RaceInstance inst = ks.scheduler().instance(instId);
        RaceFactory.Prepared pr = ks.scheduler().prepared(instId);
        boolean ugOk = Underground.canSee(ks.store(), p.getStringUUID());
        if (pr != null && !ugOk && Underground.isRace(pr.def)) { inst = null; pr = null; }   // 地下のレースは、裏パスポートが無い人には見せない
        if (inst == null || pr == null) {
            // 発売中のレースを探す
            for (RaceInstance i : ks.scheduler().all()) {
                RaceFactory.Prepared q = ks.scheduler().prepared(i.id);
                if (q == null || !ks.scheduler().bettingOpen(i, now()) || (!ugOk && Underground.isRace(q.def))) continue;
                inst = i; pr = q; break;
            }
        }
        if (inst == null || pr == null) return Json.map("open", false, "message", "現在発売中のレースはありません。");
        double[] win = pr.pool.winOdds(), plc = pr.pool.placeOddsLow();
        List<Object> es = new ArrayList<>();
        Map<Integer, Newspaper.Entry> paper = new HashMap<>();
        for (Newspaper.Entry e : pr.paper.entries) paper.put(e.number, e);
        for (Entrant e : pr.field) {
            Newspaper.Entry pe = paper.get(e.number);
            es.add(Json.map("number", e.number, "gate", e.gate, "name", e.name, "jockey", e.jockeyName, "style", e.style.label, "silks", e.silks, "silkCode", e.silkCode(), "menko", e.menkoCode(), "cloth", Livery.SaddleCloth.color(e.gate),
                    "winOdds", win[e.number - 1], "placeOdds", plc[e.number - 1], "mark", pe == null ? "" : pe.mark, "comment", pe == null ? "" : pe.comment,
                    "pop", pe == null ? 0 : pe.popularity, "winProb", pe == null ? 0 : pe.winProb, "owner", e.ownerName, "player", e.player));
        }
        List<Object> types = new ArrayList<>();
        for (BetType t : BetType.values()) types.add(Json.map("type", t.name(), "label", t.label, "count", t.count, "ordered", t == BetType.EXACTA || t == BetType.TRIFECTA));
        List<Object> mineT = new ArrayList<>();
        for (Betting.Ticket t : ks.scheduler().ticketsOf(inst.id))
            if (t.playerId.equals(p.getStringUUID())) mineT.add(Json.map("label", t.label(), "amount", t.amount, "settled", t.settled, "payout", t.payout));
        RaceDef d = pr.def;
        return Json.map("open", ks.scheduler().bettingOpen(inst, now()), "instance", inst.id, "race", d.name, "jp", data().jackpot.infoOr(d), "grade", d.grade.name(), "venue", pr.venue.name,
                "conditions", pr.paper.conditions, "state", inst.state.label, "remainingMs", ks.scheduler().remaining(inst, now()),
                "headline", pr.paper.headline, "pace", pr.paper.paceForecast, "entrants", es, "betTypes", types, "tickets", mineT,
                "unit", Betting.unit(), "takeout", Betting.TAKEOUT);
    }

    private Map<String, Object> paddockScreen(ServerPlayer p, String instId) {
        Map<String, Object> m = bettingScreen(p, instId);
        RaceFactory.Prepared pr = ks.scheduler().prepared(m.get("instance") == null ? instId : String.valueOf(m.get("instance")));
        if (pr == null) return m;
        List<Object> list = new ArrayList<>();
        for (Entrant e : pr.field) {
            Horse h = e.player ? data().horse(e.id) : null;
            String look = h == null ? (e.condition > 0 ? "気合十分" : e.condition < 0 ? "やや元気がない" : "落ち着いている")
                    : (h.mood >= 2 ? "絶好調!毛艶が輝いている" : h.mood == 1 ? "気合が乗っている" : h.mood == 0 ? "落ち着いている" : h.mood == -1 ? "少し元気がない" : "気配が悪い")
                    + (h.fatigue > 60 ? "・疲れが見える" : "");
            list.add(Json.map("number", e.number, "name", e.name, "look", look, "condition", e.condition, "coat", h == null || h.coat == null ? "" : h.coat.japaneseName()));
        }
        m.put("paddock", list);
        return m;
    }

    private final Map<String, Map<String, Object>> paperViews = new HashMap<>();

    /** 持っている新聞(発行時点の写し)を広げる。 */
    public void openPaper(ServerPlayer p, Map<String, Object> face) {
        paperViews.put(p.getStringUUID(), face);
        open(p, "paper", "");
    }

    private Map<String, Object> paperVm(Map<String, Object> face) {
        if (face == null) return Json.map("open", false, "message", "新聞の中身を読み込めませんでした。");
        Map<String, Object> vm = new LinkedHashMap<>(face);
        vm.put("open", true);
        vm.put("venue", Json.str(face, "venue", ""));
        return vm;
    }

    private Map<String, Object> newspaperScreen(String uuid, String instId) {
        boolean ugOk = Underground.canSee(ks.store(), uuid);
        RaceFactory.Prepared pr = ks.scheduler().prepared(instId);
        if (pr != null && !ugOk && Underground.isRace(pr.def)) pr = null;   // 地下の新聞は、裏パスポートが無い人には出さない
        if (pr == null) for (RaceInstance i : ks.scheduler().all()) {
            RaceFactory.Prepared q = ks.scheduler().prepared(i.id);
            if (q != null && (ugOk || !Underground.isRace(q.def))) { pr = q; break; }
        }
        Map<String, Object> face = PaperFace.build(pr, now());
        if (face == null) return Json.map("open", false, "message", "新聞は出走表の確定後に発行されます。");
        Map<String, Object> vm = paperVm(face);
        // 同じころに開かれているレースの新聞に切り替えるための一覧(開始の近い順)
        List<RaceFactory.Prepared> ps = new ArrayList<>();
        for (RaceInstance i : ks.scheduler().all()) {
            RaceFactory.Prepared q = ks.scheduler().prepared(i.id);
            if (q == null || q.inst == null || q.def == null) continue;
            if (!ugOk && Underground.isRace(q.def)) continue;
            if (q.inst.state == RaceInstance.State.DONE || q.inst.state == RaceInstance.State.RETURN || q.inst.settled) continue;
            ps.add(q);
        }
        ps.sort(Comparator.comparingLong((RaceFactory.Prepared q) -> q.inst.closeMs).thenComparing(q -> q.inst.id));
        List<Object> others = new ArrayList<>();
        for (RaceFactory.Prepared q : ps) {
            if (others.size() >= 24) break;
            String vn = q.venue == null ? "" : q.venue.name.replace("競馬場", "");
            String hhmm = q.inst.closeMs > 0 ? java.time.Instant.ofEpochMilli(q.inst.closeMs).atZone(TicketFace.ZONE).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) : "";
            others.add(Json.map("id", q.inst.id, "label", vn + " " + TicketFace.raceNo(q.def.grade, q.inst.seq) + "R" + (hhmm.isEmpty() ? "" : " " + hhmm), "grade", q.def.grade.label));
        }
        if (others.size() > 1) vm.put("others", others);
        return vm;
    }

    /** タブレットのホーム画面: アイコン(画面ID・名前・図柄の1文字・色・説明)の一覧。 */
    private Map<String, Object> tabletScreen(ServerPlayer p) {
        String[][] apps = {
                {"terminal", "レース", "走", "E3B64F", "出走登録・馬券・観戦"},
                {"stable", "厩舎", "厩", "4FBF7F", "自分の馬・訓練・餌"},
                {"newspaper", "競馬新聞", "報", "5AA9E6", "出走表・予想・オッズ"},
                {"studmarket", "種付け依頼", "種", "E0645C", "種牡馬を選ぶ・登録"},
                {"breeding", "配合", "配", "C58CFF", "血統・相性を見て配合"},
                {"results", "成績", "績", "FFD66B", "最近のレース結果"},
                {"betlog", "馬券履歴", "券", "F5C26B", "買った馬券の収支"},
                {"ranch", "牧場", "牧", "8BE6A9", "家・厩舎・引っ越し"},
                {"farm", "牧場施設", "施", "7CC4FF", "坂路・プールなどの強化"},
                {"sales", "セール", "競", "FF9AA2", "競りに参加・出品"},
                {"market", "売買サイト", "買", "FFB86B", "直接売買"},
                {"pfarms", "生産牧場", "産", "A0D468", "牧場主と仲良くなる"},
                {"ranking", "殿堂・ランキング", "殿", "E3B64F", "歴代・リーディング"},
                {"teleport", "テレポート", "移", "7FE0E0", "競馬場・牧場・セールへ"},
                {"wallet", "ウォレット", "金", "9BE0B4", "エメラルド⇔G"},
                {"livery", "勝負服", "服", "EC7063", "勝負服・メンコ"},
                {"letters", "ファンレター", "文", "F4A6C7", "届いた手紙・贈り物"},
                {"invoice", "請求書", "請", "8EC5FF", "請求する・支払う"},
                {"event", "イベント", "祭", "E0645C", "開催中・予定のイベント"},
                {"ranchbuild", "牧場づくり", "築", "8BE6A9", "建てる・引っ越す・改築"},
                {"help", "ヘルプ", "助", "6EC6FF", "はじめての人へ・遊び方"},
        };
        List<Object> l = new ArrayList<>();
        String me = p.getStringUUID();
        for (String[] a : apps) {
            Map<String, Object> app = Json.map("screen", a[0], "label", a[1], "icon", a[2], "color", Integer.parseInt(a[3], 16), "desc", a[4]);
            // 未読の手紙・未払いの請求があれば、アイコンの右上にビックリマークを出す
            int badge = a[0].equals("letters") ? data().letters.unread(me) : a[0].equals("invoice") ? data().invoices.pendingFor(me, now()) : a[0].equals("event") && data().world.activeKind(now()) != null ? 1 : 0;
            if (badge > 0) app.put("badge", badge);
            l.add(app);
        }
        if (Bank.enabled()) l.add(Json.map("screen", "babel", "arg", "bank", "label", "銀行", "icon", "銀", "color", 0xC9A227, "desc", "預ける・引き出す・融資"));
        if (TradeSettings.i("gang.on") == 1 && data().gang.orgOf(me) != null) l.add(Json.map("screen", "babel", "arg", "gang", "label", "組織", "icon", "組", "color", 0x8E2B35, "desc", "手下・資金・仲間"));
        // ジョブ手帳(ジョブに就いている人は、ジョブの名前で出る)
        { Jobs.Profile jp = data().jobs.profile(me); boolean has = jp != null && jp.job != null;
          Map<String, Object> app = Json.map("screen", "babel", "arg", "job", "label", has ? jp.job.label : "ジョブ", "icon", "職", "color", 0x4FB3A9, "desc", has ? "ランク" + jp.rank + "・手帳と特訓" : "就く・契約・特訓");
          if (has && jp.job == Jobs.Job.VET) { int c = data().downs.calls().size(); if (c > 0) app.put("badge", c); }
          l.add(app); }
        // 裏パスポートを一度でも手に入れた人にだけ、悪魔のアイコンが増える(ここで持ち物の使用・パスポートの解放ができる)
        if (ks.trade() != null && SpecialItems.enabled() && ks.trade().black.everHad(p.getStringUUID()))
            l.add(Json.map("screen", "black", "label", "闇市", "icon", "魔", "color", 0xB71C1C, "desc", "裏の品物・解放"));
        return Json.map("apps", l, "world", com.keiba.web.WorldApi.view(data(), me, now()));
    }

    private Map<String, Object> terminalScreen(String uuid) {
        List<Object> vs = new ArrayList<>();
        long now = now();
        boolean ugOk = Underground.canSee(ks.store(), uuid);
        for (Venue v : data().venues.values()) {
            if (Underground.isVenue(v) && !ugOk) continue;
            List<Object> act = new ArrayList<>();
            for (RaceInstance i : ks.scheduler().activeOf(v.id)) {
                RaceDef d = data().races.get(i.raceId);
                act.add(Json.map("instance", i.id, "race", d == null ? i.raceId : d.name, "grade", d == null ? "" : d.grade.name(), "state", i.state.name(), "stateLabel", i.state.label,
                        "remainingMs", ks.scheduler().remaining(i, now), "bet", ks.scheduler().bettingOpen(i, now), "watch", i.state == RaceInstance.State.RACING || i.state == RaceInstance.State.GATE || i.state == RaceInstance.State.PADDOCK));
            }
            vs.add(Json.map("id", v.id, "name", v.name, "type", v.type.name(), "active", act));
        }
        return Json.map("venues", vs);
    }

    private Map<String, Object> farmScreen(ServerPlayer p) {
        Farm farm = Farm.load(ks.store(), p.getStringUUID());
        List<Object> fs = new ArrayList<>();
        for (Farm.Facility f : Farm.Facility.values()) {
            int lv = farm.level(f);
            fs.add(Json.map("id", f.name(), "label", f.label, "note", f.note, "level", lv, "max", Farm.MAX_LEVEL, "cap", Farm.capFor(lv),
                    "cost", farm.upgradeCost(f), "affordable", farm.upgradeCost(f) >= 0 && ks.economy().balance(p.getStringUUID()) >= farm.upgradeCost(f)));
        }
        return Json.map("facilities", fs);
    }

    /** 牧場(家・厩舎・放牧場)の画面。建設・改築・引っ越し・帰る。 */
    private Map<String, Object> ranchScreen(ServerPlayer p) {
        String uuid = p.getStringUUID();
        Map<String, Object> m = new LinkedHashMap<>(ks.sites().view(uuid, now()));
        m.put("lines", new ArrayList<Object>(ks.ranch().siteInfo(uuid)));
        return m;
    }

    private Map<String, Object> rankingScreen() {
        Map<String, Object> m = new LinkedHashMap<>(Rankings.compute(data().allHorses(), 10));
        return m;
    }

    /** 馬券履歴(タブレット): レースごとの買った総額・当たり/外れの券種別の金額。Webのマイページと同じ集計。 */
    private Map<String, Object> betLogScreen(ServerPlayer p) {
        Map<String, Object> d = com.keiba.core.BetHistory.ofPlayer(data(), p.getStringUUID(), 10);
        List<Object> rs = Json.list(d, "races");
        for (Object o : rs) { Map<String, Object> r = Json.obj0(o); r.remove("tickets"); }   // 券1枚ずつはWebで。画面に入りきらない
        return Json.map("races", rs, "raceCount", d.get("raceCount"), "totals", d.get("totals"), "byType", d.get("byType"));
    }

    private Map<String, Object> resultsScreen() {
        List<RaceInstance> done = new ArrayList<>();
        for (String id : data().store.ids(Store.NS_INSTANCES)) {
            Map<String, Object> m = data().store.getMap(Store.NS_INSTANCES, id);
            if (m == null) continue;
            RaceInstance i = RaceInstance.fromMap(m);
            if (i.state == RaceInstance.State.DONE && i.finishNumbers.length > 0) done.add(i);
        }
        done.sort(Comparator.comparingLong((RaceInstance i) -> -i.openMs));
        List<Object> rs = new ArrayList<>();
        for (RaceInstance i : done.subList(0, Math.min(12, done.size()))) {
            RaceDef d = data().races.get(i.raceId);
            List<Object> top = new ArrayList<>();
            for (int k = 0; k < Math.min(3, i.finishNumbers.length); k++) {
                for (Entrant e : i.entrants) if (e.number == i.finishNumbers[k]) top.add(Json.map("rank", k + 1, "number", e.number, "name", e.name, "time", i.finishTimes[k]));
            }
            Object wp = i.payouts != null && i.payouts.get("WIN") != null ? i.payouts.get("WIN") : Json.map();
            rs.add(Json.map("race", d == null ? i.raceId : d.name, "grade", d == null ? "" : d.grade.name(), "top", top, "winPayout", wp));
        }
        List<Horse> all = data().allHorses();
        all.sort(Comparator.comparingLong((Horse h) -> -h.earnings));
        List<Object> rank = new ArrayList<>();
        for (Horse h : all.subList(0, Math.min(15, all.size()))) if (h.runs > 0) rank.add(Json.map("name", h.name, "owner", h.ownerName, "wins", h.wins, "runs", h.runs, "earnings", h.earnings));
        return Json.map("recent", rs, "ranking", rank);
    }

    // ================================================================== action

    private static final Map<String, String> AFTER = new HashMap<>();
    static {
        for (String a : new String[]{"train", "feed", "skill.learn"}) AFTER.put(a, "training");
        for (String a : new String[]{"rename", "retire", "ride"}) AFTER.put(a, "horse");
        AFTER.put("breed", "breeding"); AFTER.put("stud.register", "studmarket"); AFTER.put("enter", "race_entry"); AFTER.put("cancel", "race_entry");
        AFTER.put("vet", "training"); AFTER.put("farm.upgrade", "farm");
        for (String a : new String[]{"ranch.build", "ranch.upgrade", "ranch.move", "ranch.home"}) AFTER.put(a, "ranch");
        AFTER.put("livery.silks", "livery"); AFTER.put("livery.reset", "livery"); AFTER.put("livery.menko", "livery");
        AFTER.put("buy", "betting"); AFTER.put("exchange", "wallet"); AFTER.put("starter", "stable");
    }

    public void handle(ServerPlayer p, String action, String json) {
        long t = System.currentTimeMillis();
        Long last = lastAction.get(p.getUUID());
        if (last != null && t - last < 120) return;
        lastAction.put(p.getUUID(), t);
        Map<String, Object> a;
        try { a = json == null || json.isBlank() ? new HashMap<>() : Json.parseObject(json); } catch (RuntimeException e) { return; }
        try {
            if (ks.jobs() != null && ks.jobs().isDown(p) && !action.startsWith("down.")) {   // 倒れている間は、ダウンの画面の操作だけ(ほかの画面は開かない・操作できない)
                synchronized (ks.ranchLock()) { ks.jobs().pushDown(p, "", true); }
                return;
            }
            RanchService rs = ks.ranch();
            RanchService.Result r;
            String horseId = Json.str(a, "horse", "");
            Horse h = horseId.isEmpty() ? null : data().horse(horseId);
            String screen = Json.str(a, "screen", AFTER.getOrDefault(action, ""));
            String arg = Json.str(a, "arg", horseId);
            if (action.startsWith("sale.") || action.startsWith("market.") || action.startsWith("pfarm.")) { tradeAction(p, action, a); return; }
            if (action.startsWith("babel.bank.") || (action.equals("babel.view") && Json.str(a, "arg", "").startsWith("bank"))) {   // 銀行
                Map<String, Object> jr;
                if (action.equals("babel.view")) jr = Json.map("msg", "", "ok", true, "next", "babel", "nextArg", Json.str(a, "arg", "bank"));
                else synchronized (ks.ranchLock()) { jr = ks.bank().action(p, action, a); }
                String jmsg = Json.str(jr, "msg", ""); boolean jok = Json.b(jr, "ok", true);
                if ("!close".equals(Json.str(jr, "next", ""))) {
                    push(p, "babel", Json.map("close", true, "toast", jmsg, "ok", jok));
                    if (!jmsg.isEmpty()) ks.bars().toast(p.getUUID(), (jok ? "§a" : "§c") + jmsg, now());
                } else send(p, "babel", Json.str(jr, "nextArg", "bank"), jmsg.isEmpty() ? null : jmsg, jok);
                return;
            }
            if (action.startsWith("babel.gang.") || (action.equals("babel.view") && Json.str(a, "arg", "").startsWith("gang"))) {   // 組織(タブレット)
                Map<String, Object> jr;
                if (action.equals("babel.view")) jr = Json.map("msg", "", "ok", true, "next", "babel", "nextArg", Json.str(a, "arg", "gang"));
                else synchronized (ks.ranchLock()) { jr = ks.gang().action(p, action, a); }
                String jmsg = Json.str(jr, "msg", ""); boolean jok = Json.b(jr, "ok", true);
                send(p, "babel", Json.str(jr, "nextArg", "gang"), jmsg.isEmpty() ? null : jmsg, jok);
                return;
            }
            if (action.startsWith("babel.job.") || (action.equals("babel.view") && Json.str(a, "arg", "").startsWith("job"))) {   // ジョブ手帳
                Map<String, Object> jr;
                if (action.equals("babel.view")) jr = Json.map("msg", "", "ok", true, "next", "babel", "nextArg", Json.str(a, "arg", "job"));
                else synchronized (ks.ranchLock()) { jr = ks.jobs().action(p, action, a); }
                String jmsg = Json.str(jr, "msg", ""); boolean jok = Json.b(jr, "ok", true);
                if ("!close".equals(Json.str(jr, "next", ""))) {
                    push(p, "babel", Json.map("close", true, "toast", jmsg, "ok", jok));
                    if (!jmsg.isEmpty()) ks.bars().toast(p.getUUID(), (jok ? "§a" : "§c") + jmsg, now());
                } else send(p, "babel", Json.str(jr, "nextArg", "job"), jmsg.isEmpty() ? null : jmsg, jok);
                return;
            }
            if (action.startsWith("babel.") && ks.babel() != null) {   // 競馬協会(バベルの塔): エレベーター・窓口
                Map<String, Object> br;
                synchronized (ks.ranchLock()) { br = ks.babel().action(p, action, a); }
                String msg = Json.str(br, "msg", ""); boolean bok = Json.b(br, "ok", true);
                if ("!close".equals(Json.str(br, "next", ""))) {
                    push(p, "babel", Json.map("close", true, "toast", msg, "ok", bok));
                    if (!msg.isEmpty()) ks.bars().toast(p.getUUID(), (bok ? "§a" : "§c") + msg, now());
                } else send(p, "babel", Json.str(br, "nextArg", "lift"), msg.isEmpty() ? null : msg, bok);
                return;
            }
            if (action.startsWith("bank.") && !action.startsWith("bank.build")) {   // 銀行の受付の専用画面(預け入れ・引き出し・融資・会員ランク)
                Map<String, Object> bv;
                synchronized (ks.ranchLock()) { bv = ks.bank().uiAction(p, action, a); }
                if (bv != null) push(p, "bank", bv);
                return;
            }
            if (action.startsWith("down.")) {   // ダウンの専用画面(獣医を呼ぶ・諦める)
                synchronized (ks.ranchLock()) { ks.jobs().downAction(p, action.substring("down.".length())); }
                return;
            }
            if (action.startsWith("train.")) {   // ジョブ訓練場の専用画面(遊び方・ミニゲーム・結果)
                Map<String, Object> tv;
                synchronized (ks.ranchLock()) { tv = ks.train().uiAction(p, action, a); }
                if (tv != null) push(p, "train", tv);
                return;
            }
            if (action.equals("casino.leave") && ks.babel() != null) {   // 席を立った: 途中のブラックジャックを終わらせるだけ(画面は返さない)
                synchronized (ks.ranchLock()) { ks.babel().casinoAction(p, action, a); }
                return;
            }
            if (action.startsWith("casino.") && ks.babel() != null) {   // カジノ(スロット・ブラックジャック・ルーレット)
                Map<String, Object> cv;
                synchronized (ks.ranchLock()) { cv = ks.babel().casinoAction(p, action, a); }
                push(p, "casino", cv);
                return;
            }
            if (action.equals("horse.give")) {   // 馬カードから、持ち物のアイテムを与える
                String[] gr = ks.black().giveFromBag(p, horseId, Json.str(a, "item", ""));
                send(p, "horsecard", horseId, gr[0], gr[1].equals("1"));
                return;
            }
            if (action.startsWith("post.")) {   // ファンレター・請求書
                String uid = p.getStringUUID(), nm = p.getGameProfile().name();
                String act = action.substring(5), toast = ""; boolean ok = true;
                Map<String, Object> pr;
                if (act.startsWith("letter.")) pr = com.keiba.web.PostalApi.letterAction(data(), uid, nm, act.substring(7), a, now());
                else pr = com.keiba.web.PostalApi.invoiceAction(data(), ks.economy(), uid, nm, act.substring(8), a, now());
                toast = Json.str(pr, "message", ""); ok = Json.b(pr, "ok", true);
                send(p, Json.str(a, "screen", "letters"), Json.str(a, "arg", ""), toast.isEmpty() ? null : toast, ok);
                return;
            }
            if (action.equals("world.host")) {   // 闇開催人に払って、侵略をいますぐ開催
                WorldEvents.Res wr = data().world.host(ks.economy(), p.getStringUUID(), p.getGameProfile().name(), now());
                send(p, Json.str(a, "screen", "event"), "", wr.message, wr.ok);
                return;
            }
            if (action.startsWith("black.")) {
                String[] br = ks.black().action(p, action, a);
                send(p, "blackshop".equals(Json.str(a, "screen", "")) ? "blackshop" : "black", Json.str(a, "arg", ""), br[0], br[1].equals("1"));
                return;
            }
            if (action.equals("tip.close")) {
                ks.tipsters().end(p, false);
                return;
            }
            if (action.equals("tip.buy")) {
                String[] tr = ks.tipsters().buy(p, arg);
                send(p, "tipster", arg, tr[0], tr[1].equals("1"));
                return;
            }
            if (action.equals("tp.go")) {
                String[] tr = tp.go(p, Json.str(a, "kind", ""), Json.str(a, "id", ""), Json.str(a, "spot", ""));
                send(p, "teleport", "", tr[0], tr[1].equals("1"));
                return;
            }
            if (action.equals("salehud.bid")) {
                // 席に座ったまま(画面を開かずに)入札する。mode=min: 次の最低額 / pct: 現在額に○%上乗せ
                String ev = Json.str(a, "event", "");
                Sales.Event e = ks.trade() == null ? null : ks.trade().sales.get(ev);
                String msg;
                if (e == null) msg = "そのセールは見つかりません";
                else if (ks.stage() != null && !ks.stage().isSeated(p, e.venueId)) msg = "会場の観覧席に座って入札してください";
                else if (e.lot() == null) msg = "いまは馬が出ていません";
                else {
                    Sales.Lot l = e.lot();
                    long min = Sales.minNextBid(l), amount = min;
                    int pct = Json.i(a, "pct", 0);
                    if (pct > 0 && l.bid > 0) amount = Math.max(min, Money.roundPrice(l.bid * (1.0 + pct / 100.0)));
                    Map<String, Object> res;
                    synchronized (ks.ranchLock()) { res = trade(p, "POST", "sales/" + ev + "/bid", Json.map("amount", amount), ""); }
                    boolean ok = Json.b(res, "ok", true);
                    msg = ok ? "入札しました(" + Money.fmt(amount) + ")" : Json.str(res, "message", "入札できませんでした");
                }
                ks.bars().toast(p.getUUID(), msg, ks.now());
                return;
            }
            if (action.startsWith("custom.")) {   // カスタムレースの予約・取り消し・出走馬の選抜
                Map<String, Object> cr;
                synchronized (ks.ranchLock()) {
                    cr = com.keiba.web.CustomApi.act(data(), ks.scheduler(), ks.economy(), action.substring("custom.".length()), a, p.getStringUUID(), p.getGameProfile().name(), ks.now());
                }
                boolean cok = Json.b(cr, "ok", false);
                send(p, "custom", "", Json.str(cr, cok ? "message" : "error", cok ? "完了しました" : "うまくいきませんでした"), cok);
                return;
            }
            if (action.startsWith("admin.")) {
                String[] ar = admin.handle(p, action, a);
                String next = ar[2].isEmpty() ? Json.str(a, "arg", "") : ar[2];
                send(p, "admin", next, ar[0], ar[1].equals("1"));
                return;
            }
            switch (action) {
                case "open": case "refresh":
                    send(p, Json.str(a, "screen", "terminal"), Json.str(a, "arg", ""), null, true); return;
                case "train": {
                    Training.Kind k;
                    try { k = Training.Kind.valueOf(Json.str(a, "kind", "REST")); } catch (IllegalArgumentException e) { return; }
                    r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.train(p, h, k); break;
                }
                case "feed": {
                    String item = Json.str(a, "item", "");
                    ItemStack st = ItemStack.EMPTY;
                    for (int i = 0; i < p.getInventory().getContainerSize() && st.isEmpty(); i++) {
                        ItemStack s = p.getInventory().getItem(i);
                        if (!s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(item)) st = s;
                    }
                    r = h == null ? RanchService.Result.fail("馬が見つかりません") : st.isEmpty() ? RanchService.Result.fail("そのアイテムを持っていません") : rs.feed(p, h, st); break;
                }
                case "vet": r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.vet(p, h); break;
                case "farm.upgrade": r = rs.upgradeFacility(p, Json.str(a, "facility", "")); break;
                case "ranch.build": r = rs.siteBuild(p, Json.b(a, "here", false)); break;
                case "ranch.upgrade": r = rs.siteUpgrade(p, Json.b(a, "expand", false)); break;
                case "ranch.move": r = rs.siteMove(p, Json.b(a, "here", false)); break;
                case "ranch.home": r = rs.siteHome(p); break;
                case "rename": r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.rename(p, h, Json.str(a, "name", "")); break;
                case "retire": r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.retire(p, h); break;
                case "debut": r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.debut(p, h); break;
                case "skill.learn": r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.learnSkill(p, h, Json.str(a, "skill", "")); break;
                case "stud.register": r = h == null ? RanchService.Result.fail("馬が見つかりません") : rs.registerStud(p, h, Json.l(a, "fee", 0), Json.b(a, "available", true)); break;
                case "breed": {
                    Horse mare = data().horse(Json.str(a, "mare", ""));
                    r = mare == null ? RanchService.Result.fail("繁殖牝馬が見つかりません") : rs.breed(p, mare, Json.str(a, "sire", ""), Json.b(a, "template", false));
                    arg = Json.str(a, "mare", ""); break;
                }
                case "enter": case "cancel": {
                    Style st = Json.en(a, "style", Style.class, Style.SENKO);
                    String inst = Json.str(a, "instance", "");
                    r = h == null ? RanchService.Result.fail("馬が見つかりません") : action.equals("enter") ? rs.enterRace(p, inst, h, st) : rs.cancelEntry(p, inst, h);
                    arg = inst; break;
                }
                case "buy": {
                    List<Object> pl = Json.list(a, "picks");
                    int[] picks = new int[pl.size()];
                    for (int i = 0; i < picks.length; i++) picks[i] = ((Number) pl.get(i)).intValue();
                    BetType bt = Json.en(a, "type", BetType.class, BetType.WIN);
                    String inst = Json.str(a, "instance", "");
                    r = rs.buyTicket(p, inst, bt, picks, Json.l(a, "amount", 0));
                    arg = inst; break;
                }
                case "quote": {
                    RaceFactory.Prepared pr = ks.scheduler().prepared(Json.str(a, "instance", ""));
                    List<Object> pl = Json.list(a, "picks");
                    int[] picks = new int[pl.size()];
                    for (int i = 0; i < picks.length; i++) picks[i] = ((Number) pl.get(i)).intValue();
                    BetType bt = Json.en(a, "type", BetType.class, BetType.WIN);
                    if (pr == null || Betting.validate(bt, picks, pr.pool.betSize) != null) return;
                    double o = pr.pool.liveOdds(bt, picks);
                    send(p, "betting", Json.str(a, "instance", ""), o > 0 ? "現在のオッズ " + o + "倍" : "まだ誰も買っていない買い目です(買うとオッズが付きます)", true);
                    return;
                }
                case "livery.silks": {
                    if (!(a.get("silks") instanceof Map)) return;
                    data().saveSilks(p.getStringUUID(), Livery.Silks.fromMap(Json.obj(a, "silks")));
                    r = RanchService.Result.ok("勝負服を保存しました。次のレースから着ます"); break;
                }
                case "livery.reset": data().deleteSilks(p.getStringUUID()); r = RanchService.Result.ok("勝負服を初期の柄に戻しました"); break;
                case "livery.menko": {
                    if (h == null || !p.getStringUUID().equals(h.ownerUuid) || h.deceased || !(a.get("menko") instanceof Map)) { r = RanchService.Result.fail("あなたの馬ではありません"); break; }
                    h.menko = Livery.Menko.fromMap(Json.obj(a, "menko")); data().saveHorse(h);
                    r = RanchService.Result.ok(h.menko.present() ? "メンコを変えました" : "メンコを外しました"); break;
                }
                case "exchange": r = rs.exchange(p, Json.b(a, "toG", true), Json.i(a, "count", 0)); break;
                case "starter": r = rs.buyStarterFoal(p, Json.str(a, "sex", "FILLY").equals("COLT") ? Sex.COLT : Sex.FILLY); break;
                case "ride": {
                    RaceHorseEntity_ride(p, horseId); return;
                }
                case "camera": {
                    ks.director().cycleCamera(p);
                    return;
                }
                case "watch": {
                    ks.director().watch(p, Json.str(a, "instance", ""), Json.i(a, "mode", 1), Json.i(a, "number", 0));
                    return;
                }
                default: return;
            }
            logAction(p, action, h, a, r);
            send(p, screen.isEmpty() ? "terminal" : screen, arg, r.message, r.ok);
        } catch (RuntimeException e) {
            send(p, "terminal", "", "エラー: " + e.getMessage(), false);
        }
    }

    // ================================================================== セール・売買(コアの TradeApi をそのまま使う)

    @SuppressWarnings("unchecked")
    private Map<String, Object> trade(ServerPlayer p, String method, String path, Map<String, Object> body, String query) {
        com.keiba.web.TradeApi api = ks.tradeApi();
        if (api == null) throw new IllegalStateException("取引機能が無効です");
        Object o = api.my(method, path.split("/"), body == null ? new HashMap<>() : body, query == null ? "" : query, p.getStringUUID(), p.getGameProfile().name(), now());
        return o instanceof Map ? new LinkedHashMap<>((Map<String, Object>) o) : new LinkedHashMap<>();
    }

    private void tradeAction(ServerPlayer p, String action, Map<String, Object> a) {
        String screen = Json.str(a, "screen", "sales"), arg = Json.str(a, "arg", "");
        Map<String, Object> res;
        try {
            String ev = Json.str(a, "event", arg);
            synchronized (ks.ranchLock()) {
                switch (action) {
                    case "sale.list": res = trade(p, "POST", "sales/" + ev + "/list", Json.map("horseId", Json.str(a, "horse", ""), "reserve", Json.l(a, "reserve", 0)), ""); break;
                    case "sale.withdraw": res = trade(p, "POST", "sales/" + ev + "/withdraw", Json.map("horseId", Json.str(a, "horse", "")), ""); break;
                    case "sale.reprice": res = trade(p, "POST", "sales/" + ev + "/reprice", Json.map("horseId", Json.str(a, "horse", ""), "reserve", Json.l(a, "reserve", 0)), ""); break;
                    case "sale.bid": {
                        Sales.Event e = ks.trade().sales.get(ev);
                        if (e == null) { send(p, screen, arg, "そのセールは見つかりません", false); return; }
                        if (ks.stage() != null && !ks.stage().isSeated(p, e.venueId)) { send(p, screen, arg, "会場の観覧席に座って入札してください(Webのマイページなら席に座らなくても入札できます)", false); return; }
                        res = trade(p, "POST", "sales/" + ev + "/bid", Json.map("amount", Json.l(a, "amount", 0)), "");
                        break;
                    }
                    case "market.list": res = trade(p, "POST", "market/list", Json.map("horseId", Json.str(a, "horse", ""), "price", Json.l(a, "price", 0), "hours", Json.i(a, "hours", 0)), ""); break;
                    case "market.buy": res = trade(p, "POST", "market/" + Json.str(a, "id", "") + "/buy", new HashMap<>(), ""); break;
                    case "market.cancel": res = trade(p, "POST", "market/" + Json.str(a, "id", "") + "/cancel", new HashMap<>(), ""); break;
                    case "market.reprice": res = trade(p, "POST", "market/" + Json.str(a, "id", "") + "/reprice", Json.map("price", Json.l(a, "price", 0)), ""); break;
                    case "pfarm.negotiate": res = trade(p, "POST", "farms/" + Json.str(a, "farm", arg) + "/negotiate", Json.map("horseId", Json.str(a, "horse", ""), "offer", Json.l(a, "offer", 0)), ""); break;
                    default: return;
                }
            }
        } catch (RuntimeException e) {
            send(p, screen, arg, e.getMessage() == null ? "うまくいきませんでした" : e.getMessage(), false);
            return;
        }
        boolean ok = Json.b(res, "ok", true);
        send(p, screen, arg, Json.str(res, "message", ok ? "完了しました" : "うまくいきませんでした"), ok);
    }

    private void RaceHorseEntity_ride(ServerPlayer p, String horseId) {
        Horse h = mine(p, horseId);
        if (h == null) return;
        com.keiba.mc.entity.RaceHorseEntity e = ks.ranch().entityOf(horseId);
        if (e != null && e.distanceTo(p) < 8) e.tryMount(p);
    }
}
