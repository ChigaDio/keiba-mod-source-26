#!/usr/bin/env bash
# 競馬MOD サーバーの防御セットアップ(AlmaLinux 9 を想定。8 でも多くは動きますが、未確認です)。
#
#   使い方:  sudo bash setup-almalinux.sh --dry-run      ← まず「何をするか」だけ表示(何も変えません)
#            sudo DOMAIN=keiba.example.com ADMIN_IPS="203.0.113.5" bash setup-almalinux.sh
#
#   環境変数(すべて省略できます):
#     SSH_PORT=22          いまのSSHのポート(閉め出されないよう、必ず合わせる)
#     MC_PORT=25565        Minecraft のポート
#     MC_DIR=/opt/minecraft  サーバーのフォルダ(run.sh があるところ)
#     DOMAIN=              公開するドメイン。空ならnginx/HTTPSは設定しない(管理Webは外に出さず、SSHトンネルで使う)
#     ADMIN_IPS=           自分・管理者のIP(空白区切り)。制限・BANの対象外になり、管理画面にも入れる
#     EMAIL=               certbot(証明書)の連絡先。DOMAIN を指定するときは必須
#     INSTALL_JAVA=0       1にすると java-21-openjdk-headless も入れる
#   できること: パッケージ導入 / sysctl / firewalld / nftables(アプリの手前でDoSを捨てる) / fail2ban / nginx+HTTPS / systemd
#   しないこと: sshd_config の書き換え(閉め出しの危険があるため。最後に勧める設定だけ表示します)
set -euo pipefail

DRY=0; [ "${1:-}" = "--dry-run" ] && DRY=1
SSH_PORT="${SSH_PORT:-22}"; MC_PORT="${MC_PORT:-25565}"; MC_DIR="${MC_DIR:-/opt/minecraft}"
DOMAIN="${DOMAIN:-}"; ADMIN_IPS="${ADMIN_IPS:-}"; EMAIL="${EMAIL:-}"; INSTALL_JAVA="${INSTALL_JAVA:-0}"
WEB_PORT="${WEB_PORT:-8765}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
STAMP="$(date +%Y%m%d-%H%M%S)"; BK="/root/keiba-backup-$STAMP"
GUARD_LOG="${KEIBA_GUARD_LOG:-$MC_DIR/logs/keiba-guard.log}"

say()  { printf '\n\033[1m== %s\033[0m\n' "$*"; }
run()  { if [ "$DRY" = 1 ]; then printf '  [dry-run] %s\n' "$*"; else eval "$@"; fi; }
put()  { # put <元> <先> : 先に同じ名前があれば BK に退避してから置く
  local src="$1" dst="$2"
  if [ "$DRY" = 1 ]; then printf '  [dry-run] install %s -> %s\n' "$src" "$dst"; return; fi
  mkdir -p "$(dirname "$dst")"
  if [ -e "$dst" ]; then mkdir -p "$BK$(dirname "$dst")"; cp -a "$dst" "$BK$dst"; fi
  cp "$src" "$dst"
}
fill() { # fill <ファイル> : @@...@@ を環境変数の値に置き換える
  [ "$DRY" = 1 ] && return
  sed -i -e "s|@@SSH_PORT@@|$SSH_PORT|g" -e "s|@@MC_PORT@@|$MC_PORT|g" -e "s|@@MC_DIR@@|$MC_DIR|g" \
         -e "s|@@DOMAIN@@|$DOMAIN|g" -e "s|@@KEIBA_GUARD_LOG@@|$GUARD_LOG|g" -e "s|@@ADMIN_IPS@@|$ADMIN_IPS|g" "$1"
}

[ "$(id -u)" = 0 ] || { echo "root で実行してください(sudo bash $0)"; exit 1; }
. "${OS_RELEASE:-/etc/os-release}"   # OS_RELEASE は動作確認用
case "${ID:-}:${ID_LIKE:-}" in
  almalinux:*|rocky:*|rhel:*|*:*rhel*|*:*fedora*) ;;
  *) echo "このスクリプトは AlmaLinux(RHEL系)用です(いまの環境: ${PRETTY_NAME:-不明})"; exit 1 ;;
