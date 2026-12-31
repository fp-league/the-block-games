@echo off
title The Block Games server
cd /d "%~dp0"

rem ---- How much memory the server may use. 6G is good for the 850-block event map; use 4G for smaller arenas.
rem ---- Never set this to more than about half of your PC's memory.
set RAM=4G

where java >nul 2>nul
if errorlevel 1 (
  echo Java is not installed. Install Java 21 from https://adoptium.net and run this again.
  pause
  exit /b
)

set JAR=
for %%f in (fabric-server*.jar) do set JAR=%%f
if "%JAR%"=="" (
  echo The Fabric server file is missing. Download it from https://fabricmc.net/use/server
  echo ^(Minecraft 1.21.11^) and put it in this folder, next to start.bat.
  pause
  exit /b
)

:run
echo Starting The Block Games server with %RAM% of memory...
java -Xms%RAM% -Xmx%RAM% -XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+ParallelRefProcEnabled -jar "%JAR%" nogui
echo.
echo The server stopped. It will restart in 10 seconds. Close this window to stop it for good.
timeout /t 10
goto run
