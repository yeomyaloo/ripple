# -*- coding: utf-8 -*-
"""실행 검증용 압축 만들기 — python scripts/make-verify-package.py [팀번호(없으면 생략)] [팀명]

기획팀 추가 요청(실행 가능한 결과물·설치 방법·간략 운영 절차·로그인 정보)을 한 압축으로 만든다.
만드는 것: submission/out/[팀명]_실행검증.zip (팀번호가 있으면 앞에 붙음)
  00_먼저_읽어주세요.txt
  01_운영절차_[팀명].xlsx        ← submission/실행검증/운영절차_양식.xlsx 에 내용을 채움
  02_설치방법_[팀명].md          ← submission/실행검증/설치방법.md (설치·환경 설정·로그인·권한·문제 해결)
  04_AI분석_시연영상_[팀명].mp4  ← submission/실행검증/AI분석_시연영상.mp4 (AI가 실제로 분석하는 2분 영상)
  03_실행방법_[팀명].pdf         ← submission/실행검증/실행방법/ (여섯 가지 실행 방법을 그림으로, Edge 로 PDF 인쇄)
  대시보드_실행.bat · AI분석_시작.bat(실시간 AI 분석) · 점검_실행.bat · 초기화.bat
  ripple/                       ← 실행본 (저장소에 올린 파일 + runtime/ Java 실행 묶음 + 빌드된 ripple.jar)
"""
import json
import subprocess
import sys
import zipfile
from copy import copy
from pathlib import Path

import openpyxl
from openpyxl.styles import Alignment, Font

ROOT = Path(__file__).resolve().parent.parent
NO = sys.argv[1] if len(sys.argv) > 1 else ""
TEAM = sys.argv[2] if len(sys.argv) > 2 else "CR먹히조"
SRC = ROOT / "submission" / "실행검증"
OUT_DIR = ROOT / "submission" / "out"
OUT = OUT_DIR / f"{NO + '_' if NO else ''}{TEAM}_실행검증.zip"
SKIP_PREFIX = ("Claude outputs/", "work/", "submission/out/", "submission/실행검증/")

