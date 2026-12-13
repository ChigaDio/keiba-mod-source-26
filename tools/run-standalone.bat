@echo off
chcp 65001 >nul
cd /d "%~dp0"
rem バックアップは keiba-standalone-backups に世代保存されます。管理Webの「復元して再起動」で止まったときは、復元して立ち上げ直します。
:loop
java -cp keiba-standalone.jar com.keiba.core.BackupCli apply keiba-standalone-backups
java -Dstdout.encoding=UTF-8 -Dkeiba.backupDir=keiba-standalone-backups -jar keiba-standalone.jar keiba-standalone 8765 demo 10
java -cp keiba-standalone.jar com.keiba.core.BackupCli pending keiba-standalone-backups
if %errorlevel%==0 goto loop
