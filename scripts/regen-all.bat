@echo off
rem 가상 데이터·산출물·CR·정답셋 재생성 + 매니페스트·스킬 갱신 (python + openpyxl, JDK 17+ 필요)
chcp 65001 >nul
cd /d "%~dp0.."
python scripts\gen_sample_data.py || exit /b 1
python scripts\gen_artifacts.py || exit /b 1
python scripts\gen_knowledge.py || exit /b 1
python scripts\gen_cr.py || exit /b 1
python scripts\gen_docs.py || exit /b 1
java -Dfile.encoding=UTF-8 -jar ripple-core\target\ripple.jar manifest --write || exit /b 1
java -Dfile.encoding=UTF-8 -jar ripple-core\target\ripple.jar export-skill || exit /b 1
