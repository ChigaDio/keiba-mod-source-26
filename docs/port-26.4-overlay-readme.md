# 26.4 向け差し替えファイル(受け取った 26.4 版をもとに作成・未コンパイル)
> 【注】keiba-mod-source-26.4.zip は、この差し替え分をすべて適用済みの完成ツリーです。丸ごとそちらを使えば、このzipは不要です(差分だけ当てたい場合に使う)。
> 追加: Protection.java(延焼停止を fire_spread_radius_around_player に変更)、ModItems.java(CustomModelData を floats[0] に)、assets/keiba/items/*.json(全アイテム)、models/item/betting_ticket.json(overrides削除)。

com.keiba.core は私の版を丸ごと上書き可(RanchSites はあなたの版を取り込み済み)。

## Javaファイル(あなたの 26.4 版に変更だけ足したもの)
- block/ModBlocks.java : UI ブロック(端末・券売機・新聞スタンド・受付台)を壊れなくする
- item/ModItems.java : TABLET を追加(itemProperties("tablet") で setId 済み)
- entity/ModEntities.java : updateInterval(2→1)(馬の動きをなめらかに)
- cmd/KeibaCommands.java : /keiba tablet を追加
- client/ui/ViewScreen.java : タブレットのホーム画面(tablet())とナビの「ホーム」ボタンを追加(GuiGraphicsExtractor 版)
- client/ui/UiManager.java : 【牧場の受付台が2回目から開かない件の修正】current が実際に表示中か(mc.screen == current)を確認する

- server/RaceDirector.java : カメラのなめらか化(先頭交代は1.2秒・1.5m以上リードしてから追う馬を替える/位置・向きを補間)、落ちたリードの掃除(purgeLeads)、パドックで厩務員が離れたら馬のそばへ戻す、進行から外れた COM馬・厩務員・騎手の掃除(sweepStray)
  ※ 掃除の目印は、エンティティのタグではなく「出したエンティティの UUID を Store(NS_META "racespawned")に保存」する方式にした。26.4 で Entity#getTags が無い(あなたの版が rig の掃除を名前判定に替えていた)ため。
- server/RanchService.java : 初回ログインでタブレットを渡す(あなたの版の「ようこそ」メッセージはそのまま)
- server/UiService.java : "tablet" 画面(アイコン一覧)を追加
- world/SpectatorService.java : 観客が席(スタンド)に座る・動かない・歩けなければ席へ移す・1人の失敗で全員が止まらない
- world/TrackBuilder.java : ダートを芝の内側に入れる(別スタンドを作らない・ビジョンの位置・俯瞰カメラ・池の位置)
- world/VenueGeometry.java : shift() を入れ子対応にし、isNested() を追加。
  ※ あなたの版の shift()(dz=0 固定)は、実際に入れ子にする計算が無く、芝とダートが重なる/はみ出すため置き換えた。CourseLayout(core)の nestInside() に依存するので、core を必ず私の版へ上書きすること。

- KeibaConfig.java : 開催タイミングの既定値を 準備120・搬送120・厩舎60・パドック600 秒にした(馬券の発売=約15分)。あなたの版は旧既定(準備1800・搬送300)だった。
  ※ 設定ファイルは一度作られると既定値が変わっても更新されない。 config/keiba-common.toml の [timing] を削除(または上の値に直す)しないと、旧い値(馬券46分)のまま動く。管理画面の「設定」で保存した値はそれより優先される。

## リソース
- assets/keiba/items/tablet.json (26.x のアイテムモデル定義。他のアイテムに items/*.json がある場合はその書き式に合わせる)
- assets/keiba/models/item/tablet.json, textures/item/tablet.png

## 手で足す部分(26.4 版を受け取っていないファイル)
- ModCreativeTabs の displayItems に  out.accept(ModItems.TABLET.get());
- HtmlScreens のタイトル switch に  case "tablet": return "タブレット";
- lang/en_us.json に  "item.keiba.tablet": "Tablet",   lang/ja_jp.json に  "item.keiba.tablet": "タブレット",

## 変更不要だったもの(今回受け取って確認)
ExchangeService, FarmStage, KeibaServer, RanchLife, SaleStage, AntiAbuse, ExchangeBuilder, FarmBuilder, Protection, RanchBuilder, SaleHallBuilder, VenueStaff, VisionService は、12-11 以降の私の変更が入っていないので差し替え不要。


## web(管理画面・マイページ)
src/main/resources/web/ 以下は私の版で丸ごと上書き(あなたの app.js は、進行の項目名が旧い文言のままだった)。
