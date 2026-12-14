package com.keiba.mc.server;

import com.keiba.core.GameData;
import com.keiba.core.Horse;
import com.keiba.core.Json;
import com.keiba.core.Money;
import com.keiba.core.RaceDef;
import com.keiba.core.RaceInstance;
import com.keiba.core.Venue;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理者用タブレット(画面 "admin")の中身。OP(ゲームマスター権限)だけが使える。
 * <ul>
 * <li>コマンド: /keiba のコマンドをカタログから選んで実行する。クライアントはコマンド文を送らず、カタログの id だけを送る
 * (サーバーが id から文を作る)ので、任意のコマンドは実行できない。実行は押した本人の権限で行う。</li>
 * <li>補填: 所持金の付与/減額、タブレットの再配布、馬の疲労・怪我・健康の回復。</li>
 * <li>状態: 進行中のレース、馬・競馬場の数、残骸の掃除。</li>
 * </ul>
 */
public final class AdminService
{
    private final KeibaServer ks;

    public AdminService(KeibaServer ks)
    {
        this.ks = ks;
    }

    /** OP(ゲームマスター)か。権限の取り方は 26.4 の書き方(AntiAbuse と同じ)。 */
    public static boolean isAdmin(ServerPlayer p)
    {
        try
        {
            return p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
        }
        catch (RuntimeException e)
        {
            return false;
        }
    }

    // ================================================================== コマンドのカタログ

