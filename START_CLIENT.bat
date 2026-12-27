@echo off
chcp 65001 >nul
title Server Balance - CLIENT
cd /d D:\mcmods\serverbalance
set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.3.9-hotspot
echo === Server Balance: runClient (NeoForge dev) ===
gradlew.bat runClient --console=plain
pause
