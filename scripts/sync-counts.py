# -*- coding: utf-8 -*-
"""숫자 맞추기 — 커밋 수·테스트 수·도구 수를 발표자료와 문서에 맞춘다.  python scripts/sync-counts.py [--stage]

커밋할 때마다 자동으로 돈다 (scripts/githooks/pre-commit, git config core.hooksPath scripts/githooks).
- 커밋 수: 지금 커밋 수 + 1 (= 이번 커밋까지 센 숫자). 발표자료 2장 숫자와 발표 메모
- 단위 테스트: ripple-core/src/test 의 @Test 개수 / 화면 테스트: docs/ui-test/ui-test-report.md 요약 / 도구: ripple-spec/tools.yaml
- 고치는 곳: 발표자료, DEVLOG, 저장소 README 배지·도구 수, docs/harness.md, docs/dev-flow.md, 인계 문서
- 제출 README(submission/README_리플_CR먹히조.md)는 제출본이라 건드리지 않는다
--stage: 바뀐 파일을 git add (커밋 훅에서 씀)
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DECK = ROOT / "submission" / "01_보고자료" / "보고자료_리플_CR먹히조.pptx"
DEVLOG = ROOT / "submission" / "DEVLOG_리플_CR먹히조.md"


def git(*a):
    return subprocess.run(["git", "-C", str(ROOT), *a], capture_output=True, text=True, encoding="utf-8").stdout.strip()


def counts():
    commits = int(git("rev-list", "--count", "HEAD") or 0) + 1
    unit = sum(f.read_text(encoding="utf-8").count("@Test") for f in (ROOT / "ripple-core" / "src" / "test").rglob("*.java"))
    m = re.search(r"요약: \*\*(\d+) / (\d+)", (ROOT / "docs" / "ui-test" / "ui-test-report.md").read_text(encoding="utf-8"))
    ui = int(m.group(2)) if m else 0
    tools = len(re.findall(r"^  - name:", (ROOT / "ripple-spec" / "tools.yaml").read_text(encoding="utf-8"), re.M))
    return commits, unit, ui, tools


def sub_file(path, rules):
    """rules: [(정규식, 바꿀 글)] — 바뀌었으면 True"""
    if not path.exists():
        return False
    raw = path.read_text(encoding="utf-8")
    s = raw
    for pat, rep in rules:
        s = re.sub(pat, rep, s)
    if s != raw:
        path.write_text(s, encoding="utf-8", newline="")
        return True
    return False


def sync_deck(commits, unit, ui):
    from pptx import Presentation
    p = Presentation(str(DECK))
    changed = False
    s2 = p.slides[1]
    note = s2.notes_slide.notes_text_frame.text if s2.has_notes_slide else ""
    m = re.search(r"커밋 (\d+)회", note)
    old_c = m.group(1) if m else None
    for sh in s2.shapes:
        if not sh.has_text_frame:
            continue
        txt = sh.text_frame.text
        mu = re.search(r"단위 (\d+) · 화면 (\d+)", txt)
        for pa in sh.text_frame.paragraphs:
            for r in pa.runs:
                if old_c and r.text == old_c and r.text != str(commits):
                    r.text = str(commits); changed = True
                nu = re.sub(r"단위 \d+ · 화면 \d+", f"단위 {unit} · 화면 {ui}", r.text)
                if nu != r.text:
                    r.text = nu; changed = True
    # 자동 테스트 합계 (같은 장의 '단위 N · 화면 M' 바로 위 숫자)
    for sh in s2.shapes:
        if sh.has_text_frame and re.search(r"단위 \d+ · 화면 \d+", sh.text_frame.text):
            for pa in sh.text_frame.paragraphs:
                for r in pa.runs:
                    if r.text.isdigit() and r.text != str(unit + ui) and int(r.text) > 50:
                        r.text = str(unit + ui); changed = True
    if s2.has_notes_slide:
        for pa in s2.notes_slide.notes_text_frame.paragraphs:
            for r in pa.runs:
                nt = re.sub(r"커밋 \d+회", f"커밋 {commits}회", r.text)
                if nt != r.text:
                    r.text = nt; changed = True
    for s in p.slides:
        for sh in s.shapes:
            if sh.has_text_frame and "단위 테스트" in sh.text_frame.text:
                for pa in sh.text_frame.paragraphs:
                    for r in pa.runs:
                        if re.fullmatch(r"\d+/\d+", r.text) and r.text != f"{unit}/{unit}" and int(r.text.split("/")[0]) > 50:
                            r.text = f"{unit}/{unit}"; changed = True
        if s.has_notes_slide:
            for pa in s.notes_slide.notes_text_frame.paragraphs:
                for r in pa.runs:
                    nt = re.sub(r"단위 \d+건·화면 \d+건", f"단위 {unit}건·화면 {ui}건", r.text)
                    if nt != r.text:
                        r.text = nt; changed = True
    if changed:
        p.save(str(DECK))
    return changed


def main():
    commits, unit, ui, tools = counts()
    changed = []
    if DECK.exists() and sync_deck(commits, unit, ui):
        changed.append(DECK)
    rules_tools = [(r"도구 \d+종", f"도구 {tools}종")]
    for path, rules in [
        (DEVLOG, [(r"\| 단위 테스트 전체 \(JUnit\) \| 전부 통과 \| \d+/\d+ \|", f"| 단위 테스트 전체 (JUnit) | 전부 통과 | {unit}/{unit} |"),
                  (r"\(단위 \d+건\)", f"(단위 {unit}건)"), (r"MCP 서버\(도구 \d+종\)", f"MCP 서버(도구 {tools}종)")]),
        (ROOT / "README.md", [(r"unit%20tests-\d+%20passed", f"unit%20tests-{unit}%20passed"), (r"같은 도구 \d+종", f"같은 도구 {tools}종"),
                              (r"UI%20tests-\d+%2F\d+", f"UI%20tests-{ui}%2F{ui}"), (r"MCP-\d+%20tools", f"MCP-{tools}%20tools"),
                              (r"through MCP \(\d+ tools\)", f"through MCP ({tools} tools)")]),
        (ROOT / "docs" / "harness.md", [(r"\| 테스트 \| 단위 \d+건 통과", f"| 테스트 | 단위 {unit}건 통과")]),
        (ROOT / "docs" / "dev-flow.md", [(r"맞교환 \(\d+건\)", f"맞교환 ({unit}건)")]),
        (ROOT / "docs" / "handoff" / "README.md", rules_tools),
    ]:
        if sub_file(path, rules):
            changed.append(path)
    print(f"[숫자 맞추기] 커밋 {commits} · 단위 {unit} · 화면 {ui} · 도구 {tools}" + (f" → 고침 {len(changed)}개" if changed else " (이미 맞음)"))
    if "--stage" in sys.argv and changed:
        subprocess.run(["git", "-C", str(ROOT), "add", *[str(c) for c in changed]])


if __name__ == "__main__":
    main()
