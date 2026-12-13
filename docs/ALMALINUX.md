# AlmaLinux で公開するときの防御(DoS・DDoS・荒らし)

このMODの荒らし対策は **3つの層**で守ります。上の層ほどアプリに近く、下の層ほど手前(安く)で止めます。

| 層 | どこで | 何を止めるか | 設定する場所 |
|---|---|---|---|
| ① **アプリ**(MOD) | 管理画面「荒らし対策」タブ | Webへの大量アクセス・ログイン総当たり・チャット荒らし・連続破壊/放火/TNT | 管理画面(数字はすべて変更可) |
| ② **サーバー(AlmaLinux)** | nftables / fail2ban / nginx / sysctl | SYN洪水・接続の使い切り(Slowloris)・不審なパケット・BANしたIPの遮断 | `deploy/almalinux/`(この資料) |
| ③ **上流**(ホスティング・CDN) | サービス側 | 回線そのものを埋める大規模DDoS | 契約するサービス |

> **正直な限界**: ②までは「自分のサーバーに届いた攻撃」を止める仕組みです。**回線の太さを超える量のDDoS(volumetric)は、サーバーに届く前に回線がいっぱいになるので、サーバー側では防げません。** それは③(DDoS対策つきのホスティングやCDN)でしか止められません。
> また、`deploy/almalinux/` のファイルは **AlmaLinux の実機では試せていません**(作った環境は Ubuntu)。確認できたのは: nftablesのルールの文法(`nft -c`、v1.0.9)、シェルの文法(`bash -n`)、systemdユニットの文法、fail2banフィルタの正規表現、セットアップスクリプトの `--dry-run` の流れ、までです。**必ず `--dry-run` で内容を見てから、まずテスト用のサーバーで試してください。** AlmaLinux 9 を想定しています(8 は nftables が古く、一部の書き方が通らない可能性があります)。

## 1. まず ①アプリの設定(管理画面 → 荒らし対策)

標準のままで動きます。主なもの:

- **Web**: 1つのIPから10秒に閲覧150回・操作40回まで。超えると429(待ってね)。超えた時間幅が5回たまる、または上限の5倍を一気に超えると、そのIPを60分BAN。ログイン失敗12回(管理トークンは5回)でBAN。同時に処理する数は1IPあたり16まで。
- **チャット**: 連投(0.7秒未満)・短時間に6回超・同じ発言3回目・200文字超・同じ文字12連続以上・大文字だらけ・リンク・禁止ワードを止める。違反3回でミュート(5分→10分→20分…)、8回でキック。OPは対象外。
- **破壊・設置**: 10秒に破壊90個/設置120個を超えると、その操作を取り消して10分ロック。TNT 1分3個・溶岩1分4回・放火1分6回まで。初参加から30分はTNT・溶岩・放火を使えない。繰り返すとキック。OPは対象外。
- **BAN / 許可リスト**: IPまたは範囲(`203.0.113.0/24`)。**自宅や配信所のIPは「許可リスト」に入れてください**(入れないと、配信イベントで大勢が同じ回線から見たとき、まとめて制限される可能性があります)。
- **キック/BAN**: プレイヤー名で、ゲームのサーバーに依頼(1秒ほどで実行)。

アプリは、BANしたIPを `logs/keiba-guard.log` に1行書きます(例: `2026-12-03T11:58:00+09:00 KEIBA-GUARD BAN ip=203.0.113.5 min=60 reason=flood`)。②の fail2ban がこれを読んで、**ファイアウォールでも止めます**(アプリに届く前に捨てられるので、さらに安くなります)。

## 2. ②サーバーを守る(AlmaLinux)

### 2-1. 用意するもの
- AlmaLinux 9 のサーバー(root か sudo が使える)。SSHは **公開鍵でログインできる状態** にしておく。
- 公開したい場合: ドメイン(DNSのAレコードがこのサーバーを指している)。公開しないなら不要。
- 自分のグローバルIP(`curl ifconfig.me` で分かります)。

### 2-2. 実行
```bash
cd deploy/almalinux
# ① まず「何をするか」だけ見る(何も変更されません)
sudo bash setup-almalinux.sh --dry-run
# ② 実行(ドメインなし = 管理Webは外に出さず、SSHトンネルで使う)
sudo ADMIN_IPS="自分のIP" bash setup-almalinux.sh
# ③ ドメインありで HTTPS 公開する場合
sudo DOMAIN=keiba.example.com EMAIL=you@example.com ADMIN_IPS="自分のIP" bash setup-almalinux.sh
# ④ 確認
sudo bash check-almalinux.sh
```
SSHのポートを変えているときは `SSH_PORT=2222`、Minecraftのフォルダが違うときは `MC_DIR=/srv/minecraft` を付けます(**SSHのポートを間違えると閉め出されます**。実行前に別の端末でSSHをもう1本つないでおくと安全です)。変更前のファイルは `/root/keiba-backup-日時/` に退避されます。

### 2-3. 入るもの
| ファイル | 役割 |
|---|---|
| `sysctl/99-keiba-hardening.conf` | SYN cookie・偽装IPの破棄(rp_filter)・リダイレクト無効・conntrackの余裕など |
| `nftables/keiba-guard.nft` | アプリの**手前**で捨てる: 不正なTCPフラグ、ICMP洪水、**1IPからの新規接続の頻度**(Minecraft: 1秒4回、Web: 1秒30回)、**同時接続数**(Minecraft: 6、Web: 100)、SYN洪水(全体で毎秒2000超)。超えたIPは5分間捨てる。`raw` 優先度なので **Docker/Podman で公開したポートにも効く**(Dockerは firewalld を素通りするため、普通のfirewalldルールでは効きません) |
| `fail2ban/` | sshd の総当たり(4回で1日BAN)、**アプリがBANしたIPをMinecraftとWebの両方で遮断**(繰り返すほど長く)、nginxの回数制限違反 |
| `nginx/keiba.conf` | HTTPS・Slowloris対策のタイムアウト・IPごとの回数制限・ログインは1分30回・管理画面は管理者のIPだけ |
| `systemd/keiba-minecraft.service` | 専用ユーザー`minecraft`で、権限を絞って(`ProtectSystem=strict` など)動かす |
| `systemd/keiba-nft.service` | 再起動してもnftablesのルールが入る |

