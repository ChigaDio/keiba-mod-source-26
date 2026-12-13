# MC側(NeoForge 1.21.1)アーキテクチャと担当間の契約

対象: NeoForge 21.1.x / Minecraft 1.21.1 / Java 21 / Mojang 公式マッピング。
このビルド環境では NeoForge の Maven に接続できないため、`com.keiba.mc` 配下は **コンパイル未検証**。
`com.keiba.core` と `com.keiba.web` は純Javaで、ここでコンパイル・テスト済み(または可能)。
MC側のコードは、NeoForge 1.21.1 の API として確実に存在するものだけを使い、不確かな API は避けるかコメントで明示すること。

## パッケージと担当
| パッケージ | 担当 | 内容 |
|---|---|---|
| `com.keiba.core` | 完了 | ゲームロジック全部(純Java)。`GameData`, `Scheduler`, `Economy`, `Store`, `Horse`, `RaceInstance`, `RaceFactory.Prepared` ... |
| `com.keiba.web` | A | 管理Web(`com.sun.net.httpserver`)。純Java。 |
| `com.keiba.mc` (KeibaMod, KeibaConfig, `server.KeibaServer`, `world.*`, `cmd.*`) | W | 起動・設定・コマンド・競馬場/施設生成・ブロック |
| `com.keiba.mc.entity`, `com.keiba.mc.client.render`, `com.keiba.mc.item` | E | 馬エンティティ・NPCエンティティ・モデル・毛色テクスチャ・アイテム |
| `com.keiba.mc.server.RaceDirector`, `com.keiba.mc.client.RaceCamera`, `RaceHud` | F | レース進行の演出(NPC導線・再生・カメラ・実況) |
| `com.keiba.mc.net`, `com.keiba.mc.ui`, `com.keiba.mc.server.RanchService`, `com.keiba.mc.client.ui` | U | ネットワーク・UIサービス・牧場ロジック・画面(ApricityUI+フォールバック) |

## 共有の約束(すべて厳守。名前・シグネチャを変えない)

### 時間・座標
* 時刻はすべて実時間 ms (`System.currentTimeMillis()`)。`KeibaServer.now()` が返す。
* レースの再生速度: シミュレーション時間 t_sim は `RaceResult.TIME_SCALE`(=1.18)倍して実時間にする。
  実時間 t_real のとき、sim時刻は `t_sim = t_real / TIME_SCALE`。フレームは `RaceResult.FPS`(15) で `posAt(h, t_sim)` が補間済み距離[m]、`lane[h][frame]` が内ラチからの距離[m]。
  イベント(`RaceResult.events`)や実況(`Prepared.commentary` の `time`)も sim 時間。
* コースのローカル座標(m): `CourseLayout.pointAt(u, lane)` → `{x, z, heading(rad)}`。`u` はコース上の周回位置[m]。
  レース距離 `d` の走行位置は `u = course.startU(distance) + d`(周回するので内部で wrap される。`pointAt` は wrap 済み)。
* ワールド座標への変換は `com.keiba.mc.world.VenueGeometry` が担当(W が実装、F・E は使うだけ)。
  ```java
  public final class VenueGeometry {
      public static final double DEFAULT_METERS_PER_BLOCK = 2.0;   // 1ブロック=2m。馬10ブロック/秒≒20m/s
      public static double metersPerBlock();                         // KeibaConfig から
      /** ローカル(x,z)[m] → ワールド(x,z)[ブロック, 小数]。venue.origin と rotationQuarter を適用 */
      public static double[] toWorld(Venue v, double localX, double localZ);
      /** コース上の位置 → ワールド {x, y, z, yawDegrees(MCのyaw: 南=0, 西=90)}。y は venue.origin[1] + 1 の定数(コースは平坦) */
      public static double[] trackPoint(Venue v, Enums.Surface s, double u, double lane);
      /** 施設の位置(venue.spots から。無ければ null)。キー: "stand","paddock","stable","ticket","gate","goal","farmGate","camera","terminal","pickup" */
      public static net.minecraft.world.phys.Vec3 spot(Venue v, String key);
      /** スタートゲート位置(馬番 number / 頭数 n の各ゲート) */
      public static net.minecraft.world.phys.Vec3 gateStall(Venue v, RaceDef def, int number, int n);
  }
  ```
