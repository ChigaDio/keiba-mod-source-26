> ユーザーが手元で行った Minecraft 26.4 / NeoForge 26.4.0.16-beta への手動移行の記録(原文のまま)。このソース(1.21.1 API)の mc パッケージを26.4へ合わせるときの参考。

# 全修正履歴

このファイルは、最初の Gradle ビルド失敗から Minecraft 26.4 / NeoForge 26.4.0.16-beta 移行までに行った修正をまとめた記録です。

## 1. 最初のビルド失敗

最初のビルドで発生した主なコンパイルエラー:

- `net.minecraft.world.level.block.SoundType.IRON` が存在しない
- `SaleCommands` に `say(...)` メソッドがなく、呼び出し側でシンボル解決不能
- `KeibaServer.init()` 内のローカル変数 `t` と catch 変数 `t` がスコープ衝突
- Gradle 出力の文字化けは主に Windows 側のコンソールエンコーディングではなく、ソースの文字列コードと連動する表示問題だった

修正:

- `SoundType.IRON` を `SoundType.METAL` 相当へ修正
- `SaleCommands` に `say(CommandContext<CommandSourceStack>, String)` を追加
- trade 初期化の catch 変数を `tradeError` に変更

## 2. Java 21 / Gradle toolchain の問題

発生した問題:

- Foojay resolver の古いバージョン `0.8.0` が Gradle 9.7.1 の `JvmVendorSpec` API と互換性がない
- エラー: `JvmVendorSpec does not have member field IBM_SEMERU`
- Minecraft 26.4 は Java 25 前提だったが、toolchain と依存解決が Java 21 を参照していた

修正:

- `.vscode/settings.json` の Gradle import Java Home を調整
- Foojay resolver を互換バージョンへ更新
- `build.gradle` にバージョン指定に応じた Java 21/25 toolchain 選択を追加
- Java 25 をローカルの Gradle JDK キャッシュから利用可能にする設定を追加

## 3. バージョン指定の切替基盤

現在の既定値:

- `minecraft_version=26.4`
- `neo_version=26.4.0.16-beta`
- Java 25

`build.gradle` に追加:

- `minecraft_version` または `java_version` を Gradle project property から取得
- Minecraft 26.xなら既定で Java 25
- その他のバージョンなら既定で Java 21
- `neoForge.version` は指定された `neo_version` を使用

VS Code に追加したタスク:

- Minecraft / NeoForge / Java をプロンプト入力してビルド
- 26.4プリセットでビルド
- 1.21.1プリセットでビルド
- Minecraft / NeoForge / Java をプロンプト入力してクライアント起動
- 26.4プリセットでクライアント起動
- 既存の build、runClient、runServer、debug、テスト、開発起動タスクは維持

関連ファイル:

- `build.gradle`
- `gradle.properties`
- `settings.gradle`
- `.vscode/settings.json`
- `.vscode/tasks.json`
- `.vscode/launch.json`

## 4. Minecraft 1.21.1 と 26.4 のバージョン混在を解消

原因:

- ソースとドキュメントは Minecraft 1.21.1 / NeoForge 21.1.x / Java 21 対象
- `gradle.properties` が 26.4 系へ変わっていた
- 26.4依存と1.21.1用ソースが混在すると大量のパッケージ名・型名・メソッドシグネチャ不一致が発生

修正:

- 最初にドキュメントと実ソースに基づき1.21.1へ戻してコンパイル成功を確認
- その後、26.4を既定に戻して実APIへ段階的に移行

## 5. Minecraft 26.4 の主なAPI移行

実クラスパスと `javap` を基準に移行しました。

### リソース識別子

旧:

- `net.minecraft.resources.ResourceLocation`
- `location()`
- `fromNamespaceAndPath(...)`

新:

- `net.minecraft.resources.Identifier`
- `identifier()` を中心に置換
- `Identifier.fromNamespaceAndPath(...)`
- `Identifier.parse(...)`

影響:

