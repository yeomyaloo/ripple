@echo off
rem Ripple API-key mode - Ripple calls the Claude API itself and analyzes automatically. Key is read hidden and never saved.
chcp 65001 >nul
setlocal
set "R=%~dp0ripple"
echo ============================================================
echo  리플 API 자동 분석 (Claude API 키 필요)
echo  리플이 직접 Claude 를 불러 처음부터 끝까지 자동으로 분석합니다.
echo  키는 화면에 보이지 않게 입력받고, 이번 실행에만 쓰며 어디에도 저장하지 않습니다.
echo ============================================================
if not defined ANTHROPIC_API_KEY (
  for /f "usebackq delims=" %%k in (`powershell -NoProfile -Command "$s=Read-Host -AsSecureString '  API 키 (sk-ant-...)';[Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))"`) do set "ANTHROPIC_API_KEY=%%k"
)
if not defined ANTHROPIC_API_KEY (
  echo   키를 입력하지 않아 끝냅니다. 키가 없으면 '대시보드_실행.bat' 이나 'AI분석_시작.bat' 을 쓰세요. Claude Code 필요
  pause
  exit /b 1
)
echo.
echo  무엇을 분석할까요? CR 번호(예: CR-005) 또는 요청 문장을 입력하세요.
echo  그냥 Enter 를 누르면 CR-001 을 분석합니다.
set "Q="
set /p "Q=  요청: "
if not defined Q set "Q=CR-001"

rem 화면 - 꺼져 있으면 켠다 (키를 이어받아 화면의 'API로 분석' 버튼도 동작)
powershell -NoProfile -Command "try{$c=New-Object Net.Sockets.TcpClient('127.0.0.1',8787);$c.Close();exit 3}catch{exit 0}" >nul 2>&1
if "%errorlevel%"=="3" (
  start "" "http://127.0.0.1:8787/#/"
) else (
  start "Ripple 대시보드" cmd /c ""%~dp0대시보드_실행.bat""
)
echo.
echo  분석을 시작합니다. 1~3분 걸립니다.
echo  화면 '요청함'의 '분석 중' 줄을 누르면 단계·거부·수정이 실시간으로 보입니다.
echo.
"%R%\runtime\bin\java.exe" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar "%R%\ripple-core\target\ripple.jar" api --root "%R%" "%Q%"
if errorlevel 1 (
  echo.
  echo   [오류] 분석하지 못했습니다. 키가 맞는지, 인터넷과 회사 방화벽이 api.anthropic.com 을 막지 않는지 확인하세요.
) else (
  echo.
  echo   끝났습니다. 화면에서 결과를 보고 '검토·승인' 후 고객 보고서를 내려받으세요.
)
pause
