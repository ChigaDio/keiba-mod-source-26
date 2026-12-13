package com.keiba.core;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC(MySQL/MariaDB/PostgreSQL/SQLite/H2 など)の保存先。
 * 1テーブル keiba_kv(ns, id, json, updated) に JSON をそのまま保存するので、スキーマ変更が不要。
 * ドライバ jar は mods フォルダ(または NeoForge のクラスパス)に置く。url 例: jdbc:mysql://localhost:3306/keiba
 */
public final class JdbcStore implements Store {
    private final String url, user, pass;
    private Connection conn;
    private final String table;

    public JdbcStore(String url, String user, String pass, String table) {
        this.url = url; this.user = user; this.pass = pass;
        this.table = table == null || table.isEmpty() ? "keiba_kv" : table.replaceAll("[^A-Za-z0-9_]", "");
        init();
    }

    private synchronized Connection c() throws SQLException {
        if (conn == null || conn.isClosed() || !conn.isValid(2)) {
            conn = DriverManager.getConnection(url, user, pass);
            conn.setAutoCommit(true);
        }
        return conn;
    }

    private void init() {
        try (Statement st = c().createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS " + table + " (ns VARCHAR(48) NOT NULL, id VARCHAR(190) NOT NULL, json LONGTEXT NOT NULL, updated BIGINT NOT NULL, PRIMARY KEY (ns, id))");
        } catch (SQLException e) { throw new IllegalStateException("DB初期化に失敗: " + e.getMessage(), e); }
    }

    @Override
    public synchronized void put(String ns, String id, String json) {
        try {
            int n;
            try (PreparedStatement ps = c().prepareStatement("UPDATE " + table + " SET json=?, updated=? WHERE ns=? AND id=?")) {
                ps.setString(1, json); ps.setLong(2, System.currentTimeMillis()); ps.setString(3, ns); ps.setString(4, id);
                n = ps.executeUpdate();
            }
            if (n == 0) {
                try (PreparedStatement ps = c().prepareStatement("INSERT INTO " + table + " (ns, id, json, updated) VALUES (?,?,?,?)")) {
                    ps.setString(1, ns); ps.setString(2, id); ps.setString(3, json); ps.setLong(4, System.currentTimeMillis());
                    ps.executeUpdate();
                }
            }
        } catch (SQLException e) { throw new IllegalStateException("DB書き込み失敗: " + e.getMessage(), e); }
    }

    @Override
    public synchronized String get(String ns, String id) {
        try (PreparedStatement ps = c().prepareStatement("SELECT json FROM " + table + " WHERE ns=? AND id=?")) {
            ps.setString(1, ns); ps.setString(2, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : null; }
        } catch (SQLException e) { throw new IllegalStateException("DB読み込み失敗: " + e.getMessage(), e); }
    }

    @Override
    public synchronized boolean delete(String ns, String id) {
        try (PreparedStatement ps = c().prepareStatement("DELETE FROM " + table + " WHERE ns=? AND id=?")) {
            ps.setString(1, ns); ps.setString(2, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) { throw new IllegalStateException("DB削除失敗: " + e.getMessage(), e); }
    }

    @Override
    public synchronized List<String> ids(String ns) {
        List<String> l = new ArrayList<>();
        try (PreparedStatement ps = c().prepareStatement("SELECT id FROM " + table + " WHERE ns=? ORDER BY id")) {
            ps.setString(1, ns);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) l.add(rs.getString(1)); }
        } catch (SQLException e) { throw new IllegalStateException("DB一覧失敗: " + e.getMessage(), e); }
        return l;
    }

    @Override
    public synchronized void close() {
        try { if (conn != null) conn.close(); } catch (SQLException ignore) { }
    }
}