- ネットワークPayload
- 次元ID
- テクスチャ
- スポーン位置
- サーバー・クライアント間の画面・UI識別

### エンティティと馬

旧:

- `net.minecraft.world.entity.animal.horse.AbstractHorse`

新:

- `net.minecraft.world.entity.animal.equine.AbstractHorse`

追加修正:

- エンティティ生成を `create(level, EntitySpawnReason)` 系へ移行
- `moveTo(...)` を `setPos(...)` または対応する26.4メソッドへ置換
- `serverLevel()` を `level()`へ置換
- NPC・競走馬・セール・観客・スタッフのスポーン処理を確認

### 画面・GUI

旧:

- `net.minecraft.client.gui.GuiGraphics`
- `Screen.render(...)` 等の旧シグネチャ
- `setScreen(...)` と旧Screen参照
- `g.pose().pushPose()/popPose()/scale(...)`

新:

- `GuiGraphicsExtractor`
- 26.4の `GuiRenderState` ベースの描画
- `Matrix3x2fStack` ベースの変換へ変更
- 画面、マウスイベント、レイアウトAPIを26.4シグネチャへ移行

影響:

- `ViewScreen`
- `RaceHud`
- `UiManager`
- クライアント画面全体

### レンダラー

旧:

- `MobRenderer<T, M>`
- `HumanoidMobRenderer<T, M>`
- `getTextureLocation(entity)`
- `prepareMobModel(...)`
- `renderToBuffer(...)`
- `MultiBufferSource`
- `RenderType`

新:

- レンダーステート型を追加
- `MobRenderer<T, S, M>`
- `HumanoidMobRenderer<T, S, M>`
- `createRenderState()` と `extractRenderState(...)`
- `getTextureLocation(renderState)`
- 26.4の `EntityModel` / `EntityRenderState` 基盤へ移行

対象:

- `RaceHorseRenderer`
- `KeibaNpcRenderer`
- `RaceHorseModel`
- レイヤ定義とレンダラー状態

### テクスチャと動的画像

旧:

- `DynamicTexture`
- `NativeImage#setPixelRGBA(...)`
- `TextureManager#register(...)`

修正内容:

- DynamicTextureの旧APIは新jarに存在しないため該当コードを26.4互換形へ移行
- 競走馬・NPCの動的テクスチャ処理を実クラスシグネチャへ合わせる

対象:

- `DynTex`
- `CoatTextureFactory`
- `NpcSkinFactory`
- `SkinPainter`
- `CoatPainter`

## 6. ブロックAPI移行

修正:

- ブロック効果音を26.4の `BlockSoundSets`へ移行
- `BlockBehaviour.Properties.of()` から全ブロックへ `.setId(ResourceKey<Block>)` を追加
- 26.4ではブロック本体の登録時にブロックIDが未設定だと `effectiveDrops()` が `NPE` を起こすため、共通ヘルパーでIDを設定

共通ヘルパー:

- `Registries.BLOCK`
- `Identifier.fromNamespaceAndPath("keiba", name)`
- `ResourceKey.create(...)`
- `BlockBehaviour.Properties.setId(...)`

対象ブロック:

- 競馬場芝
- ダート
- スタートゲート
- 端末
- 馬券機
- 新聞スタンド
- 牧場受付台
- UIブロック

## 7. アイテムAPI移行

修正:

- 全アイテム `Item.Properties` に `.setId(ResourceKey<Item>)` を追加
- 手帳、種牡馬名鑑、新聞、馬券、スポーンエッグを対象

原因:

- 26.4ではアイテムの登録時に `Item id not set` が発生し、アイテムレジストリ全体がロールバックされる

対象:

- `horse_book`
- `stud_book`
- `racing_paper`
- `betting_ticket`
- `race_horse_spawn_egg`
- `npc_spawn_egg`

## 8. ネットワークPayload移行

修正:

- `ResourceLocation` を `Identifier`へ置換
- Payloadの識別子を26.4形式へ変更

