# -*- coding: utf-8 -*-
"""리플을 어떤 언어에서든 명령줄로 부르는 예제 (파이썬) — 결과는 JSON.

실행 (ripple 폴더에서):  python examples/python/ripple_cli_example.py
도구 이름·인자는 MCP·API 와 같다 (ripple-spec/tools.yaml, 17개). 세션은 --work 폴더에 저장되어 다음 호출로 이어진다.
"""
import json
import os
import subprocess
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))            # ripple 폴더
JAVA = os.path.join(ROOT, "runtime", "bin", "java.exe")
if not os.path.exists(JAVA):
    JAVA = "java"                                                    # 실행 묶음이 없으면 설치된 Java
JAR = os.path.join(ROOT, "ripple-core", "target", "ripple.jar")
WORK = tempfile.mkdtemp(prefix="ripple-cli-")                         # 분석 기록 폴더


def ripple(tool, **args):
    """리플 도구 하나를 부르고 JSON 결과를 돌려준다"""
    out = subprocess.run([JAVA, "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-jar", JAR,
                          "tool", tool, json.dumps(args, ensure_ascii=False), "--root", ROOT, "--work", WORK],
                         capture_output=True, text=True, encoding="utf-8", check=True)
    return json.loads(out.stdout)


crs = ripple("ripple_list_crs")
print(f"변경요청 {len(crs)}건, 첫 번째: {crs[0]['title']}")

s = ripple("ripple_start_session", crId="CR-005")
print(f"세션 {s['sessionId']} → 다음 단계 {s['phase']}")

c = ripple("ripple_impact_candidates", sessionId=s["sessionId"])
print("고칠 곳 후보 결과 항목:", ", ".join(list(c.keys())[:5]))

print("기록 폴더:", WORK)