* `Venue.spots` の値は `int[]{x,y,z}`。`Venue.origin = {x,y,z}`, `Venue.dimension`(例 "minecraft:overworld"), `Venue.rotationQuarter` 0〜3(90度刻み)。

### サービスホルダ `com.keiba.mc.server.KeibaServer` (W が実装)
```java
public final class KeibaServer {
    public static KeibaServer get();                  // サーバー起動中のみ non-null
    public MinecraftServer server();
    public Store store(); public GameData data(); public Economy economy(); public Scheduler scheduler();
    public RaceDirector director(); public RanchService ranch(); public com.keiba.web.WebAdmin web();
    public long now();                                 // System.currentTimeMillis()
    public ServerLevel levelOf(Venue v);               // venue.dimension のレベル
    public static void start(MinecraftServer s);       // ServerStartedEvent から。Store/GameData/Scheduler/Director/Ranch/Web を組み立てる
    public static void stop();                         // ServerStoppingEvent から
    public void tick();                                // ServerTickEvent.Post から毎tick。20tickごとに scheduler.tick(now), ranch.tick(now)
}
```
`Scheduler.hooks` には起動時に `director`(RaceDirector)を設定する。

### RaceDirector (F が実装) — `Scheduler.Hooks` を実装
```java
public final class RaceDirector implements Scheduler.Hooks {
    public RaceDirector(KeibaServer ks);
    public void tick();                                // 毎tick(再生の補間・NPC導線)
    /** 観戦開始: mode 0=自由(カメラ変更なし) 1=先頭追従 2=推し馬追従(horseNumber) 3=ヘリ/俯瞰 4=ゴール前定点 5=騎手視点 */
    public void watch(ServerPlayer p, String instanceId, int mode, int horseNumber);
    public void stopWatching(ServerPlayer p);
    public void sendInfoTo(ServerPlayer p);            // 今進行中のレースの短い状況(コマンド用)
    // Scheduler.Hooks
    public void stateChanged(RaceInstance inst, RaceFactory.Prepared p, RaceInstance.State from);
    public void settled(RaceInstance inst, RaceFactory.Prepared p, Settlement.Report r);
    public void notifyPlayer(String playerUuid, String message);   // オンラインならチャットに送る
}
```
### RanchService (U が実装) — 牧場側のゲーム操作の窓口。UI・エンティティ・コマンドから呼ぶ
```java
public final class RanchService {
    public static final class Result { public final boolean ok; public final String message; ... }  // 静的ファクトリ ok(msg)/fail(msg)
    public RanchService(KeibaServer ks);
    public void tick(long now);                        // 成長(体格)・出産・疲労回復・自動引退・馬エンティティの体格/毛色更新
    // 馬の入手・移動
    public Result buyStarterFoal(ServerPlayer p, Enums.Sex sex);           // 費用を引いて幼駒を生成し足元に出す
    public RaceHorseEntity spawnEntity(ServerLevel lv, Horse h, net.minecraft.world.phys.Vec3 pos);   // すでにいれば移動して返す
    public RaceHorseEntity entityOf(String horseId);   // ロード済みエンティティを検索
    public void despawnEntity(String horseId);         // 所有者のいない/レース中の馬を引っ込める(データは残る)
    // 育成
    public Result train(ServerPlayer p, Horse h, Training.Kind k);
    public Result feed(ServerPlayer p, Horse h, net.minecraft.world.item.ItemStack stack);   // 成功したらスタックを1つ消費
    public Result rename(ServerPlayer p, Horse h, String name);
    public Result learnSkill(ServerPlayer p, Horse h, String skillId);
    public Result retire(ServerPlayer p, Horse h);
    // 種付け
    public Result registerStud(ServerPlayer p, Horse h, long fee, boolean available);
    public Result breed(ServerPlayer p, Horse mare, String sireRef, boolean sireIsTemplate);   // sireRef: 登録種牡馬(Horse.id) か StallionDef.id
    // レース
    public Result enterRace(ServerPlayer p, String instanceId, Horse h, Enums.Style style);
    public Result cancelEntry(ServerPlayer p, String instanceId, Horse h);
    public Result buyTicket(ServerPlayer p, String instanceId, Enums.BetType t, int[] picks, long amount);
    // お金: エメラルド⇔G の両替(KeibaConfig.emeraldToG)
    public Result exchange(ServerPlayer p, boolean emeraldToG, int emeraldCount);
}
```
### ネットワーク (U が実装) — `com.keiba.mc.net.*`
すべて `CustomPacketPayload`。ペイロードは JSON 文字列を運ぶ汎用形式(画面ごとにクライアント/サーバーのコードを増やさないため)。
```java
public record UiOpenS2C(String screen, String json) // サーバー→クライアント: 画面を開く/更新(screen: "horse","stable","training","breeding","studmarket","race_entry","betting","paddock","newspaper","wallet","terminal","results","ranking","farm")
public record UiActionC2S(String action, String json) // クライアント→サーバー: ボタン操作
public record CameraS2C(int mode, int targetEntityId, int horseNumber, String json) // F が使う。mode=-1 で解除
public record CommentaryS2C(String text, int emphasis, double raceTimeSec)         // 実況1行(画面下に表示)
public record RaceHudS2C(String json)              // 順位板・残り距離などHUD更新(json: {"instance","name","remain","order":[{"n":馬番,"name":..,"gap":..}],"state":..})
public final class Net { public static void register(RegisterPayloadHandlersEvent e);  public static void sendUi(ServerPlayer p, String screen, String json); public static void sendCamera(...); public static void sendCommentary(...); public static void sendHud(...); }
```
### UiService (U が実装) — サーバー側の画面ロジック
```java
public final class UiService {
    public UiService(KeibaServer ks);
    /** screen を開く。arg は画面ごとの引数(馬ID、レースinstanceId など。無ければ "")。画面用の JSON(view model)を組み立てて Net.sendUi する */
    public void open(ServerPlayer p, String screen, String arg);
    /** UiActionC2S の処理。action 例: "train","feed","rename","retire","breed","stud.register","enter","cancel","buy","exchange","skill.learn","watch","open" */
    public void handle(ServerPlayer p, String action, String json);
}
```
`KeibaServer` は `ui()`(UiService) も持つ。W は `public UiService ui()` を用意し、E/W の右クリック処理(端末ブロック・馬エンティティ)は `KeibaServer.get().ui().open(player, "terminal"|"horse", arg)` を呼ぶ。