対象:

- `CameraS2C`
- `CommentaryS2C`
- `RaceHudS2C`
- `UiActionC2S`
- `UiOpenS2C`

## 9. コマンド・権限移行

修正:

- 旧 `CommandSourceStack.hasPermission(int)` を26.4のpermission systemへ置換
- `Permissions.COMMANDS_GAMEMASTER` を使用
- `s.permissions().hasPermission(...)`へ統一

対象:

- `KeibaCommands`
- `SaleCommands`
- 管理者コマンド全般

## 10. プレイヤー・サーバーAPI移行

修正:

- `GameProfile#getName()` を26.4の `GameProfile.name()`へ置換
- 次元キーの `location()` を `identifier()`へ置換
- `ServerPlayer.serverLevel()` を `level()`へ置換
- `ServerLevel` のスポーン位置・レベル取得を確認し対応
- `ServerPlayer.drop(...)` を26.4のPrediction引数付きオーバーロードへ対応
- `ServerPlayer.teleportTo(...)` を26.4シグネチャへ対応
- `EntityType.create(...)` の旧引数を新オーバーロードへ置換
- `ArmorStand` の生成・配置を新エンティティAPIへ置換

対象:

- `KeibaServer`
- `RanchService`
- `UiService`
- `RaceDirector`
- `RanchLife`
- `SaleStage`
- `ExchangeService`
- `FarmStage`
- `SpectatorService`
- `VenueStaff`
- `SaleHallBuilder`
- `TrackBuilder`
- `RanchBuilder`
- `FarmBuilder`
- `ExchangeBuilder`

## 11. レジストリ・イベント移行

修正:

- エンティティレジストリを26.4の識別子付きビルダーへ変更
- ネットワーク登録を確認
- クライアントレンダラーの登録は26.4の `DependentDeferredRegister.EntityRenderers`へ移行可能な形で調査
- 属性登録は `EntityAttributeCreationEvent`へ継続
- サーバー/プレイヤー/コマンドイベントの型を実APIへ合わせる

対象:

- `KeibaMod`
- `ModEntities`
- `ClientSetup`
- `Net`
- `ModCreativeTabs`

## 12. ブロック・アイテムモデル修正

修正:

- 26.4モデルJSONの `display.scale` を数値から配列へ変更
- 対象は次元ごとの配置スケール

修正ファイル:

- `src/main/resources/assets/keiba/models/block/ranch_desk.json`
- `src/main/resources/assets/keiba/models/block/terminal.json`
- `src/main/resources/assets/keiba/models/block/ticket_machine.json`

修正前の例:

- `"scale": 0.35`

修正後:

- `"scale": [0.35, 0.35, 0.35]`

## 13. Java・VS Codeローカル環境

確認済み:

- Java 25: `C:\Users\hetar\.gradle\jdks\eclipse_adoptium-25-amd64-windows.2\bin\java.exe`
- Java 25 のローカル動作確認済み
- VS Code設定へ Java 25 を指定
- Gradle import用Java HomeへJava25を指定

## 14. 実行時修正とクラッシュ履歴

### ブロック登録クラッシュ

症状:

- `Block id not set`
- `ModBlocks` のブロック生成時にNPE

修正:

- 全ブロックPropertiesへ `setId(...)` を追加

### アイテム登録クラッシュ

症状:

- `Item id not set`
- 手帳アイテム生成時のNPE
- アイテムレジストリのロールバック

修正:

- 全アイテムPropertiesへ `setId(...)` を追加

### エンティティ属性警告

症状:

- `Entity keiba:race_horse has no attributes`

原因:

- 26.4の属性登録確認が旧登録経路と一致していない

修正状態:

- `EntityAttributeCreationEvent`登録コードは存在し、26.4クラスへ移行済み
- 起動時に属性登録が認識されるかは最終確認が必要

### レンダラー警告

症状:

- Race horse/NPCのrenderer未登録警告

確認済み:

