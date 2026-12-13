package com.keiba.core;

/** 内部通貨(G)の口座。賞金・馬券・種付け料・エサ代などの入出金を一元管理。ゲーム内アイテムとの両替は別層。 */
public final class Economy {
    private final Store store;

    public Economy(Store store) { this.store = store; }

    public synchronized long balance(String playerId) {
        java.util.Map<String, Object> m = store.getMap(Store.NS_WALLETS, playerId);
        return m == null ? 0 : Json.l(m, "balance", 0);
    }

    private void write(String playerId, long bal) {
        store.putMap(Store.NS_WALLETS, playerId, Json.map("balance", bal, "updated", System.currentTimeMillis()));
    }

    /** 残高を直接設定する(管理画面用)。 */
    public synchronized void setBalance(String playerId, long amount) { write(playerId, Math.max(0, amount)); }

    public synchronized void deposit(String playerId, long amount) {
        if (amount <= 0) return;
        write(playerId, balance(playerId) + amount);
    }

    /** 残高が足りなければ false(何も変更しない)。 */
    public synchronized boolean withdraw(String playerId, long amount) {
        if (amount < 0) return false;
        long b = balance(playerId);
        if (b < amount) return false;
        write(playerId, b - amount);
        return true;
    }

    public synchronized boolean transfer(String from, String to, long amount) {
        if (!withdraw(from, amount)) return false;
        deposit(to, amount);
        return true;
    }
}
