@echo off
rem ============================================================
rem  Ripple 커밋 + push (Claude 가 작업을 반영한 뒤 더블클릭)
rem  커밋 메시지: scripts\commit-message.txt
rem ============================================================
setlocal
chcp 65001 >nul
cd /d "%~dp0.."

for /f "delims=" %%i in ('git rev-parse --show-toplevel 2^>nul') do set TOP=%%i
if not defined TOP (echo 이 폴더는 git 저장소가 아닙니다. & goto :fail)
echo 저장소: %TOP%
for /f "delims=" %%r in ('git remote get-url origin 2^>nul') do set ORIGIN=%%r
echo 원격: %ORIGIN%
echo %ORIGIN% | findstr /i "yeomyaloo/ripple" >nul || (echo 원격이 yeomyaloo/ripple 이 아닙니다. 다른 저장소로 push 하지 않도록 중단합니다. & goto :fail)
echo.

rem 화면 빌드는 이제 고정 파일명(assets\index.js·index.css) — 예전 해시 이름 파일(index-XXXX.js/css)은 정리
del /q "ripple-core\src\main\resources\web\assets\index-*.js" "ripple-core\src\main\resources\web\assets\index-*.css" 2>nul
rem 이름이 바뀌어 더 이상 쓰지 않는 파일 정리 (옛 개요 화면 → HomePage·QualityPage)
del /q "ripple-web\src\pages\OverviewPage.tsx" 2>nul
git add -A
echo ---- 커밋할 변경 ----
git status --short
git diff --cached --quiet && (echo 변경 없음 — 커밋할 것이 없습니다. & goto :push)
echo.
echo ---- 커밋 메시지 ----
type scripts\commit-message.txt
echo.
choice /c YN /m "위 내용으로 커밋하고 push 할까요"
if errorlevel 2 (git reset -q & echo 취소했습니다. 변경 파일은 그대로 남아 있습니다. & goto :end)
git commit -q -F scripts\commit-message.txt || goto :fail

:push
git push || goto :fail
echo.
echo 완료.
git log --oneline -3
goto :end

:fail
echo.
echo 중단되었습니다. 위 메시지를 Claude 에게 붙여 주세요.

:end
pause
