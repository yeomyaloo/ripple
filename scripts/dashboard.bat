@echo off
rem Ripple 대시보드 — 더블클릭하면 Java 준비(없으면 자동 설치) → 서버 시작 → 브라우저 자동 열기
chcp 65001 >nul
setlocal
cd /d "%~dp0.."
title Ripple 대시보드
echo ============================================================
echo  Ripple 대시보드
echo ============================================================

call "%~dp0java-env.bat" || goto :fail

if not exist "ripple-core\target\ripple.jar" (
  echo   [오류] ripple-core\target\ripple.jar 가 없습니다. Claude 에게 jar 를 다시 넣어 달라고 하거나 빌드하세요.
  goto :fail
)

rem --port 값이 있으면 그 포트로 브라우저를 연다 (%* 는 shift 와 무관하게 java 에 그대로 넘어감)
set "PORT=8787"
:args
if "%~1"=="" goto :argsdone
if /i "%~1"=="--port" set "PORT=%~2"
shift
goto :args
:argsdone

rem 이미 그 포트를 쓰는 프로그램이 있으면 브라우저를 열지 않는다 (엉뚱한 화면이 열리지 않게)
powershell -NoProfile -Command "try{$c=New-Object Net.Sockets.TcpClient('127.0.0.1',%PORT%);$c.Close();exit 3}catch{exit 0}" >nul 2>&1
if "%errorlevel%"=="3" (
  echo   [오류] 포트 %PORT% 을 이미 다른 프로그램이 쓰고 있습니다.
  echo          리플이 이미 켜져 있다면 브라우저에서 http://127.0.0.1:%PORT% 을 여세요.
  echo          아니면 다른 포트로 시작하세요: 대시보드_실행.bat --port 8788
  goto :fail
)

echo   [서버] 시작합니다. 준비되면 브라우저가 자동으로 열립니다: http://127.0.0.1:%PORT%
echo          끝내려면 이 창을 닫으세요.
echo.
start "" /b powershell -NoProfile -WindowStyle Hidden -Command "for($i=0;$i -lt 90;$i++){try{$c=New-Object Net.Sockets.TcpClient('127.0.0.1',%PORT%);$c.Close();Start-Process 'http://127.0.0.1:%PORT%';break}catch{Start-Sleep 1}}"
"%JAVA%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ripple-core\target\ripple.jar dashboard --root . %*

echo.
echo   대시보드가 종료되었습니다. 위에 오류가 있으면 이 창 내용을 Claude 에게 붙여 주세요.
pause
exit /b 0

:fail
echo.
pause
exit /b 1
