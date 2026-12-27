@echo off
chcp 65001 >nul
title Server Balance
cd /d D:\mcmods\serverbalance
set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.3.9-hotspot

echo ==============================================
echo    Server Balance — Minecraft 26.4.1 NeoForge
echo ==============================================
echo    1  -  Запустить СЕРВЕР (runServer)
echo    2  -  Запустить КЛИЕНТ (runClient)
echo ==============================================
set /p c="Выбери 1 или 2: "

if "%c%"=="1" goto server
if "%c%"=="2" goto client

echo Неверный выбор.
pause
exit /b

:server
echo Запуск сервера... (остановить: команда stop в консоли)
gradlew.bat runServer --console=plain
pause
exit /b

:client
echo Запуск клиента...
gradlew.bat runClient --console=plain
pause
exit /b