    /** {id, グループ, ボタン名, コマンド("/"と keiba は付けない), 入力欄の説明(空なら入力不要)} */
    static final String[][] CATALOG = {
            { "wild.panel", "野生馬", "野生馬の管理画面を開く", "wild", "" },
            { "wild.block", "野生馬", "出現ブロックを受け取る", "wild block", "" },
            { "wild.add", "野生馬", "ここに出現地点を足す", "wild add", "[名前]" },
            { "wild.fill", "野生馬", "足りない馬をいま出す", "wild fill", "[地点ID](省略で全地点)" },
            { "wild.reroll", "野生馬", "馬を入れ替える", "wild reroll", "[地点ID](省略で全地点)" },
            { "wild.remove", "野生馬", "出現地点を外す", "wild remove", "地点ID" },
            { "traincenter.list", "ジョブ訓練場", "訓練場の一覧", "traincenter list", "" },
            { "traincenter.place", "ジョブ訓練場", "ここの前に訓練場を建てる", "traincenter place", "[名前](向きは見ている方向)" },
            { "traincenter.build", "ジョブ訓練場", "訓練場を建て直す", "traincenter build", "ID" },
            { "traincenter.remove", "ジョブ訓練場", "訓練場を登録から外す", "traincenter remove", "ID" },
            { "traincenter.tp", "ジョブ訓練場", "訓練場へ行く", "traincenter tp", "ID" },
            { "bank.list", "銀行", "銀行の一覧", "bank list", "" },
            { "bank.place", "銀行", "ここの前に銀行を建てる", "bank place", "small か large [名前](向きは見ている方向)" },
            { "bank.build", "銀行", "銀行を建て直す", "bank build", "ID" },
            { "bank.remove", "銀行", "銀行を登録から外す", "bank remove", "ID" },
            { "bank.tp", "銀行", "銀行へ行く", "bank tp", "ID" },
            { "venue.list", "競馬場", "競馬場の一覧", "venue list", "" },
            { "venue.templates", "競馬場", "実在コースの一覧", "venue templates", "" },
            { "venue.create", "競馬場", "競馬場を登録", "venue create", "テンプレ ID 名前(例: tokyo my_tokyo 東京)" },
            { "venue.generate", "競馬場", "競馬場を建てる", "venue generate", "ID [向き0-3](例: my_tokyo 0)" },
            { "venue.remove", "競馬場", "競馬場を外す", "venue remove", "ID" },
            { "underground.build", "競馬場", "地下競馬場を建てる", "underground build", "[向き0-3](横の位置はいまの場所。高さは世界の最下層)" },
            { "custom.build", "競馬場", "カスタム競馬場を建てる", "custom build", "[向き0-3](内馬場が湖の、東京型のコース。レース開催受付のNPCもここに立ちます)" },
            { "race.list", "レース", "レースの一覧", "race list", "" },
            { "race.info", "レース", "レースの詳細", "race info", "インスタンスID" },
            { "race.skip", "レース", "いまの段階を飛ばす", "race skip", "インスタンスID" },
            { "watch.1", "レース", "観戦(先頭を追う)", "watch 1", "" },
            { "watch.off", "レース", "観戦をやめる", "watch -1", "" },
            { "sale.list", "セール", "セールの一覧", "sale list", "" },
            { "sale.place", "セール", "会場の場所を決める", "sale place", "会場ID" },
            { "sale.build", "セール", "会場を建てる", "sale build", "会場ID" },
            { "sale.unplace", "セール", "会場を外す", "sale unplace", "会場ID" },
            { "sale.open", "セール", "セールを開く", "sale open", "会場ID [開始まで何分]" },
            { "sale.cancel", "セール", "セールを中止", "sale cancel", "イベントID" },
            { "sale.tp", "セール", "会場へ移動", "sale tp", "会場ID" },
            { "farm.list", "生産牧場", "生産牧場の一覧", "farm list", "" },
            { "farm.add", "生産牧場", "生産牧場を追加", "farm add", "名前 [冠名]" },
            { "farm.place", "生産牧場", "場所を決める", "farm place", "牧場ID" },
            { "farm.build", "生産牧場", "建築する", "farm build", "牧場ID" },
            { "farm.unplace", "生産牧場", "建物を外す", "farm unplace", "牧場ID" },
            { "farm.delete", "生産牧場", "牧場を削除", "farm delete", "牧場ID" },
            { "farm.tp", "生産牧場", "牧場へ移動", "farm tp", "牧場ID" },
            { "farm.run", "生産牧場", "いま運営を1回回す", "farm run", "牧場ID" },
            { "farm.friend", "生産牧場", "友好度を足す", "farm friend", "牧場ID プレイヤー名 点数" },
            { "exchange.rates", "換金所", "換金レート", "exchange rates", "" },
            { "exchange.list", "換金所", "換金所の一覧", "exchange list", "" },
            { "exchange.place", "換金所", "ここに換金所を置く", "exchange place", "" },
            { "exchange.remove", "換金所", "換金所を外す", "exchange remove", "換金所ID" },
            { "babel.status", "バベルの塔", "塔の状態", "babel status", "" },
            { "babel.place", "バベルの塔", "ここを塔の中心に決める", "babel place", "" },
            { "babel.build", "バベルの塔", "塔を建てる", "babel build", "" },
            { "babel.remove", "バベルの塔", "塔の登録を消す", "babel remove", "" },
            { "babel.floor", "バベルの塔", "その階へ行く", "babel floor", "階(1〜21)" },
            { "babel.release", "バベルの塔", "部屋を空ける", "babel release", "部屋番号" },
            { "babel.resetroom", "バベルの塔", "部屋の中を初期化", "babel resetroom", "部屋番号" },
            { "babel.chips", "バベルの塔", "チップを増減", "babel chips", "プレイヤー名 枚数" },
            { "babel.slots", "バベルの塔", "スロットの台の設定を見る", "babel slots", "" },
            { "babel.kpi", "バベルの塔", "カジノのKPI(台・ブラックジャック・ルーレットの合計)を見る", "babel kpi", "" },
            { "babel.slot", "バベルの塔", "スロットの台の設定を変える", "babel slot", "階(2か3) 台の番号 設定(1〜6)" },
            { "babel.slotall", "バベルの塔", "スロットの台の設定をまとめて変える", "babel slotall", "階(0=すべて 2 3) 設定(1〜6)" },
            { "cpu.list", "CPU馬主", "CPU馬主の一覧", "cpu list", "" },
            { "cpu.run", "CPU馬主", "いま運営を回す", "cpu run", "" },
            { "ranch.list", "牧場", "牧場の一覧", "ranch list", "" },
            { "ranch.demolish", "牧場", "牧場を撤去", "ranch demolish", "プレイヤー名" },
            { "web", "運営", "管理Webの案内", "web", "" },
            { "web.token", "運営", "管理Webの合言葉", "web token", "" },
            { "reload", "運営", "設定を読み直す", "reload", "" },
    };

    /**
     * 入力欄の予測変換: コマンドごとに、入力欄の「n番目の言葉」が何の候補か。
     * 種類: template / venue / instance / hall / farm / event / shop / player、"=a,b,c" は決まった候補、"" は候補なし。
     */
    static final String[][] ARG_KINDS = {
            { "venue.create", "template", "", "" },
            { "wild.add", "wname" },
            { "farm.add", "fname" },
            { "traincenter.place", "tcname" },
            { "bank.place", "=small,large", "bkname" },
            { "babel.release", "room" },
            { "babel.resetroom", "room" },
            { "venue.generate", "venue", "=0,1,2,3" },
            { "venue.remove", "venue" },
            { "underground.build", "=0,1,2,3" },
            { "custom.build", "=0,1,2,3" },
            { "race.info", "instance" },
            { "race.skip", "instance" },
            { "sale.place", "hall" },
            { "sale.build", "hall" },
            { "sale.unplace", "hall" },
            { "sale.open", "hall", "=5,10,30,60" },
            { "sale.cancel", "event" },
            { "sale.tp", "hall" },
            { "farm.place", "farm" },
            { "farm.build", "farm" },
            { "farm.unplace", "farm" },
            { "farm.delete", "farm" },
            { "farm.tp", "farm" },
            { "farm.run", "farm" },
            { "farm.friend", "farm", "player", "=10,50,100" },
            { "exchange.remove", "shop" },
            { "babel.floor", "=1,2,3,4,5,6,7,13,21" },
            { "babel.chips", "player", "=1000,10000,-1000" },
            { "babel.slot", "=2,3", "=1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24", "=1,2,3,4,5,6" },
            { "babel.slotall", "=0,2,3", "=1,2,3,4,5,6" },
            { "ranch.demolish", "player" },
            { "wild.fill", "wildpt" },
            { "wild.reroll", "wildpt" },
            { "wild.remove", "wildpt" },
            { "bank.place", "=small,large" },
            { "bank.build", "bankid" },
            { "bank.remove", "bankid" },
            { "bank.tp", "bankid" },
            { "traincenter.build", "tcsite" },
            { "traincenter.remove", "tcsite" },
            { "traincenter.tp", "tcsite" },
    };

