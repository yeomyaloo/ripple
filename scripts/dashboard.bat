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

echo   [서버] 시작합니다. 준비되면 브라우저가 자동으로 열립니다: http://127.0.0.1:8787
echo          끝내려면 이 창을 닫으세요.
echo.
start "" /b powershell -NoProfile -WindowStyle Hidden -Command "for($i=0;$i -lt 90;$i++){try{$c=New-Object Net.Sockets.TcpClient('127.0.0.1',8787);$c.Close();Start-Process 'http://127.0.0.1:8787';break}catch{Start-Sleep 1}}"
"%JAVA%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ripple-core\target\ripple.jar dashboard --root . %*

echo.
echo   대시보드가 종료되었습니다. 위에 오류가 있으면 이 창 내용을 Claude 에게 붙여 주세요.
pause
exit /b 0

:fail
echo.
pause
exit /b 1
