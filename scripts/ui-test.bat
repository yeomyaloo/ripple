@echo off
rem 대시보드 화면 테스트 (webapp-testing 스킬 + Playwright) → docs\ui-test\ui-test-report.md, docs\screenshots\
rem 처음 한 번: pip install playwright ^&^& python -m playwright install chromium
chcp 65001 >nul
cd /d "%~dp0.."
call "%~dp0java-env.bat" || (pause & exit /b 1)
set PYTHONUTF8=1
python ripple-web\ui-test\run_ui_test.py
pause