    static String[] argKinds(String id)
    {
        for (String[] k : ARG_KINDS)
            if (k[0].equals(id))
                return java.util.Arrays.copyOfRange(k, 1, k.length);
        return new String[0];
    }

    private static List<Object> numbered(String base, int n)
    {
        List<Object> l = new ArrayList<>();
        l.add(base + (n + 1));
        l.add(base + (n + 2));
        return l;
    }

    /** 予測変換に使う候補の一覧(種類 → 候補)。 */
    private Map<String, Object> pools()
    {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("template", new ArrayList<Object>(com.keiba.core.VenueTemplates.ids()));
        m.put("venue", new ArrayList<Object>(ks.data().venues.keySet()));
        List<Object> inst = new ArrayList<>();
        for (RaceInstance i : ks.scheduler().all())
            inst.add(i.id);
        m.put("instance", inst);
        List<Object> pl = new ArrayList<>();
        for (ServerPlayer o : ks.server().getPlayerList().getPlayers())
            pl.add(o.getGameProfile().name());
        m.put("player", pl);
        List<Object> halls = new ArrayList<>(), farms = new ArrayList<>(), events = new ArrayList<>(),
                shops = new ArrayList<>();
        if (ks.trade() != null)
        {
            for (com.keiba.core.SaleVenue v : ks.trade().sales.venues())
                halls.add(v.id);
            for (com.keiba.core.CpuOwner o : ks.trade().farms.list())
                farms.add(o.id);
            for (com.keiba.core.Sales.Event e : ks.trade().sales.activeEvents())
                events.add(e.id);
            for (com.keiba.core.Exchange.Shop s : ks.trade().exchange.shops())
                shops.add(s.id);
        }
        List<Object> wpts = new ArrayList<>(), tcs = new ArrayList<>();
        for (com.keiba.core.WildSpawn.Point wp : ks.data().wild.points())
            wpts.add(wp.id);
        for (com.keiba.core.TrainCenter.Site ts : ks.data().train.sites())
            tcs.add(ts.id);
        List<Object> bks = new ArrayList<>();
        for (com.keiba.core.Bank.Branch bb : ks.data().bank.branches())
            bks.add(bb.id);
        m.put("bankid", bks);
        m.put("wildpt", wpts);
        // 新しく作る名前・IDの候補(まだ使われていないもの)
        m.put("wname", numbered("野生馬の地点", ks.data().wild.points().size()));
        m.put("tcname", numbered("訓練場", ks.data().train.sites().size()));
        m.put("bkname", numbered("銀行", ks.data().bank.branches().size()));
        m.put("fname", numbered("牧場", ks.trade() == null ? 0 : ks.trade().farms.list().size()));
        List<Object> rooms = new ArrayList<>();
        try
        {
            if (ks.trade() != null)
                for (int rn : ks.trade().babel.occupiedRooms())
                    rooms.add(String.valueOf(rn));
        }
        catch (RuntimeException ignored)
        {
        }
        m.put("room", rooms);
        m.put("tcsite", tcs);
        m.put("hall", halls);
        m.put("farm", farms);
        m.put("event", events);
        m.put("shop", shops);
        return m;
    }

    private static String fmtNum(double v)
    {
        return v == Math.rint(v) && Math.abs(v) < 9e15 ? String.format("%,d", (long) v) : String.valueOf(v);
    }

    private static String[] catalog(String id)
    {
        for (String[] c : CATALOG)
            if (c[0].equals(id))
                return c;
        return null;
    }

    // ================================================================== 画面

