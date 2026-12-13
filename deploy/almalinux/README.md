# 競馬MOD サーバー(AlmaLinux + Docker)

`keiba-server.sh` ひとつで、Docker の導入・NeoForge サーバーの用意・起動・再起動・停止・監視(落ちたら自動で再起動)までできます。

> **未検証の点**: このスクリプトは、Docker を本物の AlmaLinux に入れる手順までは試せていません(動作確認は、`docker` を模したスタブでの起動/停止/監視の流れと、`bash -n` による構文の確認のみ)。`itzg/minecraft-server` の `java25` タグと、`NEOFORGE_VERSION=26.4.0.16-beta` が通るかどうかも、実機で確かめてください。うまくいかないときは `keiba-server logs` を見せてください。

## はじめに

```bash
# 1) サーバーに、このフォルダと競馬MODのjarを置く(例)
scp -r deploy/almalinux  root@サーバー:/root/keiba
scp keiba-mod-26.4.jar   root@サーバー:/root/

# 2) 入れる(Docker・ファイアウォール・監視・起動まで)
ssh root@サーバー
cd /root/keiba && chmod +x keiba-server.sh
./keiba-server.sh install --no-start      # まず設定ファイルだけ作る(/opt/keiba/server.env)
vi /opt/keiba/server.env                  # バージョン・メモリ・OPS(管理人の名前)を決める
keiba-server update-mod /root/keiba-mod-26.4.jar   # MODを入れて、起動する(動いていれば再起動)
```

`./keiba-server.sh install` だけでも、そのまま全部を実行します(オプション: `--no-start` / `--no-watchdog` / `--skip-docker`)。

## よく使うコマンド

| コマンド | 内容 |
| --- | --- |
| `keiba-server start` | 起動(初回は NeoForge の準備で数分かかります。`logs` で「Done」を待つ) |
| `keiba-server stop` | 止める(セーブを待ってから止まる。**監視も自動で再起動しません**) |
| `keiba-server restart` | 再起動 |
| `keiba-server status` | 状態・ヘルス・メモリ・接続中のプレイヤー・監視のログ |
| `keiba-server logs` | ログを流す(`Ctrl+C` で抜ける) |
| `keiba-server console` | サーバーのコンソール(`op 名前` / `list` / `keiba web token` など) |
| `keiba-server web` | 管理Webのアドレスとトークン(SSHのポート転送のやりかたも表示) |
| `keiba-server recreate` | `server.env` を変えたあとに、コンテナを作り直す(ワールドは消えません) |
| `keiba-server update-mod <jar>` | MODのjarを入れ替えて再起動 |
| `keiba-server backup` | ワールドとMODのデータを `tar.gz` に保存(古いものは自動で消える) |
| `keiba-server watchdog-install` / `watchdog-remove` / `watchdog-status` | 監視の導入・解除・状態 |

## バージョンの指定

`/opt/keiba/server.env` の次の3つです。変えたら `keiba-server recreate`。

```
MC_VERSION="26.4"
NEOFORGE_VERSION="26.4.0.16-beta"
JAVA_TAG="java25"      # Minecraft 26.x は java25 / 1.21.1 は java21
```

別のバージョンへ上げるときは、先に `keiba-server backup` をしてください(ワールドは新しいバージョンで開くと、戻せなくなることがあります)。

## 監視(自動で再起動)

`install` で systemd のタイマーが入り、`WATCHDOG_INTERVAL_SEC`(標準60秒)ごとに見まわります。

- コンテナが落ちていたら、起動します(終了コードをログに残し、`WEBHOOK_URL` があれば通知)。
- マイクラが「応答なし(Docker のヘルスチェックが unhealthy)」を `WATCHDOG_FAILS` 回(標準3回)続けたら、再起動します。
- `WATCHDOG_WINDOW_MIN`(標準30分)に `WATCHDOG_MAX_RESTARTS`(標準5回)を超えて再起動していたら、無限ループを防ぐため自動の再起動をやめて通知します。ログを見て原因を直してください。
- **`keiba-server stop` で止めたときは、監視は再起動しません**(`keiba-server start` で解除)。`docker stop` で直接止めると、監視が再起動します。
- ホストが再起動したときは、Docker の `--restart unless-stopped` で自動で上がります(`stop` で止めていた場合を除く)。

監視のログ: `/opt/keiba/state/watchdog.log`(`keiba-server watchdog-status` でも見られます)。

## 営業時間(19時〜2時など)との関係

営業時間の外にサーバーの処理を止めるのは、**競馬MOD が自分で行います**(管理Webの「営業時間」タブ)。Minecraft のプロセスは動き続け、OP と「営業時間外も入れる人」だけが入れます。ですから、この監視は営業時間とは関係なく、プロセスが落ちたときだけ働きます。管理人は `OPS="Alice,Bob"` に入れておくか、起動後に `keiba-server console` で `op 名前` を実行してください。

## 管理Webへの入りかた

管理Webは、安全のため標準ではサーバーの外へ公開しません(`WEB_PUBLISH="127.0.0.1"`)。自分のPCから、SSHのポート転送で見ます。

```bash
ssh -L 8765:127.0.0.1:8765 root@サーバー
# → ブラウザで http://127.0.0.1:8765/?token=...  (トークンは keiba-server web で見られます)
```

外へ公開するなら `WEB_PUBLISH="0.0.0.0"` と、リバースプロキシ(HTTPS)を。管理Webは HTTPS ではなく、トークンだけで守られています。

## ファイルの場所

| 場所 | 内容 |
| --- | --- |
| `/opt/keiba/server.env` | 設定(バージョン・メモリ・OPS・監視・通知) |
| `/opt/keiba/data/` | ワールド・mods・config(コンテナの `/data`) |
| `/opt/keiba/data/config/keiba-common.toml` | 競馬MODの設定(管理Webのポート・トークンなど) |
| `/opt/keiba/backups/` | `keiba-server backup` の保存先 |
| `/opt/keiba/state/` | 監視の状態・ログ・RCONのパスワード |
| `/usr/local/bin/keiba-server` | このスクリプトへのリンク |
