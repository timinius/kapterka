@echo off
rem Kapterka: start the server (http://localhost:8080). Demo data is created on first start.
call "%~dp0env.bat"
cd /d "%~dp0"
call gradlew.bat :server:run
