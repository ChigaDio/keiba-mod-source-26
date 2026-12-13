@echo off
rem 開発用: ソースからコンパイルして、Minecraftなしで 管理Web+マイページ+ゲーム本体 を起動する。
rem 使い方: tools\dev-standalone.bat [データdir] [ポート] [トークン] [速さ]
chcp 65001 >nul
cd /d "%~dp0.."
set OUT=%TEMP%\keiba-dev-classes
if exist "%OUT%" rmdir /s /q "%OUT%"
mkdir "%OUT%"
dir /s /b src\main\java\com\keiba\core\*.java src\main\java\com\keiba\web\*.java > "%OUT%\files.txt"
javac -encoding UTF-8 -d "%OUT%" @"%OUT%\files.txt" || exit /b 2
xcopy /e /i /q src\main\resources\web "%OUT%\web" >nul
set D=%~1& if "%D%"=="" set D=dev-data
set P=%~2& if "%P%"=="" set P=8765
set T=%~3& if "%T%"=="" set T=demo
set S=%~4& if "%S%"=="" set S=10
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "%OUT%" com.keiba.web.StandaloneMain %D% %P% %T% %S%
