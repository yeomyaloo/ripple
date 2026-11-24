@echo off
rem Ripple as a Claude Code plugin - installs the ripple folder next to this file (no public repo needed). "remove" uninstalls.
chcp 65001 >nul
setlocal
set "R=%~dp0ripple"
echo ============================================================
echo  Claude Code 에 리플 플러그인 설치
echo  설치하면 어느 폴더에서 Claude Code 를 열어도 리플 도구 17개를 씁니다.
echo ============================================================
call "%R%\scripts\find-claude.bat"
if not defined CLAUDE (
  echo   이 PC에 Claude Code 가 없습니다. Claude Code 를 설치하고 로그인한 뒤 다시 실행하세요.
  echo   없으면 대시보드 왼쪽 메뉴 '실제 AI 분석'에서 AI가 실제로 분석한 기록을 볼 수 있습니다.
  pause
  exit /b 1
)
if /i "%~1"=="remove" goto :remove

echo   [1/2] 이 폴더를 플러그인 가게로 등록합니다: %R%
call "%CLAUDE%" plugin marketplace add "%R%"
echo   [2/2] 리플 플러그인을 설치합니다
call "%CLAUDE%" plugin install ripple@ripple
if errorlevel 1 (
  echo.
  echo   [오류] 설치하지 못했습니다. Claude Code 채팅 창에서 직접 입력해도 됩니다:
  echo     /plugin marketplace add %R%
  echo     /plugin install ripple@ripple
  pause
  exit /b 1
)
echo.
echo   [완료] 설치했습니다. Claude Code 를 새 창으로 엽니다: %CLAUDE%
echo    - 처음이면 '이 폴더를 믿겠습니까' 질문에 Yes, 도구를 써도 되냐고 물으면 Yes. 로그인이 안 돼 있으면 로그인 화면이 먼저 나옵니다
echo    - 미리 적힌 요청으로 리플 화면이 열리고 CR-001 분석이 시작됩니다
echo    - 다음부터는 아무 폴더에서 Claude Code 를 열고 "리플 화면 켜 줘", "리플로 CR-001 분석해 줘" 라고 하면 됩니다
echo   지우려면: 명령 창에서  Claude플러그인_설치.bat remove
echo   이미 열려 있던 Claude Code 창은 닫았다가 다시 열어야 리플이 보입니다
start "Claude Code - 리플 플러그인" /d "%USERPROFILE%" cmd /k call "%CLAUDE%" --allowedTools "mcp__plugin_ripple_ripple" -- "리플 화면 켜 줘. 그다음 리플로 CR-001 변경요청의 영향도를 분석해 줘. 단계가 끝날 때마다 한 줄로 알려 줘."
timeout /t 5 >nul
exit /b 0

:remove
call "%CLAUDE%" plugin uninstall ripple@ripple
call "%CLAUDE%" plugin marketplace remove ripple
echo   리플 플러그인을 지웠습니다.
pause
exit /b 0
