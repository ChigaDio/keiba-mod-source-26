package com.keiba.core;

/**
 * プレイヤーの種付け(Ranch / マイクラ側 / マイページ)が、生産牧場の友好度のルールを共有するための入口。
 * 生産牧場が無い(未設定)ときは何もしない。
 */
public final class FarmRules {
    private FarmRules() {}
    static volatile ProducerFarms farms;

    /** 使えない理由(使えるなら null)。 */
    public static String studDeny(String uuid, Horse stud, long now) { ProducerFarms f = farms; return f == null ? null : f.studDeny(uuid, stud, now); }

    /** 友好度で割り引いた種付け料。 */
    public static long studFee(String uuid, Horse stud) { ProducerFarms f = farms; return f == null ? stud.studFee : f.studFee(uuid, stud); }

    /** 一覧に出す注記(使えない理由。使えるなら空)。 */
    public static String studNote(String uuid, Horse stud, long now) { String d = studDeny(uuid, stud, now); return d == null ? "" : d; }

    public static void onStud(String uuid, Horse stud, long fee, long now) { ProducerFarms f = farms; if (f != null) f.onStud(uuid, stud, fee, now); }
}