    public Map<String, Object> screen(ServerPlayer p, String arg)
    {
        String[] parts = (arg == null ? "" : arg).split("\\|", 2);
        String tab = parts[0].isEmpty() ? "cmd" : parts[0];
        String target = parts.length > 1 ? parts[1] : "";
        Map<String, Object> vm = new LinkedHashMap<>();
        vm.put("tab", tab);
        List<Object> tabs = new ArrayList<>();
        tabs.add(Json.map("key", "cmd", "label", "コマンド"));
        tabs.add(Json.map("key", "player", "label", "補填・補助"));
        tabs.add(Json.map("key", "info", "label", "状態・掃除"));
        tabs.add(Json.map("key", "event", "label", "世界イベント"));
        tabs.add(Json.map("key", "result", "label", "レース結果"));
        tabs.add(Json.map("key", "set", "label", "数値の設定"));
        vm.put("tabs", tabs);
        vm.put("target", target);
        switch (tab)
        {
        case "player":
            playerTab(vm, target);
            break;
        case "info":
            infoTab(vm);
            break;
        case "event":
            vm.put("world", ks.data().world.adminView(ks.now()));
            break;
        case "result":
            vm.putAll(com.keiba.core.RaceResultsView.tabletView(ks.data(), ks.scheduler(), target, ks.now()));
            break;
        case "set":
            settingsTab(vm, target);
            break;
        default:
            commandTab(vm);
        }
        return vm;
    }

    /** 数値の設定: グループを選び、1つ選んで、入力欄の値にする。銀行・ギャング・コンシェルジュ・倉庫番などの数値も、ここから変えられる。 */
    private void settingsTab(Map<String, Object> vm, String group)
    {
        List<String> names = new ArrayList<>();
        for (com.keiba.core.TradeSettings.Def d : com.keiba.core.TradeSettings.defs())
            if (!names.contains(d.group))
                names.add(d.group);
        names.add(SLOT_N);
        names.add(SLOT_V);
        if (group != null && (group.startsWith(SLOT_N) || group.startsWith(SLOT_V)))
        {
            String bs = group.startsWith(SLOT_V) ? SLOT_V : SLOT_N;
            slotItems(vm, bs, group.length() > bs.length() + 1 ? group.substring(bs.length() + 1) : "");
            vm.put("setGroups", new ArrayList<Object>(names));
            return;
        }
        if (group == null || group.isEmpty() || !names.contains(group))
            group = names.contains("銀行") ? "銀行" : names.isEmpty() ? "" : names.get(0);
        vm.put("setGroups", new ArrayList<Object>(names));
        vm.put("setGroup", group);
        List<Object> items = new ArrayList<>();
        for (com.keiba.core.TradeSettings.Def d : com.keiba.core.TradeSettings.defs())
            if (d.group.equals(group))
                items.add(Json.map("key", d.key, "label", d.label, "note", d.note, "min", d.min, "max", d.max, "def", d.def,
                        "value", com.keiba.core.TradeSettings.get(d.key)));
        vm.put("setItems", items);
    }

    static final String SLOT_N = "スロット台(通常)", SLOT_V = "スロット台(VIP)";

    /** 数値の設定のうち、スロットの台ごとの設定: 台を選ぶと、その台だけの設定が並ぶ。キーは「slot|台|項目」。 */
    private void slotItems(Map<String, Object> vm, String base, String key)
    {
        boolean vip = base.equals(SLOT_V);
        int fl = vip ? 3 : 2;
        com.keiba.core.Babel b = ks.trade() == null ? null : ks.trade().babel;
        List<Object> machines = new ArrayList<>();
        List<Object> items = new ArrayList<>();
        if (b != null)
        {
            for (int id = 1; id <= com.keiba.core.BabelPlan.slotCount(fl); id++)
                machines.add(Json.map("key", fl + ":" + id, "label", String.valueOf(id)));
            if (key.isEmpty())
                key = fl + ":1";
            if (!key.startsWith(fl + ":"))
                key = fl + ":1";
            com.keiba.core.Slot.Machine m = b.slotMachine(key);
            items.add(Json.map("key", "slot|" + key + "|setting", "label", "設定(1〜6)", "note", "大きいほど、ボーナスや継続に勝ちやすく、還元率が上がります", "min", 1.0, "max", 6.0, "def", (double) com.keiba.core.Babel.slotDefaultSetting(), "value", (double) m.setting));
            for (com.keiba.core.Slot.OvrDef d : com.keiba.core.Slot.OVR)
            {
                if (vip ? d.normalOnly : d.smartOnly)
                    continue;
                Double cur = m.ovr.get(d.key);
                items.add(Json.map("key", "slot|" + key + "|" + d.key, "label", d.label, "note", d.note, "min", d.min, "max", d.max, "def", d.def, "value", cur == null ? d.def : cur));
            }
        }
        vm.put("setGroup", base + "|" + key);
        vm.put("setBase", base);
        vm.put("setMachines", machines);
        vm.put("setMachine", key);
        vm.put("setItems", items);
    }

