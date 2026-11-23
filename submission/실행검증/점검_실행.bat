@echo off
rem Ripple self-check - runs the full verification with the bundled Java (no install needed)
chcp 65001 >nul
setlocal
cd /d "%~dp0ripple"
set "J=runtime\bin\java.exe"
if not exist "%J%" set "J=java"
echo ============================================================
echo  리플 전체 점검 (정답셋 20건 재생 + 규칙·문서 검사)
echo  마지막 줄에 "검증 통과"가 나오면 정상입니다. 10초 안팎 걸립니다.
echo ============================================================
"%J%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ripple-core\target\ripple.jar verify --root .
echo.
if errorlevel 1 (echo   [결과] 점검 실패 - 위 내용을 담당자에게 보내 주세요.) else (echo   [결과] 정상)
pause
