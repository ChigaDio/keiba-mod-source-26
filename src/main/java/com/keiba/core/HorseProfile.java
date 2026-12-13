package com.keiba.core;

import java.util.*;

/**
 * 競走馬の紹介文(歴代の名馬の紹介のような文章)と、競馬ヒストリー(年表・1走ごとのひとこと)。
 * <p>
 * 馬の戦績(レース結果の記録)・勝ち方・得意な舞台・連勝・人気と着順・称号・ライバル・血統・産駒などの「事実」を集め、
 * たくさんの文の型(Tpl の書き方: [a|b]・&lt;言い回し&gt;・{差し込み})から、事実がそろう型だけを選んで組み合わせる。
 * 同じ馬には、同じ戦績なら同じ文章が出る(馬のIDと走った数から乱数を決める)。戦績が増えると文章も変わる。
 * 能力値・気性・成長型・適性は、引退したあと(または亡くなったあと)の馬にだけ書く。現役の馬の秘密は守る。
 * 騎手のことは書かない(騎手は存在しないので、勝ち方は馬の走りだけで語る)。
 */
public final class HorseProfile {
    private HorseProfile() {}

    // ------------------------------------------------------------------ 言い回し
    static {
        Tpl.vocab("hp_great", "堂々たる", "ひときわ目を引く", "非凡な", "力強い", "しなやかな", "凛とした", "芯の強い", "品のある", "勢いのある", "どこか華のある");
        Tpl.vocab("hp_brave", "闘志あふれる", "負けん気の強い", "気迫のこもった", "粘り強い", "勝負強い", "ひたむきな", "燃えるような", "気合のこもった");
        Tpl.vocab("hp_run", "鋭い脚", "伸びやかな走り", "しぶとい走り", "豪快な走り", "軽やかな走り", "切れ味鋭い末脚", "力強い走り", "勝負根性あふれる走り");
        Tpl.vocab("hp_fans", "ファン", "競馬ファン", "スタンドの観客", "関係者", "厩舎のスタッフ");
        Tpl.vocab("hp_keep", "記憶に残る", "語り継がれる", "忘れがたい", "胸に刻まれる", "ファンの心に残る");
        Tpl.vocab("hp_won", "勝ち切った", "制した", "ものにした", "飾った", "決めた", "手にした");
        Tpl.vocab("hp_amaze", "驚かせた", "沸かせた", "うならせた", "どよめかせた", "唸らせた");
        Tpl.vocab("hp_tale", "物語", "歩み", "足跡", "軌跡", "ストーリー");
        Tpl.vocab("hp_then", "その後は", "続く", "そして", "やがて", "それからは", "以降は");
    }

    // ------------------------------------------------------------------ 文の型(分野ごと)

    /** 出自: 名前・血統・生産牧場・毛色・性別。 */
    static final String[] ORIGIN = {
            "{name}は、{sire}を父に、{dam}を母に生まれた<hp_great>[牡馬|牝馬|馬]。",
            "{sire}と{dam}のあいだに生まれた{name}。[生まれながらにして|早くから|幼いころから][注目|期待|評判]を集めた{sex}だった。",
            "{name}の[父|お父さん]は{sire}、[母|お母さん]は{dam}。[血統|配合|生まれ]からして[期待|注目|楽しみ]の{sex}だった。",
            "{coat}の[美しい|目立つ|印象的な]毛色で知られる{name}は、{sire}の[血を引く|産駒]として世に出た。",
            "{breeder}の牧場で[生まれた|育った|産声を上げた]{name}は、{sire}と{dam}の[子|産駒]である。",
            "[父|父親]{sire}、[母|母親]{dam}。{name}は[その血を受け継ぎ|その血筋を背負い|そんな血統に生まれ]、[ターフ|競馬場|レースの世界]へと歩み出した。",
            "{lineage}の[流れをくむ|系統に連なる|血を引く]{name}は、{sire}を父に持つ{sex}である。",
            "{coat}の{sex}、{name}。{sire}×{dam}という[配合|血統]から、[どんな|どれほどの]走りを見せるのか[と注目された|が楽しみだった|と期待が集まった]。",
            "{damsire}を母の父に持つ{name}は、{sire}の[子|産駒]として[生を受けた|生まれた|誕生した]。",
            "{name}の[物語|歩み|ストーリー]は、{sire}と{dam}の[出会い|配合|交配]から[はじまった|始まる]。",
    };
    /** 出自(血統がわからない馬)。 */
    static final String[] ORIGIN_MIN = {
            "{name}は、[どこか|ひときわ]<hp_great>[雰囲気|佇まい]をもつ{sex}である。",
            "[ターフ|競馬場]に現れた{sex}、{name}。[その|あの]<hp_run>で[注目|評判]を集めた。",
            "{name}という名の{sex}は、[競馬場|ターフ]で[ひときわ|独特の]存在感を放っていた。",
    };

    /** デビュー戦。 */
    static final String[] DEBUT = {
            "[デビュー戦|初陣|初めてのレース]は{age0}、{debutRace}。{debutRank}着で[ターフ|競馬]の世界に[足を踏み入れた|第一歩を記した|名乗りを上げた]。",
            "{debutRace}で[迎えた|臨んだ|挑んだ][初陣|デビュー戦]は{debutRank}着。[ここから|この日から]{name}の[<hp_tale>|物語]が[動き出す|始まった]。",
            "{age0}の{debutRace}で[デビュー|初出走]。結果は{debutRank}着だった。",
            "[新馬の|デビューの|初戦の]{debutRace}は{debutRank}着。[この時は|当時は]{name}の[本当の|真の]力を[誰も|まだ誰も]知らなかった。",
            "{name}のデビューは{age0}の{debutRace}。{debutRank}着という[結果|成績]で[幕を開けた|スタートを切った]。",
    };
    static final String[] DEBUT_WIN = {
            "[デビュー戦|初陣]の{debutRace}を[<hp_won>|白星で飾り]、[いきなり|早くも|鮮烈に][頭角を現した|存在感を示した|名乗りを上げた]。",
            "{debutRace}での[デビュー|初陣]は[見事な|鮮やかな|堂々たる][勝利|白星]。<hp_fans>を[<hp_amaze>|驚かせた]。",
            "{age0}の{debutRace}で[初陣|デビュー戦]を[勝利で飾った|白星発進とした|制した]{name}。[ここから|ここが]<hp_great>[伝説|物語]の[始まり|幕開け]だった。",
    };
    static final String[] FIRSTWIN = {
            "[初勝利|初白星]は{firstWinN}戦目の{firstWinRace}。[待望の|ようやくの|念願の][勝利|白星]に[陣営|関係者|オーナー]も[胸をなで下ろした|笑顔を見せた|喜んだ]。",
            "{firstWinN}戦目、{firstWinRace}で[ついに|とうとう|やっと][初勝利|初白星]を[<hp_won>|あげた|つかんだ]。",
            "{firstWinRace}で[挙げた|あげた|つかんだ][初めての|最初の][勝ち星|勝利]は、{firstWinN}戦目のことだった。",
            "[勝ち星|初白星]に[届いた|たどり着いた]のは{firstWinN}戦目の{firstWinRace}。<hp_keep>[一戦|1勝]となった。",
    };

