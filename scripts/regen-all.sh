#!/usr/bin/env bash
# 가상 데이터·산출물·CR·정답셋을 다시 만들고 스펙 매니페스트와 스킬을 갱신한다.
# 필요: python3 + openpyxl, JDK 17+, ripple-core/target/ripple.jar
set -euo pipefail
cd "$(dirname "$0")/.."
python3 scripts/gen_sample_data.py
python3 scripts/gen_artifacts.py
python3 scripts/gen_backlog.py
python3 scripts/gen_knowledge.py
python3 scripts/gen_cr.py
python3 scripts/gen_docs.py
java -jar ripple-core/target/ripple.jar manifest --write
java -jar ripple-core/target/ripple.jar export-skill
