# -*- coding: utf-8 -*-
"""Claude Code 플러그인 묶음 만들기 — python scripts/make-plugin.py [깃허브 계정/저장소]

만드는 것: submission/out/ripple-plugin/  (이 폴더를 그대로 공개 저장소로 올리면 됨)
심사위원·동료는 Claude Code 에서 두 줄이면 설치된다:
  /plugin marketplace add <계정>/ripple-plugin
  /plugin install ripple@ripple-plugin
설치하면 Claude Code 가 리플 MCP 서버(도구 17개)와 사용 설명(스킬)을 저절로 등록한다. 채팅에 "리플 화면 켜 줘" 하면 대시보드가 열린다.

들어가는 것: 실행 파일(ripple.jar), Java 실행 묶음(runtime, Windows), 규칙(ripple-spec), 가상 샘플 데이터·지식 문서·정답셋,
실제 AI 분석 기록(docs/experiment/runs). 빼는 것: 개발 기록(.git), 제출 문서, 공개 오픈소스 실측 데이터, 화면 소스, 실행 기록(work).
"""
import json
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPO = sys.argv[1] if len(sys.argv) > 1 else "yeomyaloo/ripple-plugin"
OUT = ROOT / "submission" / "out" / "ripple-plugin"
SKIP = ("Claude outputs/", "work/", "submission/", "realdata/", "ripple-web/", ".mcp.json.example", ".claude/", "skills/webapp-testing/", "bin/", ".claude-plugin/")
VERSION = "1.0.0"


def tracked():
    out = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"], capture_output=True, check=True).stdout
    return [p.decode("utf-8") for p in out.split(b"\0") if p]


