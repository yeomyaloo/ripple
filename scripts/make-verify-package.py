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
    5: "로컬 실행(설치 불필요). 실행파일(bat)과 명령줄(CLI)도 됩니다. 웹 접속 주소는 따로 두지 않았습니다.\n"
       "그림 안내는 03_실행방법 PDF에 있습니다(쪽 번호는 괄호). 가진 것에 맞춰 하나만 고르면 됩니다.\n"
       "[공통] 압축을 모두 푼 뒤 실행합니다. 'Windows의 PC 보호' 창이 뜨면 '추가 정보'를 누르고 '실행'을 누릅니다. (PDF 2쪽)\n"
       "영상: 압축 안 '04_AI분석_시연영상'에서 AI가 분석하는 모습을 2분 동안 봅니다. 필요한 것 없음\n"
       "방법 ① 화면만 보기: '대시보드_실행.bat'을 두 번 누르고, 열린 화면에서 '시연 데이터 채우기'를 누릅니다. 필요한 것 없음 (PDF 3~4쪽)\n"
       "방법 ② AI가 실제로 한 일 보기: 화면 왼쪽 '실제 AI 분석'에서 AI 분석 원본 기록 17건을 봅니다. 필요한 것 없음 (PDF 5쪽)\n"
       "방법 ③ Claude Code 채팅: 'AI분석_시작.bat'을 누르면 화면과 Claude Code가 함께 열리고 분석이 시작됩니다. Claude 계정 필요 (PDF 6쪽, 채팅 쓰는 법 8쪽)\n"
       "방법 ④ Claude Code 플러그인: 'Claude플러그인_설치.bat'으로 한 번 설치하면 어느 폴더에서든 \"리플로 CR-001 분석해 줘\"라고 말하면 됩니다 (PDF 7쪽)\n"
       "방법 ⑤ Claude 데스크톱 앱: 'Claude데스크톱_연결.bat'을 누르고 앱을 다시 켭니다 (PDF 7쪽)\n"
       "방법 ⑥ API 키로 자동 분석: 'API분석_실행.bat'을 누르고 키를 넣습니다. 키는 화면에 안 보이고 저장하지 않습니다 (PDF 9쪽)\n"
       "방법 ⑦ 명령줄·개발자용: 다른 프로그램에서 리플을 불러 씁니다. 명령은 3번 칸, 예제는 ripple\\examples 폴더 (PDF 10쪽)\n"
       "③~⑥ 어느 방법이든 AI의 답은 리플을 거쳐야만 들어가고, 화면 '요청함'의 '분석 중' 줄에 진행 상황이 2초마다 보입니다.\n"
       "웹 접속은 제외: 고객 소스를 다루는 도구라 외부 서버에 올리지 않고 내 PC에서만 돌게 했습니다.",
    6: "운영체제: Windows 10/11 64비트 (macOS·Linux는 Java 17을 설치한 뒤 명령으로 실행)\n"
       "필요한 프로그램: 없음. 실행에 필요한 Java 17이 압축 안 ripple\\runtime에 들어 있습니다\n"
       "브라우저: Edge 또는 Chrome. 인터넷·계정·관리자 권한 모두 필요 없습니다\n"
       "AI로 새로 분석할 때만: Claude 계정(Claude Code나 Claude 데스크톱 앱) 또는 Claude API 키. 없으면 '실제 AI 분석' 메뉴의 기록 17건과 영상으로 확인합니다\n"
       "권장 사양: 메모리 4GB 이상, 빈 디스크 200MB",
    7: "설치할 것 없음. 압축만 풀면 됩니다 (압축 창 안에서 바로 실행하지 마세요)\n"
       "bat이 막혀 명령으로 실행할 때 (압축 푼 폴더에서 차례로):\n"
       "  cd ripple\n"
       "  runtime\\bin\\java.exe -jar ripple-core\\target\\ripple.jar dashboard --root .\n"
       "소스에서 다시 만들 때만: cd ripple\\ripple-core 다음 mvn package (JDK 17, Maven 3.9)",
    8: "설정할 것 없음 (.env 파일 없음). 필요할 때만 쓰는 환경변수 (값은 적지 않음):\n"
       "· ANTHROPIC_API_KEY: 방법 ⑥ API 자동 분석에만 씀. API분석_실행.bat이 숨겨서 입력받고 저장하지 않음\n"
       "· RIPPLE_MODEL: 방법 ⑥에서 쓸 AI 모델을 바꿀 때 (기본 claude-sonnet-5-5)\n"
       "· RIPPLE_CONTRACT: 계약 방식. FIXED는 금액이 정해진 정액 계약(기본), CHANGE_ORDER는 바뀔 때마다 비용을 협의하는 계약\n"
       "· RIPPLE_BROWSER: 보고서 PDF를 만들 브라우저를 못 찾을 때 그 위치를 적음\n"
       "모의(mock) 모드: 따로 설정 없이 기본입니다. '시연 데이터 채우기'는 AI를 부르지 않고, 사람이 미리 만든 정답 20건을 리플로 다시 계산해 채웁니다",
    9: "시작: '대시보드_실행.bat'을 두 번 누르면 검은 창이 뜨고 브라우저가 저절로 열립니다\n"
       "접속 주소: http://127.0.0.1:8787 (브라우저가 안 열리면 주소창에 직접 입력. 이미 쓰는 번호면 대시보드_실행.bat --port 8788)\n"
       "종료: 검은 창을 닫습니다\n"
       "정상인지 확인: '점검_실행.bat'을 누르고 마지막 줄에 '검증 통과'가 나오면 정상 (PDF 3쪽)",
    10: "로그인 없음. 심사용 계정과 비밀번호도 없습니다\n"
        "이유: 실제 서버에 올리지 않고 내 PC와 개인 AI 채팅 도구(Claude Code, Claude 데스크톱 앱)에서만 쓰도록 만들어서, "
        "로그인(인증)과 사용자별 권한(인가) 기능은 따로 만들지 않았습니다. 화면은 내 PC(127.0.0.1)에서만 열리고 다른 PC에서는 들어올 수 없습니다\n"
        "필요하면 바로 만들 수 있음: 사내 계정으로 로그인하는 기능, 역할에 따라 메뉴를 나누는 권한 기능\n"
        "볼 수 있는 범위: 모든 메뉴를 그대로 보면 됩니다. 일반 사용자는 요청함·CR 목록·새 변경 요청·지식 문서·검토·승인, "
        "관리자는 왼쪽 '개발자' 아래 처리 기록·분석 규칙·품질 지표\n"
        "자료 보호: 외부 접속 차단, 분석 대상 소스는 읽기만 함, 모든 제출과 승인은 기록, 판정을 바꾸려면 사유 필수, "
        "AI에게 넘기는 글의 개인정보는 자동으로 가림. 실제 사업에 쓸 때는 보안 심의를 거쳐 PC 로그인과 폴더 권한으로 막을 예정\n"
        "Claude 로그인(방법 ③④⑤에만 필요)은 각자 자기 Claude 계정으로 합니다 (PDF 8쪽)",
    11: "리플의 목적은 분석을 빨리 끝내는 것이 아니라, 누가 몇 번 분석해도 같은 결론이 나오고 놓치는 곳이 없게 하는 것입니다. 아래 순서로 확인합니다. (그림: PDF 3~5쪽)\n"
        "① 첫 화면에서 '시연 데이터 채우기'를 누르면 가상 변경요청 20건이 채워집니다. 건마다 비용·위험도·공수·반영일이 한 줄로 보입니다\n"
        "② 'VIP 등급 만들어 주세요'(CR-001)를 누르면 맨 위에 결론이 나옵니다: 변경(유상), 공수 5.4~15.8 MD(1명이 하루에 하는 일의 양), 반영 10/25~11/01, 위험도 상\n"
        "③ '고칠 곳' 탭에서 고칠 곳 11곳을 소스 파일과 줄 번호까지 확인합니다. '비용·일정' 탭에서는 위험 요인 점수와 공수 근거를 봅니다\n"
        "④ '검토·승인' 탭에서 담당자가 공수를 확정하고 '승인'을 누른 뒤, '고객 보고서'를 PDF·엑셀로 내려받습니다\n"
        "⑤ 같은 결과가 나오는지: 왼쪽 '실제 AI 분석' 맨 위에서 같은 요청을 3번씩 분석했을 때 리플이 있고 없고의 차이를 봅니다\n"
        "   (실측 30번: 무상·유상 판정이 바뀐 요청 1건→0건, 고칠 곳 목록이 매번 같은 정도 74%→89%, 없는 파일·줄을 근거로 댄 수 5번→0번)\n"
        "⑥ AI가 틀렸을 때: 같은 화면의 CR-019 기록에서 리플이 AI의 답을 돌려보낸 이유와, AI가 고쳐서 통과한 과정을 봅니다\n"
        "   새로 분석하는 모습은 'AI분석_시작.bat'(Claude 계정 필요)이나 압축 안 영상(2분)으로 봅니다\n"
        "⑦ 사내 문서로 근거 찾기: 왼쪽 '지식 문서'에 계약서·요구사항·회의록·사내 표준 등 약 100건이 있습니다\n"
        "   · 찾기: '검색해 보기'에 '개인정보 전화번호'를 넣으면 원문 문장과 위치(파일·줄)가 그대로 나옵니다\n"
        "   · 새 문서 넣기: PDF·워드·엑셀·한글 파일을 올리고(예: ripple\\sample-docs\\requirements.docx), 원본과 맞는지 보고 '승인'하면 그때부터 분석 근거로 쓰입니다\n"
        "   · 기밀 보호: 문서는 내 PC에만 있고, AI에게는 검색된 문장만 넘어갑니다. 주민번호·이메일·전화번호·지정한 고객사/담당자 이름은 자동으로 가리고, 승인하지 않은 문서는 검색되지 않습니다\n"
        "   · 근거 검사: AI가 문서에 없는 문장을 근거로 대면 리플이 돌려보냅니다. 그래서 분석서의 근거는 모두 실제 문서 원문입니다",
    12: "① 대시보드 검은 창을 닫습니다\n"
        "② '초기화.bat'을 두 번 누르고 Y를 입력합니다 (ripple\\work 폴더만 지웁니다: 분석 결과, 승인 기록, 올린 문서)\n"
        "③ 다시 '대시보드_실행.bat'을 누르고 '시연 데이터 채우기'를 누릅니다\n"
        "샘플 원본(소스·문서)은 바뀌지 않으므로 몇 번을 해도 같은 결과로 다시 시연할 수 있습니다",
    13: "· 'Windows의 PC 보호' 창: 메일로 받은 파일이라 뜨는 경고입니다. '추가 정보'를 누르고 '실행'\n"
        "· 브라우저가 안 열림: 주소창에 http://127.0.0.1:8787 입력\n"
        "· '이미 쓰는 번호' 안내: 이미 켜져 있는 것입니다. 브라우저에서 위 주소로 들어가거나 대시보드_실행.bat --port 8788\n"
        "· 회사 정책으로 bat이 막힘: 3번 칸의 명령을 명령 창에 직접 입력\n"
        "· 첫 화면이 비어 있음: 정상입니다. '시연 데이터 채우기'를 누르세요\n"
        "· 보고서 PDF가 안 만들어짐: Edge나 Chrome이 필요합니다. 엑셀이나 인쇄(Ctrl+P)로 대신할 수 있습니다\n"
        "· 검은 창의 한글이 깨짐: 화면에는 영향 없습니다\n"
        "· Claude Code가 리플을 못 찾음: 'AI분석_시작.bat'을 다시 실행\n"
        "· 더 자세한 내용은 02_설치방법 문서, 그림은 03_실행방법 PDF",
    14: f"{TEAM}: 염휘주 (팀장, ES1팀), 김지연 (ES1팀) / 사내 메일·메신저",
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
       "[방법 ⑦ 명령줄] ripple 폴더에서 (변경요청 목록 받아 보기):\n"
       "  runtime\\bin\\java.exe -jar ripple-core\\target\\ripple.jar tool ripple_list_crs \"{}\" --root .",
    11: "[③④⑤ 채팅으로 같은 시나리오]\n"
        "  리플로 CR-001 분석해 줘. 끝나면 무상·유상, 위험도, 공수, 반영일을 요약해 줘\n"
        "  리플에서 CR-001 분석서 보여 줘\n"
        "[⑤ 같은 결과가 나오는지]\n"
        "  리플로 CR-007 분석해 줘  (여러 번 시켜도 무상·유상 판정과 고칠 곳이 같은지 '실제 AI 분석'과 비교)\n"
        "[⑦ 사내 문서로 근거 찾기]\n"
        "  리플 지식 문서에서 '개인정보 전화번호' 관련 조항 찾아서 원문이랑 위치 알려 줘\n"
        "  리플 지식 문서에서 정액 계약 범위와 추가 비용 기준 찾아 줘\n"
        "  리플로 CR-005 분석해 줘. 근거는 지식 문서 원문 그대로 달아 줘",
    13: "[채팅에서 리플이 안 보일 때]\n"
        "  리플 도구 목록 보여 줘  → 17개가 나오면 연결 정상\n"
        "  리플 화면 켜 줘  → 화면 주소(http://127.0.0.1:8787~) 안내",
}
README_TXT = f"""리플(Ripple) 실행 검증 자료 — {TEAM}

리플은 고객의 변경 요청을 누가 몇 번 분석해도 같은 결론이 나오고, 고칠 곳과 위험을 놓치지 않게 돕는 도구입니다.
AI(Claude)가 답을 쓰면 리플이 원문과 대조해 검사하고, 공수와 날짜는 리플이 정해진 규칙으로 계산합니다.

처음이면 '03_실행방법_{TEAM}.pdf'부터 보세요. 그림을 보며 차례대로 따라 하면 됩니다.
AI가 실제로 분석하는 모습은 '04_AI분석_시연영상_{TEAM}.mp4'(2분)로 바로 볼 수 있습니다. (Claude 계정 없이)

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

· 채팅에 붙여 넣을 문장 모음 (방법 ③~⑦): 05_프롬프트_모음_{TEAM}.md (메모장으로 열림)
· 간략 운영 절차: 01_운영절차_{TEAM}.xlsx
· 설치 방법·환경 설정·로그인/권한·문제 해결: 02_설치방법_{TEAM}.md (메모장으로 열림)
· 정상 설치 확인: 점검_실행.bat → '검증 통과'
· 처음 상태로 되돌리기: 초기화.bat
· 실행본 전체(소스 포함): ripple 폴더
"""