### エンティティ (E が実装) — `com.keiba.mc.entity`
```java
public class RaceHorseEntity extends AbstractHorse {          // 独自モデルの競走馬
    public static final EntityDataAccessor<String> DATA_HORSE_ID, DATA_COAT /*Coat JSON*/;  // 同期データ
    public String getHorseId(); public void bindHorse(Horse h);  // id・毛色・体格スケールを設定(サーバー側)
    public void applyCoat(Coat c); public Coat getCoat();
    public void setBodyScale(float s); public float getBodyScale();
    public void setRaceScript(boolean on);                     // true の間は AI・重力・衝突を切り、位置は外部(RaceDirector)が setPos で与える。走る脚アニメは速度から
    public boolean isRaceScript();
    public void setRunSpeed(float blocksPerSec);               // 脚アニメの速さ(クライアントに同期)
    public void setSilks(int rgb);                             // 騎手勝負服の色(馬の鞍掛け布にも反映)
    public int getSilks();
}
public class KeibaNpcEntity extends PathfinderMob {           // 調教師・騎手・厩務員NPC
    public enum Role { GROOM, TRAINER, JOCKEY, ATTENDANT }     // 厩務員(引き取り)・調教師・騎手・場内係員
    public Role getRole(); public void setRole(Role r);
    public void setSilks(int rgb); public int getSilks();      // 騎手の勝負服色
    public void setDisplayName(String n);
    /** 指定地点へ歩く(Navigation)。到達判定は呼び出し側が距離で行う */
    public void walkTo(net.minecraft.world.phys.Vec3 pos, double speed);
    /** 馬を引く: leash(クライアントに見えるリード)を馬に付ける。null で解除 */
    public void leadHorse(RaceHorseEntity horse);
    public RaceHorseEntity getLedHorse();
    /** 騎乗させる(horse に自分を passenger として乗せる / 降りる)。騎手は馬に乗ったまま RaceHorseEntity の位置に追従 */
    public boolean mountHorse(RaceHorseEntity horse); public void dismount();
    /** 右クリック: TRAINER → UiService.open(p,"stable",""), ATTENDANT → "terminal", GROOM/JOCKEY → 一言セリフ */
}
public final class ModEntities { public static final DeferredRegister<EntityType<?>> ENTITIES; public static final DeferredHolder<EntityType<?>, EntityType<RaceHorseEntity>> RACE_HORSE; public static final DeferredHolder<EntityType<?>, EntityType<KeibaNpcEntity>> NPC; public static void register(IEventBus bus); public static void onAttributes(EntityAttributeCreationEvent e); }
```
クライアントのレンダラ登録は `com.keiba.mc.client.render.ClientRenderSetup`(`EntityRenderersEvent.RegisterRenderers` / `RegisterLayerDefinitions` を `@EventBusSubscriber(value=Dist.CLIENT, bus=MOD)` で購読)。

