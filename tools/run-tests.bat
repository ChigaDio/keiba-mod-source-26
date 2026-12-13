@echo off
rem Minecraft・Gradle なしで、コアと管理Webの自己テストを実行する(JDK 21 だけで動く)。
rem   tools\run-tests.bat                          全部
rem   tools\run-tests.bat core.LiveryTests         指定したものだけ
chcp 65001 >nul
cd /d "%~dp0.."
set OUT=%TEMP%\keiba-test-classes
if exist "%OUT%" rmdir /s /q "%OUT%"
mkdir "%OUT%"
dir /s /b src\main\java\com\keiba\core\*.java src\main\java\com\keiba\web\*.java src\test\java\*.java > "%OUT%\files.txt"
javac -encoding UTF-8 -d "%OUT%" @"%OUT%\files.txt" || (echo コンパイルに失敗しました & exit /b 2)
xcopy /e /i /q src\main\resources\web "%OUT%\web" >nul
if not "%~1"=="" goto some
for %%T in (core.CoreTests core.NewFeatureTests core.AutoRaceTests core.RanchTests core.TradeTests core.FarmTests core.AsyncPrepTests core.QueueTests core.LevelDesignTests core.ExchangeTests core.BackupTests core.DummyTests core.RacePackTests core.AdminDocsTests core.LiveryTests web.WebAdminTests web.MyPageTests web.KpiTests web.TradeWebTests web.FarmWebTests web.ViewerTests web.RaceTimesTests web.BackupWebTests web.DummyWebTests web.DocsWebTests web.LiveryWebTests) do (
  echo == %%T
  java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "%OUT%" com.keiba.%%T
)
exit /b 0
:some
:loop
if "%~1"=="" exit /b 0
echo == %~1
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "%OUT%" com.keiba.%~1
shift
goto loop