# 운영 절차 양식의 '작성 내용'(C열) — 행 번호: 내용
OPS = {
    5: "로컬 실행(설치 불필요) · 실행파일(bat) · CLI 모두 가능 — 웹 접속만 제외\n"
       "그림 안내: 03_실행방법 PDF (쪽 번호는 아래 괄호). 가진 것에 맞춰 하나 고르면 됨\n"
       "[공통] 압축을 모두 풀기 → 'Windows의 PC 보호' 창이 뜨면 '추가 정보' → '실행' (PDF 2쪽)\n"
       "방법 ① 화면만 보기 — '대시보드_실행.bat' 더블클릭 → 브라우저에 http://127.0.0.1:8787 → '시연 데이터 채우기'. 필요한 것 없음 (PDF 3~4쪽)\n"
       "방법 ② AI가 실제로 한 일 보기 — 화면 왼쪽 '실제 AI 분석' → Claude 원본 기록 17건. 필요한 것 없음 (PDF 5쪽)\n"
       "방법 ③ 채팅 Claude Code — 'AI분석_시작.bat' → 화면과 Claude Code가 함께 열리고 분석 시작. Claude Code 로그인 (PDF 6쪽, 채팅 쓰는 법 8쪽)\n"
       "방법 ④ 채팅 Claude Code 플러그인 — 'Claude플러그인_설치.bat' → 어느 폴더에서든 \"리플로 CR-001 분석해 줘\". 공개 저장소 불필요 (PDF 7쪽)\n"
       "방법 ⑤ 채팅 Claude 데스크톱 앱 — 'Claude데스크톱_연결.bat' → 앱 다시 켜기 (PDF 7쪽)\n"
       "방법 ⑥ API 키로 자동 분석 — 'API분석_실행.bat' (키는 숨겨서 입력, 저장 안 함). Claude API 키 (PDF 9쪽)\n"
       "방법 ⑦ CLI·개발자 — ripple\\runtime\\bin\\java.exe -jar ripple\\ripple-core\\target\\ripple.jar (dashboard·mcp·api·tool·verify), 결과 JSON, Java 라이브러리 (PDF 10쪽)\n"
       "③~⑥은 모두 리플(MCP)을 거쳐 분석하고, 화면 '요청함'의 '분석 중' 줄에 단계·거부·수정이 2초마다 반영\n"
       "웹 접속: 제외 — 고객 소스를 다루는 도구라 외부 서버를 운영하지 않고 PC 안에서만 동작",
    6: "OS: Windows 10/11 64비트 (macOS·Linux는 Java 17 설치 후 명령으로 실행)\n"
       "런타임: Java 17 — 압축 안 ripple\\runtime 에 포함, 설치 불필요 (Node·Python·Docker 불필요)\n"
       "브라우저: Edge 또는 Chrome · 계정·키·인터넷: 필요 없음 · 관리자 권한 불필요\n"
       "(선택) AI 분석: Claude Code 또는 Claude 데스크톱 앱 로그인(API 키 불필요), 또는 Claude API 키. 없으면 '실제 AI 분석' 메뉴의 기록 17건으로 확인\n"
       "권장 사양: 메모리 4GB 이상, 빈 디스크 200MB, 포트 8787",
    7: "해당 없음 (압축만 풀면 됨 — 압축 창 안에서 바로 실행하지 말 것)\n"
       "명령으로 실행할 때 (압축 푼 폴더에서):\n"
       "  cd ripple\n"
       "  runtime\\bin\\java.exe -jar ripple-core\\target\\ripple.jar dashboard --root .\n"
       "직접 빌드할 때만: cd ripple\\ripple-core → mvn package (JDK 17·Maven 3.9)",
    8: "설정할 것 없음 (.env 파일 없음). 선택 환경변수 — 값은 비움:\n"
       "· ANTHROPIC_API_KEY: 'API 방식' 자동 분석 때만 (없으면 그 버튼만 안내). API분석_실행.bat 은 숨겨서 입력받고 저장 안 함\n"
       "· RIPPLE_MODEL: API 방식 모델 바꿀 때 (기본 claude-sonnet-5-5)\n"
       "· RIPPLE_CONTRACT: FIXED(정액, 기본) / CHANGE_ORDER(유상 협의)\n"
       "· RIPPLE_BROWSER: PDF 만들 브라우저를 못 찾을 때 경로 지정\n"
       "모의 모드(기본): 키 없이 '시연 데이터 채우기' → 사람이 만든 정답으로 20건 분석을 채움 (AI 호출 없음)",
    9: "시작: '대시보드_실행.bat' 더블클릭 → 검은 창에 'Ripple 대시보드: http://127.0.0.1:8787' → 브라우저 자동 열림\n"
       "  (안 열리면 주소창에 http://127.0.0.1:8787 입력. 다른 포트: 대시보드_실행.bat --port 8788)\n"
       "종료: 검은 창 닫기 (또는 Ctrl+C)\n"
       "정상 확인: '점검_실행.bat' → 마지막 줄 '검증 통과' (그림: PDF 3쪽)",
    10: "로그인 없음 — 심사용 계정·비밀번호 없음\n"
        "이유: 실제 서버에 올리지 않고 내 PC(로컬)와 개인 AI 채팅 도구(Claude Code·Claude 데스크톱 앱)에서만 쓰도록 만들어, "
        "별도의 인증(로그인)·인가(권한) 기능은 구축하지 않음. 화면 서버는 내 PC(127.0.0.1)에만 열려 다른 PC에서 접속 불가\n"
        "필요하면 바로 구성 가능: 사내 계정 정보를 이용한 로그인 기능 추가, 역할별 인증·인가(사용자·관리자 메뉴 분리) 작업\n"
        "범위: 모든 메뉴를 그대로 보면 됨. 사용자 — 요청함·CR 목록·새 변경 요청·지식 문서·검토·승인 / "
        "관리자 — 왼쪽 '개발자' 아래 처리 기록·분석 규칙·품질 지표\n"
        "접근 통제: 외부 접속 차단, 분석 대상은 읽기만, 모든 제출·승인은 기록, 판정 변경은 사유 필수, "
        "AI로 넘기는 내용의 개인정보 자동 가림, 실제 사업 적용 시 보안 심의 후 PC 로그인·폴더 권한으로 제한\n"
        "Claude 로그인(방법 ③④⑤에만 필요)은 각자 Claude 계정으로 — 그림: PDF 8쪽",
    11: "① 첫 화면 '시연 데이터 채우기' → 요청함에 가상 변경요청 20건, 건마다 비용·위험·공수·반영일 한 줄\n"
        "② 'VIP 등급 만들어 주세요'(CR-001) 클릭 → 맨 위 결론(변경·공수 5.4~15.8 MD·반영 10/25~11/01·위험 상)\n"
        "③ '고칠 곳' 탭 → 11곳, 모두 소스 파일·줄 번호까지 확인됨(초록 점) / '비용·일정' 탭 → 위험 요인 점수, 항목별 공수 근거, 정액이면 '빼서 맞출 기능'\n"
        "④ '검토·승인' 탭 → 확정 공수 입력 → '승인' → '고객 보고서' → PDF·엑셀 내려받기\n"
        "(그림: PDF 3~5쪽)\n"
        "⑤ AI 확인: 왼쪽 '실제 AI 분석' → Claude가 실제로 낸 답 17건(채팅 실시간 2건 포함). CR-019는 리플이 거부한 이유와 고쳐서 통과한 과정까지\n"
        "   실시간: 'AI분석_시작.bat' → Claude Code가 CR-001 분석 → 요청함의 '분석 중' 줄을 누르면 단계·거부·수정이 2초마다 갱신\n"
        "   영상으로 보기: 압축 안 '04_AI분석_시연영상' (2분, Claude 계정 없이 AI 실제 분석 과정 확인)\n"
        "⑥ 사내 문서 검색(RAG) — 기밀 유출은 막고 새 사내 정보는 쌓기\n"
        "   · 찾기: 왼쪽 '지식 문서' → 계약서·요구사항·회의록·절차서 등 약 100건 → '검색해 보기'에 '개인정보 전화번호' → 원문 문장과 위치(파일·줄)가 그대로 나옴\n"
        "   · 새 정보 획득: '지식 문서'에 PDF·워드·엑셀·한글 파일 올리기 (예시: ripple\\sample-docs\\requirements.docx) → '확인 기다림' → 원본과 맞는지 보고 '승인' → 그때부터 분석 근거로 쓰임\n"
        "   · 유출 방지: 문서는 내 PC에만 저장, AI에는 검색된 문장만 전달, 주민번호·이메일·전화번호·지정한 고객사/담당자 이름은 자동 가림, 승인 안 한 문서는 검색 안 됨\n"
        "   · 근거 검사: AI가 문서에 없는 문장을 근거로 대면 리플이 거부 → 분석서의 모든 근거는 실제 사내 문서 원문",
    12: "① 대시보드 검은 창 닫기 → ② '초기화.bat' 더블클릭 → Y (ripple\\work 폴더만 지움: 분석 결과·승인 기록·올린 문서)\n"
        "③ 다시 '대시보드_실행.bat' → '시연 데이터 채우기'\n"
        "샘플 원본(소스·산출물·지식 문서)은 바뀌지 않아 몇 번이든 같은 결과로 재시연 가능",
    13: "· 'Windows의 PC 보호' 창 → '추가 정보' → '실행' (메일로 받은 파일 경고)\n"
        "· 브라우저 안 열림 → http://127.0.0.1:8787 직접 입력 · 포트 사용 중 → 대시보드_실행.bat --port 8788\n"
        "· .bat·PowerShell 실행이 막힘 → 3번 칸의 명령을 직접 입력\n"
        "· 첫 화면이 빔 → 정상, '시연 데이터 채우기' · PDF 안 됨 → Edge/Chrome 필요, 엑셀·인쇄(Ctrl+P)로 대체\n"
        "· 검은 창 한글 깨짐 → 화면에는 영향 없음 · Claude Code가 리플 도구를 못 찾음 → 'AI분석_시작.bat' 다시 실행\n"
        "· 자세한 내용: 02_설치방법 문서 · 그림으로 보기: 03_실행방법 PDF",
    14: f"{TEAM} — 염휘주 (팀장, ES1팀), 김지연 (ES1팀) · 사내 메일·메신저",
}
# 운영 절차 양식의 '비고'(D열) — 채팅·명령으로 실행할 수 있는 방법의 프롬프트
NOTES = {
    5: "[방법 ③ Claude Code] AI분석_시작.bat 이 아래 문장을 미리 넣어 줌:\n"
       "  리플 화면 켜 줘. 그다음 리플로 CR-001 변경요청의 영향도를 분석해 줘. 단계가 끝날 때마다 한 줄로 알려 줘.\n"
       "[방법 ④ 플러그인 · ⑤ 데스크톱 앱] 채팅에 입력:\n"
       "  리플 화면 켜 줘\n"
       "  리플로 CR-001 분석해 줘\n"
       "  리플로 분석해 줘: 장바구니에 담아 둔 상품 가격이 내려가면 회원에게 알림 메일을 보내 주세요\n"
       "[방법 ⑥ API] API분석_실행.bat 의 '요청:' 에 입력: CR-001 (또는 위 문장처럼 요청 그대로)\n"
       "[방법 ⑦ CLI] ripple 폴더에서:\n"
       "  runtime\\bin\\java.exe -jar ripple-core\\target\\ripple.jar tool ripple_list_crs \"{}\" --root .",
    11: "[③④⑤ 채팅으로 같은 시나리오]\n"
        "  리플로 CR-001 분석해 줘. 끝나면 무상·유상, 위험도, 공수, 반영일을 요약해 줘\n"
        "  리플에서 CR-001 분석서 보여 줘\n"
        "[⑥ 사내 문서(RAG)]\n"
        "  리플 지식 문서에서 '개인정보 전화번호' 관련 조항 찾아서 원문이랑 위치 알려 줘\n"
        "  리플 지식 문서에서 정액 계약 범위와 추가 비용 기준 찾아 줘\n"
        "  리플로 CR-005 분석해 줘. 근거는 지식 문서 원문 그대로 달아 줘",
    13: "[채팅에서 리플이 안 보일 때]\n"
        "  리플 도구 목록 보여 줘  → 17개가 나오면 연결 정상\n"
        "  리플 화면 켜 줘  → 화면 주소(http://127.0.0.1:8787~) 안내",
}
README_TXT = f"""리플(Ripple) 실행 검증 자료 — {TEAM}

처음이면 '03_실행방법_{TEAM}.pdf'부터 보세요. 그림을 보며 차례대로 따라 하면 됩니다.
AI가 실제로 분석하는 모습은 '04_AI분석_시연영상_{TEAM}.mp4'(2분)로 바로 볼 수 있습니다. (Claude 계정 없이)
(어떤 방법을 쓸지 고르기, 압축 풀기, 여섯 가지 실행 방법, 막힐 때)

1. 이 압축을 원하는 폴더에 모두 풉니다.
2. '대시보드_실행.bat'를 더블클릭합니다. (설치 불필요, 로그인 없음, 인터넷·키 불필요)
3. 브라우저에 '요청함' 화면이 열리면 '시연 데이터 채우기'를 누릅니다.
   브라우저가 안 열리면 주소창에 http://127.0.0.1:8787 을 입력합니다.

[쓰는 방법 — 가진 것에 맞춰 하나 고르세요]
  ① 화면만 보기 ............ 대시보드_실행.bat                     필요한 것 없음
  ② AI가 실제로 한 일 ...... 화면 왼쪽 메뉴 '실제 AI 분석'           필요한 것 없음 (Claude 원본 기록 17건)
  ③ 채팅 - Claude Code ..... AI분석_시작.bat                       Claude Code (API 키 불필요)
  ④ 채팅 - Claude Code 플러그인 .. Claude플러그인_설치.bat → Claude Code 다시 시작   Claude Code
       (설치하면 어느 폴더에서 Claude Code 를 열어도 리플을 씀. 채팅에 "리플 화면 켜 줘", "리플로 CR-001 분석해 줘")
  ⑤ 채팅 - Claude 데스크톱 앱 ... Claude데스크톱_연결.bat → 앱 다시 켜기   Claude 데스크톱 앱
  ⑥ API 키로 자동 분석 ...... API분석_실행.bat (키는 숨겨서 입력, 저장 안 함)   Claude API 키
  ⑦ 개발자 - 내 프로그램에서 불러 쓰기 ... ripple\examples (Java 라이브러리·명령줄 JSON·MCP 서버)
  채팅(③④⑤)·API(⑥)로 분석하면 화면 '요청함'에 '분석 중'으로 나타나고, 누르면 단계·거부·수정이 실시간으로 보입니다.

· 간략 운영 절차: 01_운영절차_{TEAM}.xlsx
· 설치 방법·환경 설정·로그인/권한·문제 해결: 02_설치방법_{TEAM}.md (메모장으로 열림)
· 정상 설치 확인: 점검_실행.bat → '검증 통과'
· 처음 상태로 되돌리기: 초기화.bat
· 실행본 전체(소스 포함): ripple 폴더
"""


