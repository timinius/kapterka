@echo off
rem Kapterka: start the Android emulator "kapterka" (Android 16, x86_64)
rem Folders without Cyrillic letters: the emulator cannot work from a user folder with Cyrillic letters
set "ANDROID_SDK_ROOT=C:\Users\Public\kapterka-sdk"
set "ANDROID_AVD_HOME=C:\Users\Public\kapterka-avd"
set "ANDROID_USER_HOME=C:\Users\Public\kapterka-android"
start "" "%ANDROID_SDK_ROOT%\emulator\emulator.exe" -avd kapterka -gpu host -memory 3072 -cores 4
echo Emulator is starting, the first boot takes 1-3 minutes.