    /** 戦績。 */
    static final String[] CAREER = {
            "通算{runs}戦{wins}勝(2着{seconds}回・3着{thirds}回)。[<hp_great>|堂々たる]戦績を[残した|築いた|積み上げた]。",
            "ここまで{runs}戦して{wins}勝、2着{seconds}回に3着{thirds}回。[馬券|着順]に[絡む|顔を出す]安定感が[光る|持ち味だ|魅力だ]。",
            "{runs}戦{wins}勝という[戦績|成績]。[数字|記録]以上に[<hp_keep>|強い印象を残す]{sex}だった。",
            "[戦績|成績]は{runs}戦{wins}勝、[獲得賞金は|稼いだ賞金は]{earn}。",
            "{runs}[回|戦]走って{wins}[回|度]勝利。[獲得|稼ぎ出した]賞金は{earn}に[のぼる|達した|及んだ]。",
            "通算{runs}戦、{wins}勝を[あげ|記録し]、賞金は{earn}に[到達|達した]。",
    };
    static final String[] CAREER_G1 = {
            "[G1|最高峰のG1]を{g1}勝。[堂々たる|文句なしの]<hp_great>[実績|名馬]と言えるだろう。",
            "[G1|大舞台]では{g1}度も{bestRace}[など|を含む]頂点に立ち、[その名を|名前を][轟かせた|刻んだ|歴史に残した]。",
            "{bestRace}を[<hp_won>|制し]、G1通算{g1}勝。[トップホース|一流馬]の[仲間入り|証]を[果たした|示した]。",
            "G1通算{g1}勝という[輝かしい|燦然と輝く|見事な][戦績|勲章]。なかでも{bestRace}は[<hp_keep>|格別の]一戦だった。",
    };
    /** G1の勝利数はあるが、記録に残っている直近のレースにG1の勝利が見えないとき(古い勝利)。 */
    static final String[] CAREER_G1_OLD = {
            "[G1|最高峰のG1]を{g1}勝。[堂々たる|文句なしの]<hp_great>[実績|名馬]と言えるだろう。",
            "G1通算{g1}勝という[輝かしい|燦然と輝く|見事な][戦績|勲章]を[持つ|残した]。",
            "G1で{g1}度[頂点に立ち|栄冠に輝き]、[その名を|名前を][轟かせた|刻んだ|歴史に残した]。",
    };
    static final String[] CAREER_BEST = {
            "[最も|いちばん]大きな[勝利|白星]は{bestVenue}の{bestRace}。[あの|その]一戦は[<hp_keep>|今も語り草だ]。",
            "{bestRace}([{bestGrade}|格付け{bestGrade}])での[勝利|白星]は、{name}の[キャリア|戦歴]で[ひときわ|もっとも][輝く|光る]。",
            "[出世|勝ち上がり]を[決定づけた|印象づけた]のは、{bestRace}の{bestGrade}[制覇|勝利]だった。",
    };
    static final String[] NOWIN = {
            "{runs}戦して未勝利[ながら|だが]、{bestRank}着という[健闘|好走]を[見せた|残した]。",
            "[勝ち星|白星]には[まだ|あと一歩]届かないが、{runs}戦の[経験|キャリア]が[血肉|力]になっている。",
    };

    /** 勝ち方・脚質・舞台。 */
    static final String[] STYLE = {
            "[レースぶり|脚質]は{style}。[持ち味|得意の形]を[生かし|武器に]、{bestStyleWins}勝を[あげている|積み上げた]。",
            "{style}の[競馬|レース運び]で[らしさ|持ち味]を[見せる|発揮する|出す]{sex}。",
            "[得意とするのは|十八番は|勝ちパターンは]{style}の[競馬|形]。[その|この]型にハマれば<hp_brave>[走り|競馬]を[見せた|披露した]。",
            "[位置取り|展開]は{style}。<hp_run>が[何よりの|最大の][武器|魅力]だった。",
    };
    static final String[] TERRAIN = {
            "{favSurface}の{favDist}が[得意の|主戦場の|庭の]舞台で、そこで{favSurfaceWins}勝を[あげた|積んだ]。",
            "[走る|主戦場の]舞台は{favSurface}。とくに{favDist}では[堅実|安定|頼れる][だった|な存在だった]。",
            "{favVenue}[での|を舞台にした][レース|競走]で[力|真価]を[発揮した|示した|見せつけた]。",
            "[距離|守備範囲]は{distRange}[と|と幅広く]、[どんな|様々な]流れにも[対応した|応えた]。",
            "{favSurface}[巧者|専門家]として[知られ|鳴らし]、{favVenue}では[ひときわ|とくに][強さ|存在感]を[見せた|放った]。",
    };
    static final String[] FAST = {
            "[上がり|ラスト]3ハロン{last3f}秒という[末脚|切れ]は[圧巻|見事|強烈]で、{last3fRace}で[記録|披露]した。",
            "{last3fRace}で[計時した|見せた]上がり{last3f}秒は、{name}の[最速|ベスト]。[<hp_run>|鋭い切れ味]を[印象づけた|証明した]。",
            "[ゴール前の|最後の]<hp_run>は[<hp_keep>|圧倒的]で、上がり{last3f}秒を[計時|マーク]した{last3fRace}は[ひときわ|ことさら][目を引いた|光った]。",
    };
    static final String[] MARGIN = {
            "{marginRace}では[2着|後続]に{margin}秒もの[差|大差]をつける[圧勝|独走]。[<hp_fans>|観客]を[<hp_amaze>|驚かせた]。",
            "[圧巻|衝撃]だったのは{marginRace}。{margin}秒[差|もの差]をつけての[快勝|圧勝]に[どよめき|歓声]が[起きた|上がった]。",
            "{marginRace}の{margin}秒[差|大差]の[勝利|圧勝]は、[まさに|文字どおり][独壇場|ひとり舞台]だった。",
    };
    static final String[] UPSET = {
            "{upsetRace}では{upsetPop}番人気の[低評価|伏兵]を[覆し|ひっくり返し]、[見事|鮮やかに][勝利|白星]。[単勝|オッズ]{upsetOdds}倍の[波乱|大駆け]を[演じた|巻き起こした]。",
            "[伏兵|穴馬]{name}が{upsetPop}番人気で{upsetRace}を[<hp_won>|制した]。[人気薄|低評価]を[ものともしない|跳ね返す][<hp_brave>走り|快走]だった。",
            "{upsetPop}番人気、単勝{upsetOdds}倍。{upsetRace}の[勝利|白星]は[波乱|大波乱]を[呼んだ|呼び込んだ]。",
    };
    static final String[] FAVOR = {
            "1番人気に[推された|支持された]ことが{favCount}度。[期待|人気]に[応えた|違わぬ]走りで、{favWins}度は[勝利|白星]を[手にした|つかんだ]。",
            "{favCount}度の1番人気[に推され|を背負い]、そのうち{favWins}度[で|は]期待どおりの[結果|勝利]を[出した|残した]。",
    };
    static final String[] STREAK = {
            "[一時|ある時期]は{streak}連勝を[記録|マーク]。[破竹の勢い|勢いに乗った走り]で[連戦連勝|白星を重ねた]。",
            "{streak}連勝[という|を飾る]<hp_great>[快進撃|走り]を[見せた|披露した]のも[<hp_keep>|大きな]出来事だった。",
            "[ひと息に|一気に]{streak}連勝。{name}の[勢い|充実]は[誰にも|だれにも][止められ|とめられ]なかった。",
    };
    static final String[] COMEBACK = {
            "{loseRace}で[敗れた|黒星を喫した|苦杯をなめた]あとも[気持ちを|意欲を][切らさず|失わず]、{comebackRace}で[見事に|鮮やかに][巻き返した|立て直した]。",
            "[敗戦|黒星]の{loseRace}から{comebackRace}へ。[悔しさ|負け]を[バネ|糧]に[勝利|白星]を[つかみ取った|取り返した]。",
            "{loseRace}の[悔しい|痛い][敗戦|黒星]を[乗り越え|跳ね返し]、{comebackRace}で[復活|雪辱]の[勝利|白星]。",
    };
    static final String[] CLOSE = {
            "[2着|惜敗]が{seconds}回[と|もあり]、[あと一歩|あと少し]の[競馬|レース]も[少なくなかった|多かった]。",
            "[勝ち切れ|白星に届か]ない[レース|競馬]も[あった|あり]、2着{seconds}回[の|という][悔しさ|記録]を[残した|刻んだ]。",
    };

