@echo off
rem 플러그인이 쓰는 실행 파일(bin\ripple.jar)을 방금 빌드한 것으로 바꾼다. 먼저 ripple-core 에서 mvn package 를 돌린다.
chcp 65001 >nul
setlocal
set ROOT=%~dp0..
if not exist "%ROOT%\ripple-core\target\ripple.jar" (
  echo ripple-core\target\ripple.jar 가 없습니다 - 먼저 빌드하세요
  exit /b 1
)
if not exist "%ROOT%\bin" mkdir "%ROOT%\bin"
copy /y "%ROOT%\ripple-core\target\ripple.jar" "%ROOT%\bin\ripple.jar" >nul
echo bin\ripple.jar 갱신