### 2-4. MODの設定(`config/keiba-common.toml`)
nginx経由で公開するとき:
```toml
[web]
  bindAddress = "127.0.0.1"   # 外からは nginx だけが届く(8765番を直接開けない)
  trustProxy  = true           # nginx が付ける X-Forwarded-For からIPを取る
```
**`trustProxy = true` は nginx(など)の後ろにいるときだけ。** 直接公開のまま true にすると、誰でもヘッダーでIPを偽れて、IP制限が効かなくなります。nginxの設定は、偽のヘッダーを本物のIPで上書きするようにしてあります。

公開しないとき(いちばん安全): `bindAddress = "127.0.0.1"` のままで、自分のPCから
`ssh -L 8765:127.0.0.1:8765 user@サーバー` とつなぎ、`http://127.0.0.1:8765/` を開きます。

### 2-5. Docker で動かしている場合
- `docker-compose.yml` の `ports` は **`"127.0.0.1:8765:8765"`**(外に出さない)にし、外へ出すのは nginx に任せる。Minecraft の `25565:25565` だけ公開。
- Docker は firewalld を無視してポートを開けます。`nftables/keiba-guard.nft` は `raw` で見るので効きますが、`firewall-cmd` でポートを閉じたつもりでも開いている場合があります。`ss -ltnp` で確認してください。
- guard.log はコンテナの中なので、fail2ban が読めるよう、`./data/minecraft/logs/keiba-guard.log`(ホスト側のパス)を `KEIBA_GUARD_LOG=` で指定します。
- Podman(AlmaLinux の標準)の rootless では、ポートが 1024 未満だと使えません。`sysctl net.ipv4.ip_unprivileged_port_start=80` か、nginx をホストで動かします。

### 2-6. Minecraft 側の設定(`server.properties`)
- `online-mode=true`(正規アカウントだけ)。
- `white-list=true`(配信イベント以外のとき)。
- `rate-limit=10`(1秒に10パケット超でキック。バニラの機能)。
- `network-compression-threshold=256`、`max-players` は実際の人数+余裕に。
- 巻き戻しが要るなら **CoreProtect系のMOD**(NeoForge 1.21.1 に対応したもの)を併用してください。このMODの破壊対策は「止める」だけで、壊された後の復元はできません。

### 2-7. 動作確認
- `sudo bash check-almalinux.sh` … 防御が入っているかをOK/NGで表示します。
- `sudo nft list table inet keiba_guard` … 捨てたパケット数(counter)が見られます。
- `sudo fail2ban-client status keiba-guard` … いまBANされているIP。
- 攻撃のテスト(**自分のサーバーにだけ**。他人のサーバーには絶対に行わないでください): 別のマシンから `ab -n 2000 -c 50 https://ドメイン/v/api/info` のように大量に送り、429 → BAN になることを管理画面の「荒らし対策」で確認します。

## 3. ③上流で防ぐ(回線を埋めるDDoS対策)

サーバーを借りるサービスと、前に置くサービスで決まります。**ここは契約の話で、このMODでは用意できません。**

- **Web(管理画面・マイページ・視聴者ページ)**: Cloudflare(無料プランでもHTTPのDDoSは吸収されます)を前に置く。置いたら nginx の `real_ip`(CF-Connecting-IP から本物のIPを取る設定)が必要です。`nginx/keiba.conf` は、置かない場合の設定です。置くなら、サーバーのファイアウォールで **80/443 を Cloudflare のIPだけに許可**してください(でないと、Cloudflareを避けて直接攻撃されます)。
- **Minecraft(25565番のTCP)**: CloudflareのHTTP用プランでは通りません(Spectrumは有料のEnterprise)。Minecraft向けのDDoS対策プロキシ(TCPShield など)や、DDoS対策つきのゲームサーバー向けホスティング(OVHcloud のゲーム向け防御、Path.net系など)を検討してください。**サーバーの本当のIPを公開しない**(プロキシ経由にして、サーバーはプロキシのIPからだけ受ける)のがいちばん効きます。
- 攻撃を受けたら: ホスティング会社のサポートに連絡する(トラフィックの遮断・ヌルルートを頼める場合があります)。

## 4. よくある質問

- **配信イベントで、会場の人が一斉に見ると制限される?** 同じ回線のIPからは、10秒に150回を超えると制限されます。会場や配信所のIPは「許可リスト」に入れるか、`guard.getPerWindow` を上げてください。
- **間違って自分をBANしたら?** ゲームのサーバーのコンソールや、管理画面(別のIPから)で解除します。fail2banでBANされたときは `sudo fail2ban-client set keiba-guard unbanip IP`。自分のIPは `ADMIN_IPS` に入れておけば、最初からBAN対象外です。
- **管理トークンを間違えるとBANされる?** 1つのIPから5回間違えると30分BANされます(古いクッキーが残っているだけでは数えません)。
- **IPv6は?** nftablesもアプリも対応しています。ただしアプリの範囲BAN(CIDR)はIPv4だけです。
