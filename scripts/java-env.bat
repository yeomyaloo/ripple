@echo off
rem Java 17+ 준비 — 찾거나 자동으로 받아서 JAVA 변수에 경로를 넣고, PATH 앞에 붙인다. (다른 bat 에서 call)
set "RIPPLE_JAVA_OUT=%TEMP%\ripple-java-%RANDOM%.txt"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0ensure-java.ps1" -Out "%RIPPLE_JAVA_OUT%"
if errorlevel 1 exit /b 1
set /p JAVA=<"%RIPPLE_JAVA_OUT%"
del "%RIPPLE_JAVA_OUT%" >nul 2>&1
for %%d in ("%JAVA%") do set "PATH=%%~dpd;%PATH%"
exit /b 0
