@echo off
rem Ripple 대시보드 실행 → 브라우저에서 http://localhost:8787
chcp 65001 >nul
cd /d "%~dp0.."
start "" http://localhost:8787
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ripple-core\target\ripple.jar dashboard --root . %*