### ブロック・アイテム・コマンド (W)
* `ModBlocks`: `TERMINAL`(端末: 右クリックで UiService.open(p,"terminal","")), `TICKET_MACHINE`(券売機: "betting" を開く。直近のレースinstance を arg に), `START_GATE`(装飾), `TRACK_TURF`, `TRACK_DIRT`(コース舗装用の装飾ブロック。見た目はバニラ素材を流用してよい)。`ModItems`: ブロックアイテム + `HORSE_BOOK`(馬の手帳: 右クリックで自分の馬一覧 "stable") + `STUD_BOOK`(種牡馬名鑑: "studmarket")。`ModCreativeTabs`。
* コマンド `/keiba ...`(`KeibaCommands`): `venue list|create <template> <id>|generate <id>|remove <id>`, `race list|info|skip <id>`, `watch <mode> [number]`, `wallet [give <player> <n>]`, `web token`, `reload`。権限: 管理系は op 2。
* 競馬場生成 `TrackBuilder`: `VenueTemplates` のテンプレから、`CourseLayout.pointAt` でコース(芝/ダート・幅 `width`m)、ゴール板、ゲート、スタンド(観客席・スケールで大きさ)、パドック(周回路)、厩舎、券売所、端末、場内NPC(調教師/係員)を置く。大きい構造物なので **tick を分けて少しずつ配置**し、対象チャンクは生成中だけ強制ロードする。`Venue.spots` に記録して `GameData.saveVenue`。

## 通信・演出の流れ(F の責務)
`Scheduler.Hooks.stateChanged` の `to` 状態(`inst.state`)ごと:
* `PREP`: 参加するプレイヤー馬のエンティティを探す(`RanchService.entityOf`)。無ければ農場位置にスポーン。厩務員NPC(GROOM)を牧場に出す。
* `TRANSFER`: 厩務員が牧場の馬を迎えに来る(リードで引く)→競馬場の厩舎前へ歩く。距離が長い/チャンク未ロード/一定時間超過ならテレポートで補完(演出優先、確実に次へ進める)。馬は ride 不可に。
* `STABLE`: 厩舎へ入れる(厩舎スポットに配置して待機)。
* `PADDOCK`: パドック周回路を厩務員が馬を引いて歩く(`spot("paddock")` 中心の円)。騎手NPCが一緒に歩いて待つ。観客向けに馬名・馬番を頭上表示。
* `GATE`: 騎手が騎乗してスタート位置(`gateStall`)へ。COM馬もエンティティとしてスポーン(`RaceHorseEntity` + 毛色は Entrant から)。
* `RACING`: `RaceFactory.Prepared.result` を再生。馬は `setRaceScript(true)`、毎tick `posAt(h, t_real/TIME_SCALE)` と `lane` からワールド座標を計算して `setPos`/`setYRot`(進行方向)。速度から脚アニメ。再生は決定的なので、途中参加の観戦者にも同じ見た目。実況は `Prepared.commentary`(sim時間)を実時間に変換して `watch` 中のプレイヤー(と競馬場周辺のプレイヤー)へ。HUD は順位板を数回/秒。
* `RESULT`: ゴール後の減速、結果発表(チャット+タイトル)。`settled` フックで着順・配当をチャットへ。
* `RETURN`: NPC が馬を引いて牧場まで帰す(同様にテレポート補完)。`DONE`: COM馬エンティティ撤去、プレイヤー馬は牧場位置(`Horse.farmPos`)に戻して `Location.FARM`。
プレイヤー馬以外のNPC・COM馬は競馬場側で完結(牧場へは帰らない)。
サーバー再起動をまたぐ場合は、`Scheduler.load` が復元した状態から、その状態に相応しい配置に「その場で再構築」する(進行途中の再生は `now - inst.stateStartMs` から時刻を逆算して頭出し)。

