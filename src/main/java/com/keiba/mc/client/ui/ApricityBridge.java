package com.keiba.mc.client.ui;

import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * ApricityUI(HTML/CSS UIモッド)へのリフレクション経由の橋渡し。コンパイル時依存なし。
 * 確認できていること: ApricityUI.openScreen(String) / closeScreen() が公式ドキュメントにある。
 * 未確認: パッケージ名、ボタン→Java の戻し方。失敗したら isAvailable() が false になり、バニラ画面に自動で戻る。
 */
public final class ApricityBridge {
    private static final Logger LOG = LoggerFactory.getLogger("keiba-ui");
    private static final String[] CANDIDATES = {"com.sighs.apricityui.ApricityUI", "com.sighs.apricityui.init.ApricityUI", "com.sighs.apricityui.api.ApricityUI"};
    private static Method open, close;
    private static boolean probed, available;

    private ApricityBridge() {}

    public static synchronized boolean isAvailable() {
        if (probed) return available;
        probed = true;
        try {
            if (!ModList.get().isLoaded("apricityui")) return false;
            for (String c : CANDIDATES) {
                try {
                    Class<?> k = Class.forName(c);
                    open = k.getMethod("openScreen", String.class);
                    try { close = k.getMethod("closeScreen"); } catch (NoSuchMethodException ignored) { }
                    available = true;
                    LOG.info("ApricityUI を検出しました: {}", c);
                    return true;
                } catch (ClassNotFoundException | NoSuchMethodException ignored) { }
            }
            LOG.warn("ApricityUI は導入されていますが API を見つけられませんでした。バニラ画面を使います。");
        } catch (Throwable t) {
            LOG.warn("ApricityUI の検出に失敗: {}", t.toString());
        }
        return false;
    }

    /** 成功なら true。例外は握りつぶして false(呼び出し側がフォールバックする)。 */
    public static boolean openScreen(String path) {
        if (!isAvailable()) return false;
        try { open.invoke(null, path); return true; }
        catch (Throwable t) { LOG.warn("ApricityUI.openScreen 失敗: {}", t.toString()); available = false; return false; }
    }

    public static void closeScreen() {
        if (!available || close == null) return;
        try { close.invoke(null); } catch (Throwable ignored) { }
    }
}
