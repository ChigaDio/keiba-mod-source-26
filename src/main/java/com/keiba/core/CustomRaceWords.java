package com.keiba.core;

import java.util.Map;

/**
 * カスタムレースのニュースの言い回し(決まったとき50種・なくなったとき50種)。
 * {host}=開催者 {race}=レース名 {date}=開催日時 {venue}=競馬場 {class}=クラス {dist}=コース・距離 {fee}=出走登録料 {n}=頭数
 */
public final class CustomRaceWords {
    private CustomRaceWords() {}

    public static final String[] SCHEDULED = {
        "{host}さんが「{race}」を開催します。{date}、{venue}で{dist}。出走登録を受け付けています",
        "【開催決定】{host}さん主催「{race}」({class})は{date}に{dist}で行われます",
        "{venue}に新しいレースが誕生。{host}さんの「{race}」が{date}に開催されます",
        "招待状が届きました。{host}さん主催の「{race}」、{date}・{dist}。腕に覚えのある馬は集まれ",
        "「{race}」の開催が決まりました。主催は{host}さん、{date}に{venue}の{dist}です",
        "{host}さんがカスタムレース「{race}」を発表。{class}クラスの{dist}、{date}にゲートが開きます",
        "湖のほとりの{venue}で、{date}に「{race}」が開かれます。主催は{host}さん({class}・{dist})",
        "今夜の話題はこれ。{host}さん主催「{race}」が{date}に決定しました。出走登録は{venue}の受付へ",
        "【新レース】{race}({class}・{dist})。{date}、主催の{host}さんが{venue}に仲間を待っています",
        "「{race}」が予約されました。{date}に{venue}で{dist}。出走できる条件はレース情報で確認を",
        "{host}さんが{venue}を貸し切って「{race}」を開催へ。{date}発走予定です",
        "出走馬募集中。{host}さんの「{race}」は{date}、{class}クラス・{dist}の一戦です",
        "{venue}の受付に新しい貼り紙が。「{race}」{date}開催、主催は{host}さんです",
        "{host}さんが「{race}」の開催を予約。{dist}で{class}クラス、{date}にスタートします",
        "決まりました、「{race}」。{date}の{venue}で、{host}さん主催の{dist}が行われます",
        "カスタムレース開催のお知らせ。「{race}」{date}、{venue}・{dist}。主催:{host}さん",
        "{host}さんの呼びかけで「{race}」が実現。{date}、{class}クラスの馬たちが{dist}を駆けます",
        "出走登録受付中。{venue}で{date}に行われる「{race}」は、{host}さんが開く特別な一戦です",
        "新設レース「{race}」の開催が決定。{date}に{dist}、主催は{host}さん。参加料は{fee}です",
        "{host}さんが立ち上げた「{race}」。{date}の{venue}で、{n}頭立てを予定しています",
        "「{race}」の出走登録が始まりました。{date}、{venue}の{dist}。{host}さんの招待に応えよう",
        "{venue}の湖面に映える一戦になりそう。{host}さん主催「{race}」は{date}発走です",
        "開催予定を更新。{date}に{venue}で「{race}」({class}・{dist})。主催は{host}さん",
        "{host}さんが、自分だけのレース「{race}」を{date}に開催すると発表しました",
        "さあ、集まれ。「{race}」が{date}に{venue}で開かれます。{class}クラス・{dist}、主催は{host}さん",
        "速報:「{race}」の開催が決まりました。{host}さん主催、{date}、{dist}。登録料{fee}",
        "{host}さんのレース「{race}」、{date}に開幕。{venue}の{dist}で{n}頭が走る予定です",
        "{venue}のスタンドに、また新しい旗が立ちます。「{race}」は{date}、主催は{host}さん",
        "「{race}」がカレンダーに追加されました。{date}・{venue}・{dist}。主催:{host}さん",
        "{host}さんが「{race}」の幕を開けます。{date}、{class}クラスの{dist}。出走登録は開催前まで",
        "予約完了。{date}に{venue}で開かれる「{race}」の主催者は{host}さんです",
        "{host}さんが主催するレース「{race}」の出走受付が始まりました。{date}発走・{dist}",
        "夕暮れの{venue}に、{host}さん主催「{race}」が帰ってきます。{date}・{dist}",
        "{date}、{venue}で「{race}」。主催の{host}さんは「いい勝負を見せてほしい」と話しているとか",
        "{host}さん発、「{race}」開催のお知らせ。{class}クラス・{dist}、{date}にゲートイン",
        "{venue}がにぎやかになります。{host}さんの「{race}」が{date}に開催決定",
        "{host}さんが「{race}」を企画。{date}、{dist}で優勝を争います。{venue}にて",
        "出走馬、求む。{host}さん主催の「{race}」({class})は{date}に{venue}で行われます",
        "【お知らせ】{race}が{date}に開催されます。場所は{venue}、距離は{dist}。主催は{host}さん",
        "{host}さんが{venue}で「{race}」を開きます。{date}発走、賞金は参加者の登録料も上乗せ",
        "「{race}」の開催が決まり、{venue}の受付が出走登録を受け付けています。主催:{host}さん、{date}",
        "{date}は{venue}へ。{host}さん主催の「{race}」、{class}クラスの{dist}が待っています",
        "{host}さんの挑戦状「{race}」。{date}に{dist}で白黒つけましょう",
        "新たな一戦が予約されました。「{race}」、{date}、{venue}。主催の{host}さんが出走馬を待っています",
        "「{race}」開催決定!{host}さんが{date}、{venue}に{n}頭の馬を迎えます",
        "{venue}で{date}に行われる「{race}」。主催者の{host}さんが、条件を決めて参加を募っています",
        "{host}さん主催「{race}」の日程が出ました。{date}・{dist}・{class}クラスです",
        "ゲートが開くのは{date}。{host}さんの「{race}」に、あなたの馬も出走してみませんか(登録は{venue}の受付で)",
        "{host}さんが「{race}」を予約しました。{venue}の{dist}、{date}。登録料は{fee}です",
        "カスタムレース「{race}」の開催予定が追加されました。{date}、主催は{host}さん、{venue}にて"
    };