## ApricityUI について(U)
* 公式ドキュメントで確認できたこと: `ApricityUI.openScreen(String path)`, `ApricityUI.closeScreen()`, `ApricityUI.createDocument(String path)`, `ApricityUI.removeDocument(String path)`。HTMLは開発時 `src/main/resources/assets/apricityui/apricity/<modid>/...`、実行時は `<gameDir>/apricity/<modid>/...` に置く。HTML/CSS中心で、JSは KubeJS が無いと制限される(`document.querySelector`, `addEventListener` 程度)。Java⇔JS の橋渡し方法は文書化されておらず**不明**。
* したがって方針: **確実に動く経路 = バニラ `Screen` で作ったフォールバックUI(同じ view model JSON を描画)**。ApricityUI が導入されている場合は、`ApricityBridge`(リフレクション経由、コンパイル時に依存しない)で、クライアントが view model から**HTMLを生成して `<gameDir>/apricity/keiba/<screen>.html` に書き出し** `openScreen("keiba/<screen>.html")` を試みる。操作(ボタン)の Java への戻しが確認できないため、HTML側のボタンは `/keiba ui <action> <json>` 風のコマンド(クライアントコマンド→`UiActionC2S`)に落とす案を第一候補とし、確認できなければフォールバック画面に自動で切り替える。README には「ApricityUI連携は未検証」と明記する。

## マイページ・自動レース・寿命の接続(未コンパイル)

- `KeibaServer`: `AutoRaces` を起動・毎秒 `tick`(`ranchLock()` で Web と同じ鍵)。`accounts()` は Web が動いていればその `Accounts`(セッションを共有)。`myPageUrl()` は `web.publicUrl` から。
- `RanchService.onLogin`: 初ログインで `Accounts.provision` → チャットに ID/パスワード/アドレスを一度だけ表示。`tick`(10秒ごと)で `Life.sweep`(寿命・年齢引退のお知らせ)、死亡した馬のエンティティを除去。
- `/keiba web`(誰でも): アドレスとID。`/keiba web password`(自分のぶんを再発行)。`/keiba web token` は op のみ。
- `UiService`: 亡くなった馬は一覧から除外、馬の画面に寿命を表示。

## 競馬場の建築・NPC・破壊防止(未コンパイル)

* `TrackBuilder`: 白いラチ(BIRCH_FENCE。隣とつなぐ向きは `Job.commit()` が設定)、ハロン棒、多層スタンド(ガラスのファサード・庇)、券売場(窓口カウンター)、パドック(周回路・柵・並木)、切妻屋根の厩舎(ワールド軸に平行。`RaceDirector.stableSpot` の配置を保つ)、内馬場の池・大型ビジョン、整地した敷地+遊歩道+並木+花壇。`Venue.spots` に `npc_*`/`ticket` などを記録。
* `VenueStaff`: `spots` の `npc_*` に受付/店員/係員/調教師/厩舎員を常駐させ(`staffKey` で自己修復)、200tickごとに補充。
* `SpectatorService`: 馬券発売中のレースごとに観客グループ(券売所→購入→ゴール前で観戦→結果に反応→退場)。保存しない・無敵・プレイヤーが近くにいるときだけ。残骸は1分ごとに掃除。
* `Protection`: 競馬場/牧場の範囲(`Region`)をキャッシュ(15秒、`invalidate()` で即再計算)。ブロックのイベント・爆発・ピストン・液体・Mob破壊・ダメージ・落雷・敵Mobスポーンを止め、火は `NeighborNotifyEvent` で記録して次のtickに `removeBlock`。`disableFireSpread` は `GameRules.RULE_DOFIRETICK` を200tickごとに確認。
* KPI: `Kpi.log(...)` を各サービスから呼ぶ(ログイン/退出・コマンド・UI操作・NPC・育成・馬券・払戻・出走・レース)。