    /** 称号・ライバル。 */
    static final String[] TITLE = {
            "[その|数々の]<hp_run>から「{title1}」の[異名|称号]で[呼ばれた|親しまれた|知られた]。",
            "ファンは{name}を「{title1}」と[呼んだ|呼んで親しんだ|讃えた]。",
            "「{title1}」[──|、]それが{name}に[贈られた|ついた|冠された][異名|称号]である。",
            "「{title1}」「{title2}」[と|という]二つの[異名|称号]を[持つ|もらった]、[<hp_great>|ひときわ個性的な][存在|{sex}]。",
    };
    static final String[] RIVAL = {
            "[宿命の|生涯の|好敵手の]ライバルは{rivalName}。「{rivalTitle}」と[呼ばれ|称され]、{rivalMeets}度の[対決|勝負]を[繰り広げた|重ねた]。",
            "{rivalName}との[対決|勝負]は{rivalMeets}度[におよび|を数え]、「{rivalTitle}」の[関係|間柄]として[語られた|知られた]。",
            "[好敵手|ライバル]{rivalName}の存在が{name}を[強く|さらに強く][した|育てた]。「{rivalTitle}」[と|という]関係は[<hp_keep>|見どころ]だった。",
            "[ターフ|レース]では{rivalName}と{rivalMeets}度[ぶつかり|顔を合わせ]、[互いに|ともに][譲らなかった|切磋琢磨した]。",
    };
    static final String[] RIVAL_EDGE = {
            "{rivalName}との[直接対決|対戦成績]は{myWins}勝{otherWins}敗。[互いに|ともに][力を高め合った|譲らなかった]。",
            "{rivalName}に対する[対戦成績|成績]は{myWins}勝{otherWins}敗[と|で]、[勝ち負けを|白星を][分け合った|取り合った]。",
    };

    /** 秘密の情報(引退後の馬だけ)。 */
    static final String[] PRIVATE_TEMPER = {
            "[気性|性格]は{temper}。[その|この][気性|性格]が[走り|レース運び]に[にじみ出ていた|表れていた|そのまま出た]。",
            "{temper}[気性|性格]の{sex}で、[厩舎|陣営]では[扱い|付き合い]に[気を配った|苦労もした|工夫が要った]という。",
    };
    static final String[] PRIVATE_GROWTH = {
            "[成長|キャリア]は{growth}型。[時間|年齢]とともに[力をつけ|強くなり]、[ピーク|充実期]を[迎えた|むかえた]。",
            "{growth}[と|という][成長曲線|タイプ]で、[能力|力]の[出方|伸び方]に[特徴|個性]があった。",
    };
    static final String[] PRIVATE_STAT = {
            "[能力|資質]では{topStat}が[ずば抜けて|とくに|ひときわ][高く|優れ]、{topStat}[を武器に|で]ライバルを[退けた|圧倒した|上回った]。",
            "{topStat}の[高さ|強さ]が[最大の|何よりの][武器|持ち味]。そこに{subStat}[も|が]加わり、[総合力|バランス]で[勝負した|戦った]。",
    };
    static final String[] PRIVATE_APT = {
            "[適性|守備範囲]は{aptNote}。[得意|持ち味]の[条件|舞台]では[負けなかった|無類の強さを見せた]。",
            "{aptNote}の[適性|条件]に[恵まれ|ぴったり合い]、[舞台|条件]が[合えば|ハマれば][強かった|力を出し切った]。",
    };

    /** 血統・家族・賞金。 */
    static final String[] BLOOD = {
            "[配合|血統]の[特徴|妙]は「{bloodNote}」。[血の|配合の][力|妙]が[走りに|競走成績に][表れた|出た]。",
            "{bloodNote}。そんな[血統|配合]の[背景|裏付け]を[背負い|持ち]、{name}は[走った|戦った]。",
    };
    static final String[] FAMILY = {
            "[繁殖入り後は|現役を退いてからは]{offspring}頭の[産駒|子]を[送り出し|残し]、[産駒|子ども]の[勝ち星|白星]は{offWins}[勝|度]。",
            "[引退後|現役を退いたあと]は{offspring}頭の[産駒|子]を[世に送り|残し]、その[血|系統]を[つないだ|広げた]。",
            "[兄弟|きょうだい]にも{sibCount}頭の[競走馬|仲間]がいて、{name}は[その中でも|なかでも][ひときわ|とくに][目立つ|輝く][存在|一頭]だった。",
    };
    static final String[] FAMILY_G1 = {
            "[産駒|子ども]からはG1[馬|勝ち馬]が{offG1}頭[誕生|登場]し、[血|系統]の[価値|力]を[証明した|示した]。",
            "{offG1}頭のG1[勝ち馬|ホース]を[送り出した|輩出した]ことでも、[名種牡馬|名血]として[知られる|名を残す]。",
    };
    static final String[] MONEY = {
            "[獲得賞金|稼いだ賞金]は{earn}。[その|この]数字が[実力|活躍]の[証|大きさ][だ|である]。",
            "{earn}の[賞金|獲得賞金]を[稼ぎ出し|積み上げ]、オーナーの[期待|苦労]に[応えた|報いた]。",
    };