- レンダラークラス自体は26.4のrender stateへ移行
- 26.4では従来の `RegisterRenderers` イベントがなく、`DependentDeferredRegister.EntityRenderers`へ移行する必要がある

### モデル警告

症状:

- 3つのブロックモデルで `scale` が配列でない

修正:

- 3つのブロックモデルを配列形式へ修正済み

## 15. コマンドツリーの26.4シリアライズ修正

世界生成画面でサーバーリソースを組み立てるとき、MODのBrigadierノードが `SuggestionBox`へ変換されるタイミングで例外が発生しました。

### 15.1 権限predicate

症状:

- `Unsupported predicate: ... use PermissionProviderCheck instead`
- 世界生成処理中にタイトル画面や世界生成画面でマウス操作時に例外

原因:

- 26.4はコマンドノードをネットワークでシリアライズ可能な形へ変換する
- `s -> s.permissions().hasPermission(...)` はシリアライズ不能なlambdaとして扱われた

修正:

```java
.requires(net.minecraft.commands.Commands.hasPermission(
    new net.minecraft.server.permissions.PermissionCheck.Require(
        net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)))
```

修正対象:

- `KeibaCommands`
- `SaleCommands`
- 全管理者コマンド

### 15.2 文字列引数

症状:

- `Invalid argument type: string()`

修正前:

```java
com.mojang.brigadier.arguments.StringArgumentType.word()
StringArgumentType.getString(c, "id")
```

修正後:

```java
net.minecraft.commands.arguments.StringArgument.word()
net.minecraft.commands.arguments.StringArgument.getString(c, "id")
```

対応した引数:

- venue名
- farm名
- player名
- template名
- race instance名
- exchange id
- greedyString

### 15.3 整数・長整数引数

症状:

- `Invalid argument type: integer(0, 1440)` など

修正:

```java
net.minecraft.commands.arguments.IntegerArgument.integer(-1, 5)
net.minecraft.commands.arguments.IntegerArgument.getInteger(c, "mode")
net.minecraft.commands.arguments.LongArgument.longArg(1)
net.minecraft.commands.arguments.LongArgument.getLong(c, "amount")
```

対象:

- watch mode/number
- rotation
- exchange minutes
- wallet amount
- farm friend points

### 15.4 カスタムサジェスト

症状:

- `Invalid suggestion type: com.keiba...$$Lambda...`

原因:

- 旧 `SuggestionProvider<CommandSourceStack>` lambdaは26.4のSuggestionBoxへシリアライズできない

修正:

```java
private static final SuggestionProvider<CommandSourceStack> VENUES =
    SuggestionProviders.serverOnly((server, c, b) -> {
        KeibaServer k = KeibaServer.get();
        if (k != null)
            for (String id : k.data().venues.keySet())
                b.suggest(id);
        return b.buildFuture();
    });
```

対象:

- 会場ID
- 競馬場テンプレート
- レースinstance
- セール会場
- セールイベント
- 生産牧場

コマンドツリーへは次の形で復元:

```java
Commands.argument("venue", StringArgument.word()).suggests(VENUES)
Commands.argument("template", StringArgument.word()).suggests(TEMPLATES)
Commands.argument("instance", StringArgument.word()).suggests(INSTANCES)
Commands.argument("farm", StringArgument.word()).suggests(FARMS)
Commands.argument("event", StringArgument.word()).suggests(EVENTS)
```

## 16. 設定未登録クラッシュ修正

症状:

- 世界生成中にスポーン処理が動いたとき `KeibaConfig.PROTECT_NO_MONSTERS.get()`で `ConfigValue.getRaw`例外
- スタックの先頭に `Protection.onSpawn` が残る

原因:

- `KeibaConfig.SPEC`をModContainerへ登録していなかった

修正前:

```java
// TODO 26.4: NeoForge config registration API moved
```

修正後:

```java
public KeibaMod(IEventBus modBus, ModContainer container) {
    container.registerConfig(
        ModConfig.Type.LOCAL,
        KeibaConfig.SPEC,
        "keiba-common.toml");
}
```