    public static final String[] CANCELLED = {
        "{host}さん主催の「{race}」({date})は、開催が取りやめになりました",
        "残念なお知らせです。{date}に予定されていた「{race}」は中止になりました",
        "「{race}」は開催中止。{host}さんが予約を取り消しました({date}の予定でした)",
        "{venue}の{date}の予定は白紙に。「{race}」は行われません",
        "{host}さんの「{race}」は、{date}の開催を見送りました。登録料は返金されます",
        "【中止】{race}({date}・{dist})。主催の{host}さんが開催を取りやめました",
        "「{race}」の出走受付は終了しました。開催はなくなり、登録料は全員に返金されました",
        "{date}の「{race}」は中止となりました。参加を予定していた方には登録料をお返ししました",
        "{host}さんが「{race}」の予約を取り消し。{venue}のゲートは今回は開きません",
        "出走馬が集まらず、「{race}」({date})は不成立となりました",
        "{venue}で予定されていた「{race}」は開催されません。{host}さん、また次の機会に",
        "「{race}」は流れました。{date}の{dist}は、またの開催をお待ちください",
        "{host}さん主催「{race}」、開催中止のお知らせ。受け付けていた登録は取り消され、登録料は戻ります",
        "{date}の「{race}」に、残念ながら出走する馬が集まりませんでした。開催は見送りです",
        "{venue}の{date}は静かな一日になりそう。「{race}」は中止になりました",
        "「{race}」の開催がなくなりました。主催は{host}さん、予定は{date}でした",
        "お知らせ:{host}さんの「{race}」が中止になりました。登録していた方の馬は牧場へ戻ります",
        "{date}開催予定の「{race}」は、参加者がそろわず中止。登録料は返金済みです",
        "{host}さんが「{race}」をキャンセルしました。{venue}の受付は予約の枠を空けました",
        "ゲートは開かないまま。「{race}」({date})は、開催が取りやめになりました",
        "「{race}」は不成立。{host}さんの企画は、今回は見送りです({dist}・{class}クラス)",
        "中止のお知らせ。{venue}の「{race}」({date})。登録料はすべて返金されます",
        "{host}さんから、「{race}」の開催を見送るとの連絡がありました。参加登録は取り消しです",
        "「{race}」の出走が1頭も決まらず、{date}の開催は中止になりました",
        "{date}の「{race}」は、残念ながら幕を開けられませんでした。主催:{host}さん",
        "【お詫び】{host}さん主催「{race}」は開催中止です。ご登録の馬は、通常どおり出走できる状態に戻りました",
        "{venue}の予約が取り消されました。「{race}」({date})は、またの機会に",
        "「{race}」は中止。{host}さんは「準備を整えて、また挑戦したい」とのことです",
        "{date}の予定だった「{race}」が白紙になりました。登録料は、登録した全員の手元に戻っています",
        "出走を楽しみにしていた皆さまへ。「{race}」({date})は開催されなくなりました",
        "{host}さんの「{race}」は、さまざまな事情で開催を断念。{venue}の{date}は空き枠になりました",
        "「{race}」の開催は取りやめ。{dist}の一戦は幻に終わりました",
        "{venue}からのお知らせ。{date}の「{race}」は行われません。登録料は返金されます",
        "{host}さんの呼びかけに応える馬が足りず、「{race}」は流れてしまいました",
        "開催予定だった「{race}」が中止に。{date}、{host}さんの{venue}での挑戦はお預けです",
        "「{race}」({class}・{dist})の開催はなくなりました。主催の{host}さんがキャンセルしました",
        "{date}の「{race}」は中止です。お預かりした登録料は、すべてお返ししました",
        "予定されていた「{race}」が開かれないことになりました。{host}さんの次の企画に期待です",
        "残念、「{race}」は不成立。{venue}のスタンドは次のレースを待ちます",
        "{host}さんが{date}の「{race}」を取りやめました。出走登録していた方、ごめんなさい",
        "「{race}」は中止となりました。登録は自動的に取り消され、馬たちは元の予定に戻れます",
        "{date}に行われるはずだった「{race}」。主催者の都合により、開催を見送ります",
        "{venue}の{date}、「{race}」は開催できませんでした。登録料は返金済みです",
        "「{race}」、中止。{host}さんのカスタムレースは、また次回に持ち越しです",
        "出走馬ゼロのため、「{race}」({date})は成立しませんでした。{host}さん、次こそ満員御礼を",
        "{host}さんが企画した「{race}」は、中止が決まりました。{dist}の対決は実現せず",
        "{date}の{venue}、「{race}」は取りやめに。受付に並んでいた登録は、すべてもとに戻りました",
        "{host}さんの「{race}」開催中止をお知らせします。登録料{fee}は返金されます",
        "「{race}」は開催されません。{venue}の予約枠は、ほかの方が使えるようになりました",
        "お知らせです。{host}さん主催「{race}」({date})は、残念ながら中止になりました"
    };

    /** 文言をひとつ選んで、{...} を埋める。seed が同じなら同じ文言。 */
    public static String pick(String[] list, long seed, Map<String, String> vars) {
        String s = list[(int) Math.floorMod(seed ^ (seed >>> 17), (long) list.length)];
        for (Map.Entry<String, String> e : vars.entrySet()) s = s.replace("{" + e.getKey() + "}", e.getValue());
        return s;
    }
}
