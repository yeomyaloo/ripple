@echo off
rem Ripple as a Claude Code plugin - installs the ripple folder next to this file (no public repo needed). "remove" uninstalls.
chcp 65001 >nul
setlocal
set "R=%~dp0ripple"
echo ============================================================
echo  Claude Code 에 리플 플러그인 설치
echo  설치하면 어느 폴더에서 Claude Code 를 열어도 리플 도구 17개를 씁니다.
echo ============================================================
where claude >nul 2>&1
if errorlevel 1 (
  echo   이 PC에 Claude Code 가 없습니다. Claude Code 를 설치하고 로그인한 뒤 다시 실행하세요.
  echo   없으면 대시보드 왼쪽 메뉴 '실제 AI 분석'에서 AI가 실제로 분석한 기록을 볼 수 있습니다.
  pause
  exit /b 1
)
if /i "%~1"=="remove" goto :remove

echo   [1/2] 이 폴더를 플러그인 가게로 등록합니다: %R%
call claude plugin marketplace add "%R%"
echo   [2/2] 리플 플러그인을 설치합니다
call claude plugin install ripple@ripple
if errorlevel 1 (
  echo.
  echo   [오류] 설치하지 못했습니다. Claude Code 채팅 창에서 직접 입력해도 됩니다:
  echo     /plugin marketplace add %R%
  echo     /plugin install ripple@ripple
  pause
  exit /b 1
)
echo.
echo   [완료] 설치했습니다. 다음 순서:
echo    1) 열려 있는 Claude Code 를 모두 닫고 다시 엽니다
echo    2) 채팅에 "리플 화면 켜 줘" → 브라우저에 리플 화면이 열립니다
echo    3) "리플로 CR-001 영향도 분석해 줘" 또는 요청 문장을 그대로 말하면 됩니다
echo   지우려면: 명령 창에서  Claude플러그인_설치.bat remove
pause
exit /b 0

:remove
call claude plugin uninstall ripple@ripple
call claude plugin marketplace remove ripple
echo   리플 플러그인을 지웠습니다.
pause
exit /b 0
