#!/usr/bin/env bash
# Minecraft・Gradle なしで、コアと管理Webの自己テストを全部実行する(JDK 21 だけで動く)。
#   tools/run-tests.sh                 # 全部(10分前後)
#   tools/run-tests.sh core.LiveryTests web.LiveryWebTests   # 指定したものだけ
# 失敗があると、最後に FAILED: ... を出して終了コード1で終わる。
set -u
cd "$(dirname "$0")/.."
OUT="${TMPDIR:-/tmp}/keiba-test-classes"
rm -rf "$OUT" && mkdir -p "$OUT"
echo "コンパイル中..."
javac -encoding UTF-8 -d "$OUT" $(find src/main/java/com/keiba/core src/main/java/com/keiba/web src/test/java -name '*.java') || { echo "コンパイルに失敗しました"; exit 2; }
cp -r src/main/resources/web "$OUT/"
if [ $# -gt 0 ]; then TESTS=("$@"); else
TESTS=(core.CoreTests core.NewFeatureTests core.AutoRaceTests core.RanchTests core.TradeTests core.FarmTests core.AsyncPrepTests core.QueueTests
       core.LevelDesignTests core.ExchangeTests core.BackupTests core.DummyTests core.RacePackTests core.AdminDocsTests core.LiveryTests
       web.WebAdminTests web.MyPageTests web.KpiTests web.TradeWebTests web.FarmWebTests web.ViewerTests web.RaceTimesTests web.BackupWebTests web.DummyWebTests web.DocsWebTests web.LiveryWebTests)
fi
FAILED=()
for t in "${TESTS[@]}"; do
  echo "== $t"
  if ! timeout 900 java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$OUT" "com.keiba.$t" 2>&1 | tee "$OUT/$t.log" | tail -3; then :; fi
  if grep -q "FAIL" "$OUT/$t.log" || ! grep -q "passed" "$OUT/$t.log"; then FAILED+=("$t"); fi
done
if [ ${#FAILED[@]} -gt 0 ]; then echo "FAILED: ${FAILED[*]}"; exit 1; fi
echo "ALL PASSED"