esac
[ -n "$DOMAIN" ] && [ -z "$EMAIL" ] && { echo "DOMAIN を指定するときは EMAIL=... も指定してください(証明書の連絡先)"; exit 1; }
echo "AlmaLinux: ${PRETTY_NAME}  SSH=$SSH_PORT  Minecraft=$MC_PORT  フォルダ=$MC_DIR  ドメイン=${DOMAIN:-(なし)}  管理者IP=${ADMIN_IPS:-(なし)}  ${DRY:+dry-run}"
[ "$DRY" = 0 ] && echo "変更前のファイルは $BK に退避します"

# ---------------------------------------------------------------- 1. パッケージ
say "1/8 パッケージを入れる"
run "dnf -y install epel-release"
PK="firewalld nftables fail2ban chrony policycoreutils-python-utils"
[ -n "$DOMAIN" ] && PK="$PK nginx certbot python3-certbot-nginx"
[ "$INSTALL_JAVA" = 1 ] && PK="$PK java-21-openjdk-headless"
run "dnf -y install $PK"
run "systemctl enable --now chronyd"

# ---------------------------------------------------------------- 2. 専用ユーザー
say "2/8 Minecraft 用の専用ユーザー(root で動かさない)"
if ! id minecraft >/dev/null 2>&1; then run "useradd --system --home-dir '$MC_DIR' --shell /sbin/nologin minecraft"; fi
run "mkdir -p '$MC_DIR/logs' && chown -R minecraft:minecraft '$MC_DIR'"

# ---------------------------------------------------------------- 3. sysctl
say "3/8 カーネルの設定(SYN cookie・偽装IP対策など)"
put "$HERE/sysctl/99-keiba-hardening.conf" /etc/sysctl.d/99-keiba-hardening.conf
run "modprobe nf_conntrack || true"
run "sysctl --system >/dev/null"

# ---------------------------------------------------------------- 4. firewalld
say "4/8 firewalld: 必要なポートだけ開ける"
run "systemctl enable --now firewalld"
run "firewall-cmd --permanent --add-port=${SSH_PORT}/tcp"
run "firewall-cmd --permanent --add-port=${MC_PORT}/tcp"
if [ -n "$DOMAIN" ]; then run "firewall-cmd --permanent --add-service=http --add-service=https"; fi
run "firewall-cmd --permanent --remove-service=cockpit || true"
run "firewall-cmd --permanent --remove-service=dhcpv6-client || true"
run "firewall-cmd --reload"
echo "  ※ 管理Web(${WEB_PORT}番)は開けません。127.0.0.1 だけで待ち受け、nginx か SSHトンネルで使います。"

# ---------------------------------------------------------------- 5. nftables(アプリの手前でDoSを捨てる)
say "5/8 nftables: 洪水・同時接続・おかしなパケットをアプリの手前で捨てる"
T4="127.0.0.0/8"; T6="::1"
for ip in $ADMIN_IPS; do case "$ip" in *:*) T6="$T6, $ip" ;; *) T4="$T4, $ip" ;; esac; done
put "$HERE/nftables/keiba-guard.nft" /etc/nftables/keiba-guard.nft
if [ "$DRY" = 0 ]; then
  sed -i -e "s/25565/$MC_PORT/g" -e "s|elements = { 127.0.0.0/8 }|elements = { $T4 }|" -e "s|elements = { ::1 }|elements = { $T6 }|" -e "s/dport { 22, 80, 443, $MC_PORT }/dport { $SSH_PORT, 80, 443, $MC_PORT }/" /etc/nftables/keiba-guard.nft
  nft -c -f /etc/nftables/keiba-guard.nft || { echo "nftables の文法チェックに失敗しました。中止します"; exit 1; }
fi
put "$HERE/systemd/keiba-nft.service" /etc/systemd/system/keiba-nft.service
run "systemctl daemon-reload && systemctl enable --now keiba-nft.service"

# ---------------------------------------------------------------- 6. fail2ban
say "6/8 fail2ban: SSHの総当たりと、アプリがBANしたIPをファイアウォールでも止める"
put "$HERE/fail2ban/filter.d/keiba-guard.conf" /etc/fail2ban/filter.d/keiba-guard.conf
put "$HERE/fail2ban/jail.d/keiba.local" /etc/fail2ban/jail.d/keiba.local
fill /etc/fail2ban/jail.d/keiba.local
[ -z "$ADMIN_IPS" ] && [ "$DRY" = 0 ] && sed -i 's/ignoreip  = 127.0.0.1\/8 ::1 /ignoreip  = 127.0.0.1\/8 ::1/' /etc/fail2ban/jail.d/keiba.local
# ログがまだ無いと fail2ban が起動に失敗するので、空のファイルを作っておく
run "touch '$GUARD_LOG' && chown minecraft:minecraft '$GUARD_LOG'"
run "systemctl enable --now fail2ban && systemctl restart fail2ban"