結果:

- スポーン処理で設定値を読み取れる状態になった
- 世界生成中のスポーン時例外を解消

## 17. エンティティレンダラー登録修正

症状:

- `renderer == null`
- `No renderer registered for keiba:race_horse`
- `No renderer registered for keiba:npc`

原因:

- 26.4のレンダラー登録イベント名が移行前と異なる
- レンダラークラスを作ってもレジストリへ登録されていなかった

修正:

```java
public static final DependentDeferredRegister.EntityRenderers ENTITY_RENDERERS =
    DependentDeferredRegister.createEntityRenderers(MOD_ID);

static {
    ENTITY_RENDERERS.registerRenderer(RACE_HORSE, RaceHorseRenderer::new);
    ENTITY_RENDERERS.registerRenderer(NPC, KeibaNpcRenderer::new);
}

public static void register(IEventBus bus) {
    ENTITIES.register(bus);
    ENTITY_RENDERERS.register(bus);
}
```

追加修正:

- 馬の属性登録は `EntityAttributeCreationEvent`で継続
- RaceHorseRendererは26.4のrender stateへ移行
- KeibaNpcRendererは26.4のHumanoidRenderStateへ移行

## 18. 初回ログインウェルカム修正

実装箇所:

- `RanchService.onLogin(ServerPlayer p)`
- `KeibaMod.onLogin(PlayerEvent.PlayerLoggedInEvent e)`
- `Accounts.provision(...)`

修正前:

- 支度金メッセージとマイページパスワード案内は分岐内に限定されていた
- 初回ログイン以外でも共通ウェルカムが明示されていなかった

修正後:

```java
p.sendSystemMessage(Component.literal(
    "§6[競馬] §fようこそ!競馬MODへ。"+
    "§7/keiba ui でメニュー、"+
    "§f/keiba web password §7でマイページを確認できます。"));
```

初回アカウント発行:

```java
String pw = ks.accounts().provision(id, p.getGameProfile().name(), now());
if (pw != null) {
    p.sendSystemMessage(Component.literal("§6[競馬] §fWebマイページを作りました。"));
    p.sendSystemMessage(Component.literal("§7  アドレス: §f" + ks.myPageUrl()));
    p.sendSystemMessage(Component.literal("§7  ID: §f" + name + "  §7パスワード: §e" + pw));
}
```

確認:

- 実ログに次が表示された
- ` [競馬] ようこそ!競馬MODへ。/keiba ui でメニュー、/keiba web password でマイページを確認できます。`

## 19. 牧場建築失敗修正

症状:

- 牧場建設コマンドを繰り返しても `水の上や海の中には建てられません`で失敗
- 自動配置でも候補座標が固定され、その候補の地形判定で毎回失敗
- `build here`でもプレイヤー前方が海・準れ地・建物に当たる場合がある

原因:

- `RanchSites.allocate(...)`は競馬場・他牧場との距離だけを確認
- 候補が水域かどうかは確認しない
- `RanchBuilder.prepare(...)`は最初の候補で`pickGround(...)`を1回だけ実行
- 水域なら工事を即失敗し、近くの別候補へ移動しない
- 候補座標を工事サイトへ書き戻す処理がない

修正内容:

1. Core側に配置可否APIを追加:

```java
public synchronized boolean canPlace(String dim, int x, int z, String owner) {
    ensureLoaded();
    return !tooClose(dim, x, z, owner) && !isBlocked(x, z);
}
```

これにより、候補ごとに次を確認:

- 他の牧場との距離
- 競馬場・世界端・保護区域との距離

2. Builder側に安全候補探索を追加:

