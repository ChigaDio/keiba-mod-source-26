package com.keiba.core;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 起動スクリプト(Docker など)から使う小さなコマンド。ゲームの起動「前」に、予約された復元を展開する。
 * 使い方: java -cp keiba.jar com.keiba.core.BackupCli apply <バックアップのフォルダ>
 *         java -cp keiba.jar com.keiba.core.BackupCli pending <バックアップのフォルダ>   (予約があれば 0 を返す)
 */
public final class BackupCli {
    private BackupCli() {}

    public static void main(String[] a) throws Exception {
        if (a.length < 2) { System.err.println("usage: BackupCli apply|pending <backupDir>"); System.exit(2); }
        Path dir = Paths.get(a[1]);
        switch (a[0]) {
            case "apply":
                try {
                    boolean did = Backup.applyPending(dir, System.currentTimeMillis());
                    System.out.println(did ? "バックアップから復元しました" : "復元の予約はありません");
                } catch (Exception e) { System.err.println("復元に失敗: " + e.getMessage()); System.exit(1); }
                break;
            case "pending":
                System.exit(Backup.pending(dir.toAbsolutePath().normalize()) != null ? 0 : 1);
                break;
            default: System.err.println("unknown command"); System.exit(2);
        }
    }
}