    /** 結び。 */
    static final String[] END_ACTIVE = {
            "[これから|いまも]<hp_great>[伸びしろ|可能性]を[秘めて|感じさせて]おり、{name}の[今後|これから]から[目が離せない|目を離せない]。",
            "{name}の[<hp_tale>|道のり]は[まだ|いままさに][続いている|途中だ]。[次の|次なる][一戦|レース]に[期待|注目]したい。",
            "[現役|競走]を[続ける|走り続ける]{name}が[次に|これから]どんな[走り|姿]を[見せる|見せてくれる]のか、<hp_fans>の[視線|期待]は[熱い|高まる一方だ]。",
            "{age1}を[迎え|重ね]ても[勢い|力]は[衰えず|健在]。{name}の[挑戦|歩み]は[これから|まだ][続く|続いていく]。",
    };
    static final String[] END_RETIRED = {
            "{age1}で[ターフ|競走生活]を[あとにした|去った|引退した]{name}。[<hp_keep>|その][走り|姿]は[いつまでも|これからも][色あせない|語り継がれるだろう]。",
            "[引退|現役生活の幕引き]は{age1}。{name}の[<hp_tale>|走り]は、<hp_fans>の[胸|記憶]に[刻まれている|生き続ける]。",
            "[ターフ|競馬場]を[去った|離れた]いまも、{name}の[名|名前]は[<hp_keep>|ファンの間で][語られる|呼ばれ続ける]。",
            "{name}は{age1}で[引退|現役を退いた]。[その|あの]<hp_run>を[もう一度|もう一度だけ][見たい|見てみたい]と[願う|思う]<hp_fans>は[多い|少なくない]。",
    };
    static final String[] END_HOF = {
            "[その|数々の][功績|活躍]を[たたえ|認められ]、{name}は[殿堂|殿堂入り]に[名を連ねた|迎えられた|顕彰された]。",
            "[殿堂入り|殿堂]を[果たした|飾った]{name}は、[まぎれもなく|間違いなく][歴代の名馬|名馬]の[一頭|仲間]である。",
    };
    static final String[] END_GONE = {
            "[天寿を全うした|静かに旅立った|天国へ旅立った]{name}。[その|あの]<hp_tale>は、[これからも|いつまでも]語り継がれていく。",
            "{name}は[静かに|穏やかに][旅立った|天寿を全うした]が、[残した|刻んだ][記録|足跡]は[色あせない|消えない]。",
    };

    // ------------------------------------------------------------------ 1走ごとのひとこと(年表用)
    static final String[] R_WIN = {
            "[見事な|鮮やかな|堂々たる][勝利|白星]。{field}頭を[相手に|抑え]、[<hp_run>|力強い走り]で[ゴール|押し切った]。",
            "{field}頭立てを[制し|勝ち切り]、[<hp_won>|白星を挙げた]。{margin}秒[差|のリード]の[勝利|白星]だった。",
            "[1着|優勝]。{pop}番人気の[評価|支持]に[応えた|違わず]、[<hp_brave>|力強い]走りで[快勝|勝利]。",
            "[ゴール前|直線]で[<hp_run>|豪快な末脚]を[発揮|披露]し、[堂々の|見事な][1着|優勝]。",
            "[白星|勝利]を[手にした|つかんだ]。[上がり|ラスト3ハロン]{last3f}秒の[<hp_run>|切れ]も[光った|冴えた]。",
    };
    static final String[] R_WIN_UPSET = {
            "{pop}番人気[の|という][伏兵|低評価]が[波乱|大金星]を[起こした|演じた]。単勝{odds}倍の[勝利|白星]。",
            "[誰も|だれも]予想しなかった{pop}番人気の[勝利|優勝]。{odds}倍の[波乱|大駆け]に[場内|スタンド]は[どよめいた|沸いた]。",
    };
    static final String[] R_WIN_BIG = {
            "[圧勝|独走]。{margin}秒[差|もの差]をつける[文句なし|圧倒的]の[勝利|内容]。",
            "{margin}秒の[大差|ぶっちぎり]で[快勝|圧勝]。[力の差|格の違い]を[見せつけた|示した]。",
    };
    static final String[] R_PLACE = {
            "{rank}着。[惜しく|あと一歩]も[勝ち馬|先頭]には[届かず|及ばず]、{margin}秒[差|届かなかった]。",
            "[好走|健闘]の{rank}着。{field}頭[の中で|を相手に]<hp_brave>[走り|競馬]を[見せた|披露した]。",
            "{rank}着で[掲示板|馬券圏内]に[入った|食い込んだ]。[次|次走]に[つながる|期待を持たせる][内容|競馬]。",
            "[人気|評価]{pop}番人気で{rank}着。[まずまずの|悪くない][結果|内容]だった。",
    };
    static final String[] R_LOSE = {
            "{rank}着に[敗れた|終わった|沈んだ]。{field}頭立ての[厳しい|苦しい][競馬|レース]だった。",
            "[今回|この日]は{rank}着。[悔しい|苦い][結果|敗戦]だが、[次|次走]に[期待|巻き返し]したい。",
            "{pop}番人気に[推された|支持された]が{rank}着。[思うような|望んだ][結果|競馬]には[ならなかった|届かなかった]。",
            "[流れ|展開]が[向かず|合わず]{rank}着。{margin}秒[差|届かなかった]。",
    };
    static final String[] R_FLOP = {
            "[1番人気|断然の人気]を[裏切り|背負いながら]{rank}着。[まさかの|意外な][敗戦|結果]に[場内|スタンド]は[ざわついた|静まった]。",
            "[人気|期待]に[応えられず|届かず]{rank}着。[1番人気|支持]の[重み|プレッシャー]を[痛感する|味わう][一戦|競馬]だった。",
    };
    static final String[] R_DEBUT = {
            "[デビュー戦|初陣]。{field}頭立ての{rank}着だった。",
            "{rank}着で[初陣|デビュー戦]を[終えた|飾った]。",
    };

    private static final String[][] ALL_POOLS = {ORIGIN, ORIGIN_MIN, DEBUT, DEBUT_WIN, FIRSTWIN, CAREER, CAREER_G1, CAREER_G1_OLD, CAREER_BEST, NOWIN, STYLE, TERRAIN, FAST, MARGIN, UPSET, FAVOR, STREAK,
            COMEBACK, CLOSE, TITLE, RIVAL, RIVAL_EDGE, PRIVATE_TEMPER, PRIVATE_GROWTH, PRIVATE_STAT, PRIVATE_APT, BLOOD, FAMILY, FAMILY_G1, MONEY, END_ACTIVE, END_RETIRED, END_HOF, END_GONE,
            R_WIN, R_WIN_UPSET, R_WIN_BIG, R_PLACE, R_LOSE, R_FLOP, R_DEBUT, CATCH_PATTERNS()};

