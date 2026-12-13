#!/usr/bin/env bash
# Minecraftなしの版(ゲームの中身+管理Web)の起動スクリプト。
# 復元が予約されていれば、起動の「前」に展開してから立ち上げる。管理Webの「復元して再起動」で止まったときも、ここが復元して立ち上げ直す。
set -u
JAR="${KEIBA_JAR:-/app/keiba-standalone.jar}"
DATA="${KEIBA_DATA:-/data/keiba-data}"
BACKUPS="${KEIBA_BACKUPS:-/data/keiba-backups}"
PORT="${KEIBA_PORT:-8765}"
SPEED="${KEIBA_SPEED:-1}"
BIND="${KEIBA_BIND:-0.0.0.0}"   # コンテナの中では 0.0.0.0。外に出すかどうかは docker-compose の ports(標準は 127.0.0.1)で決める
mkdir -p "$DATA" "$BACKUPS"

TOKEN="${KEIBA_TOKEN:-}"
if [ -z "$TOKEN" ]; then   # 指定がなければ一度だけ作って保存する
  TF="$BACKUPS/../web-token"
  if [ -s "$TF" ]; then TOKEN="$(cat "$TF")"; else TOKEN="$(head -c 24 /dev/urandom | base64 | tr -d '/+=\n' | head -c 24)"; printf '%s' "$TOKEN" > "$TF" 2>/dev/null || true; fi
fi
echo "管理Web: http://127.0.0.1:${PORT}/?token=${TOKEN}"

STOP=0; child=0
on_term() { STOP=1; [ "$child" -ne 0 ] && kill -TERM "$child" 2>/dev/null; }
trap on_term TERM INT

while true; do
  java -cp "$JAR" com.keiba.core.BackupCli apply "$BACKUPS" || echo "復元に失敗しました。今のデータのまま起動します" >&2
  java ${JAVA_OPTS:-} -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 \
    -Dkeiba.bind="$BIND" -Dkeiba.origins="${KEIBA_ORIGINS:-}" -Dkeiba.trustProxy="${KEIBA_TRUST_PROXY:-false}" \
    -Dkeiba.backupDir="$BACKUPS" -Dkeiba.worldDir="${KEIBA_WORLD_DIR:-}" \
    -jar "$JAR" "$DATA" "$PORT" "$TOKEN" "$SPEED" &
  child=$!
  wait "$child"; code=$?
  child=0
  if [ "$STOP" -eq 1 ]; then wait; exit 0; fi
  # 復元が予約されたまま止まった(=「復元して再起動」)なら、すぐ立ち上げ直す。そうでなければ(落ちた/止めた)コンテナの再起動方針に任せる
  if java -cp "$JAR" com.keiba.core.BackupCli pending "$BACKUPS"; then echo "復元の予約があります。復元して再起動します"; continue; fi
  exit "$code"
done
