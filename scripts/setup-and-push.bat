@echo off
rem ============================================================
rem  Ripple 빌드 → 검증 → git 커밋 → GitHub push (Windows)
rem  위치: <저장소>\scripts\setup-and-push.bat  (더블클릭 또는 cmd 에서 실행)
rem ============================================================
setlocal
chcp 65001 >nul
cd /d "%~dp0.."
set REMOTE=https://github.com/yeomyaloo/ripple.git

echo [1/5] JDK·Maven·git 확인
where java >nul 2>nul || (echo JDK 17 이상이 필요합니다. & goto :fail)
java -version
where mvn >nul 2>nul || (echo Maven 이 PATH 에 없습니다. IntelliJ 에서 ripple-core\pom.xml 을 열어 package 를 실행하거나 Maven 을 설치하세요. & goto :fail)
where git >nul 2>nul || (echo git 이 필요합니다. & goto :fail)

echo [2/5] 빌드 (mvn package — 테스트 포함)
pushd ripple-core
call mvn -q package || (popd & echo 빌드 실패 & goto :fail)
popd

echo [3/5] 검증 (ripple verify)
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ripple-core\target\ripple.jar verify --root . || (echo 검증 실패 & goto :fail)

echo [4/5] git 커밋
if not exist .git (
  git init -b main || goto :fail
)
git add -A
git diff --cached --quiet && echo 커밋할 변경 없음 || git commit -q -F scripts\commit-message.txt || goto :fail
git remote get-url origin >nul 2>nul || git remote add origin %REMOTE%

echo [5/5] push → %REMOTE%
git push -u origin main && goto :ok
echo 원격에 기존 커밋이 있어 병합 후 다시 push 합니다.
git pull origin main --allow-unrelated-histories --no-edit || goto :fail
git push -u origin main || goto :fail

:ok
echo.
echo 완료: %REMOTE%
git log --oneline -3
pause
exit /b 0

:fail
echo.
echo 중단되었습니다. 위 메시지를 확인하세요. (GitHub 로그인이 필요하면: gh auth login 또는 Git Credential Manager)
pause
exit /b 1