## 牧場の建築・馬の暮らし(未コンパイル)

* `KeibaServer.sites()`: Web が動いていれば `web.ranch().sites`(Webと同じ注文キュー)、なければ自前の `RanchSites`。`initRanchSites()` がコンフィグ(`ranch.*`)・スポーン地点・`blocked`(`Protection.nearVenue` とワールドの端)を設定し、`RanchLife` と `RanchBuilder` を作って `recover()`。
* `world.RanchBuilder`(毎tick。1秒ごとに `sites().pending()` の先頭を1件):
  1. 準備: チャンク読み込み、地面の高さ(9点の中央値。木・葉・草花は下へ降りる。半分以上が水なら失敗)、(改築)古いチェストの中身を取り出して保存。
  2. 整地(敷地+1の列ごとに芝・土・上空を空に。1tickの時間予算 9ms) → 設計図のセルを置く(同じ位置は後のセルが勝つ。`setBlock(…, UPDATE_CLIENTS|UPDATE_KNOWN_SHAPE)` でイベント・隣接更新なし)→ 柵・階段のつながりを `Block.updateFromNeighbourShapes` で計算し直す。
  3. 仕上げ: 中身(+新築なら支度のエサ)を新しいチェストへ入れ、入りきらない分は家の前に落とす。引っ越しは旧い牧場から取り出し、建物を消して地面を芝に戻す。取り壊しは中身を足元に落とす。
  4. `sites().complete(uuid, y)` → `Protection.invalidate()` → `RanchLife.settle`(馬を新しい予定の場所へ)→ お知らせ(チャット+`Notices`)。失敗は `sites().fail`(返金)。
  * 中身の保存: `NS_META` の `ranchitems:<uuid>`(SNBT文字列)。工事の途中で止まっても、再開した工事が取り込む。`recover()` は完成済みで残っていたものを戻す。
* `server.RanchLife`: 毎秒 `updateClock()`(`RanchSites.clockHour` = マイクラの時刻から)、5秒ごとに完成済みの牧場の馬を `RanchSchedule` に従って `PathNavigation#moveTo`。レース中・乗られている・リード・牧場の外の馬は触らない。経路が無い/45秒たどり着けないときはテレポート。エンティティが見つからない馬は、牧場のチャンクが読み込まれている間に3回続けて見つからなければ出す。
* `RanchService.site*`(build/upgrade/move/demolish/home/info): コマンド `/keiba ranch ...` と画面(`ranch` 画面、アクション `ranch.build/upgrade/move/home`)の共通の窓口。「ここに」は向いている先、門がこちらを向く回転。
* ブロック: `UiBlock` に `FACING`(置いた人のほうを向く)と形(`VoxelShape`)。受付機(`terminal`)・券売機(`ticket_machine`)・牧場の受付台(`ranch_desk`、画面 `ranch`)は直方体の組み合わせのモデル(`models/block/*.json`、`uv` で1枚のテクスチャを4区画に分けて使用)。`TrackBuilder` は機械の正面を部屋の中へ向ける。
* `Protection`: 牧場の `Region`(持ち主つき)。持ち主以外はチェスト・ドア・トラップドア・柵の門・ベッドを使えない。建築側(`RanchBuilder`)はイベントを通さずに置くので止められない。

## セール会場・CPU馬主の接続(未コンパイル)

- `SaleHallPlan`(core): 会場の座標系(u=横, w=奥行き, h=高さ, rot 0..3)と、NPC・馬・観覧席の位置。テスト済み。
- `SaleHallBuilder`(mc/world): 会場の建築。`request(venueId)` が工事を予約、`tick()` が少しずつ置き、仕上げに柵・ガラス板の接続を計算し直す。
- `SaleStage`(mc/server): `Sales.hook` を受けて、司会・受け取り・係・CPU馬主NPC(`KeibaNpcEntity` の staffKey `sale:<会場>:<役>`)と馬を動かす。受け取りは牧場へ迎えに行き(間に合わなければテレポート)、競りでは1頭ずつ競り台へ。観覧席は右クリックで ArmorStand に座る(`seatInteract` / `isSeated`)。
- `UiService`: 画面 `sales` `sale` `market` と、アクション `sale.list|withdraw|reprice|bid`・`market.list|buy|cancel|reprice`。中身は core の `TradeApi.my(...)` をそのまま呼ぶ。ゲーム内の入札は観覧席に座っていることが条件(Webは不要)。
- `ViewScreen`: 同画面の描画。`sale` 画面は約1秒ごとに `refresh` を送り競りの進行を更新。
- `Trade.notifier` / `Trade.onMoved` / `Sales.hook` が core→MC の出口。`Protection` は会場の範囲を保護。

