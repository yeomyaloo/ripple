@echo off
rem Ripple reset - deletes ripple\work (analysis results, approvals, uploaded documents). Sample data is untouched.
chcp 65001 >nul
setlocal
set "W=%~dp0ripple\work"
echo ============================================================
echo  리플 데이터 초기화
echo  지우는 것: 분석 결과, 승인 기록, 올린 문서 (ripple\work 폴더)
echo  그대로인 것: 샘플 소스, 산출물, 지식 문서, 규칙
echo  먼저 대시보드 검은 창을 닫아 주세요.
echo ============================================================
if not exist "%W%" (echo   지울 데이터가 없습니다. 이미 처음 상태입니다. & pause & exit /b 0)
choice /c YN /m "  초기화할까요"
if errorlevel 2 (echo   취소했습니다. & pause & exit /b 0)
rmdir /s /q "%W%"
if exist "%W%" (echo   [오류] 지우지 못했습니다. 대시보드 창을 닫았는지 확인해 주세요.) else (echo   초기화했습니다. 대시보드를 다시 열고 첫 화면에서 "시연 데이터 채우기"를 누르세요.)
pause