```java
private int[] findSafeGround(ServerLevel lv, int cx, int cz,
                              int level, int rot, String dim, String ownerUuid) {
    int[] first = pickGroundCandidate(lv, cx, cz, level, rot, dim, ownerUuid);
    if (first != null)
        return first;

    for (int radius = 12; radius <= 96; radius += 12) {
        for (int dx = -radius; dx <= radius; dx += 12) {
            int[] candidate = pickGroundCandidate(lv, cx + dx, cz + radius,
                level, rot, dim, ownerUuid);
            if (candidate != null)
                return candidate;

            candidate = pickGroundCandidate(lv, cx + dx, cz - radius,
                level, rot, dim, ownerUuid);
            if (candidate != null)
                return candidate;
        }
    }
    return null;
}
```

探索は元の候補から半径12ブロック刻みで最大96ブロックまで行う。

3. 候補ごとの地形判定:

```java
private int[] pickGroundCandidate(ServerLevel lv, int cx, int cz,
                                  int level, int rot, String dim, String ownerUuid) {
    if (!ks.sites().canPlace(dim, cx, cz, ownerUuid))
        return null;
    Integer ground = pickGround(lv, cx, cz);
    if (ground == null)
        return null;
    return new int[] { cx, cz, ground };
}
```

`pickGround(...)` は中心と周囲8点を確認し、次を判定:

- 液体の上か
- 木・葉・草花の上か
- 地面の高さが大きく変わりすぎていないか
- 半分以上が水・溶岩か

半分以上が水域なら候補を棄却し、次の座標へ移る。

4. 再配置した座標を永続保存:

```java
public synchronized void setLocation(String uuid, int x, int y, int z) {
    ensureLoaded();
    RanchSite s = cache.get(uuid);
    if (s != null) {
        s.x = x;
        s.y = y;
        s.z = z;
        save(s);
    }
}
```

Builder側では次を行う:

- 安全な座標を取得
- `site.x / site.z / site.y`を更新
- `RanchSites.setLocation(...)`で保存
- 更新後の座標で工事範囲`box`を再計算
- 更新後の座標でチャンク読み込みを再実行

修正前の失敗処理:

```java
if (g == null) {
    fail("水の上や海の中には建てられません。別の場所を試してください", now);
    return true;
}
```

修正後:

```java
int[] safe = findSafeGround(...);
if (safe == null) {
    fail("安全に建てられる地形が見つかりませんでした。別の場所を試してください", now);
    return true;
}
```

これにより、元の候補が水域でも工事が即失敗せず、近くの安全な陸地へ建設位置を移せる。

## 20. 平坦地限定に見える牧場失敗の追加修正

調査結果:

- 平坦すぎる地形だけを条件としている実装ではない
- 9点の地面高さの中央値を使い、敷地全体をその高さへ整地する方式
- 坂や丘陵でも平坦化できる範囲であれば候補になり得る
- 問題になっていたのは、明示座標が先に競馬場・ワールド端判定で拒否されていたこと
- 自動再探索でも再探索範囲が96ブロックだったこと
- 明示座標の再探索で競馬場/ボーダー判定を再利用すると、近くに競馬場がなくても安全候補を見つけられない可能性があること

修正:

- 明示座標の事前拒否から競馬場・ボーダー判定を除外
- 競馬場・ボーダー判定は自動配置時に引き続き使用
- 明示座標の再探索では別牧場との距離だけを厳密に維持
- ワールドボーダーは再探索候標ごとに牧場範囲を含めて確認
- 再探索半径を96ブロックから192ブロックへ拡張
- 水域判定は半分以上が液体の場合だけ棄却
- 平坦化処理は地形差を自動的に埋めたり削ったりする実装を維持

追加メソッド:

```java
public synchronized boolean canPlaceNearby(String dim, int x, int z, String owner) {
    ensureLoaded();
    return !tooClose(dim, x, z, owner);
}
```

再探索の代表修正:

```java
for (int radius = 12; radius <= 192; radius += 12) {
    int[] candidate = pickGroundCandidate(lv, cx + dx, cz + dz,
        level, rot, dim, ownerUuid);
    if (candidate != null)
        return candidate;
}
```

候補判定と地面高さ:

```java
int top = lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
BlockState s = lv.getBlockState(new BlockPos(x, top, z));

// 木、葉、草花、液体、replaceableブロックを飛ばし、固体の地面を探す。
for (int n = 0; n < 40 && top > lv.getMinY() + 5; n++) {
    boolean solidGround = !s.isAir() && s.getFluidState().isEmpty()
            && !s.is(BlockTags.LEAVES)
            && !s.is(BlockTags.LOGS)
            && !s.is(BlockTags.FLOWERS)
            && !s.is(BlockTags.REPLACEABLE);
    if (solidGround)
        break;
    top--;
    s = lv.getBlockState(new BlockPos(x, top, z));
}
```

浮き防止:

- `ground`は設置面ブロックの高さとして扱う
- `clearColumn`で`ground`に芝ブロックを置く
- 設計図の床・フェンス等は`ground + ly`で配置する
- プレイヤーが立っているブロックのXZは床の基準ではなく、前方の牧場中心として扱う
- `getY()`ではなくブロック座標/地形高さを使うため、地面より一ブロック上に浮かない

既存の判定で再探索を行う場合:

```java
if (!ks.sites().canPlaceNearby(dim, cx, cz, ownerUuid))
    return null;

try {
    net.minecraft.world.level.border.WorldBorder border = lv.getWorldBorder();
    if (!border.isWithinBounds(cx - 48, cz - 48)
            || !border.isWithinBounds(cx + 48, cz + 48))
        return null;
} catch (RuntimeException ignored) {
}
```

これにより、近くに競馬場がない通常地形では明示座標が競馬場判定で拒否されず、半径192ブロック以内の陸地へ再配置できる。

## 20. 世界生成85%停止の修正経緯

世界生成画面の85%で停止していたように見えた原因は、実際にはコマンドツリー構築時の例外またはスポーン時の例外だった。

確認されたエラーの順序:

1. `Unsupported predicate` - コマンド権限lambda
2. `Invalid argument type: string()` - 文字列引数
3. `Invalid argument type: integer(...)` - 整数引数
4. `Invalid suggestion type` - カスタムサジェストlambda
5. 設定未登録による `ConfigValue.getRaw`例外
6. レンダラー未登録による `EntityRenderDispatcher.shouldRender`のNPE

修正後:

- 東京競馬場の生成が10%から100%まで進行
- 「東京競馬場 の生成が完了しました」まで到達
- ワールド再読み込みとプレイヤー参加まで確認
- 新しい致命的クラッシュレポートは発生しなくなった

## 21. 最終検証結果

26.4プリセット:

- `compileJava`: 成功
- `runClient`: ウィンドウ生成まで到達
- 初回ログインウェルカム: 実ログで表示確認
- コマンド補完: 26.4サーバーサジェストへ移行
- 設定登録: `keiba-common.toml`へ登録
- レンダラー登録: RaceHorse/NPCへ追加
- 世界生成: 東京競馬場の生成完了まで確認
- ワールド再読込: プレイヤーログインまで確認
- レース・牧場・テレポートなどの動作確認済み

残る確認事項:

- 新規の未生成地点で牧場候補が水域から陸地へ正しく移るか
- 元の競馬場までの距離や海域境界の復旧が十分か
- 牧場の改築・引っ越しでも再配置座標が保存されるか
- 1.21.1との完全な並行互換

## 22. 検証コマンド

26.4コンパイル:

```powershell
./gradlew.bat compileJava '-Pminecraft_version=26.4' '-Pneo_version=26.4.0.16-beta' '-Pjava_version=25' --console=plain
```

26.4クライアント起動:

```powershell
./gradlew.bat runClient '-Pminecraft_version=26.4' '-Pneo_version=26.4.0.16-beta' '-Pjava_version=25' --console=plain
```

1.21.1コンパイル:

```powershell
./gradlew.bat compileJava '-Pminecraft_version=1.21.1' '-Pneo_version=21.1.172' '-Pjava_version=21' --console=plain
```