## 生産牧場の接続(未コンパイル)

- `FarmPlan`(core): 牧場の座標系(SaleHallPlan と同じ u/w/h/rot)と、牧場主・厩務員・門・放牧地24か所・馬房10か所の位置、保護範囲。テスト済み(`FarmTests.plan`)。
- `FarmBuilder`(mc/world): `tick()` が `ProducerFarms.pendingBuilds()`(コマンド・Webの建築依頼)を拾って工事。置き方は SaleHallBuilder と同じ(空にする→土台・地面・小道→柵→母屋→厩舎→放牧地→木→柵・ガラス板の接続を計算し直す)。終わると `markBuilt(id, true)`、失敗すると `markBuilt(id, false)`。
- `FarmStage`(mc/server): 建った牧場の近く(`sale.npcRange`)にプレイヤーがいる間だけ、牧場主(`CLERK`)と厩務員(`STABLEHAND`)の `KeibaNpcEntity`(staffKey `farm:<牧場>:owner|groom`)を出し、15秒ごとに放牧地へ持ち馬を最大8頭放す。出品された馬・買われた馬は外すだけで、エンティティは `SaleStage`(搬入・`relocate`)に任せる。離れたら馬を引っ込める。NPCに触ると `pfarm` 画面(`KeibaNpcEntity#mobInteract` → `FarmStage#interact`)。
- `UiService`: 画面 `pfarms`(一覧)・`pfarm`(牧場の馬)、アクション `pfarm.negotiate`。中身は core の `TradeApi.my("farms/...")` をそのまま呼ぶ(Webと同じ判断)。`ViewScreen`: 同画面の描画と約5秒ごとの更新。
- `SaleCommands`: `/keiba farm ...`(一般は画面、管理は list/add/place/build/unplace/delete/tp/run/friend)。
- `Protection`: 建った牧場の範囲を `Region` に追加。`KeibaServer`: `farmStage`/`farmBuilder` を取引機能と一緒に作り、毎tick呼ぶ。

## 競馬新聞・新聞スタンド・大型ビジョン(未コンパイル。実機で要確認)
* コア(テスト済み): `PaperFace`(新聞の紙面。`RaceFactory.Prepared` から印・オッズ・人気・コメントを作る。`lines` は説明文、`hasOdds`)、`VisionBoard`(ビジョンの内容。WAIT/ODDS/RACING/RESULT/IDLE。結果は `RaceInstance` の保存データだけから作れる)、`VisionLayout`(表示の配置=題名・副題・足元・左右4列、向き `yaw`/`right`、`text_display` を作る/書き換える/消すコマンドの文字列)。
* MC: `NewspaperStandBlock`(右クリックで `KeibaServer.givePaper`。無料・同じレースは1人1部)、`ModItems.PaperItem`(右クリックで `UiService.openPaper` → 画面 "paper"。紙面のスナップショットは custom_data `keibaPaper`)、`ViewScreen.newspaper()`。`TrackBuilder` は馬券売り場に3つスタンドを置き、内馬場のビジョンの壁を建てて `spots["vision"]`(壁の手前のブロック)・`spots["vision_dir"]`(壁→客席の向き)を保存。`VisionService`(1秒ごと・128ブロック内にプレイヤーがいる競馬場だけ。内容が変わったときと30秒ごとに更新)。
* 未確認の仮定: `text_display` の文字面が `Rotation` の向きに出ること(yaw=atan2(-dx,dz))、1行の高さ≒0.25×scale ブロック、座標が文字の中心であること。ずれたら `VisionLayout` の数値(`lineH`・各スロットの off/dy/scale)と `VisionService.geo` の0.40を調整。

- バベルの塔: `BabelService`(舞台・窓口・カジノ)/`BabelBuilder`(段階的な建築)/`BabelCommands`。計算は core の `Babel`・`Casino`・`BabelPlan`。
