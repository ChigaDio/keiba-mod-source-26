#!/usr/bin/env bash
# Minecraft不要の部分(コア+管理Web)をjarにまとめ、ソース一式のzipを作る。使い方: tools/package.sh <出力dir>
set -euo pipefail
OUT="${1:-dist}"; ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# 画面(React)のビルド: node と esbuild/react があるときだけ作り直す。なければ同梱済みの src/main/resources/web/app を使う
if [ -f "$ROOT/client/build.mjs" ] && command -v node >/dev/null 2>&1 && { [ -d "$ROOT/client/node_modules" ] || [ -n "${NODE_PATH:-}" ]; }; then
  (cd "$ROOT/client" && node build.mjs) && mkdir -p "$ROOT/src/main/resources/web/app" && cp "$ROOT/client/dist/"* "$ROOT/src/main/resources/web/app/" || echo "画面のビルドに失敗: 同梱済みの画面を使います" >&2
fi
mkdir -p "$OUT" "$OUT/.cls"
javac -encoding UTF-8 -d "$OUT/.cls" $(find "$ROOT/src/main/java/com/keiba/core" "$ROOT/src/main/java/com/keiba/web" -name '*.java')
cp -r "$ROOT/src/main/resources/web" "$OUT/.cls/web"
printf 'Main-Class: com.keiba.web.StandaloneMain\n' > "$OUT/.manifest"
jar cfm "$OUT/keiba-standalone.jar" "$OUT/.manifest" -C "$OUT/.cls" .
rm -rf "$OUT/.cls" "$OUT/.manifest"
echo "$OUT/keiba-standalone.jar"
