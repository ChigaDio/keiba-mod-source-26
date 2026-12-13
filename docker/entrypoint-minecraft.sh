#!/usr/bin/env bash
# Minecraft(NeoForge)+このMODを起動する。初回は /srv/minecraft(ボリューム)にサーバー一式を用意する。
# 復元が予約されていれば、サーバーを立ち上げる「前」にワールドとデータを戻す。
set -u
SRV=/srv/minecraft
TEMPLATE=/opt/server
cd "$SRV" || exit 1

if [ "${EULA:-}" != "TRUE" ] && [ "${EULA:-}" != "true" ]; then
  echo "Minecraft の利用規約(EULA: https://aka.ms/MinecraftEULA)に同意する場合は、環境変数 EULA=TRUE を指定してください" >&2
  exit 1
fi
echo "eula=true" > eula.txt

# 初回: サーバー本体をテンプレートから用意(既にあるものは上書きしない)
cp -rn "$TEMPLATE"/. "$SRV"/ 2>/dev/null || true
mkdir -p mods config keiba-backups
cp -f "$TEMPLATE"/mods/keiba.jar mods/keiba.jar   # MOD本体は、イメージの版に毎回そろえる

# 初回だけ設定ファイルを作る(管理Webをコンテナの外から開けるように 0.0.0.0 で待ち受ける。外に出すかどうかは docker-compose の ports で決める)
CFG=config/keiba-common.toml
if [ ! -f "$CFG" ]; then
  TOKEN="${KEIBA_TOKEN:-$(head -c 24 /dev/urandom | base64 | tr -d '/+=\n' | head -c 24)}"
  {
    echo "[web]"
    echo "  bindAddress = \"${KEIBA_BIND:-0.0.0.0}\""
    echo "  token = \"${TOKEN}\""
    [ -n "${KEIBA_PUBLIC_URL:-}" ] && echo "  publicUrl = \"${KEIBA_PUBLIC_URL}\""
    [ -n "${KEIBA_ORIGINS:-}" ] && echo "  allowedOrigins = \"${KEIBA_ORIGINS}\""
    echo "  trustProxy = ${KEIBA_TRUST_PROXY:-false}"
  } > "$CFG"
  echo "管理Webのトークン: ${TOKEN}  (config/keiba-common.toml にも保存)"
fi
[ -f server.properties ] || printf 'online-mode=%s\nmotd=%s\n' "${ONLINE_MODE:-true}" "${MOTD:-Keiba server}" > server.properties

STOP=0; child=0
on_term() { STOP=1; [ "$child" -ne 0 ] && kill -TERM "$child" 2>/dev/null; }
trap on_term TERM INT

NEO="$(ls "$SRV"/libraries/net/neoforged/neoforge 2>/dev/null | head -n1)"
while true; do
  java -cp mods/keiba.jar com.keiba.core.BackupCli apply keiba-backups || echo "復元に失敗しました。今のデータのまま起動します" >&2
  java -Xms"${MEMORY:-2G}" -Xmx"${MEMORY:-2G}" ${JAVA_OPTS:-} \
    "@libraries/net/neoforged/neoforge/${NEO}/unix_args.txt" nogui &
  child=$!
  wait "$child"; code=$?
  child=0
  if [ "$STOP" -eq 1 ]; then wait; exit 0; fi
  if java -cp mods/keiba.jar com.keiba.core.BackupCli pending keiba-backups; then echo "復元の予約があります。復元して再起動します"; continue; fi
  exit "$code"
done