def _rows(txt, width):
    """칸 폭(엑셀 글자 단위)에 들어가는 줄 수 — 한글은 영문의 약 1.8배 폭 (9pt 기준)."""
    n = 0
    for line in txt.split("\n"):
        w = sum(1.0 if ord(ch) < 128 else 1.8 for ch in line) * 0.9
        n += max(1, -(-int(w) // int(width - 2)))
    return n


COL_W = {"A": 13, "B": 24, "C": 80, "D": 52}


def ops_xlsx(path):
    wb = openpyxl.load_workbook(SRC / "운영절차_양식.xlsx")
    ws = wb.active
    ws["A1"] = f"{NO + '. ' if NO else ''}{TEAM} — 간략 운영 절차 (A4 1~2쪽)"
    ws["A2"] = "리플(Ripple): 고객의 변경 요청을 누가 몇 번 분석해도 같은 결론이 나오고 놓치는 곳이 없게 하는 영향도 분석 도구. 내 PC에서 설치 없이 실행, 로그인 없음. 그림 안내는 03_실행방법 PDF, 자세한 내용은 02_설치방법 문서"
    base = ws["B5"]
    for r, txt in OPS.items():
        c = ws.cell(row=r, column=3, value=txt)
        c.font = Font(name=base.font.name, size=9)
        c.alignment = Alignment(wrap_text=True, vertical="top")
        c.border = copy(ws.cell(row=r, column=2).border)
        for col in (1, 2):
            ws.cell(row=r, column=col).alignment = Alignment(wrap_text=True, vertical="top")
        guide = str(ws.cell(row=r, column=2).value or "")
        lines = max(_rows(txt, COL_W["C"]), _rows(guide, COL_W["B"]))
        ws.row_dimensions[r].height = max(30, round(13 * lines + 14))
    head = ws["C4"]
    d4 = ws.cell(row=4, column=4, value="비고 (프롬프트로 실행하는 방법)")
    d4.font, d4.fill, d4.border, d4.alignment = copy(head.font), copy(head.fill), copy(head.border), copy(head.alignment)
    for r in range(5, 15):
        d = ws.cell(row=r, column=4, value=NOTES.get(r))
        d.font = Font(name=base.font.name, size=9)
        d.alignment = Alignment(wrap_text=True, vertical="top")
        d.border = copy(ws.cell(row=r, column=3).border)
        if r in NOTES:
            ws.row_dimensions[r].height = max(ws.row_dimensions[r].height or 0, 12 * _rows(NOTES[r], COL_W["D"]) + 6)
    for col, w in COL_W.items():
        ws.column_dimensions[col].width = w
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
        z.write(ROOT / "PROMPTS.md", f"05_프롬프트_모음_{TEAM}.md")
        for bat in ("대시보드_실행.bat", "AI분석_시작.bat", "Claude플러그인_설치.bat", "Claude데스크톱_연결.bat", "API분석_실행.bat",
                    "점검_실행.bat", "초기화.bat"):
            z.write(SRC / bat, bat)
        for p in files:
            z.write(ROOT / p, f"ripple/{p}")
        # ripple 폴더 자체가 Claude Code 플러그인(+마켓)이 되게 — 공개 저장소 없이 이 폴더에서 바로 설치
        for name, data in plugin_manifest().items():
            z.writestr(f"ripple/.claude-plugin/{name}", json.dumps(data, ensure_ascii=False, indent=2))
    size = OUT.stat().st_size / 1024 / 1024
    print(f"만듦: {OUT}  ({len(files) + 8}개 파일, {size:.1f}MB)")


if __name__ == "__main__":
    main()
