@echo off
rem Kapterka: run automated server tests (report: server\build\reports\tests\test\index.html)
call "%~dp0env.bat"
cd /d "%~dp0"
call gradlew.bat :server:test