    private String[] slotSet(String key, double v, boolean reset)
    {
        String[] a = key.split("\\|");
        if (a.length != 3 || ks.trade() == null)
            return new String[] { "台を選んでください", "0", "" };
        com.keiba.core.Babel b = ks.trade().babel;
        com.keiba.core.Babel.Res r;
        if (a[2].equals("setting"))
            r = b.setSlotSetting(a[1], (int) Math.round(reset ? com.keiba.core.Babel.slotDefaultSetting() : v));
        else
        {
            com.keiba.core.Slot.OvrDef d = com.keiba.core.Slot.ovrDef(a[2]);
            r = b.setSlotOvr(a[1], a[2], reset && d != null ? d.def : v);
        }
        return new String[] { r.msg, r.ok ? "1" : "0", "" };
    }

    private void commandTab(Map<String, Object> vm)
    {
        Map<String, List<Object>> groups = new LinkedHashMap<>();
        for (String[] c : CATALOG)
            groups.computeIfAbsent(c[1], k -> new ArrayList<>())
                    .add(Json.map("id", c[0], "label", c[2], "hint", c[4], "cmd", "/keiba " + c[3], "kinds",
                            new ArrayList<Object>(java.util.Arrays.asList((Object[]) argKinds(c[0])))));
        List<Object> gs = new ArrayList<>();
        for (Map.Entry<String, List<Object>> e : groups.entrySet())
            gs.add(Json.map("title", e.getKey(), "cmds", e.getValue()));
        vm.put("groups", gs);
        vm.put("pools", pools());
    }

    private void playerTab(Map<String, Object> vm, String target)
    {
        List<Object> ps = new ArrayList<>();
        ServerPlayer tp = null;
        for (ServerPlayer o : ks.server().getPlayerList().getPlayers())
        {
            String n = o.getGameProfile().name();
            ps.add(Json.map("name", n, "wallet", ks.economy().balance(o.getStringUUID())));
            if (n.equals(target))
                tp = o;
        }
        vm.put("players", ps);
        vm.put("passportPrice", Math.round(com.keiba.core.TradeSettings.get("black.passportPrice")));
        vm.put("reissuePrice", Math.round(com.keiba.core.TradeSettings.get("black.reissuePrice")));
        vm.put("passportRanks", com.keiba.core.SpecialItems.MAX_RANK);
        if (tp == null)
            return;
        vm.put("targetWallet", ks.economy().balance(tp.getStringUUID()));
        long now = ks.now();
        List<Object> hs = new ArrayList<>();
        for (Horse h : ks.data().horsesOf(tp.getStringUUID()))
        {
            if (h.deceased)
                continue;
            hs.add(Json.map("id", h.id, "name", h.name, "fatigue", h.fatigue, "health", h.health, "mood", h.mood,
                    "injured", h.isInjured(now)));
        }
        vm.put("horses", hs);
    }

    private void infoTab(Map<String, Object> vm)
    {
        GameData d = ks.data();
        long now = ks.now();
        List<Object> lines = new ArrayList<>();
        lines.add(Json.map("k", "オンライン", "v", ks.server().getPlayerList().getPlayerCount() + " 人"));
        lines.add(Json.map("k", "競馬場", "v", d.venues.size() + " か所"));
        List<Object> races = new ArrayList<>();
        for (Venue v : d.venues.values())
        {
            for (RaceInstance i : ks.scheduler().activeOf(v.id))
            {
                RaceDef rd = d.races.get(i.raceId);
                races.add(Json.map("instance", i.id, "venue", v.name, "race", rd == null ? i.raceId : rd.name, "state",
                        i.state.label, "stateKey", i.state.name(), "remainingMs", ks.scheduler().remaining(i, now)));
            }
        }
        lines.add(Json.map("k", "進行中のレース", "v", races.size() + " 件"));
        vm.put("lines", lines);
        vm.put("races", races);
        // 開催: 競馬場ごとに「次のレース」を今すぐ開く / 開催枠を今すぐ開く
        List<Object> vs = new ArrayList<>();
        for (Venue v : d.venues.values())
        {
            if (!v.enabled)
                continue;
            RaceDef nx = null;
            int n = v.rotation.size(), cur = ks.scheduler().cursorOf(v.id);
            for (int k = 0; k < n && nx == null; k++)
                nx = d.races.get(v.rotation.get((cur + k) % n));
            vs.add(Json.map("id", v.id, "name", v.name, "next", nx == null ? "" : nx.name));
        }
        vm.put("venues", vs);
        List<Object> sl = new ArrayList<>();
        for (com.keiba.core.EventSlot s : d.slots.values())
        {
            if (!s.enabled)
                continue;
            RaceDef rd = d.races.get(s.raceId);
            Venue sv = d.venues.get(s.venueId);
            sl.add(Json.map("id", s.id, "name", s.name, "race", rd == null ? s.raceId : rd.name, "venue", sv == null ? s.venueId : sv.name,
                    "nextMs", s.nextStart(now)));
        }
        vm.put("slots", sl);
        // セール: 会場ごとの開催・進行
        List<Object> halls = new ArrayList<>();
        if (ks.trade() != null)
        {
            for (com.keiba.core.SaleVenue sv : ks.trade().sales.venues())
            {
                com.keiba.core.Sales.Event e = ks.trade().sales.activeAt(sv.id);
                Map<String, Object> h = Json.map("id", sv.id, "name", sv.name, "enabled", sv.enabled);
                if (e != null)
                {
                    com.keiba.core.Sales.Lot cl = e.lot();
                    long end = e.state == com.keiba.core.Sales.State.AUCTION ? e.phaseEndMs
                            : e.state == com.keiba.core.Sales.State.RECEIVING ? e.startMs : e.receivingMs;
                    h.put("event", e.id);
                    h.put("state", e.state.label);
                    h.put("stateKey", e.state.name());
                    h.put("lots", e.lots.size());
                    h.put("cur", e.cur + 1);
                    h.put("horse", cl == null ? "" : cl.horseName);
                    h.put("phase", e.state == com.keiba.core.Sales.State.AUCTION ? e.phase.label : "");
                    h.put("bid", cl == null ? 0 : cl.bid);
                    h.put("remainingMs", Math.max(0, end - now));
                }
                halls.add(h);
            }
        }
        vm.put("halls", halls);
    }

