#!/bin/bash
# 使い方: bash tools/loadtest.sh <コンパイル先のディレクトリ> <名前> <サーバーを動かす秒数> <クライアントの秒数> [login]
# 視聴者1000人+プレイヤー30人が実際のHTTPで同時に操作する負荷計測(LoadServer と LoadClient)。login を付けると、全員が一斉にログインし直す場面(サーバー再起動の直後)も測る。
# 結果は /tmp/claude-0/load_<名前>/client.log(エンドポイント別の応答時間)と server.log(10秒ごとのCPU・GC・ゲームループ)。
CP=$1; TAG=$2; SS=$3; CS=$4; MODE=$5
W=/tmp/claude-0/load_$TAG; rm -rf $W; mkdir -p $W
cd /tmp/claude-0
java -Xmx1g $JOPTS -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp $CP com.keiba.web.LoadServer 30 10 1000 10 $SS $W/data 18900 > $W/server.log 2>&1 &
for i in $(seq 1 120); do [ -f $W/data/ready.txt ] && break; sleep 1; done
cat $W/server.log | grep -v Picked | head -3
sleep 3
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp $CP com.keiba.web.LoadClient $W/data 1000 30 $CS $MODE > $W/client.log 2>&1
wait
echo DONE > $W/done
