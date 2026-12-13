#!/usr/bin/env bash
# 防御が入っているかを確認する(何も変更しません)。  sudo bash check-almalinux.sh
MC_PORT="${MC_PORT:-25565}"; WEB_PORT="${WEB_PORT:-8765}"; SSH_PORT="${SSH_PORT:-22}"
ok=0; ng=0
chk() { # chk "説明" コマンド...
  local d="$1"; shift
  if "$@" >/dev/null 2>&1; then printf '  [OK] %s\n' "$d"; ok=$((ok+1)); else printf '  [NG] %s\n' "$d"; ng=$((ng+1)); fi
}
sysv() { [ "$(sysctl -n "$1" 2>/dev/null)" = "$2" ]; }
echo "== 競馬MOD サーバー防御チェック =="
chk "firewalld が動いている" systemctl is-active --quiet firewalld
chk "nftables の keiba_guard テーブルがある" nft list table inet keiba_guard
chk "keiba-nft.service が有効(再起動後も入る)" systemctl is-enabled --quiet keiba-nft.service
chk "fail2ban が動いている" systemctl is-active --quiet fail2ban
chk "fail2ban: sshd の監視" bash -c "fail2ban-client status sshd"
chk "fail2ban: keiba-guard の監視" bash -c "fail2ban-client status keiba-guard"
chk "SYN cookie が有効" sysv net.ipv4.tcp_syncookies 1
chk "rp_filter(偽装IP対策)が有効" sysv net.ipv4.conf.all.rp_filter 1
chk "conntrack の上限が 262144 以上" bash -c '[ "$(sysctl -n net.netfilter.nf_conntrack_max)" -ge 262144 ]'
chk "管理Web(${WEB_PORT})が外に開いていない(0.0.0.0 で待ち受けていない)" bash -c "! ss -ltn '( sport = :${WEB_PORT} )' | grep -qE '(0\.0\.0\.0|\[::\]|\*):${WEB_PORT}'"
chk "firewalld で ${WEB_PORT} を開けていない" bash -c "! firewall-cmd --list-ports | grep -qw '${WEB_PORT}/tcp'"
chk "Minecraft(${MC_PORT})のポートが開いている" bash -c "firewall-cmd --list-ports | grep -qw '${MC_PORT}/tcp'"
chk "Minecraft を root で動かしていない" bash -c '! ps -eo user,args | grep -E "[n]eoforge|[m]inecraft" | grep -q "^root"'
if command -v nginx >/dev/null; then chk "nginx の設定が正しい" nginx -t; fi
echo
echo "== 参考情報 =="
echo "-- nftables で捨てた数(0より大きければ、実際に効いています) --"
nft list table inet keiba_guard 2>/dev/null | grep -E "counter packets|elements" | head -10
echo "-- いまBANされているIP(fail2ban) --"
fail2ban-client status keiba-guard 2>/dev/null | grep -E "Currently banned|Banned IP" 
echo
echo "合計: OK=$ok NG=$ng"
[ "$ng" = 0 ]
