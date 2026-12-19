@echo off
rem Kapterka: build environment for Windows (called by the other .bat files)
rem 1) Java 21: take the one bundled with Android Studio if JAVA_HOME is not set
if not defined JAVA_HOME if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
rem 2) Gradle cache inside the project: a user folder with Cyrillic letters breaks Gradle test workers
set "GRADLE_USER_HOME=%~dp0.gradle-home"
rem 3) Java socket files need a temp folder without Cyrillic letters
if not exist "C:\Users\Public\kapterka-tmp" mkdir "C:\Users\Public\kapterka-tmp"
set "JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:\Users\Public\kapterka-tmp"
