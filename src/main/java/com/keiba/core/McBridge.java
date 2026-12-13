package com.keiba.core;

import java.util.List;

/**
 * Minecraft の持ち物への橋渡し(ファンレターの贈り物・請求書のアイテム)。
 * コアはMinecraftを知らないので、mc 側(KeibaServer)がこのインターフェースを実装して GameData.mc に入れる。
 * Web のスレッドから呼ばれても、実装がサーバースレッドで実行して結果を返す。入っていない(単体サーバー)ときは null。
 * 「持ち物に空きがなければ受け取れない」は、canGive が判断する。
 */
public interface McBridge {
    /** アイテム1種類の個数。 */
    final class Stack {
        public final String id;
        public final int n;
        public Stack(String id, int n) { this.id = id; this.n = n; }
    }

    /** ゲームに入っていて、持ち物を調べられる。 */
    boolean online(String uuid);

    /** すべて入れる余地があれば null、なければ理由(「持ち物に空きがありません」など)。 */
    String canGive(String uuid, List<Stack> items);

    /** 持ち物に入れる(入りきらなければ何も入れず理由を返す)。成功は null。 */
    String give(String uuid, List<Stack> items);

    /** 持ち物にあるそのアイテムの個数。ゲームにいないときは -1。 */
    int count(String uuid, String itemId);

    /** すべて持っていれば取り上げて null、足りなければ何も取らず理由を返す。 */
    String take(String uuid, List<Stack> items);

    /** アイテムIDが実在すれば表示名、なければ null。 */
    String nameOf(String itemId);

    /** アイテムの検索(IDや名前の一部)。[id, 名前] の配列。 */
    List<String[]> search(String query, int limit);

    /** 近くにいるプレイヤーのUUID(自分を除く)。 */
    List<String> nearby(String uuid);
}