    // ------------------------------------------------------------------ キャッチコピー(ひとこと紹介)
    static String[] CATCH_PATTERNS() {
        return new String[]{
                "<hp_cadj><hp_cnoun>", "<hp_cadj>、<hp_cnoun>", "<hp_cadj><hp_cnoun>、{name}", "<hp_cadj><hp_cnoun>と呼ばれた{sex}", "<hp_cadj>夢を[乗せた|描いた]<hp_cnoun>"};
    }
    static {
        Tpl.vocab("hp_cadj", "燃える", "静かなる", "不屈の", "孤高の", "俊足の", "不敗の", "無敵の", "粘りの", "閃光の", "疾風の", "黄金の", "銀色の", "灼熱の", "浪漫の", "誇り高き", "気高き");
        Tpl.vocab("hp_cnoun", "韋駄天", "快速馬", "名脇役", "挑戦者", "勝負師", "ターフの貴公子", "ターフの女王", "ステイヤー", "スプリンター", "末脚の魔術師", "逃げ馬", "追込み屋", "伏兵", "優等生", "苦労人", "切れ者");
    }

    // ------------------------------------------------------------------ 数え上げ

    /** 文の型の一覧(すべて)。 */
    public static List<String> allTemplates() {
        List<String> l = new ArrayList<>();
        for (String[] p : ALL_POOLS) l.addAll(Arrays.asList(p));
        return l;
    }

    /** 文の型の数(書いた型そのもの)。 */
    public static int templateCount() { return allTemplates().size(); }

    /** 文の型を、選び方の組み合わせまで展開したときの「違う文の部品」の数。紹介文はここから組み合わせる。 */
    public static long kinds() {
        java.util.Set<String> s = new HashSet<>();
        for (String t : allTemplates()) s.addAll(Tpl.expandAll(t, 20000));
        return s.size();
    }

