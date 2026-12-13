#!/usr/bin/env bash
# Minecraftなしでゲームの中身+管理Webを動かす(COM馬だけでレースが回ります)。
# 使い方: ./run-standalone.sh [データdir] [ポート] [トークン] [速さ]
# バックアップは「<データdir>-backups」に世代保存されます。管理Webの「復元して再起動」で止まったときは、ここが復元して立ち上げ直します。
cd "$(dirname "$0")"
DATA="${1:-keiba-standalone}"; PORT="${2:-8765}"; TOKEN="${3:-demo}"; SPEED="${4:-10}"
BK="$(cd "$(dirname "$DATA")" 2>/dev/null && pwd)/$(basename "$DATA")-backups"
while true; do
  java -cp keiba-standalone.jar com.keiba.core.BackupCli apply "$BK" || echo "復元に失敗しました。今のデータのまま起動します" >&2
  java -Dstdout.encoding=UTF-8 -Dkeiba.backupDir="$BK" -jar keiba-standalone.jar "$DATA" "$PORT" "$TOKEN" "$SPEED"
  code=$?
  if java -cp keiba-standalone.jar com.keiba.core.BackupCli pending "$BK"; then echo "復元の予約があります。復元して再起動します"; continue; fi
  exit $code
done
