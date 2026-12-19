@echo off
rem Kapterka: start the desktop app (the server must be running, see server.bat)
call "%~dp0env.bat"
cd /d "%~dp0"
call gradlew.bat :desktopApp:run
