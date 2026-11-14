#!/bin/bash
# 리플 있음/없음 실측 준비 — 정답이 없는 실험 폴더 두 개(sbA: 문서만, sbB: 문서+리플)와 실행 폴더를 만든다.
# 사용법: scripts/experiment/setup.sh [실험 폴더=work/experiment]   (리포 루트에서, ripple.jar 빌드 후)
#   다른 분석 대상: SRC_ROOT=realdata/petclinic CRS="CR-101 CR-102 CR-103" scripts/experiment/setup.sh work/experiment-petclinic
set -e
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
SRC=$(cd "${SRC_ROOT:-$ROOT}" && pwd)     # 분석 대상 (기본: 이 저장소의 가상 시스템)
EXP=$(mkdir -p "${1:-$ROOT/work/experiment}" && cd "${1:-$ROOT/work/experiment}" && pwd)
rm -rf "$EXP/sbA" "$EXP/sbB"; mkdir -p "$EXP/sbA/cr/cases" "$EXP/sbB/cr" "$EXP/runs"
for d in sample-project sample-artifacts knowledge sample-infra; do cp -r "$SRC/$d" "$EXP/sbA/"; done
cp "$SRC"/cr/cases/*.json "$EXP/sbA/cr/cases/"               # 정답셋(cr/gold)·가정치(cr/eval)는 복사하지 않는다
cp -r "$EXP/sbA/." "$EXP/sbB/"; cp -r "$SRC/ripple-spec" "$EXP/sbB/"; cp -r "$SRC/cr/template" "$EXP/sbB/cr/"
cp "$ROOT/ripple-core/target/ripple.jar" "$EXP/ripple.jar"; cp "$ROOT/scripts/experiment/A_FORMAT.md" "$EXP/"
cat > "$EXP/rip" <<RIP
#!/bin/bash
# 사용법: rip <작업폴더> <도구 이름> ['{json}' | @파일.json]
export LC_ALL=C.UTF-8          # 한글 인자가 깨지지 않게 (없으면 검색어가 깨져 결과 0건)
W=\$1; shift
exec java -jar "$EXP/ripple.jar" --root "$EXP/sbB" --work "\$W" tool "\$@" 2>/dev/null
RIP
chmod +x "$EXP/rip"
for c in ${CRS:-CR-001 CR-005 CR-007 CR-016 CR-019}; do for n in $(seq 1 ${REPEAT:-3}); do mkdir -p "$EXP/runs/A-$c-$n" "$EXP/runs/B-$c-$n/work"; done; done
echo "준비 완료: $EXP  (지시문: python3 scripts/experiment/prompt.py $EXP A CR-001 1)"
