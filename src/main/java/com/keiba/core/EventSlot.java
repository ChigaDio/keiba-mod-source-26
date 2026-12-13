package com.keiba.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/**
 * 開催枠(競馬の日・配信者ダービーなど)。「決めた曜日・時刻に、このレースをこの競馬場で走らせる」という予約。
 * 通常のローテーションとは別に、開始の leadMin 分前に出走登録を開き、時刻ちょうどに受付を締めて始める。
 * 単発(onceMs)なら1回きり。曜日つき(dayMask と minuteOfDay)なら毎週。invite に名前を入れると招待制(その人の馬だけ出走できる)。
 */
public final class EventSlot {
    public String id = "", name = "", venueId = "", raceId = "", sponsor = "", note = "";
    public boolean enabled = true;
    /** 0=単発(onceMs を使う)。bit0=月 … bit6=日 */
    public int dayMask = 0;
    public int minuteOfDay = 21 * 60;
    public long onceMs = 0;
    public int leadMin = 120;
    /** 優勝馬の馬主へのスポンサー賞(G) */
    public long bonusPrize = 0;
    /** 招待制: プレイヤー名(大文字小文字を区別しない)。空なら誰でも */
    public List<String> invite = new ArrayList<>();
    /** 最後に枠を開いた開催時刻(重複して開かないための記録) */
    public long lastOpenedFor = 0;
    public int zoneOffsetMin = Integer.MIN_VALUE;

    public int zone() { return zoneOffsetMin == Integer.MIN_VALUE ? TradeSettings.i("cpu.zoneOffsetMin") : zoneOffsetMin; }

    /** now 以降で最初の開催時刻(ms)。無ければ -1。 */
    public long nextStart(long now) {
        if (dayMask == 0) return onceMs > 0 && onceMs >= now ? onceMs : -1;
        ZoneOffset z = ZoneOffset.ofTotalSeconds(zone() * 60);
        LocalDate today = Instant.ofEpochMilli(now).atOffset(z).toLocalDate();
        for (int d = 0; d <= 8; d++) {
            LocalDate day = today.plusDays(d);
            int bit = day.getDayOfWeek().getValue() - 1;
            if ((dayMask & (1 << bit)) == 0) continue;
            long t = day.atStartOfDay(z).toInstant().toEpochMilli() + minuteOfDay * 60_000L;
            if (t >= now) return t;
        }
        return -1;
    }

    public boolean canEnter(String playerName) {
        if (invite.isEmpty()) return true;
        for (String n : invite) if (n.equalsIgnoreCase(playerName)) return true;
        return false;
    }

    public String validate() {
        if (id.isBlank() || !id.matches("[A-Za-z0-9_-]{1,40}")) return "IDは英数字・_・-の40文字までです";
        if (name.isBlank()) return "名前を入力してください";
        if (venueId.isBlank() || raceId.isBlank()) return "競馬場とレースを選んでください";
        if (minuteOfDay < 0 || minuteOfDay >= 1440) return "時刻が不正です";
        if (dayMask == 0 && onceMs <= 0) return "曜日か、単発の日時を決めてください";
        if (leadMin < 5 || leadMin > 7 * 24 * 60) return "登録を開く時間は5分〜7日前にしてください";
        if (bonusPrize < 0) return "スポンサー賞が不正です";
        if (enabled && Ops.active()) {   // 開催は、営業時間の中だけ(単発は別の日でもよい)
            if (dayMask == 0) { if (!Ops.startOk(onceMs, 0)) return "単発の開催日時は、" + Ops.startRuleText() + "にしてください(別の日でもかまいません)"; }
            else if (!Ops.minuteStartOk(Math.floorMod(minuteOfDay - zone() + TradeSettings.i("ops.zoneOffsetMin"), 1440)))
                return "毎週の開催時刻は、" + Ops.startRuleText() + "にしてください";
        }
        return null;
    }

    public String describe() {
        if (dayMask == 0) return "単発";
        String[] dn = {"月", "火", "水", "木", "金", "土", "日"};
        StringBuilder sb = new StringBuilder("毎週");
        for (int i = 0; i < 7; i++) if ((dayMask & (1 << i)) != 0) sb.append(dn[i]);
        return sb.append(String.format(" %02d:%02d", minuteOfDay / 60, minuteOfDay % 60)).toString();
    }

    public Map<String, Object> toMap() {
        return Json.map("id", id, "name", name, "venueId", venueId, "raceId", raceId, "sponsor", sponsor, "note", note, "enabled", enabled, "dayMask", dayMask,
                "minuteOfDay", minuteOfDay, "onceMs", onceMs, "leadMin", leadMin, "bonusPrize", bonusPrize, "invite", new ArrayList<Object>(invite),
                "lastOpenedFor", lastOpenedFor, "zoneOffsetMin", zoneOffsetMin == Integer.MIN_VALUE ? "" : (Object) zoneOffsetMin);
    }

    public static EventSlot fromMap(Map<String, Object> m) {
        EventSlot s = new EventSlot();
        s.id = Json.str(m, "id", ""); s.name = Json.str(m, "name", ""); s.venueId = Json.str(m, "venueId", ""); s.raceId = Json.str(m, "raceId", "");
        s.sponsor = Json.str(m, "sponsor", ""); s.note = Json.str(m, "note", ""); s.enabled = Json.b(m, "enabled", true);
        s.dayMask = Json.i(m, "dayMask", 0) & 0x7F; s.minuteOfDay = Json.i(m, "minuteOfDay", 21 * 60); s.onceMs = Json.l(m, "onceMs", 0);
        s.leadMin = Json.i(m, "leadMin", 120); s.bonusPrize = Json.l(m, "bonusPrize", 0); s.lastOpenedFor = Json.l(m, "lastOpenedFor", 0);
        for (Object o : Json.list(m, "invite")) { String n = String.valueOf(o).trim(); if (!n.isEmpty()) s.invite.add(n); }
        Object z = m.get("zoneOffsetMin");
        s.zoneOffsetMin = z instanceof Number n ? n.intValue() : Integer.MIN_VALUE;
        return s;
    }
}
