@echo off
rem 설치 없이 실행 묶음 — 리플에 필요한 Java 부품만 골라 runtime\ 폴더로 만든다 (jlink, JDK 17+ 필요. 만드는 사람만 한 번).
rem 받는 사람은 Java 를 설치하지 않아도 scripts\dashboard.bat 을 더블클릭하면 runtime\ 의 Java 로 바로 실행된다.
chcp 65001 >nul
setlocal
cd /d "%~dp0.."

set "JLINK="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\jlink.exe" set "JLINK=%JAVA_HOME%\bin\jlink.exe"
if not defined JLINK for %%j in (jlink.exe) do if not "%%~$PATH:j"=="" set "JLINK=%%~$PATH:j"
if not defined JLINK if exist "%ProgramFiles%\Java\jdk-17\bin\jlink.exe" set "JLINK=%ProgramFiles%\Java\jdk-17\bin\jlink.exe"
if not defined JLINK (
  echo   [오류] jlink 를 찾지 못했습니다. JDK 17 이상을 설치하거나 JAVA_HOME 을 지정하세요.
  exit /b 1
)

rem 필요한 부품: jdeps --print-module-deps 로 확인한 목록 (jdk.compiler 는 소스 분석, jdk.httpserver 는 대시보드, java.net.http 는 API 방식)
set "MODS=java.base,java.desktop,java.net.http,java.sql,jdk.compiler,jdk.httpserver,jdk.crypto.ec,jdk.charsets,jdk.zipfs"

if exist runtime rmdir /s /q runtime
"%JLINK%" --add-modules %MODS% --strip-debug --no-header-files --no-man-pages --compress=2 --output runtime
if errorlevel 1 (
  echo   [오류] runtime 만들기 실패
  exit /b 1
)
runtime\bin\java.exe -version
echo.
echo   완료: runtime\  — 이 폴더를 리플 폴더와 함께 압축해 전달하면 받는 사람은 Java 설치 없이 실행합니다.
exit /b 0
