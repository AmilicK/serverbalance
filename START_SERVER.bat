@echo off
chcp 65001 >nul
title Server Balance - SERVER
cd /d D:\mcmods\serverbalance
set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.3.9-hotspot
echo === Server Balance: runServer (NeoForge dev) ===
echo Консоль сервера. Остановить: команда stop или закрыть окно.
gradlew.bat runServer --console=plain
pause