    /** 分野ごとの数: 名前→展開後の違う文の数。 */
    public static Map<String, Long> kindsByGroup() {
        Map<String, String[]> g = new LinkedHashMap<>();
        g.put("出自", ORIGIN); g.put("デビュー", DEBUT); g.put("デビュー勝ち", DEBUT_WIN); g.put("初勝利", FIRSTWIN); g.put("戦績", CAREER); g.put("G1", CAREER_G1); g.put("代表勝利", CAREER_BEST);
        g.put("勝ち方", STYLE); g.put("得意な舞台", TERRAIN); g.put("末脚", FAST); g.put("圧勝", MARGIN); g.put("波乱", UPSET); g.put("人気", FAVOR); g.put("連勝", STREAK); g.put("巻き返し", COMEBACK);
        g.put("称号", TITLE); g.put("ライバル", RIVAL); g.put("引退後の秘密", PRIVATE_TEMPER); g.put("血統", BLOOD); g.put("家族", FAMILY); g.put("結び(現役)", END_ACTIVE); g.put("結び(引退)", END_RETIRED);
        g.put("1走ごとのひとこと(勝ち)", R_WIN); g.put("1走ごとのひとこと(負け)", R_LOSE);
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, String[]> e : g.entrySet()) {
            java.util.Set<String> s = new HashSet<>();
            for (String t : e.getValue()) s.addAll(Tpl.expandAll(t, 20000));
            out.put(e.getKey(), (long) s.size());
        }
        return out;
    }

    // ------------------------------------------------------------------ 事実の収集

    private static final Map<String, String> EMPTY = Map.of();

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    private static String s(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String pad1(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    private static String ageText(double y) { return Math.max(1, (int) Math.floor(y)) + "歳"; }

    /** 事実(差し込みの値)。値のないものは入れない。 */
    static Map<String, String> facts(Horse h, List<Object> resultsNewestFirst, List<Object> rivals, int siblingCount, int offspringCount, long now) {
        Map<String, String> f = new HashMap<>();
        long yearMs = Training.CFG.yearMs;
        f.put("name", h.name);
        f.put("sex", h.wild && h.sireName.isEmpty() ? "競走馬" : h.sex == Enums.Sex.FILLY ? "牝馬" : "牡馬");
        if (!h.sireName.isEmpty()) f.put("sire", h.sireName);
        if (!h.damName.isEmpty()) f.put("dam", h.damName);
        if (h.ped != null && h.ped.length > 6 && h.ped[6] != null && !Genetics.pedName(h.ped[6]).isEmpty()) f.put("damsire", Genetics.pedName(h.ped[6]));
        if (!h.lineage.isEmpty()) f.put("lineage", h.lineage);
        if (!h.breederName.isEmpty()) f.put("breeder", h.breederName);
        String coat = h.coat == null ? "" : h.coat.japaneseName();
        if (!coat.isEmpty()) f.put("coat", coat);
        f.put("runs", String.valueOf(h.runs)); f.put("wins", String.valueOf(h.wins)); f.put("seconds", String.valueOf(h.seconds)); f.put("thirds", String.valueOf(h.thirds));
        if (h.g1Wins > 0) f.put("g1", String.valueOf(h.g1Wins));
        f.put("earn", Money.fmt(h.earnings));
        if (!h.bloodNote.isEmpty()) f.put("bloodNote", h.bloodNote);
        if (!h.titles.isEmpty()) { f.put("title1", h.titles.get(0)); if (h.titles.size() > 1) f.put("title2", h.titles.get(1)); }
        double ageNow = h.ageYears(now, yearMs);
        long endMs = h.deceased && h.diedMs > 0 ? h.diedMs : now;
        if (h.retired && !resultsNewestFirst.isEmpty()) endMs = Json.l(mp(resultsNewestFirst.get(0)), "ms", endMs);   // 引退した年齢は、最後に走った日で見る
        f.put("age1", ageText(h.ageYears(endMs, yearMs)));
        if (siblingCount > 0) f.put("sibCount", String.valueOf(siblingCount));
        if (offspringCount > 0) { f.put("offspring", String.valueOf(offspringCount)); f.put("offWins", String.valueOf(h.offspringWins)); }
        if (h.offspringG1 > 0) f.put("offG1", String.valueOf(h.offspringG1));

        // レース結果から
        List<Map<String, Object>> rs = new ArrayList<>();
        for (Object o : resultsNewestFirst) rs.add(mp(o));
        Collections.reverse(rs);   // 古い順
        if (!rs.isEmpty()) {
            Map<String, Object> first = rs.get(0);
            f.put("debutRace", s(first.get("race"))); f.put("debutRank", s(first.get("rank")));
            f.put("age0", ageText(h.ageYears(Json.l(first, "ms", now), yearMs)));
            int bestRank = 99, favCount = 0, favWins = 0, streak = 0, cur = 0, nige = 0;
            Map<String, Integer> style = new HashMap<>(), surf = new HashMap<>(), venue = new HashMap<>(), dist = new HashMap<>();
            Map<String, Integer> surfWins = new HashMap<>(), styleWins = new HashMap<>();
            int bestGradeRank = 99; String bestRace = "", bestVenue = "", bestGrade = "";
            double bestLast = 99, bestMargin = 0; String lastRace = "", marginRace = "";
            int upsetPop = 0; double upsetOdds = 0; String upsetRace = "";
            String loseRace = "", comebackRace = ""; boolean prevLost = false; String prevLoseRace = "";
            int minDist = 99999, maxDist = 0; String firstWinRace = ""; int firstWinN = 0;
            for (int i = 0; i < rs.size(); i++) {
                Map<String, Object> r = rs.get(i);
                int rank = Json.i(r, "rank", 0), pop = Json.i(r, "pop", 0), dis = Json.i(r, "distance", 0);
                double odds = Json.d(r, "odds", 0), l3 = Json.d(r, "last3f", 0), mg = Json.d(r, "margin", 0);
                String sf = s(r.get("surface")), st = s(r.get("style")), vn = s(r.get("venue")), rn = s(r.get("race")), gr = s(r.get("grade"));
                bestRank = Math.min(bestRank, rank);
                if (dis > 0) { minDist = Math.min(minDist, dis); maxDist = Math.max(maxDist, dis); }
                if (rank <= 3) { surf.merge(sf, 1, Integer::sum); venue.merge(vn, 1, Integer::sum); if (dis > 0) dist.merge(dis + "m", 1, Integer::sum); }
                style.merge(st, 1, Integer::sum);
                if (pop == 1) { favCount++; if (rank == 1) favWins++; }
                if (rank == 1) {
                    cur++; streak = Math.max(streak, cur);
                    surfWins.merge(sf, 1, Integer::sum); styleWins.merge(st, 1, Integer::sum);
                    if (firstWinRace.isEmpty()) { firstWinRace = rn; firstWinN = i + 1; }
                    int gRank = gradeRank(gr);
                    if (gRank < bestGradeRank) { bestGradeRank = gRank; bestRace = rn; bestVenue = vn; bestGrade = gr; }
                    if (mg > bestMargin) { bestMargin = mg; marginRace = rn; }
                    if (pop >= 6 && odds > upsetOdds) { upsetPop = pop; upsetOdds = odds; upsetRace = rn; }
                    if (prevLost && comebackRace.isEmpty()) { comebackRace = rn; loseRace = prevLoseRace; }
                    prevLost = false;
                } else { cur = 0; if (rank >= 4 || pop == 1) { prevLost = true; prevLoseRace = rn; } }
                if (l3 > 0 && l3 < bestLast) { bestLast = l3; lastRace = rn; }
            }
            if (bestRank < 99) f.put("bestRank", String.valueOf(bestRank));
            if (favCount >= 2) { f.put("favCount", String.valueOf(favCount)); f.put("favWins", String.valueOf(favWins)); }
            if (streak >= 3) f.put("streak", String.valueOf(streak));
            String topStyle = top(style); if (!topStyle.isEmpty()) { f.put("style", topStyle); f.put("bestStyleWins", String.valueOf(styleWins.getOrDefault(topStyle, 0))); if (styleWins.getOrDefault(topStyle, 0) == 0) f.remove("bestStyleWins"); }
            String topSurf = top(surf); if (!topSurf.isEmpty()) { f.put("favSurface", topSurf); f.put("favSurfaceWins", String.valueOf(surfWins.getOrDefault(topSurf, 0))); if (surfWins.getOrDefault(topSurf, 0) == 0) f.remove("favSurfaceWins"); }
            String topDist = top(dist); if (!topDist.isEmpty()) f.put("favDist", topDist);
            String topVenue = top(venue); if (!topVenue.isEmpty()) f.put("favVenue", topVenue);
            if (maxDist > 0 && rs.size() >= 3) f.put("distRange", minDist == maxDist ? minDist + "m" : minDist + "〜" + maxDist + "m");
            if (!bestRace.isEmpty()) { f.put("bestRace", bestRace); f.put("bestVenue", bestVenue); f.put("bestGrade", bestGrade); }
            if (bestLast < 99 && !lastRace.isEmpty()) { f.put("last3f", pad1(bestLast)); f.put("last3fRace", lastRace); }
            if (bestMargin >= 0.8 && !marginRace.isEmpty()) { f.put("margin", pad1(bestMargin)); f.put("marginRace", marginRace); }
            if (upsetPop > 0) { f.put("upsetPop", String.valueOf(upsetPop)); f.put("upsetOdds", pad1(upsetOdds)); f.put("upsetRace", upsetRace); }
            if (!comebackRace.isEmpty() && !loseRace.isEmpty() && !comebackRace.equals(loseRace)) { f.put("comebackRace", comebackRace); f.put("loseRace", loseRace); }
            if (!firstWinRace.isEmpty() && firstWinN > 1) { f.put("firstWinRace", firstWinRace); f.put("firstWinN", String.valueOf(firstWinN)); }
            if (Json.i(first, "rank", 0) == 1) f.put("debutWin", "1");
        }
        // ライバル
        if (rivals != null && !rivals.isEmpty()) {
            Map<String, Object> r = mp(rivals.get(0));
            f.put("rivalName", s(r.get("otherName"))); f.put("rivalTitle", s(r.get("title"))); f.put("rivalMeets", s(r.get("meets")));
            f.put("myWins", s(r.get("myWins"))); f.put("otherWins", s(r.get("otherWins")));
        }
        // 引退・亡くなったあとだけ、秘密の情報も書く
        if (h.retired || h.deceased) {
            if (h.temper != Enums.Temper.NORMAL) f.put("temper", h.temper.label);
            if (h.growth != Enums.Growth.NORMAL) f.put("growth", h.growth.label);
            int[] ix = {0, 1, 2, 3, 4};
            Integer[] order = {0, 1, 2, 3, 4};
            Arrays.sort(order, (a, b) -> Integer.compare(h.stats.get(b), h.stats.get(a)));
            f.put("topStat", Stats.NAMES[order[0]]); f.put("subStat", Stats.NAMES[order[1]]);
            List<String> apt = new ArrayList<>();
            if (h.apt.turf.ordinal() <= Enums.Apt.A.ordinal() ) apt.add("芝"); if (h.apt.dirt.ordinal() <= Enums.Apt.A.ordinal()) apt.add("ダート");
            Enums.DistanceType[] ds = Enums.DistanceType.values();
            for (Enums.DistanceType d : ds) if (h.apt.distance(d).ordinal() <= Enums.Apt.A.ordinal()) apt.add(d.label);
            if (!apt.isEmpty()) f.put("aptNote", String.join("・", apt));
        }
        return f;
    }

    private static int gradeRank(String g) {
        switch (g == null ? "" : g) { case "G1": return 1; case "G2": return 2; case "G3": return 3; case "OPEN": return 4; default: return 5; }
    }

    private static String top(Map<String, Integer> m) {
        String best = ""; int c = 0;
        for (Map.Entry<String, Integer> e : new TreeMap<>(m).entrySet()) if (!e.getKey().isEmpty() && e.getValue() > c) { best = e.getKey(); c = e.getValue(); }
        return best;
    }

    // ------------------------------------------------------------------ 紹介文

    /** 紹介文(文章のまとまり)。 */
    public static final class Intro {
        public String catchCopy = "";
        public List<String> sentences = new ArrayList<>();
        public String text() { return String.join("", sentences); }
        public Map<String, Object> toMap() { return Json.map("catch", catchCopy, "text", text(), "sentences", new ArrayList<Object>(sentences)); }
    }

    private static boolean has(Map<String, String> f, String... keys) { for (String k : keys) if (f.get(k) == null || f.get(k).isEmpty()) return false; return true; }

    /** 紹介文をつくる(同じ馬・同じ戦績なら同じ文章)。 */
    public static Intro intro(Horse h, List<Object> resultsNewestFirst, List<Object> rivals, int siblingCount, int offspringCount, long now) {
        Map<String, String> f = facts(h, resultsNewestFirst, rivals, siblingCount, offspringCount, now);
        long seed = h.id.hashCode() * 31L + h.runs * 1009L + h.wins * 7919L + h.g1Wins * 104729L + h.titles.size() * 13L;
        Rng rng = new Rng(seed);
        java.util.Set<String> used = new HashSet<>();
        Intro in = new Intro();
        // ひとこと
        Map<String, String> cf = new HashMap<>(f);
        String cc = Tpl.pick(CATCH_PATTERNS(), rng, cf, new HashSet<>());
        in.catchCopy = cc == null ? "" : cc;
        // 1文目: 出自
        String first = has(f, "sire", "dam") ? Tpl.pick(ORIGIN, rng, f, used) : null;
        if (first == null) first = Tpl.pick(ORIGIN_MIN, rng, f, used);
        if (first != null) in.sentences.add(first);
        // 中ほど: 事実がそろう分野から、いくつか選ぶ
        List<Object[]> cand = new ArrayList<>();   // {優先, プール}
        boolean pro = h.runs > 0;
        if (pro) {
            cand.add(new Object[]{h.wins > 0 ? 0 : 1, h.wins > 0 ? CAREER : NOWIN});
            if (has(f, "debutRace", "debutRank", "age0")) cand.add(new Object[]{2, f.containsKey("debutWin") ? DEBUT_WIN : DEBUT});
            if (has(f, "firstWinRace", "firstWinN")) cand.add(new Object[]{3, FIRSTWIN});
            if (has(f, "g1", "bestRace") && "G1".equals(f.get("bestGrade"))) cand.add(new Object[]{0, CAREER_G1});
            else if (has(f, "g1")) cand.add(new Object[]{0, CAREER_G1_OLD});
            else if (has(f, "bestRace", "bestVenue", "bestGrade") && !"COND".equals(f.get("bestGrade"))) cand.add(new Object[]{3, CAREER_BEST});
            if (has(f, "style")) cand.add(new Object[]{4, STYLE});
            if (has(f, "favSurface", "favDist") || has(f, "favVenue") || has(f, "distRange")) cand.add(new Object[]{4, TERRAIN});
            if (has(f, "last3f", "last3fRace")) cand.add(new Object[]{5, FAST});
            if (has(f, "margin", "marginRace")) cand.add(new Object[]{3, MARGIN});
            if (has(f, "upsetRace", "upsetPop", "upsetOdds")) cand.add(new Object[]{2, UPSET});
            if (has(f, "favCount", "favWins")) cand.add(new Object[]{5, FAVOR});
            if (has(f, "streak")) cand.add(new Object[]{1, STREAK});
            if (has(f, "comebackRace", "loseRace")) cand.add(new Object[]{4, COMEBACK});
            if (h.seconds >= 3) cand.add(new Object[]{6, CLOSE});
            if (h.earnings > 0 && h.wins > 0) cand.add(new Object[]{6, MONEY});
        }
        if (has(f, "title1")) cand.add(new Object[]{1, TITLE});
        if (has(f, "rivalName", "rivalTitle", "rivalMeets")) { cand.add(new Object[]{1, RIVAL}); if (has(f, "myWins", "otherWins")) cand.add(new Object[]{5, RIVAL_EDGE}); }
        if (has(f, "bloodNote")) cand.add(new Object[]{5, BLOOD});
        if (has(f, "temper")) cand.add(new Object[]{4, PRIVATE_TEMPER});
        if (has(f, "growth")) cand.add(new Object[]{5, PRIVATE_GROWTH});
        if (has(f, "topStat", "subStat")) cand.add(new Object[]{3, PRIVATE_STAT});
        if (has(f, "aptNote")) cand.add(new Object[]{5, PRIVATE_APT});
        if (has(f, "offspring", "offWins")) cand.add(new Object[]{3, FAMILY});
        else if (has(f, "sibCount")) cand.add(new Object[]{6, FAMILY});
        if (has(f, "offG1")) cand.add(new Object[]{2, FAMILY_G1});
        // 優先の高い順(同じ優先ならくじ引き)に、最大 7 つ。表示はキャリアの流れに沿って並べる
        for (Object[] c : cand) c[0] = ((Integer) c[0]) * 1000 + rng.nextInt(1000);
        cand.sort(Comparator.comparingInt(c -> (Integer) c[0]));
        int want = Math.min(cand.size(), 4 + rng.nextInt(4));
        List<Object[]> chosen = new ArrayList<>(cand.subList(0, want));
        chosen.sort(Comparator.comparingInt(c -> order((String[]) c[1])));
        for (Object[] c : chosen) {
            String sent = Tpl.pick((String[]) c[1], rng, f, used);
            if (sent != null) in.sentences.add(sent);
        }
        // 結び
        String[] end = h.deceased ? END_GONE : h.hallOfFameMs > 0 ? END_HOF : h.retired ? END_RETIRED : END_ACTIVE;
        String e = Tpl.pick(end, rng, f, used);
        if (e == null && end != END_ACTIVE && end != END_RETIRED) e = Tpl.pick(h.retired ? END_RETIRED : END_ACTIVE, rng, f, used);
        if (e != null) in.sentences.add(e);
        // 殿堂入りで亡くなった馬は、殿堂の一文も足す
        if (h.deceased && h.hallOfFameMs > 0) { String x = Tpl.pick(END_HOF, rng, f, used); if (x != null) in.sentences.add(in.sentences.size() - 1, x); }
        return in;
    }

    private static int order(String[] pool) {
        if (pool == DEBUT || pool == DEBUT_WIN) return 1; if (pool == FIRSTWIN) return 2; if (pool == CAREER || pool == NOWIN) return 3;
        if (pool == STYLE) return 4; if (pool == TERRAIN) return 5; if (pool == FAST || pool == MARGIN) return 6; if (pool == UPSET || pool == FAVOR) return 7;
        if (pool == STREAK || pool == COMEBACK || pool == CLOSE) return 8; if (pool == CAREER_G1 || pool == CAREER_G1_OLD || pool == CAREER_BEST) return 9; if (pool == TITLE) return 10;
        if (pool == RIVAL || pool == RIVAL_EDGE) return 11; if (pool == MONEY) return 12; if (pool == BLOOD) return 13; if (pool == PRIVATE_TEMPER || pool == PRIVATE_GROWTH || pool == PRIVATE_STAT || pool == PRIVATE_APT) return 14;
        return 15;
    }

    // ------------------------------------------------------------------ ヒストリー(年表と1走ごとのひとこと)

    /** 1走ごとのひとこと。 */
    public static String remark(Map<String, Object> r, int index, long seed) {
        Rng rng = new Rng(seed * 131 + index);
        int rank = Json.i(r, "rank", 0), pop = Json.i(r, "pop", 0);
        Map<String, String> s = new HashMap<>();
        s.put("rank", String.valueOf(rank)); s.put("field", String.valueOf(Json.i(r, "field", 0))); s.put("pop", String.valueOf(pop));
        s.put("odds", pad1(Json.d(r, "odds", 0))); s.put("margin", pad1(Json.d(r, "margin", 0))); s.put("last3f", pad1(Json.d(r, "last3f", 0)));
        String[] pool;
        if (rank == 1) pool = Json.d(r, "margin", 0) >= 0.8 && R_WIN_BIG.length > 0 && rng.chance(0.6) ? R_WIN_BIG : pop >= 6 ? R_WIN_UPSET : R_WIN;
        else if (rank <= 3) pool = R_PLACE;
        else pool = pop == 1 ? R_FLOP : R_LOSE;
        if (pool == R_WIN_BIG && Json.d(r, "margin", 0) < 0.8) pool = R_WIN;
        if (Json.i(r, "debut", 0) == 1 && rank > 1) pool = R_DEBUT;
        String t = Tpl.pick(pool, rng, s, new HashSet<>());
        return t == null ? "" : t;
    }

    /** ヒストリー全体: 紹介文・集計・年表・1走ごとの記録・ライバル・血統。 */
    public static Map<String, Object> history(Horse h, List<Object> resultsNewestFirst, List<Object> rivals, int siblingCount, int offspringCount, long now) {
        Intro in = intro(h, resultsNewestFirst, rivals, siblingCount, offspringCount, now);
        long yearMs = Training.CFG.yearMs;
        List<Map<String, Object>> rs = new ArrayList<>();
        for (Object o : resultsNewestFirst) rs.add(mp(o));
        Collections.reverse(rs);
        List<Object> races = new ArrayList<>();
        List<Object> timeline = new ArrayList<>();
        timeline.add(Json.map("ms", h.birthMs, "kind", "birth", "title", "誕生", "text", h.name + "が生まれました" + (h.breederName.isEmpty() ? "" : "(生産: " + h.breederName + ")")));
        int streak = 0; boolean firstWin = false;
        for (int i = 0; i < rs.size(); i++) {
            Map<String, Object> r = rs.get(i);
            Map<String, Object> row = new LinkedHashMap<>(r);
            if (i == 0) row.put("debut", 1);
            row.put("age", Math.round(h.ageYears(Json.l(r, "ms", now), yearMs) * 10) / 10.0);
            row.remove("jockey");   // 騎手は存在しないので載せない
            row.put("remark", remark(i == 0 ? withDebut(r) : r, i, h.id.hashCode()));
            races.add(row);
            int rank = Json.i(r, "rank", 0);
            String gr = s(r.get("grade")), rn = s(r.get("race"));
            if (i == 0) timeline.add(Json.map("ms", Json.l(r, "ms", 0), "kind", "debut", "title", "デビュー", "text", rn + " " + rank + "着"));
            if (rank == 1) {
                streak++;
                if (!firstWin) { firstWin = true; if (i > 0) timeline.add(Json.map("ms", Json.l(r, "ms", 0), "kind", "first", "title", "初勝利", "text", rn + "(" + (i + 1) + "戦目)")); }
                if ("G1".equals(gr)) timeline.add(Json.map("ms", Json.l(r, "ms", 0), "kind", "g1", "title", "G1制覇", "text", rn));
                else if ("G2".equals(gr) || "G3".equals(gr)) timeline.add(Json.map("ms", Json.l(r, "ms", 0), "kind", "grade", "title", gr + "制覇", "text", rn));
                else if (Json.i(r, "pop", 0) >= 6) timeline.add(Json.map("ms", Json.l(r, "ms", 0), "kind", "upset", "title", "波乱の勝利", "text", rn + "(" + Json.i(r, "pop", 0) + "番人気)"));
                if (streak == 3 || streak == 5 || streak == 7) timeline.add(Json.map("ms", Json.l(r, "ms", 0), "kind", "streak", "title", streak + "連勝", "text", rn));
            } else streak = 0;
        }
        if (rivals != null) for (Object o : rivals) {
            Map<String, Object> r = mp(o);
            if (Json.l(r, "estMs", 0) > 0) timeline.add(Json.map("ms", Json.l(r, "estMs", 0), "kind", "rival", "title", "ライバル成立", "text", s(r.get("otherName")) + "と「" + s(r.get("title")) + "」(" + s(r.get("estRace")) + ")"));
        }
        if (h.hallOfFameMs > 0) timeline.add(Json.map("ms", h.hallOfFameMs, "kind", "hof", "title", "殿堂入り", "text", h.name + "が殿堂入りしました"));
        if (h.deceased && h.diedMs > 0) timeline.add(Json.map("ms", h.diedMs, "kind", "died", "title", "旅立ち", "text", h.name + "が天寿を全うしました"));
        timeline.sort(Comparator.comparingLong(o -> Json.l(mp(o), "ms", 0)));
        Map<String, Object> out = Json.map("id", h.id, "name", h.name, "catch", in.catchCopy, "intro", in.text(), "sentences", new ArrayList<Object>(in.sentences),
                "sex", h.sex.label, "owner", h.ownerName, "breeder", h.breederName, "sire", h.sireName, "dam", h.damName, "lineage", h.lineage, "coat", h.coat == null ? "" : h.coat.describe(),
                "retired", h.retired, "deceased", h.deceased, "hof", h.hallOfFameMs > 0, "age", Math.round((h.deceased && h.diedMs > 0 ? h.ageYears(h.diedMs, yearMs) : h.ageYears(now, yearMs)) * 10) / 10.0,
                "record", Json.map("runs", h.runs, "wins", h.wins, "seconds", h.seconds, "thirds", h.thirds, "g1Wins", h.g1Wins, "earnings", h.earnings, "streak", h.winStreak),
                "story", HorseStory.chapters(h, resultsNewestFirst, rivals, siblingCount, offspringCount, now),
                "titles", new ArrayList<Object>(h.titles), "timeline", timeline, "races", races, "shown", races.size(), "rivals", rivals == null ? new ArrayList<>() : rivals,
                "pedigree", pedigree(h));
        return out;
    }

    private static Map<String, Object> withDebut(Map<String, Object> r) { Map<String, Object> m = new LinkedHashMap<>(r); m.put("debut", 1); return m; }

    private static List<Object> pedigree(Horse h) {
        List<Object> l = new ArrayList<>();
        for (int i = 2; i <= 15 && h.ped != null && i < h.ped.length; i++) l.add(Genetics.pedName(h.ped[i]));
        return l;
    }
}