def main():
    jar = ROOT / "ripple-core" / "target" / "ripple.jar"
    runtime = ROOT / "runtime"
    for need in (jar, runtime / "bin" / "java.exe"):
        if not need.exists():
            sys.exit(f"[오류] 없음: {need}")
    if OUT.exists():   # 이미 저장소로 만든 폴더면 .git 은 남기고 내용만 새로
        for p in OUT.iterdir():
            if p.name != ".git":
                shutil.rmtree(p) if p.is_dir() else p.unlink()
    OUT.mkdir(parents=True, exist_ok=True)

    n = 0
    for rel in tracked():
        if rel.startswith(SKIP) or rel == "README.md":
            continue
        src = ROOT / rel
        if src.is_file():
            dst = OUT / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
            n += 1
    shutil.copytree(runtime, OUT / "runtime", dirs_exist_ok=True)
    (OUT / "ripple-core" / "target").mkdir(parents=True, exist_ok=True)
    shutil.copy2(jar, OUT / "ripple-core" / "target" / "ripple.jar")

    owner = REPO.split("/")[0]
    root = "${CLAUDE_PLUGIN_ROOT}"
    plugin = {
        "name": "ripple",
        "displayName": "Ripple: 변경요청 영향도 분석",
        "version": VERSION,
        "description": "변경요청(CR) 한두 문장을 넣으면 AI가 고칠 곳·무상/유상·위험도·공수·반영일을 분석하고, 리플이 매번 같은 기준으로 검사·계산합니다. 채팅에서 분석하고 대시보드 화면에서 실시간으로 봅니다. (가상 샘플 데이터 포함, Windows)",
        "author": {"name": "CR먹히조", "url": f"https://github.com/{owner}"},
        "homepage": f"https://github.com/{REPO}",
        "repository": f"https://github.com/{REPO}",
        "keywords": ["impact-analysis", "change-request", "mcp", "si", "harness"],
        "mcpServers": {
            "ripple": {
                "command": f"{root}/runtime/bin/java.exe",
                "args": ["-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-jar",
                         f"{root}/ripple-core/target/ripple.jar", "mcp", "--root", root],
            }
        },
    }
    market = {
        "name": REPO.split("/")[-1],
        "owner": {"name": "CR먹히조", "url": f"https://github.com/{owner}"},
        "description": "Ripple — 변경요청 영향도 분석 (MCP 서버 + 스킬 + 대시보드)",
        "plugins": [{"name": "ripple", "source": "./", "description": plugin["description"]}],
    }
    (OUT / ".claude-plugin").mkdir(exist_ok=True)
    (OUT / ".claude-plugin" / "plugin.json").write_text(json.dumps(plugin, ensure_ascii=False, indent=2), encoding="utf-8")
    (OUT / ".claude-plugin" / "marketplace.json").write_text(json.dumps(market, ensure_ascii=False, indent=2), encoding="utf-8")
    (OUT / ".gitignore").write_text("work/\n", encoding="utf-8")
    mkt = market["name"]
    (OUT / "README.md").write_text(f"""# Ripple (리플) — Claude Code 플러그인

변경요청(CR) 한두 문장을 넣으면 **AI가 고칠 곳·무상/유상·위험도·공수·반영일을 분석**하고, 리플이 그 답을 **매번 같은 기준으로 검사·계산**합니다.
AI가 답을 낼 때 반드시 리플의 제출 도구를 거치므로 검사를 건너뛸 수 없고, 공수·위험도·일정은 AI가 아니라 규칙이 계산합니다.

## 설치 (Claude Code 에서 두 줄)

```
/plugin marketplace add {REPO}
/plugin install ripple@{mkt}
```

설치 후 Claude Code 를 다시 시작하면 리플 도구 17개와 사용 설명(스킬)이 저절로 등록됩니다. Java·API 키는 필요 없습니다 (Java 실행 묶음 포함, Windows).

## 쓰는 법 — 채팅에 그냥 말하기

1. **"리플 화면 켜 줘"** → 브라우저에 대시보드가 열립니다 (http://127.0.0.1:8787)
2. **"리플로 CR-001 영향도 분석해 줘"** 또는 요청 문장 그대로: "골드 위에 VIP 등급 하나 더 생길 건데 어디 바뀌는지 찾아줘"
3. 화면 '요청함'의 **'분석 중'** 줄을 누르면 단계·리플이 돌려보낸 이유·수정이 2초마다 실시간으로 보입니다
4. 끝나면 화면에서 **검토·승인** → 고객 보고서 PDF·엑셀

AI 없이 보려면 화면에서 '시연 데이터 채우기'(사람이 만든 정답 20건), Claude가 실제로 분석한 원본 기록은 왼쪽 메뉴 '실제 AI 분석'.

## 들어 있는 것

- 리플 엔진·대시보드 (`ripple-core/target/ripple.jar`), Java 17 실행 묶음 (`runtime/`, Windows)
- 분석 규칙 (`ripple-spec/`) — 단계·자동 검사 10종·위험도·공수·일정 규칙
- **가상** 샘플: 회원·주문 관리 시스템 소스, 산출물 엑셀, 운영 서버 목록, 계약서·회의록·과거 요청, 변경요청 20건과 정답
- 모든 데이터는 가상입니다. 고객사 자료·개인정보는 없습니다.

## 다른 방법

- Claude 데스크톱 앱, API 키 자동 분석, 설치 없이 화면만 보기 등은 실행 검증 압축(`[팀번호]_CR먹히조_실행검증.zip`)의 bat 파일과 안내서를 참고하세요.
- macOS·Linux: 플러그인의 Java 경로가 Windows 용입니다. Java 17 을 설치하고 `java -jar ripple-core/target/ripple.jar mcp --root <이 폴더>` 로 직접 연결하세요.

CR먹히조 · AI 활용 업무혁신 콘테스트 출품작
""", encoding="utf-8")
    size = sum(p.stat().st_size for p in OUT.rglob("*") if p.is_file() and ".git" not in p.parts) / 1024 / 1024
    print(f"만듦: {OUT}  (파일 {n}개 + runtime + jar, {size:.1f}MB)")


if __name__ == "__main__":
    main()