# ---------------------------------------------------------------- 7. nginx + HTTPS
if [ -n "$DOMAIN" ]; then
  say "7/8 nginx + HTTPS(Let's Encrypt)"
  run "setsebool -P httpd_can_network_connect 1"
  run "mkdir -p /var/www/html"
  if [ ! -e "/etc/letsencrypt/live/$DOMAIN/fullchain.pem" ]; then
    # 証明書を取るあいだだけの、HTTPだけの設定
    if [ "$DRY" = 0 ]; then
      printf 'server { listen 80; listen [::]:80; server_name %s; location /.well-known/acme-challenge/ { root /var/www/html; } location / { return 200 "ok"; } }\n' "$DOMAIN" > /etc/nginx/conf.d/keiba.conf
      systemctl enable --now nginx && systemctl reload nginx
    else echo "  [dry-run] 証明書を取るためのHTTP設定を一時的に置く"; fi
    run "certbot certonly --webroot -w /var/www/html -d '$DOMAIN' --non-interactive --agree-tos -m '$EMAIL'"
  fi
  put "$HERE/nginx/keiba.conf" /etc/nginx/conf.d/keiba.conf
  if [ "$DRY" = 0 ]; then
    GEO=""; for ip in $ADMIN_IPS; do GEO="$GEO    $ip 1;"$'\n'; done
    python3 - "$GEO" <<'PY'
import sys
p="/etc/nginx/conf.d/keiba.conf"; s=open(p).read().replace("@@ADMIN_GEO@@", sys.argv[1].rstrip("\n")); open(p,"w").write(s)
PY
    fill /etc/nginx/conf.d/keiba.conf
    sed -i "s/8765/$WEB_PORT/g" /etc/nginx/conf.d/keiba.conf
    nginx -t
  fi
  run "systemctl enable --now nginx && systemctl reload nginx"
  run "systemctl enable --now certbot-renew.timer || systemctl enable --now certbot.timer || true"
  echo "  ※ MODの設定(config/keiba-common.toml)で bindAddress=\"127.0.0.1\"、trustProxy=true にしてください"
  echo "     (trustProxy=true は、nginx経由のときだけ。直接公開のまま true にすると、IPを偽れるようになります)"
else
  say "7/8 nginx: DOMAIN が空なのでスキップ(管理Webは SSHトンネルで: ssh -L ${WEB_PORT}:127.0.0.1:${WEB_PORT} user@サーバー)"
fi

# ---------------------------------------------------------------- 8. systemd(Minecraft)
say "8/8 Minecraft を専用ユーザー・弱い権限で動かす systemd ユニット"
if [ -x "$MC_DIR/run.sh" ]; then
  put "$HERE/systemd/keiba-minecraft.service" /etc/systemd/system/keiba-minecraft.service
  fill /etc/systemd/system/keiba-minecraft.service
  run "systemctl daemon-reload"
  echo "  ユニットを入れました。起動: systemctl enable --now keiba-minecraft"
else
  echo "  $MC_DIR/run.sh が無いのでスキップ(NeoForgeのインストール後に、もう一度このスクリプトを実行してください)"
fi

say "終わりました。確認: sudo bash $HERE/check-almalinux.sh"
cat <<MSG

【最後に、手動でやってほしいこと】
  1. 別の端末で SSH をもう一本つないで、ログインできることを確認してから、いまの接続を閉じる(閉め出し防止)
  2. /etc/ssh/sshd_config を見直す(このスクリプトは書き換えません):
       PermitRootLogin no / PasswordAuthentication no(先に公開鍵でログインできることを確認) / MaxAuthTries 3
     変えたら: sshd -t && systemctl reload sshd
  3. Minecraft の server.properties: online-mode=true / white-list=true(配信イベント以外) / rate-limit=10(1秒に10パケットを超えたらキック)
  4. 回線を埋め尽くす大規模DDoSは、サーバー側では防げません。docs/ALMALINUX.md の「上流で防ぐ」を読んでください
MSG
