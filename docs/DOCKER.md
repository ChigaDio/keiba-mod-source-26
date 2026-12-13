# Docker で動かす・バックアップ(世代ローテーション)

> **正直な注意**: この資料の Docker 関連ファイルは、作成した環境に Docker が無かったため **`docker build` / `docker compose up` を一度も実行していません**。
> 確認できたのは次の2点だけです。(1) 起動スクリプト(`docker/entrypoint-standalone.sh`)を Docker なしでそのまま動かし、「自動バックアップ → 管理Webから『復元して再起動』→ プロセスが立ち上げ直る → データが戻る → 復元前の状態が自動保存される → 停止シグナルで正常終了」まで確認。(2) 各スクリプトの構文チェック。
> `Dockerfile.minecraft`(NeoForgeのインストール、MODのビルド)と `entrypoint-minecraft.sh` は **未検証**です。最初に動かすときは、ログを見ながら試してください。

## つくったもの

| ファイル | 役割 |
|---|---|
| `docker-compose.yml` | `minecraft`(Minecraft+NeoForge+このMOD)と `standalone`(Minecraftなし)の2つ。標準では管理Webは自分のPC(127.0.0.1)からだけ開けます |
| `docker/Dockerfile.minecraft` | イメージの中でMODをビルドし、NeoForge 21.1.172(1.21.1)のサーバーを用意 |
| `docker/Dockerfile.standalone` | コア+管理Webだけの軽い版 |
| `docker/entrypoint-*.sh` | 起動スクリプト。**復元の予約があれば、起動の前に展開してから立ち上げ**、「復元して再起動」で止まったときは自動で立ち上げ直します |

## 使い方

```bash
# Minecraft + MOD (EULA=TRUE は Minecraft の利用規約に同意する意味です)
EULA=TRUE KEIBA_TOKEN=好きな合言葉 MEMORY=4G docker compose up -d --build minecraft
docker compose logs -f minecraft          # 初回はトークンがここに出ます(KEIBA_TOKEN を指定すればその値)
# → 管理Web http://127.0.0.1:8765/?token=...   マイページ http://127.0.0.1:8765/my/

# Minecraft なし(COM馬だけでレースが回る)
docker compose up -d --build standalone
```

- ワールドとゲームのデータは `./data/minecraft`(または `./data/standalone`)、バックアップは `./backups` に残ります。コンテナを作り直しても消えません。
- バックアップは別のディスクに置くと安心です(`docker-compose.yml` の `./backups` を変えます)。
- `docker compose stop` はワールドを保存してから止まります(`stop_grace_period: 90s`)。
- 管理Webを外に出す場合は `README.md` の「IPを隠すには(重要)」を読んでください。`ports` の `127.0.0.1:` を外すと、トークンだけで誰でも触れる状態になり、通信もHTTPのままです。

## バックアップ(ログローテーション方式)

決めた間隔ごとに、**ゲームのデータ(`keiba-data`)と、あれば Minecraft のワールド**を1つのzipにまとめて保存し、古いものから消します。

管理Webの「**バックアップ**」タブで、次のことができます。

- **設定**: 自動バックアップの on/off、間隔(分・標準60)、残す日数(標準7)、残す最大件数(標準500)、ワールドを含めるか(標準 含める)。「取引の設定」の「バックアップ」グループと同じ値です。
- **いますぐ保存**(強制保存)。自動を止めていても使えます。
- **一覧**(日時・自動/手動/復元の直前・サイズ・ワールドの有無)、**削除**。
- **復元を予約**: 動いているデータは差し替えられないので、**次の起動のとき**に展開して戻します。Docker や `run-standalone` のスクリプトは、予約があれば起動の前に展開します。
- **復元して再起動**: 予約を書いてからサーバーを止めます。Docker(`restart: unless-stopped`)や起動スクリプトのループなら、そのまま復元して立ち上がります。**自動で立ち上げ直さない環境では、止まったまま**になります(手動で起動すれば復元されます)。
- 復元の直前の状態は、自動で「復元の直前」として保存されます。戻しすぎたら、それを選んでもう一度復元すれば元に戻せます。

仕組みと安全のための作り:

- zipは一時ファイルに書いてから名前を付けるので、途中で止まっても壊れたzipは残りません。書き込み中の `*.tmp` と `session.lock` は入れません。バックアップのフォルダ自身は取り込みません。
- Minecraft のワールドは、zipを作る直前に全部ディスクへ書き出し、作っている間だけワールドの保存を止めます(`/save-off` 相当)。終われば元に戻します。**この部分は実機で動かしていません**(下の「未確認」)。
- 復元の前に、zipを最後まで読んで壊れていないか・不正なパス(`../`)が無いかを確かめ、問題があればデータには一切触れずに止まります(テスト済み)。
- 起動直後は、いちばん新しいバックアップからの経過時間で次の保存を決めます。バックアップが1つも無ければ、すぐ1つ作ります。
- 保存は別スレッドで行うので、ゲームのtickは止まりません(ワールドが大きいと、保存中にディスクとCPUを使います)。
- MySQL(JDBC)保存を選んでいる場合、バックアップに入るのは**ワールドだけ**です。ゲームのデータはDB側でバックアップしてください。

### 手動で復元するとき(Dockerを使わない Minecraft サーバー)

管理Webで「復元を予約」→ サーバーを止める → 起動。MOD は読み込み時(ワールドを開く前)に予約を見つけて展開します(この処理も実機未確認)。コマンドで先に展開したいときは:

```bash
java -cp mods/keiba-1.0.0.jar com.keiba.core.BackupCli apply keiba-backups
```

## 未確認のこと(まとめ)

- `docker build` / `docker compose up` そのもの、NeoForge のインストーラの呼び出し(`--installServer`)、`unix_args.txt` を使った起動、設定ファイル(`config/keiba-common.toml`)の初回生成。
- Minecraft 側のワールド保存フック(`saveEverything` と `noSave` の切り替え)、ワールドが大きいときの所要時間、MOD読み込み時の復元の展開。構文は確認済みですが、一度もコンパイル・実行していません。

## 荒らし対策・ログ(追加)

- アプリがBANしたIPは `logs/keiba-guard.log` に `KEIBA-GUARD BAN ip=...` の形で残ります。ホスト側では `./data/minecraft/logs/keiba-guard.log`(Minecraft版)・`./data/standalone/logs/keiba-guard.log`(Minecraftなし版)なので、ホストのfail2banでこれを読めばファイアウォールでも止められます(AlmaLinuxでの手順は `docs/ALMALINUX.md`)。
- `ports` は `127.0.0.1:` に絞ったままにし、外へ出すときは nginx などのHTTPSの向こうに置いてください。大規模なDDoSは手前側(Cloudflare等)の防御が必要です。