    // ================================================================== 操作

    /** 戻り値: {メッセージ, "1"=成功 / "0"=失敗, 次に開くタブ|対象(空なら今のまま)} */
    public String[] handle(ServerPlayer p, String action, Map<String, Object> a)
    {
        if (!isAdmin(p))
            return new String[] { "管理者権限(OP)が必要です", "0", "" };
        String input = clean(Json.str(a, "input", ""));
        String target = Json.str(a, "target", "");
        try
        {
            switch (action)
            {
            case "admin.cmd":
                return runCommand(p, Json.str(a, "id", ""), input.isEmpty() ? clean(Json.str(a, "cmdArg", "")) : input);
            case "admin.give":
            case "admin.take":
                return money(p, action.equals("admin.give"), target, input);
            case "admin.passport":
            {
                ServerPlayer t = Json.b(a, "self", false) ? p : online(target);
                if (t == null)
                    return new String[] { "対象のプレイヤーを選んでください(オンラインのみ。いない人はWeb管理画面の闇市タブから付与できます)", "0", "" };
                String[] r = ks.black().adminGrant(p, t, Json.i(a, "rank", 1));
                return new String[] { r[0], r[1], "" };
            }
            case "admin.passportPrice":
            {
                long v;
                try
                {
                    v = Long.parseLong(input.replace(",", "").replace("_", ""));
                }
                catch (NumberFormatException e)
                {
                    return new String[] { "値段を入力欄に数字で入れてください(単位 G。0以上)", "0", "" };
                }
                String key = Json.str(a, "kind", "price").equals("reissue") ? "black.reissuePrice" : "black.passportPrice";
                com.keiba.core.TradeSettings.Def d = com.keiba.core.TradeSettings.def(key);
                if (v < d.min || v > d.max)
                    return new String[] { "値段が範囲外です", "0", "" };
                com.keiba.core.TradeSettings.set(key, v);
                com.keiba.core.TradeSettings.save(ks.store());
                ks.data().kpi.log("admin_setting", p.getStringUUID(), p.getGameProfile().name(), null, 0, key + "=" + v, "mc", ks.now());
                return new String[] { d.label + "を " + Money.fmt(v) + " にしました", "1", "" };
            }
            case "admin.set":
            case "admin.setdef":
            {
                String key = Json.str(a, "key", "");
                if (key.startsWith("slot|"))
                {
                    double sv = 0;
                    if (!action.equals("admin.setdef"))
                    {
                        try
                        {
                            sv = Double.parseDouble(input.replace(",", "").replace("_", "").trim());
                        }
                        catch (NumberFormatException e)
                        {
                            return new String[] { "入力欄に数字で値を入れてください", "0", "" };
                        }
                    }
                    synchronized (ks.ranchLock())
                    {
                        return slotSet(key, sv, action.equals("admin.setdef"));
                    }
                }
                com.keiba.core.TradeSettings.Def d = com.keiba.core.TradeSettings.def(key);
                if (d == null)
                    return new String[] { "変える設定を、一覧から選んでください", "0", "" };
                double v;
                if (action.equals("admin.setdef"))
                    v = d.def;
                else
                {
                    try
                    {
                        v = Double.parseDouble(input.replace(",", "").replace("_", "").trim());
                    }
                    catch (NumberFormatException e)
                    {
                        return new String[] { "入力欄に数字で値を入れてください(範囲 " + fmtNum(d.min) + "〜" + fmtNum(d.max) + ")", "0", "" };
                    }
                    if (Double.isNaN(v) || v < d.min || v > d.max)
                        return new String[] { "範囲外です(" + fmtNum(d.min) + "〜" + fmtNum(d.max) + ")", "0", "" };
                }
                com.keiba.core.TradeSettings.set(key, v);
                com.keiba.core.TradeSettings.save(ks.store());
                ks.data().kpi.log("admin_setting", p.getStringUUID(), p.getGameProfile().name(), null, 0, key + "=" + v, "mc", ks.now());
                return new String[] { d.label + " を " + fmtNum(v) + " にしました", "1", "" };
            }
            case "admin.tablet":
                return giveTablet(target, false);
            case "admin.admintablet":
                return giveTablet(target, true);
            case "admin.heal":
                return heal(target, Json.str(a, "horse", ""));
            case "admin.skipTo":
            {
                RaceInstance inst = ks.scheduler().instance(Json.str(a, "instance", ""));
                RaceInstance.State to;
                try
                {
                    to = RaceInstance.State.valueOf(Json.str(a, "to", ""));
                }
                catch (IllegalArgumentException e)
                {
                    return new String[] { "飛ばす先の段階が正しくありません", "0", "" };
                }
                String why = ks.scheduler().skipTo(inst, to, ks.now());
                if (why != null)
                    return new String[] { why, "0", "" };
                ks.data().kpi.log("admin_skip", p.getStringUUID(), p.getGameProfile().name(), null, 0,
                        inst.id + " → " + to.label, "mc", ks.now());
                return new String[] { "「" + to.label + "」まで飛ばします(数秒で切り替わります)", "1", "info" };
            }
            case "admin.raceNext":
            {
                RaceInstance inst = ks.scheduler().instance(Json.str(a, "instance", ""));
                String why = ks.scheduler().skipNext(inst, ks.now());
                if (why != null)
                    return new String[] { why, "0", "" };
                ks.data().kpi.log("admin_skip", p.getStringUUID(), p.getGameProfile().name(), null, 0, inst.id + " → 次の段階", "mc", ks.now());
                return new String[] { "次の段階へ進めます(数秒で切り替わります)", "1", "info" };
            }
            case "admin.raceOpen":
            {
                String[] r = ks.scheduler().openRaceNow(Json.str(a, "venue", ""), Json.str(a, "race", ""), ks.now());
                if (r[0] != null)
                    return new String[] { r[0], "0", "" };
                ks.data().kpi.log("admin_open", p.getStringUUID(), p.getGameProfile().name(), null, 0, r[1], "mc", ks.now());
                return new String[] { "レースの出走登録を開きました(" + r[1] + ")。続けて「受付を締め切る」などで進められます", "1", "info" };
            }
            case "admin.slotOpen":
            {
                String[] r = ks.scheduler().openSlotNow(Json.str(a, "slot", ""), Math.max(1, Json.i(a, "minutes", 10)), ks.now());
                if (r[0] != null)
                    return new String[] { r[0], "0", "" };
                ks.data().kpi.log("admin_open", p.getStringUUID(), p.getGameProfile().name(), null, 0, r[1], "mc", ks.now());
                return new String[] { "開催枠の出走登録を開きました(" + r[1] + ")", "1", "info" };
            }
            case "admin.saleOpen":
            {
                if (ks.trade() == null)
                    return new String[] { "売買機能が動いていません", "0", "" };
                com.keiba.core.Ranch.Res r = ks.trade().sales.openNow(Json.str(a, "hall", ""), Math.max(0, Json.i(a, "minutes", 0)), ks.now());
                return new String[] { r.message, r.ok ? "1" : "0", r.ok ? "info" : "" };
            }
            case "admin.saleSkip":
            {
                if (ks.trade() == null)
                    return new String[] { "売買機能が動いていません", "0", "" };
                com.keiba.core.Ranch.Res r = ks.trade().sales.skip(Json.str(a, "event", ""), Json.str(a, "step", ""), ks.now());
                return new String[] { r.message, r.ok ? "1" : "0", r.ok ? "info" : "" };
            }
            case "admin.saleCancel":
            {
                if (ks.trade() == null)
                    return new String[] { "売買機能が動いていません", "0", "" };
                com.keiba.core.Ranch.Res r = ks.trade().sales.cancelEvent(Json.str(a, "event", ""), ks.now());
                return new String[] { r.message, r.ok ? "1" : "0", r.ok ? "info" : "" };
            }
            case "admin.world.start":
            {
                com.keiba.core.WorldEvents.Res r = ks.data().world.start(
                        com.keiba.core.WorldEvents.Kind.parse(Json.str(a, "kind", ""), com.keiba.core.WorldEvents.Kind.INVASION), "", p.getGameProfile().name(),
                        "admin", (int) Json.l(a, "minutes", 0), ks.now());
                return new String[] { r.message, r.ok ? "1" : "0", "" };
            }
            case "admin.world.stop":
                return new String[] { ks.data().world.stop(ks.now()) ? "開催中のイベントを終わらせました" : "開催中のイベントはありません", "1", "" };
            case "admin.world.reserve":
            {
                long inMin = Math.max(1, Json.l(a, "inMin", 30));
                com.keiba.core.WorldEvents.Res r = ks.data().world.reserve(
                        com.keiba.core.WorldEvents.Kind.parse(Json.str(a, "kind", ""), com.keiba.core.WorldEvents.Kind.INVASION),
                        ks.now() + inMin * 60_000L, (int) Json.l(a, "minutes", 0), p.getGameProfile().name(), ks.now());
                return new String[] { r.message, r.ok ? "1" : "0", "" };
            }
            case "admin.world.cancel":
                return new String[] { ks.data().world.cancel(Json.str(a, "id", "")) ? "予約を取り消しました" : "その予約はありません", "1", "" };
            case "admin.sweep":
                ks.director().sweepNow();
                return new String[] { "進行に属さない馬・厩務員・騎手・リードを掃除しました", "1", "" };
            default:
                return new String[] { "未対応の操作です", "0", "" };
            }
        }
        catch (RuntimeException e)
        {
            return new String[] { "失敗しました: " + e.getMessage(), "0", "" };
        }
    }

