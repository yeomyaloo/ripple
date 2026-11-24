@echo off
rem Ripple live AI analysis - writes Claude Code connection settings (MCP), opens the dashboard, then starts Claude Code
chcp 65001 >nul
setlocal
set "R=%~dp0ripple"
set "P=%R:\=/%"
echo ============================================================
echo  리플 실시간 AI 분석
echo  왼쪽: Claude Code 가 분석 / 오른쪽: 대시보드에 단계·거부·수정이 실시간으로
echo ============================================================

rem 1) Claude Code 연결 설정 - 이 폴더의 전체 경로로 다시 씀 (어느 폴더에 풀어도 동작)
> "%R%\.mcp.json" (
  echo {
  echo   "mcpServers": {
  echo     "ripple": {
  echo       "command": "%P%/runtime/bin/java.exe",
  echo       "args": ["-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-jar", "%P%/ripple-core/target/ripple.jar", "mcp", "--root", "%P%"]
  echo     }
  echo   }
  echo }
)
if not exist "%R%\.claude" mkdir "%R%\.claude"
> "%R%\.claude\settings.json" (
  echo {
  echo   "enableAllProjectMcpServers": true,
  echo   "permissions": { "allow": ["mcp__ripple"] }
  echo }
)
echo   [1/3] Claude Code 연결 설정을 만들었습니다: ripple\.mcp.json

rem 2) 대시보드 - 이미 켜져 있으면 브라우저만 연다
powershell -NoProfile -Command "try{$c=New-Object Net.Sockets.TcpClient('127.0.0.1',8787);$c.Close();exit 3}catch{exit 0}" >nul 2>&1
if "%errorlevel%"=="3" (
  start "" "http://127.0.0.1:8787/#/"
  echo   [2/3] 대시보드가 이미 켜져 있어 브라우저만 열었습니다.
) else (
  start "Ripple 대시보드" cmd /c ""%~dp0대시보드_실행.bat""
  echo   [2/3] 대시보드를 새 창으로 켭니다. 브라우저가 곧 열립니다.
)

rem 3) Claude Code - PATH 에 없어도 설치된 곳을 찾아서 연다
call "%R%\scripts\find-claude.bat"
if not defined CLAUDE (
  echo.
  echo   [3/3] 이 PC에 Claude Code 가 없습니다.
  echo         대신 대시보드 왼쪽 메뉴 '실제 AI 분석'에서 Claude 가 실제로 분석한 기록 15건을 볼 수 있습니다.
  echo         Claude Code 를 설치한 뒤 이 파일을 다시 실행하면 실시간으로 볼 수 있습니다.
  echo.
  pause
  exit /b 0
)
echo   [3/3] Claude Code 를 새 창으로 엽니다: %CLAUDE%
echo         처음이면 '이 폴더를 믿겠습니까' 질문에 Yes 를 고르세요. 로그인이 안 돼 있으면 로그인 화면이 먼저 나옵니다.
echo         분석이 시작되면 대시보드 요청함의 '분석 중' 줄을 누르면 실시간으로 보입니다.
rem 연결 설정을 실행할 때 직접 넘긴다 (--mcp-config) - 폴더의 .mcp.json 은 한 번 더 승인을 물어서. 리플 도구만 미리 허용
start "Claude Code - 리플" /d "%R%" cmd /k call "%CLAUDE%" --mcp-config "%R%\.mcp.json" --allowedTools "mcp__ripple" -- "리플로 CR-001 변경요청의 영향도를 분석해 줘. ripple_start_session 으로 시작해서 단계마다 instruction 대로 ripple_submit 하고, 거부되면 이유를 읽고 고쳐서 다시 내. 단계가 끝날 때마다 한 줄로 알려 줘."
timeout /t 5 >nul
exit /b 0
