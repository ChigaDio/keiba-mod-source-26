# 開発ガイド(VSCode・NeoForge 1.21.1・Java 21)

このMODの **ソースの構成・ビルド・デバッグ・テスト・配布** を、VSCode 前提でまとめた手順書です。
MODを作ったことがなくても、上から順にやれば動くように書いています。

> **先に正直なお知らせ**
> このMODを作った環境は、NeoForge の配布サイト(maven.neoforged.net など)に接続できなかったため、
> **Minecraft に触れる部分(`com.keiba.mc` 以下)は、一度もコンパイルされていません**(文法だけ確認)。
> `com.keiba.core`(ゲームの中身)と `com.keiba.web`(管理Web・マイページ)は、Minecraft なしでコンパイル・テスト済みです。
> そのため **最初の `gradlew build` で、NeoForge の API 名の違いによるコンパイルエラーが出る可能性があります**。
> 直し方は「[6. 最初のビルドでエラーが出たら](#6-最初のビルドでエラーが出たら)」を見てください。

---

## 1. 全体像: ソースはどうMODに組み込まれているか

```
keiba-mod/
├─ build.gradle / gradle.properties / settings.gradle   ← NeoForge MOD のビルド設定(ModDevGradle)
├─ gradlew, gradlew.bat, gradle/wrapper/                 ← Gradle 本体(自動でダウンロードされる)
├─ src/main/java/com/keiba/
│   ├─ core/   ゲームの中身(純Java)。馬・レース・育成・売買・バックアップ・勝負服…。Minecraft に依存しない
│   ├─ web/    管理Web・マイページ(純Java、JDK 標準の HTTP サーバー)。Minecraft に依存しない
│   └─ mc/     Minecraft(NeoForge)とつなぐ部分。ブロック・エンティティ・コマンド・画面・競馬場の建築・レース演出
├─ src/main/resources/
│   ├─ META-INF/neoforge.mods.toml   ← MOD の名前・依存関係(`${...}` は gradle.properties の値で置き換わる)
│   ├─ assets/keiba/                 ← 画像・言語ファイル・ブロック/アイテムの定義
│   └─ web/                          ← 管理Web・マイページの画面(HTML/JS/CSS)。jar の中に入って配信される
├─ src/test/java/                    ← 自己テスト(JUnit ではなく、普通の main で動く)
├─ client/                           ← 視聴者・配信向けの React/Tauri 画面(任意。`npm run build` で client/dist/ に出る)
├─ docker/ docker-compose.yml        ← Docker で動かす場合
└─ tools/                            ← テスト・単体起動・梱包のスクリプト
```

**組み込みの仕組み(大事)**

1. `core` と `web` と `mc` は、**同じソースセット(`src/main`)** です。`./gradlew build` で、全部まとめて 1 つの jar になります。
2. MOD の入口は `com.keiba.mc.KeibaMod`(`@Mod("keiba")`)。ここで、ブロック・アイテム・エンティティの登録、
   通信(`Net::register`)、設定(`KeibaConfig`)、コマンド(`RegisterCommandsEvent`)、サーバー開始・終了・毎 tick のイベントを結びつけています。
3. サーバーが始まると `KeibaServer.start()` が `core`(ゲーム本体)と `web`(管理Web)を起動し、`mc` 側の演出・建築と結びます。
   **`core` と `web` は Minecraft を知らない** ので、Minecraft なしでテストでき、単体でも動きます(`tools/dev-standalone.sh`)。
4. `neoforge.mods.toml` に「NeoForge 21.1 以上・Minecraft 1.21.1 以上 1.22 未満」が必須と書いてあります。
5. 画面(`src/main/resources/web/`)は jar の中のファイルで、管理Webが `/` と `/my/` で配信します。

**新しい機能を足すときの流れ(おすすめの順)**

| 順 | やること | 場所 |
|---|---|---|
| 1 | ゲームのルールを純Javaで書く(Minecraft を使わない) | `core/` |
| 2 | 自己テストを書いて、Minecraft なしで確認する | `src/test/java/` |
| 3 | 管理Web・マイページから使えるようにする(API と画面) | `web/WebAdmin.java`, `web/MyPage.java`, `resources/web/` |
| 4 | ゲーム内の画面・コマンド・演出につなぐ | `mc/server/UiService.java`, `mc/cmd/`, `mc/client/ui/ViewScreen.java` |
| 5 | 管理Webの「ドキュメント」に使い方を書く | `core/AdminDocs.java`(コマンドや管理タブを足すと、テストが書き忘れを教えてくれます) |

Minecraft 側の仕組みを足すときの目印:

| 足したいもの | 見る場所 |
|---|---|
| ブロック・アイテム | `mc/block/ModBlocks.java`, `mc/item/ModItems.java`(`DeferredRegister`)と `assets/keiba/` の定義・画像 |
| エンティティ(馬・NPC) | `mc/entity/ModEntities.java`、描画は `mc/client/render/` |
| コマンド | `mc/cmd/KeibaCommands.java`, `SaleCommands.java` |
| サーバー↔クライアントの通信 | `mc/net/Net.java`(ペイロードを登録) |
| 設定ファイルの項目 | `mc/KeibaConfig.java`(`config/keiba-common.toml` ができる) |
| 競馬場・牧場などの建築 | `mc/world/*Builder.java` |

---

## 2. 用意するもの

| もの | 内容 |
|---|---|
| **JDK 21** | [Eclipse Temurin 21](https://adoptium.net/) など。`java -version` が 21 になること。Gradle 側もこの版を使います(`build.gradle` で指定済み) |
| **VSCode** | 最新版 |
| **VSCode の拡張機能** | 「Extension Pack for Java」(`vscjava.vscode-java-pack`)と「Gradle for Java」(`vscjava.vscode-gradle`)。このフォルダを開くと、おすすめとして表示されます(`.vscode/extensions.json`) |
| **インターネット** | 初回ビルドで、NeoForge・Minecraft・ライブラリを **数百MB** ダウンロードします。`maven.neoforged.net`、`libraries.minecraft.net`、Maven Central などに接続できること。会社・学校のネットワークでは、プロキシの設定が必要なことがあります |
| **Git**(任意) | 変更の管理 |
| **Node.js 20+**(任意) | `client/`(React 画面)を作り直すときだけ |

---

## 3. はじめてプロジェクトを開く

1. 配布した `keiba-mod-source.zip` を、好きな場所に展開します(例: `C:\dev\keiba-mod` や `~/dev/keiba-mod`)。
   パスに **日本語や空白を含めない** のがおすすめです(Gradle や Java のツールが不安定になることがあります)。
2. VSCode で **`keiba.code-workspace`** を開きます(「ファイル → ファイルでワークスペースを開く」)。デバッグの設定がここに入っています。
3. 右下に「Java プロジェクトをインポートしますか」などと出たら許可します。左の「Gradle」アイコン(象)からも確認できます。
   初回は NeoForge のダウンロードと展開で **数分〜十数分** かかります(右下の進捗表示が消えるまで待つ)。
4. ターミナル(VSCode の「ターミナル → 新しいターミナル」)で、まずビルドを通します。

   ```bash
   ./gradlew build          # Windows: .\gradlew.bat build
   ```

   成功すると `build/libs/keiba-1.0.0.jar` ができます。これが MOD 本体です。

> **Gradle ラッパー**(`gradlew`)が、決まった版の Gradle(8.10.2)を自動でダウンロードして使います。Gradle を別に入れる必要はありません。

### VSCode でのコマンド実行(タスク)

`Ctrl+Shift+P` →「タスクの実行」で、次のものが選べます(`.vscode/tasks.json`)。

| タスク | 中身 |
|---|---|
| MOD: ビルド (jar を作る) | `./gradlew build` |
| MOD: クライアント起動 (runClient) | 開発用の Minecraft を起動 |
| MOD: サーバー起動 (runServer) | 開発用の専用サーバーを起動 |
| MOD: クライアント/サーバー起動 (デバッグ待ち 5005) | デバッガの接続を待って起動 |
| テスト: 全部 (Minecraft不要) | `tools/run-tests.sh`(Windows は `.bat`) |
| 単体起動: 管理Web+マイページ | `tools/dev-standalone.sh`。Minecraft なしでゲームの中身と画面を動かす |
| Gradle: 同期し直す | 依存関係を取り直す |

---

## 4. 動かす・デバッグする

### 4-1. Minecraft の中で動かす

```bash
./gradlew runClient       # 開発用の Minecraft(クライアント)。ワールドを作って遊ぶ
./gradlew runServer       # 開発用の専用サーバー
```

* 実行フォルダは `run/`(`runs/client` などになる版もあります)。ここにワールドや `config/keiba-common.toml` ができます。
* **専用サーバーは、初回は EULA に同意するまで止まります。** `run/eula.txt` を開いて `eula=true` に変えてから、もう一度起動します。
* 専用サーバーに開発クライアントで入るには、`server.properties` の `online-mode=false` にします(開発用アカウントは認証できないため)。
* ゲーム内で `/keiba starter` を実行すると馬がもらえます。管理Webのアドレスとトークンは、サーバーのログと `/keiba web token`(OP)で分かります。
* OP になる:サーバーコンソールで `op <名前>`。

### 4-2. ブレークポイントで止めて調べる(デバッグ)

1. タスク「**MOD: クライアント起動 (デバッグ待ち 5005)**」を実行します(`./gradlew runClient --debug-jvm` と同じ)。
   ゲームはデバッガが接続されるまで待ちます。
2. 実行とデバッグの画面で「**デバッグ: 実行中のゲームに接続 (5005)**」を選んで開始します。
3. ソースの行番号の左をクリックしてブレークポイントを置くと、そこで止まります。変数の値・呼び出しの順番が見られます。
4. 実行中のメソッドの **中身の書き換え** は、そのまま保存するとゲームに反映されます(ホットスワップ)。
   メソッドの追加・削除やクラスの追加は反映されないので、再起動します。

> **メモ(未検証)**: `--debug-jvm` は Gradle の標準機能で、ModDevGradle の `run*` タスクでも使える想定ですが、この環境では試せていません。
> 動かない場合は、`build.gradle` の `neoForge { runs { client { ... } } }` に
> `jvmArgument '-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005'` を足して、通常の `runClient` に「接続」してください。

> **注意(VSCode の `launch.json`)**: ModDevGradle は、Gradle を同期するたびに `.vscode/launch.json` を自動生成します(上書きされます)。
> そのため、このプロジェクトでは **自分用のデバッグ設定を `keiba.code-workspace` の中** に入れてあります。
> もし自動生成された設定で「mod が見つからない」と言われたら、`.vscode/settings.json` に
> `"java.gradle.buildServer.enabled": "off"` を足してプロジェクトを読み込み直すと直る、という報告があります
> ([ModDevGradle の Issue #339](https://github.com/neoforged/ModDevGradle/issues/339))。

### 4-3. Minecraft なしで動かす(いちばん速い開発ループ)

ゲームの中身・管理Web・マイページの作業は、Minecraft を起動せずにできます。

```bash
tools/dev-standalone.sh           # Windows: tools\dev-standalone.bat
# → 管理Web  http://localhost:8765/?token=demo
# → マイページ http://localhost:8765/my/
```

画面(`src/main/resources/web/` の HTML/JS/CSS)を直したら、止めて、もう一度実行すると反映されます。
COM馬だけでレースが進み、勝負服の編集・馬券・牧場などをブラウザで試せます。

### 4-4. テスト

```bash
tools/run-tests.sh                              # 全部(10分前後)。Windows: tools\run-tests.bat
tools/run-tests.sh core.LiveryTests web.LiveryWebTests   # 指定したものだけ
./gradlew coreTests webTests                    # Gradle 経由(一部のテストだけ)
```

* テストは JUnit ではなく、`main` で動くプログラムです。`passed N, failed 0` と出れば成功です。
* VSCode では、ワークスペースの「デバッグ: コア・Webのテストを1つ実行」で、クラス名(例 `com.keiba.core.LiveryTests`)を入れるとブレークポイント付きで動かせます。
* **Minecraft が必要な部分(`mc/`)には自動テストがありません。** 実際にゲームで確かめてください。

---

## 5. ビルドして配る

```bash
./gradlew build
# → build/libs/keiba-1.0.0.jar
```

| 置き場所 | 内容 |
|---|---|
| サーバーの `mods/` | jar を入れる。サーバーは **NeoForge 21.1.x(Minecraft 1.21.1)と Java 21** |
| 遊ぶ人の `mods/` | **同じ jar を入れる**(馬・NPC・画面がクライアント側にもあるため)。バージョンは揃える |
| 任意 | ApricityUI(入れなくてもバニラの画面で完全に動きます) |

* 版を上げるときは `gradle.properties` の `mod_version` を変えます。
* 管理Webの React 画面(`client/`)を作り直すとき: `cd client && npm install && npm run build`(esbuild を使います)。出力は `client/dist/` にできるので、中身を `src/main/resources/web/app/` へコピーすると、次の `gradlew build` で jar に入ります(`tools/package.sh` はこのコピーを自動でやります)。
* Docker で動かす場合は [DOCKER.md](DOCKER.md)。Minecraft なしの軽い版は `tools/package.sh` で梱包できます([README](../README.md))。

---

## 6. 最初のビルドでエラーが出たら

**Minecraft 側のコードが未コンパイル** なので、最初はエラーが出る前提で進めてください。

1. VSCode の「問題」パネル(`Ctrl+Shift+M`)に、エラーの一覧が出ます。**`src/main/java/com/keiba/mc/` のファイルのエラーだけ** を見ます。
   `core/` や `web/` のエラーが出たら、それは別の原因です(JDK が 21 か確認)。
2. よくある直し方:

   | エラー | 原因と直し方 |
   |---|---|
   | `cannot find symbol` / `package ... does not exist`(`net.minecraft...`, `net.neoforged...`) | クラス名や場所が違う。VSCode で `Ctrl+.` →「インポートを追加」で候補が出る。NeoForge の版違いで名前が変わった場合は、[NeoForge の公式ドキュメント](https://docs.neoforged.net/)で 1.21.1 の名前を探す |
   | `method ... cannot be applied to given types` | 引数が違う。IDE のヒント(引数の一覧)を見て合わせる |
   | `incompatible types` | 型が違う。多くは `ResourceLocation` や `Component` の作り方(1.21 で `ResourceLocation.fromNamespaceAndPath(...)` などに変わった) |
   | `Could not resolve ...` | **ダウンロードできていない。** ネットワーク・プロキシを確認。`Gradle: 同期し直す` を実行 |
   | `Unsupported class file major version` / `JAVA_HOME` | JDK が 21 ではない。`java -version`・`JAVA_HOME` を確認 |
   | `Plugin [id: 'net.neoforged.moddev'] was not found` | プラグインの取得に失敗。`settings.gradle` の `maven.neoforged.net` に接続できるか確認 |

3. 一度に全部は直さず、ファイルごとに直して `./gradlew build` を繰り返します。
4. ビルドが通ったら `runClient` で起動し、`/keiba starter` → `/keiba ui terminal` の順に確かめます。
   画面が出ない・馬が見えないなどは、ログ(`run/logs/latest.log`)の `[keiba]` と `ERROR` を探します。

**ModDevGradle のバージョンについて**: `build.gradle` は `net.neoforged.moddev` の `2.0.78` を指定しています。
[Gradle Plugin Portal](https://plugins.gradle.org/plugin/net.neoforged.moddev) の最新は `2.0.149`(2026-11-26 時点で確認)です。
ビルドが通らないときは、まず最新版に上げて試してください(`build.gradle` の `version '2.0.78'` を変える)。
VSCode の起動設定の自動生成は `2.0.5-beta` 以降の機能です。

**NeoForge のバージョンについて**: `gradle.properties` の `neo_version=21.1.172` は、Minecraft 1.21.1 用の 21.1.x です。
該当版が無いと言われたら、[NeoForge の配布ページ](https://projects.neoforged.net/neoforged/neoforge)で 21.1.x の存在する番号に変えてください。

---

## 7. その他のメモ

* **文字コードは UTF-8** です(`build.gradle` と `.vscode/settings.json` で指定済み)。Windows のメモ帳などで保存し直すと壊れるので、VSCode で編集してください。
* `org.gradle.daemon=false`(`gradle.properties`)にしてあります。ビルドが遅いときは `true` にすると 2 回目以降が速くなります。
* **データの場所**: 専用サーバーでは、馬のデータなどは `<ワールド>/keiba/`(JSON または MySQL)、バックアップは `keiba-backups/` です。
* **GitHub Actions**(`.github/workflows/build.yml`)は、push のたびに Minecraft 不要のテストと `gradlew build` を実行します。
* ゲームの設計の資料: [DESIGN.md](DESIGN.md)(全体設計)、[LEVEL_DESIGN.md](LEVEL_DESIGN.md)(バランス・数値の根拠)、[MC_ARCH.md](MC_ARCH.md)(Minecraft 側の約束事)、[STREAMER.md](STREAMER.md)(配信向け)、[DOCKER.md](DOCKER.md)。

### 参考にした公式の資料

* [ModDevGradle(NeoForge 公式ドキュメント)](https://docs.neoforged.net/toolchain/docs/plugins/mdg/)
* [ModDevGradle の更新履歴(VSCode 起動設定は 2.0.5-beta)](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.13-beta/moddev-gradle-2.0.13-beta-changelog.txt)
* [ModDevGradle Issue #339(VSCode の起動設定の既知の問題)](https://github.com/neoforged/ModDevGradle/issues/339)
* [NeoForge ドキュメント: はじめに](https://docs.neoforged.net/docs/gettingstarted/)

---

## 7b. 画像つきドキュメントの作り直し
`tools/docs/` に、スクリーンショットと説明ページの生成ツールがあります。`spec_admin.py` / `spec_my.py` / `spec_viewer.py` が各図の定義(開く画面・番号つきの説明・画面の高さ)、`capture.py` が Playwright で撮影、`build.py` が `src/main/resources/web/docs/` へHTMLと画像を出力します。画面を変えたら、デモサーバーを起動して該当の図だけ撮り直せます(`capture.py <種類> <アドレス> <画像フォルダ> <図のID,...>`。撮った説明文は `_kept_<種類>.json` に保存され、実行ごとに統合されます)。`DocsPagesTests` が、ページ・画像・入口の存在を確かめます。

## 7c. ライバルと記事の仕組み
`core/Rivals.java`(成立判定と関係異名の生成)、`core/Articles.java`(記事の保存と組み立て)、`core/ArticleTemplates.java`(テンプレート)。レース確定時の `Records.onSettled` が `rivalsAndPapers` を呼び、出走表の確定時に `Scheduler.preview` が出走前の記事を書きます(どちらも失敗してもレースは止めません)。文言を足すときは `ArticleTemplates` の配列に1行足すだけです(差し込みは先頭のコメントを参照)。`RivalPaperTests` が、テンプレート数(500以上)・未解決の差し込みが無いこと・関係異名の数(500以上)を確かめます。

### 7d. 特集記事・ランキング・ライバルボーナス
- `Tpl`(文型の展開: `[a|b]` `<言い回し>` `{差し込み}`)→ `DeskTemplates`(10種類 × 見出し・書き出し・本文A/B・結び)→ `Desk`(出来事と時刻で記事を作る)。`Sales.newsHook` / `Market.newsHook`(2つ目の合図。既存の `Sales.hook` はMC用のまま)を `TradeHub` が `Desk` に結ぶ。`Desk.tick` と `Boards.tick` は `TradeHub.tick` から。
- `Boards`: 日・週の集計(NS `boards`、`live`=集計中、`d<日番号>`・`w<週番号>`=確定)。`Records.onSettled` → `Boards.onRace`。画面は `/v/api/ranks?type=&period=&offset=&age=&sex=`。時刻が戻っても巻き戻さない(`di > day.idx`)。
- `Horse.breederUuid/breederName`(生産牧場)は `Breeding.deliverIfDue` と `CpuOwners` の誕生で設定。
- `RivalBonus`: 血統表 `ped[sosa]`(2=父,3=母,4〜7=祖父母,8〜15=曽祖父母)の世代は `31 - nlz(sosa)`。`Breeding.rivalHook`(静的。`GameData` が自分の `Rivals` に結ぶ。**サーバー1つにつき GameData は1つ**の前提)。レースは `Scheduler.closeEntriesPhase` で出走表(`Entrant.stats`)に焼き込む。
- `RivalTitles`: 短い形式の関係異名。`Rivals.makeTitle` が `rival.titleLongPct` で長い形式と使い分ける。

## 8. NeoForge の MOD ソースに組み込む(自分のプロジェクトへ入れる)

### 8-1. 配布した zip をそのままプロジェクトにする(いちばん簡単)
`keiba-mod-source.zip` を展開したフォルダが、そのまま完成したプロジェクトです。「3. はじめてプロジェクトを開く」へ進んでください。

### 8-2. 自分で用意した NeoForge の空プロジェクト(MDK)に、このMODのソースを入れる
自分で新しい MOD プロジェクトを作ってから入れる場合の手順です。
1. NeoForge 公式の MDK(Minecraft 1.21.1 用・ModDevGradle 版)を入手して展開します([はじめに](https://docs.neoforged.net/docs/gettingstarted/))。JDK 21 で `./gradlew build` が通ることを先に確かめます。
2. MDK のサンプル(`ExampleMod` や `Config` など `examplemod` のクラス・アセット)を **消します**。MOD ID が `keiba` と食い違うためです。
3. このMODから、次のものを **同じ場所へコピー** します。

   | コピーするもの | 行き先 |
   |---|---|
   | `src/main/java/com/keiba/` (core / web / mc の全部) | `src/main/java/com/keiba/` |
   | `src/main/resources/assets/keiba/` | 同じ場所(モデル・画像・言語・ブロック状態) |
   | `src/main/resources/data/` | 同じ場所 |
   | `src/main/resources/web/` | 同じ場所(管理Web・マイページの画面) |
   | `src/main/resources/META-INF/neoforge.mods.toml` | 同じ場所(MDK のものを置き換える) |
   | `src/test/java/` | (任意)自己テスト |
   | `tools/`, `.vscode/`, `keiba.code-workspace` | (任意)テストや VSCode 設定 |

4. `gradle.properties` に、このMODの値を入れます(`mod_id=keiba`、`mod_name`、`mod_version`、`mod_license`、`mod_authors`、`mod_description`、`minecraft_version=1.21.1`、`neo_version=21.1.x`)。`neoforge.mods.toml` の `${mod_id}` などは、ここの値で置き換わります。
5. `build.gradle` は、MDK のものに **次の点だけ合わせます**(丸ごと置き換えてもかまいません)。
   - `java.toolchain.languageVersion = JavaLanguageVersion.of(21)`
   - `neoForge { runs { client { client() } server { server(); programArgument '--nogui' } } mods { "${mod_id}" { sourceSet sourceSets.main } } }`
   - `processResources` で `neoforge.mods.toml` の `${...}` を展開する設定
   - 文字コード `options.encoding = 'UTF-8'`
6. `./gradlew build` → 「6. 最初のビルドでエラーが出たら」へ。

### 8-3. すでに作っている「自分のMOD」の中に、このMODの機能を入れたい場合
**別の jar(別のMOD)として並べるのがおすすめです。** 2つのMODを同じ `mods/` に入れるだけで動き、更新も楽です。
どうしても1つにまとめたい場合は、次を自分のMODの入口(`@Mod` のクラス)に移します。

1. `src/main/java/com/keiba/` を、自分のプロジェクトの同じ場所にコピーします(パッケージ名はそのまま。変えると `assets/keiba` の名前空間と食い違います)。
2. `KeibaMod` のコンストラクタの中身を、自分の入口から呼びます(`container.registerConfig(...)`、`ModBlocks/ModItems/ModEntityItems/ModCreativeTabs/ModEntities.register(modBus)`、`modBus.addListener(ModEntities::onAttributes)`、`modBus.addListener(Net::register)`、`NeoForge.EVENT_BUS.register(...)`)。サーバー開始・終了・tick・コマンド・ログアウトのイベントも `KeibaMod` のものを移します。
3. `assets/keiba/` と `data/` と `web/` を自分のリソースへコピーします。`neoforge.mods.toml` は自分のものに、依存(`neoforge` `[21.1,)`、`minecraft` `[1.21.1,1.22)`)を足します。
4. MOD ID `keiba` を自分のMOD IDに変えたいときは、`KeibaMod.MOD_ID`、`assets/keiba/` のフォルダ名、モデル・ブロック状態・言語ファイルの中の `keiba:` を **すべて** 置き換えます。見落としやすいので、特別な理由がなければ変えないでください。

> 8-2・8-3 の手順は、この環境ではビルドして確かめていません(NeoForge に接続できないため)。コピーする範囲と、`KeibaMod` が登録しているものを、実際のソースから書き出しています。
