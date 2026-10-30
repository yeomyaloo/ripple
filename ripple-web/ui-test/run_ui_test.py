"""화면 테스트 한 번에 돌리기 (Windows·macOS·Linux 공통).

1) 임시 작업 폴더에 정답셋 15건 재생 → 대시보드에 보여 줄 세션 만들기 (work/ 는 건드리지 않음)
2) webapp-testing 스킬의 with_server.py 로 대시보드 서버를 띄우고 ui_checks.py 실행
3) 결과: docs/ui-test/ui-test-report.md, docs/screenshots/*.png

사전 준비: JDK 17+, ripple-core/target/ripple.jar 빌드, pip install playwright && python -m playwright install chromium
"""
import os
import socket
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAR = ROOT / "ripple-core" / "target" / "ripple.jar"
WITH_SERVER = ROOT / "skills" / "webapp-testing" / "scripts" / "with_server.py"
PORT = os.environ.get("RIPPLE_UI_PORT", "8787")


def main():
    if not JAR.exists():
        sys.exit(f"{JAR} 가 없습니다. 먼저 빌드하세요 (README '빠른 시작').")
    with socket.socket() as s:
        if s.connect_ex(("127.0.0.1", int(PORT))) == 0:
            sys.exit(f"포트 {PORT} 를 이미 다른 프로그램(이전 대시보드 등)이 쓰고 있습니다. 끄고 다시 실행하세요. "
                     "다른 포트: RIPPLE_UI_PORT=8899")
    work = Path(tempfile.mkdtemp(prefix="ripple-ui-"))
    java = ["java", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-jar", str(JAR)]
    print(f"[1/2] 정답셋 재생 → {work}")
    subprocess.run(java + ["replay", "all", "--root", str(ROOT), "--work", str(work)], check=True,
                   stdout=subprocess.DEVNULL)
    server = " ".join(f'"{a}"' if " " in a else a for a in
                      java + ["dashboard", "--root", str(ROOT), "--work", str(work), "--port", PORT])
    if os.name != "nt":
        server = "exec " + server  # 셸 대신 java 가 직접 서버 프로세스가 되게 → 테스트 후 확실히 종료
    print("[2/2] 대시보드 실행 + 화면 테스트")
    r = subprocess.run([sys.executable, str(WITH_SERVER), "--server", server, "--port", PORT, "--timeout", "60",
                        "--", sys.executable, str(Path(__file__).with_name("ui_checks.py")),
                        "--base", f"http://127.0.0.1:{PORT}", "--out", str(ROOT)], cwd=ROOT)
    if os.name == "nt":
        # Windows 는 셸(cmd)만 종료되고 java 가 남을 수 있다 → 이번 임시 폴더로 띄운 java 만 골라 종료
        subprocess.run(["powershell", "-NoProfile", "-Command",
                        "Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | "
                        f"Where-Object {{ $_.CommandLine -like '*{work.name}*' }} | "
                        "ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"], check=False)
    sys.exit(r.returncode)


if __name__ == "__main__":
    main()
