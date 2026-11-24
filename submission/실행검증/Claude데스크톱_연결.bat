@echo off
rem Ripple + Claude Desktop - adds Ripple as an MCP server to Claude Desktop's config (backs up the original first)
chcp 65001 >nul
setlocal
set "R=%~dp0ripple"
set "CFG=%APPDATA%\Claude\claude_desktop_config.json"
echo ============================================================
echo  Claude 데스크톱 앱에 리플 연결 (채팅 창에서 리플 쓰기)
echo ============================================================
if not exist "%APPDATA%\Claude" (
  echo   이 PC에 Claude 데스크톱 앱이 없는 것 같습니다. 앱을 설치하고 한 번 켠 뒤 다시 실행하세요.
  echo   Claude Code 가 있으면 'AI분석_시작.bat' 을 쓰면 됩니다.
  pause
  exit /b 1
)
rem 원래 설정은 같은 폴더에 백업하고, mcpServers 에 ripple 만 더한다 (다른 연결은 그대로)
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$cfg=$env:CFG; $r=$env:R.TrimEnd('\') -replace '\\','/';" ^
  "if(Test-Path $cfg){ Copy-Item $cfg ($cfg+'.backup-'+(Get-Date -Format 'yyyyMMdd-HHmmss')); $j=Get-Content $cfg -Raw -Encoding UTF8 | ConvertFrom-Json } else { $j=[pscustomobject]@{} };" ^
  "if(-not $j.PSObject.Properties['mcpServers']){ $j | Add-Member -NotePropertyName mcpServers -NotePropertyValue ([pscustomobject]@{}) };" ^
  "$s=[pscustomobject]@{ command=($r+'/runtime/bin/java.exe'); args=@('-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-jar',($r+'/ripple-core/target/ripple.jar'),'mcp','--root',$r) };" ^
  "if($j.mcpServers.PSObject.Properties['ripple']){ $j.mcpServers.ripple=$s } else { $j.mcpServers | Add-Member -NotePropertyName ripple -NotePropertyValue $s };" ^
  "[IO.File]::WriteAllText($cfg, ($j | ConvertTo-Json -Depth 20), (New-Object Text.UTF8Encoding $false)); exit 0"
if errorlevel 1 (
  echo   [오류] 설정을 쓰지 못했습니다. 아래 내용을 Claude 앱 '설정 - 개발자 - 구성 편집'에 직접 넣어 주세요.
  echo   ripple: command = %R%\runtime\bin\java.exe , args = -jar %R%\ripple-core\target\ripple.jar mcp --root %R%
  pause
  exit /b 1
)
echo   [완료] 연결 설정을 넣었습니다: %CFG%
echo          (원래 설정은 같은 폴더에 .backup-날짜 로 남겼습니다)
echo.
echo   다음 순서:
echo    1) Claude 데스크톱 앱을 완전히 껐다가 다시 켭니다 (작업 표시줄 트레이에서도 종료)
echo    2) 채팅 창에 "리플 화면 켜 줘" → 브라우저에 리플 화면이 열립니다
echo    3) "리플로 CR-001 영향도 분석해 줘" 또는 요청 문장을 그대로 말하면 됩니다
echo.
pause