    /** 入力欄の文字列から制御文字を除く(コマンドの区切りを増やされないように)。 */
    private static String clean(String s)
    {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray())
            if (c >= 0x20 && c != 0x7f)
                b.append(c);
        String t = b.toString().trim();
        return t.length() > 120 ? t.substring(0, 120) : t;
    }

    private String[] runCommand(ServerPlayer p, String id, String arg)
    {
        String[] c = catalog(id);
        if (c == null)
            return new String[] { "そのコマンドはカタログにありません", "0", "" };
        if (!c[4].isEmpty() && arg.isEmpty())
            return new String[] { "下の入力欄に「" + c[4] + "」を入れてください", "0", "" };
        String cmd = "keiba " + c[3] + (arg.isEmpty() || c[4].isEmpty() ? "" : " " + arg);
        ks.server().getCommands().performPrefixedCommand(p.createCommandSourceStack(), cmd);
        return new String[] { "/" + cmd + " を実行しました(結果はチャット欄)", "1", "" };
    }

    private ServerPlayer online(String name)
    {
        for (ServerPlayer o : ks.server().getPlayerList().getPlayers())
            if (o.getGameProfile().name().equals(name))
                return o;
        return null;
    }

    private String[] money(ServerPlayer admin, boolean give, String target, String input)
    {
        ServerPlayer t = online(target);
        if (t == null)
            return new String[] { "対象のプレイヤーを選んでください(オンラインのみ)", "0", "" };
        long amt;
        try
        {
            amt = Long.parseLong(input.replace(",", "").replace("_", ""));
        }
        catch (NumberFormatException e)
        {
            return new String[] { "金額を入力欄に数字で入れてください(単位 G)", "0", "" };
        }
        if (amt <= 0 || amt > 100_000_000_000_000L)
            return new String[] { "金額が範囲外です", "0", "" };
        String uuid = t.getStringUUID();
        if (give)
            ks.economy().deposit(uuid, amt);
        else
        {
            long bal = ks.economy().balance(uuid);
            if (!ks.economy().withdraw(uuid, Math.min(bal, amt)))
                return new String[] { "引けませんでした", "0", "" };
        }
        ks.data().kpi.log("admin_money", admin.getStringUUID(), admin.getGameProfile().name(), null, 0,
                (give ? "+" : "-") + amt + " → " + target, "mc", ks.now());
        return new String[] { target + " の所持金を " + (give ? "+" : "-") + Money.fmt(amt) + " しました(いま "
                + Money.fmt(ks.economy().balance(uuid)) + ")", "1", "" };
    }

    private String[] giveTablet(String target, boolean admin)
    {
        ServerPlayer t = online(target);
        if (t == null)
            return new String[] { "対象のプレイヤーを選んでください(オンラインのみ)", "0", "" };
        net.minecraft.world.item.ItemStack st = new net.minecraft.world.item.ItemStack(
                admin ? com.keiba.mc.item.ModItems.ADMIN_TABLET.get() : com.keiba.mc.item.ModItems.TABLET.get());
        if (!t.getInventory().add(st))
            t.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
        return new String[] { target + " に" + (admin ? "管理者タブレット" : "タブレット") + "を渡しました", "1", "" };
    }

    private String[] heal(String target, String horseId)
    {
        ServerPlayer t = online(target);
        if (t == null)
            return new String[] { "対象のプレイヤーを選んでください", "0", "" };
        Horse h = ks.data().horse(horseId);
        if (h == null || !t.getStringUUID().equals(h.ownerUuid) || h.deceased)
            return new String[] { "その馬は対象の持ち馬ではありません", "0", "" };
        long now = ks.now();
        h.fatigue = 0;
        h.health = 100;
        if (h.mood < 1)
            h.mood = 1;
        if (h.isInjured(now))
            h.shortenInjury(now);
        ks.data().saveHorse(h);
        return new String[] { h.name + " の疲労・怪我・健康を回復しました", "1", "" };
    }
}
