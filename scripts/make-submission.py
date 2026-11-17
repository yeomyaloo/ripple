# -*- coding: utf-8 -*-
"""제출 압축 만들기 — python scripts/make-submission.py [팀명]

만드는 것: submission/out/[팀명]_제출.zip
  01_보고자료/보고자료_리플_[팀명].pptx   ← submission/01_보고자료/ (기획실 지정 파일명)
  README_리플_[팀명].md, DEVLOG_리플_[팀명].md   ← submission/
  02_결과물/                         ← 저장소 (README 의 경로는 모두 이 폴더 기준)
      저장소에 올린 파일 전부 + runtime/ (설치 없이 실행용 Java) + ripple-core/target/ripple.jar
      빼는 것: .git(옛 기록), work/(실행 기록), Claude outputs/(예전 캡처), node_modules, 빌드 중간 파일
"""
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TEAM = sys.argv[1] if len(sys.argv) > 1 else "CR먹히조"
OUT_DIR = ROOT / "submission" / "out"
OUT = OUT_DIR / f"{TEAM}_제출.zip"
RESULT = "02_결과물"
SKIP_PREFIX = ("Claude outputs/", "work/", "submission/out/")


def tracked():
    out = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"], capture_output=True, check=True).stdout
    return [p.decode("utf-8") for p in out.split(b"\0") if p]


def main():
    jar = ROOT / "ripple-core" / "target" / "ripple.jar"
    runtime = ROOT / "runtime"
    sub = ROOT / "submission"
    deck = sub / "01_보고자료" / "보고자료_리플_CR먹히조.pptx"
    readme = sub / "README_리플_CR먹히조.md"
    devlog = sub / "DEVLOG_리플_CR먹히조.md"
    for need in (jar, runtime / "bin" / "java.exe", deck, readme, devlog):
        if not need.exists():
            sys.exit(f"[오류] 없음: {need}")

    files = [p for p in tracked() if not p.startswith(SKIP_PREFIX) and (ROOT / p).is_file()]
    files += [p.relative_to(ROOT).as_posix() for p in sorted(runtime.rglob("*")) if p.is_file()]
    files.append("ripple-core/target/ripple.jar")

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    if OUT.exists():
        OUT.unlink()
    with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        z.write(deck, f"01_보고자료/보고자료_리플_{TEAM}.pptx")
        z.write(readme, f"README_리플_{TEAM}.md")
        z.write(devlog, f"DEVLOG_리플_{TEAM}.md")
        for p in files:
            z.write(ROOT / p, f"{RESULT}/{p}")
    size = OUT.stat().st_size / 1024 / 1024
    print(f"만듦: {OUT}  ({len(files) + 3}개 파일, {size:.1f}MB)")


if __name__ == "__main__":
    main()
