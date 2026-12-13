#!/usr/bin/env bash
# 開発用: ソースからコンパイルして、Minecraftなしで 管理Web+マイページ+ゲーム本体 を起動する(JDK 21 だけで動く)。
# 使い方: tools/dev-standalone.sh [データdir] [ポート] [トークン] [速さ]
#   起動後 http://localhost:8765/?token=demo(管理)  http://localhost:8765/my/(マイページ)
# 画面(src/main/resources/web)を直したら、止めてもう一度実行すると反映されます。
cd "$(dirname "$0")/.."
OUT="${TMPDIR:-/tmp}/keiba-dev-classes"
rm -rf "$OUT" && mkdir -p "$OUT"
javac -encoding UTF-8 -d "$OUT" $(find src/main/java/com/keiba/core src/main/java/com/keiba/web -name '*.java') || exit 2
cp -r src/main/resources/web "$OUT/"
exec java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$OUT" com.keiba.web.StandaloneMain "${1:-dev-data}" "${2:-8765}" "${3:-demo}" "${4:-10}"
