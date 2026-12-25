@echo off
setlocal
cd /d "%~dp0"
set "JAVACMD=java"
if defined JAVA_HOME set "JAVACMD=%JAVA_HOME%\bin\java.exe"
"%JAVACMD%" -version 2>&1 | findstr /L /C:"25." >nul
if errorlevel 1 (
  echo Choose JDK 25 in JAVA_HOME or install Temurin 25. See README.md.
  exit /b 1
)
if not defined DEBATE_THREADS set "DEBATE_THREADS=2"
"%JAVACMD%" --enable-preview -Xmx512m -Djvmdebate.threads=%DEBATE_THREADS% -jar dist\jvm-debate-engine-v4.jar %*
exit /b %errorlevel%