def ops_xlsx(path):
    wb = openpyxl.load_workbook(SRC / "운영절차_양식.xlsx")
    ws = wb.active
    ws["A1"] = f"{NO + '. ' if NO else ''}{TEAM} — 간략 운영 절차 (A4 1~2쪽)"
    ws["A2"] = "리플(Ripple) · 변경요청 영향도 분석 · 로컬 실행(설치 불필요) · 로그인 없음 · 그림 안내는 03_실행방법 PDF, 자세한 내용은 02_설치방법 문서"
    base = ws["B5"]
    for r, txt in OPS.items():
        c = ws.cell(row=r, column=3, value=txt)
        c.font = Font(name=base.font.name, size=9)
        c.alignment = Alignment(wrap_text=True, vertical="top")
        c.border = copy(ws.cell(row=r, column=2).border)
        for col in (1, 2):
            ws.cell(row=r, column=col).alignment = Alignment(wrap_text=True, vertical="top")
        lines = sum(max(1, -(-len(s) // 62)) for s in txt.split("\n"))
        ws.row_dimensions[r].height = max(42, 13 * lines + 6)
    head = ws["C4"]
    d4 = ws.cell(row=4, column=4, value="비고 (프롬프트로 실행하는 방법)")
    d4.font, d4.fill, d4.border, d4.alignment = copy(head.font), copy(head.fill), copy(head.border), copy(head.alignment)
    for r in range(5, 15):
        d = ws.cell(row=r, column=4, value=NOTES.get(r))
        d.font = Font(name=base.font.name, size=9)
        d.alignment = Alignment(wrap_text=True, vertical="top")
        d.border = copy(ws.cell(row=r, column=3).border)
        if r in NOTES:
            lines = sum(max(1, -(-len(x) // 50)) for x in NOTES[r].split("\n"))
            ws.row_dimensions[r].height = max(ws.row_dimensions[r].height or 0, 13 * lines + 6)
    ws.column_dimensions["C"].width = 92
    ws.column_dimensions["D"].width = 60
    ws.page_setup.paperSize = ws.PAPERSIZE_A4
    ws.page_setup.orientation = "landscape"
    ws.page_setup.fitToWidth = 1
    ws.page_setup.fitToHeight = 2
    ws.sheet_properties.pageSetUpPr.fitToPage = True
    ws.print_title_rows = "4:4"
    ws.page_margins.left = ws.page_margins.right = 0.4
    ws.page_margins.top = ws.page_margins.bottom = 0.5
    wb.properties.creator = TEAM
    wb.properties.lastModifiedBy = TEAM
    wb.save(path)


def plugin_manifest():
    """압축 안 ripple 폴더를 Claude Code 플러그인 마켓으로 — /plugin marketplace add <폴더> → /plugin install ripple@ripple"""
    root = "${CLAUDE_PLUGIN_ROOT}"
    desc = ("변경요청(CR) 영향도 분석 — 채팅에서 분석하고 대시보드 화면에서 실시간으로 봅니다. "
            "AI 답은 리플이 매번 같은 기준으로 검사하고, 공수·위험도·일정은 규칙이 계산합니다. (가상 샘플, Windows)")
    plugin = {
        "name": "ripple", "displayName": "Ripple: 변경요청 영향도 분석", "version": "1.0.0", "description": desc,
        "author": {"name": TEAM},
        "keywords": ["impact-analysis", "change-request", "mcp", "harness"],
        "mcpServers": {"ripple": {
            "command": f"{root}/runtime/bin/java.exe",
            "args": ["-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-jar", f"{root}/ripple-core/target/ripple.jar",
                     "mcp", "--root", root]}},
    }
    market = {"name": "ripple", "owner": {"name": TEAM}, "description": "Ripple — 변경요청 영향도 분석 (MCP 서버 + 스킬 + 대시보드)",
              "plugins": [{"name": "ripple", "source": "./", "description": desc}]}
    return {"plugin.json": plugin, "marketplace.json": market}


def tracked():
    out = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"], capture_output=True, check=True).stdout
    return [p.decode("utf-8") for p in out.split(b"\0") if p]


def main():
    jar = ROOT / "ripple-core" / "target" / "ripple.jar"
    runtime = ROOT / "runtime"
    for need in (jar, runtime / "bin" / "java.exe", SRC / "운영절차_양식.xlsx", SRC / "설치방법.md"):
        if not need.exists():
            sys.exit(f"[오류] 없음: {need}")
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    ops = OUT_DIR / f"01_운영절차_{TEAM}.xlsx"
    ops_xlsx(ops)

    files = [p for p in tracked() if not p.startswith(SKIP_PREFIX) and (ROOT / p).is_file()]
    files += [p.relative_to(ROOT).as_posix() for p in sorted(runtime.rglob("*")) if p.is_file()]
    files.append("ripple-core/target/ripple.jar")

    if OUT.exists():
        OUT.unlink()
    with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        z.writestr("00_먼저_읽어주세요.txt", README_TXT.replace("\n", "\r\n").encode("utf-8-sig"))
        z.write(ops, ops.name)
        z.write(SRC / "설치방법.md", f"02_설치방법_{TEAM}.md")
        z.write(SRC / "실행방법" / "실행방법.pdf", f"03_실행방법_{TEAM}.pdf")
        z.write(SRC / "AI분석_시연영상.mp4", f"04_AI분석_시연영상_{TEAM}.mp4")
        for bat in ("대시보드_실행.bat", "AI분석_시작.bat", "Claude플러그인_설치.bat", "Claude데스크톱_연결.bat", "API분석_실행.bat",
                    "점검_실행.bat", "초기화.bat"):
            z.write(SRC / bat, bat)
        for p in files:
            z.write(ROOT / p, f"ripple/{p}")
        # ripple 폴더 자체가 Claude Code 플러그인(+마켓)이 되게 — 공개 저장소 없이 이 폴더에서 바로 설치
        for name, data in plugin_manifest().items():
            z.writestr(f"ripple/.claude-plugin/{name}", json.dumps(data, ensure_ascii=False, indent=2))
    size = OUT.stat().st_size / 1024 / 1024
    print(f"만듦: {OUT}  ({len(files) + 7}개 파일, {size:.1f}MB)")


if __name__ == "__main__":
    main()
