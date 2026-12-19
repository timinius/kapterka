@echo off
rem Kapterka: build the Android app, install it on the running emulator (or a phone over USB) and open it
call "%~dp0env.bat"
cd /d "%~dp0"
call gradlew.bat :androidApp:assembleDebug || exit /b 1
set "ADB=C:\Users\Public\kapterka-sdk\platform-tools\adb.exe"
"%ADB%" wait-for-device
"%ADB%" install -r -g androidApp\build\outputs\apk\debug\androidApp-debug.apk || exit /b 1
"%ADB%" shell am start -n ru.kapterka.android/.MainActivity
echo APK: androidApp\build\outputs\apk\debug\androidApp-debug.apk
