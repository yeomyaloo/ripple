"""지식 문서 수집(ripple ingest) 시험·시연용 가상 문서 만들기 → sample-docs/

여러 형식과 '읽기 어려운' 경우를 일부러 섞는다:
  2단 PDF(머리말·꼬리말·쪽번호·표, ToUnicode 없는 한글 CID 글꼴), Chrome 이 만든 PDF(Identity-H·ToUnicode, 기본 머리말·꼬리말),
  인쇄 제한 암호 PDF(열기 암호 없음 → 읽힘), 열기 암호 PDF(거절), xref 깨진 PDF, 잘린 PDF, 스캔 이미지 PDF,
  워드·엑셀(병합·날짜·수식·숨김 시트)·파워포인트(표·발표자 메모)·한글 HWPX·한글 HWP(5.0)·손상된 HWP·CSV(CP949)·확장자 잘못 붙은 파일.
모두 가상 데이터. 필요: pip install reportlab pypdf python-docx openpyxl python-pptx pillow, Chrome(또는 chrome-headless-shell)
"""
import datetime
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "sample-docs"
OUT.mkdir(exist_ok=True)

TOPICS = [("지체상금", "납품이 늦어지면 지연 일수마다 계약 금액의 1천분의 1을 지체상금으로 낸다."),
          ("비밀유지", "수행사는 업무 중 알게 된 발주처의 정보를 계약이 끝난 뒤 3년간 외부에 알리지 않는다."),
          ("보안 점검", "분기마다 취약점 점검을 하고 결과서를 발주처 보안 담당에게 제출한다."),
          ("산출물 납품", "변경 작업마다 화면설계서, 프로그램 목록, 시험 결과서를 갱신해 납품한다."),
          ("검수", "발주처는 납품 후 10영업일 안에 검수 결과를 알리며, 알리지 않으면 검수한 것으로 본다."),
          ("지식재산권", "유지보수 중 새로 만든 소스의 권리는 발주처에 귀속한다."),
          ("손해배상", "수행사의 고의나 중대한 과실로 손해가 나면 그 손해를 배상한다."),
          ("계약 해지", "어느 한쪽이 중요한 의무를 어기고 30일 안에 고치지 않으면 계약을 해지할 수 있다."),
          ("분쟁 해결", "분쟁은 먼저 협의로 풀고, 풀리지 않으면 발주처 소재지 법원에서 다툰다."),
          ("인력 교체", "핵심 인력을 바꿀 때는 2주 전에 알리고 동등 이상의 경력자로 바꾼다."),
          ("정기 점검", "매월 둘째 주 토요일 새벽에 정기 점검을 하며 서비스 중단을 미리 공지한다."),
          ("백업", "운영 데이터베이스는 매일 전체 백업을 하고 30일간 보관한다."),
          ("재해 복구", "재해 시 목표 복구 시간은 24시간, 목표 복구 시점은 하루 전으로 한다."),
          ("서비스 수준 보고", "매월 5영업일 안에 장애 건수, 처리 시간, 가용률을 보고한다."),
          ("개인정보 처리", "회원 개인정보는 암호화해 저장하고 접근 기록을 1년간 남긴다."),
          ("하도급", "하도급을 줄 때는 미리 서면 승인을 받는다. Interoperability requirements apply to the subcontractor-provided components."),
          ("교육", "새 기능을 반영하면 운영자 교육을 한 차례 한다."),
          ("문서 관리", "모든 산출물은 형상 관리 도구에 올리고 판번호를 붙인다."),
          ("변경 관리", "변경 요청은 CR 관리대장에 등록하고 영향도 분석 후 승인을 받아 착수한다."),
          ("성능 기준", "주요 화면의 응답 시간은 평시 3초 이내로 유지한다."),
          ("장애 등급", "1등급 장애는 전체 서비스 중단, 2등급은 주요 기능 중단을 말한다."),
          ("유지보수 시간", "평일 9시부터 18시까지 상주하며, 그 밖의 시간은 비상 연락으로 대응한다."),
          ("대가 지급", "유지보수 대가는 매월 말 검수 확인 후 다음 달 10일에 지급한다."),
          ("기타", "이 계약에 정하지 않은 사항은 관계 법령과 일반 상관례에 따른다.")]
TAIL = (" 이 조항은 시험을 위한 가상 문장이며, 긴 문장이 단 끝에서 줄바꿈되어도 검색이 되는지 확인하려고 덧붙인 설명이다."
        " 세부 기준은 부속서에 따르며, 부속서와 본문이 다르면 본문을 우선한다."
        " 양 당사자는 이 조항의 이행 상황을 분기 보고회에서 함께 점검하고, 고칠 점이 있으면 회의록에 남긴 뒤 다음 분기부터 반영한다.")


def chrome():
    for c in [os.environ.get("CHROME"), shutil.which("chrome-headless-shell"), shutil.which("chromium"), shutil.which("google-chrome"),
              "/opt/pw-browsers/chromium_headless_shell-1243/chrome-headless-shell-linux64/chrome-headless-shell",
              r"C:\Program Files\Google\Chrome\Application\chrome.exe"]:
        if c and Path(c).exists():
            return c
    sys.exit("Chrome 을 찾지 못했습니다 — 환경변수 CHROME 에 경로를 넣어 주세요")


def print_pdf(html, out, header_footer):
    with tempfile.TemporaryDirectory() as d:
        src = Path(d) / "page.html"
        src.write_text(html, encoding="utf-8")
        args = [chrome(), "--headless", "--no-sandbox", "--disable-gpu", f"--print-to-pdf={out}", src.as_uri()]
        if not header_footer:
            args.insert(-1, "--no-pdf-header-footer")
        subprocess.run(args, stderr=subprocess.DEVNULL, stdout=subprocess.DEVNULL, check=True)


def contract_pdf(out):
    from reportlab.lib import colors
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.cidfonts import UnicodeCIDFont
    from reportlab.platypus import BaseDocTemplate, Frame, FrameBreak, NextPageTemplate, PageTemplate, Paragraph, Spacer, Table, TableStyle
    pdfmetrics.registerFont(UnicodeCIDFont("HYSMyeongJo-Medium"))
    f = "HYSMyeongJo-Medium"
    body = ParagraphStyle("b", fontName=f, fontSize=10, leading=15, wordWrap="CJK")
    h2 = ParagraphStyle("h", fontName=f, fontSize=12.5, leading=18, spaceBefore=6)
    h1 = ParagraphStyle("t", fontName=f, fontSize=18, leading=24, alignment=1)
    w, h = A4
    m, gap = 50, 24
    cw = (w - 2 * m - gap) / 2

    def deco(c, doc):
        c.setFont(f, 8.5)
        c.setFillColor(colors.grey)
        c.drawString(m, h - 30, "가상 유지보수 계약서 — 대외비 아님(가상)")
        c.drawRightString(w - m, h - 30, "계약번호 VM-2025-001")
        c.drawCentredString(w / 2, 25, f"- {doc.page} -")

    first = PageTemplate("first", [Frame(m, h - 120, w - 2 * m, 70, id="t"), Frame(m, 50, cw, h - 180, id="l"), Frame(m + cw + gap, 50, cw, h - 180, id="r")], onPage=deco)
    rest = PageTemplate("rest", [Frame(m, 50, cw, h - 110, id="l2"), Frame(m + cw + gap, 50, cw, h - 110, id="r2")], onPage=deco)
    doc = BaseDocTemplate(str(out), pagesize=A4, pageTemplates=[first, rest], title="유지보수 계약서 (가상)")
    st = [Paragraph("유지보수 계약서 (가상)", h1), FrameBreak(), NextPageTemplate("rest")]
    base = [("목적", "이 계약은 발주처가 운영하는 가상 회원·주문 관리 시스템의 유지보수 범위와 조건을 정하는 것을 목적으로 한다."),
            ("하자보수", "① 수행사는 인수일로부터 12개월간 요구사항 기준선을 충족하지 못하는 결함을 무상으로 보수한다. ② 기준선에 정의된 기능의 오동작은 하자로 보며, 추가 비용을 청구하지 않는다."),
            ("변경 요청", "① 기준선 요구사항의 내용을 바꾸는 요청은 변경으로 보고, 소요 공수를 산정하여 별도 협의한다. ② 기준선에 없는 기능의 추가는 신규 개발로 보며, 견적을 거쳐 진행한다. 외부 기관·대행사 연계 작업의 공수는 상대방 일정과 규격에 따라 별도 협의한다.")]
    for i, (t, b) in enumerate(base + TOPICS):
        st += [Paragraph(f"제{i + 1}조 ({t})", h2), Paragraph(b + TAIL, body)]
    st += [Spacer(1, 8), Paragraph("별표 1. 역할별 단가 (가상)", h2)]
    tb = Table([["역할", "단가(원/MD)", "비고"], ["개발", "550,000", "야간·휴일 +50%"], ["테스트", "450,000", "-"], ["PM", "650,000", "긴급 +20%"]], colWidths=[50, 80, 95])
    tb.setStyle(TableStyle([("FONT", (0, 0), (-1, -1), f, 9), ("GRID", (0, 0), (-1, -1), 0.5, colors.grey)]))
    st.append(tb)
    doc.build(st)


def handbook_pdf(out):
    """긴 운영 안내서 — 한 단, 어절(띄어쓰기) 단위 줄바꿈, 장(章)마다 제목. 줄 잇기 띄어쓰기와 절 단위 색인 시험용."""
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.cidfonts import UnicodeCIDFont
    from reportlab.platypus import Paragraph, SimpleDocTemplate
    pdfmetrics.registerFont(UnicodeCIDFont("HYSMyeongJo-Medium"))
    f = "HYSMyeongJo-Medium"
    body = ParagraphStyle("b", fontName=f, fontSize=10.5, leading=16)            # 기본 줄바꿈 = 띄어쓰기 자리
    h2 = ParagraphStyle("h", fontName=f, fontSize=13.5, leading=20, spaceBefore=8)
    h1 = ParagraphStyle("t", fontName=f, fontSize=18, leading=24)
    st = [Paragraph("운영 안내서 (가상)", h1)]
    for i, (t, b) in enumerate(TOPICS):
        st += [Paragraph(f"제{i + 1}장 {t}", h2), Paragraph(b + TAIL, body),
               Paragraph(f"{t} 업무는 담당 부서가 월 단위로 실적을 정리하고, 예외가 생기면 운영 회의에 올려 처리 방향을 정한다.", body)]
    SimpleDocTemplate(str(out), pagesize=A4, title="운영 안내서 (가상)", leftMargin=56, rightMargin=56).build(st)


def main():
    from pypdf import PdfReader, PdfWriter
    contract = OUT / "contract-2col.pdf"
    contract_pdf(contract)
    handbook_pdf(OUT / "handbook-wordwrap.pdf")
    # Chrome 2단 지침 (ToUnicode·Identity-H) — 짧게
    html = ('<!doctype html><html lang=ko><meta charset=utf-8><title>가상 운영 지침</title><style>@page{size:A4;margin:20mm 16mm}'
            'body{font-family:"Noto Sans CJK KR","Malgun Gothic",sans-serif;font-size:10.5pt}.cols{column-count:2;column-gap:10mm}</style>'
            '<h1>가상 운영 지침</h1><div class=cols>')
    for i, (t, b) in enumerate(TOPICS[:14]):
        html += f"<h3>{i + 1}. {t}</h3><p>{b} 운영 담당자는 이 지침을 분기마다 다시 읽고, 바뀐 내용이 있으면 변경 이력에 남긴다.</p>"
    print_pdf(html + "</div>", OUT / "ops-guide-chrome.pdf", header_footer=False)
    # Chrome 기본 머리말·꼬리말(날짜·제목·파일 경로·쪽번호)이 붙은 회의록
    html = ('<!doctype html><html lang=ko><meta charset=utf-8><title>2026년 3월 운영 회의록</title><style>body{font-family:"Noto Sans CJK KR","Malgun Gothic",sans-serif;font-size:11pt}</style>'
            '<h1>2026년 3월 운영 회의록 (가상)</h1>')
    items = ["무료배송 기준 변경은 다음 달 프로모션 이후에 반영한다.", "정산팀과는 구두로 합의했으며 회의록으로 남긴다.", "주문 취소 기한 문구는 고객센터 안내와 맞춘다.",
             "보안 점검 지적 사항 중 TLS 설정은 이번 정기 점검 때 조치한다.", "배치 작업 실패 알림은 운영 담당 메신저로도 보낸다.", "연말 운영 변경 동결 기간은 12월 21일부터 1월 4일까지다."]
    for i in range(1, 41):
        html += f"<p>{i}. 결정 사항: {items[i % len(items)]} 담당: 가상PM{i % 3 + 1}.</p>"
    print_pdf(html, OUT / "minutes-chrome.pdf", header_footer=True)
    # 인쇄 제한 암호(열기 암호 없음) · 열기 암호
    for name, user in (("contract-print-locked.pdf", ""), ("contract-open-locked.pdf", "secret")):
        w = PdfWriter()
        for p in PdfReader(contract).pages:
            w.add_page(p)
        w.encrypt(user_password=user, owner_password="owner-only", algorithm="AES-256")
        w.write(OUT / name)
    b = contract.read_bytes()
    i = b.rfind(b"startxref")
    (OUT / "contract-broken-xref.pdf").write_bytes(b[:i] + b"startxref\n999999999\n%%EOF\n")
    (OUT / "contract-truncated.pdf").write_bytes(b[: int(len(b) * 0.55)])
    from PIL import Image, ImageDraw
    img = Image.new("L", (600, 840), 255)
    d = ImageDraw.Draw(img)
    d.rectangle([40, 40, 560, 160], outline=0)
    d.text((60, 80), "SCANNED PAGE (no text layer)", fill=0)
    img.save(OUT / "scanned.pdf", "PDF", resolution=72)
    # 워드
    import docx
    doc = docx.Document()
    doc.core_properties.title = "요구사항 정의서 (가상)"
    doc.add_heading("요구사항 정의서 (가상)", 0)
    doc.add_heading("1. 회원 등급", 1)
    doc.add_paragraph("회원 등급은 브론즈, 실버, 골드 3단계로 운영한다.")
    doc.add_paragraph("등급별 할인율은 실버 3%, 골드 5%로 한다.", style="List Bullet")
    t = doc.add_table(rows=3, cols=3)
    for r, row in enumerate([["요구사항 ID", "내용", "우선순위"], ["REQ-MBR-004", "회원 등급은 3단계로 운영한다", "상"], ["REQ-MBR-006", "등급별 할인율", "중"]]):
        for c, v in enumerate(row):
            t.rows[r].cells[c].text = v
    doc.add_heading("2. 주문", 1)
    doc.add_paragraph("주문 취소는 결제 후 7일 이내에만 가능하다.")
    doc.save(OUT / "requirements.docx")
    (OUT / "requirements-docx-named.pdf").write_bytes((OUT / "requirements.docx").read_bytes())
    # 엑셀 (병합 제목, 날짜, 수식(값 없음), 숨김 시트)
    import openpyxl
    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = "CR 대장"
    ws["A1"] = "CR 접수 대장 (가상)"
    ws.merge_cells("A1:E1")
    ws.append([])
    ws.append(["CR 번호", "제목", "요청일", "공수(MD)", "상태"])
    ws.append(["PCR-2025-001", "다이아 등급 신설", datetime.date(2025, 2, 2), 9.5, "완료"])
    ws.append(["PCR-2025-005", "네이버페이 연동", datetime.date(2025, 3, 10), 11, "완료"])
    ws.append(["PCR-2025-027", "회원 목록 엑셀 다운로드", datetime.date(2025, 6, 1), "=1.4*2", "진행"])
    ws2 = wb.create_sheet("담당")
    ws2.append(["이름", "역할"])
    ws2.append(["가상PM", "PM"])
    ws3 = wb.create_sheet("숨김")
    ws3.append(["보이면 안 되는 칸"])
    ws3.sheet_state = "hidden"
    wb.save(OUT / "cr-register.xlsx")
    # 파워포인트 (제목·목록·표·발표자 메모)
    from pptx import Presentation
    from pptx.util import Inches
    pr = Presentation()
    s1 = pr.slides.add_slide(pr.slide_layouts[1])
    s1.shapes.title.text = "운영 반영 절차 (가상)"
    s1.placeholders[1].text = "1. 변경 승인(CAB)\n2. 점검 시간 공지\n3. 반영 후 회귀 테스트"
    s1.notes_slide.notes_text_frame.text = "반영 전날 17시까지 작업계획서를 제출한다."
    s2 = pr.slides.add_slide(pr.slide_layouts[5])
    s2.shapes.title.text = "롤백 기준"
    tb = s2.shapes.add_table(3, 2, Inches(1), Inches(2), Inches(7), Inches(1.5)).table
    for r, row in enumerate([["지표", "롤백 기준"], ["결제 오류율", "1% 이상 10분 지속"], ["응답 시간", "평시의 3배 이상"]]):
        for c, v in enumerate(row):
            tb.cell(r, c).text = v
    pr.save(OUT / "release-procedure.pptx")
    # 한글 HWPX (최소 구조: 문단·표)
    sec = ('<?xml version="1.0" encoding="UTF-8"?><hs:sec xmlns:hs="http://www.hancom.co.kr/hwpml/2011/section" xmlns:hp="http://www.hancom.co.kr/hwpml/2011/paragraph">'
           '<hp:p><hp:run><hp:t>보안 점검 결과 보고 (가상)</hp:t></hp:run></hp:p>'
           '<hp:p><hp:run><hp:t>웹 서버의 TLS 1.0 사용을 중지하고 </hp:t></hp:run><hp:run><hp:t>TLS 1.2 이상만 허용한다.</hp:t></hp:run></hp:p>'
           '<hp:p><hp:run><hp:tbl><hp:tr><hp:tc><hp:subList><hp:p><hp:run><hp:t>항목</hp:t></hp:run></hp:p></hp:subList></hp:tc><hp:tc><hp:subList><hp:p><hp:run><hp:t>조치</hp:t></hp:run></hp:p></hp:subList></hp:tc></hp:tr>'
           '<hp:tr><hp:tc><hp:subList><hp:p><hp:run><hp:t>관리자 화면</hp:t></hp:run></hp:p></hp:subList></hp:tc><hp:tc><hp:subList><hp:p><hp:run><hp:t>접근 IP 제한</hp:t></hp:run></hp:p></hp:subList></hp:tc></hp:tr></hp:tbl></hp:run></hp:p>'
           '</hs:sec>')
    with zipfile.ZipFile(OUT / "security-check.hwpx", "w") as z:
        z.writestr("mimetype", "application/hwp+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("Contents/content.hpf", '<?xml version="1.0"?><opf:package xmlns:opf="http://www.idpf.org/2007/opf/"><opf:metadata><opf:title>보안 점검 결과 보고</opf:title></opf:metadata><opf:manifest><opf:item id="section0" href="Contents/section0.xml"/></opf:manifest><opf:spine><opf:itemref idref="section0"/></opf:spine></opf:package>')
        z.writestr("Contents/section0.xml", sec)
    (OUT / "timesheet-cp949.csv").write_bytes("날짜,이름,CR,시간\n2025-02-01,가상개발자,PCR-2025-001,8\n2025-02-02,가상개발자,\"PCR-2025-001, 회의\",6\n".encode("cp949"))
    (OUT / "broken.hwp").write_bytes(bytes.fromhex("D0CF11E0A1B11AE1") + b"\0" * 504)   # 머리만 있는 손상 파일
    (OUT / "ops-manual.hwp").write_bytes(hwp5([
        "가상 운영 지침서 (가상 문서 — 실제 회사·고객사와 무관)",
        "1. 목적",
        "이 문서는 가상 쇼핑몰 운영 중 변경요청을 반영할 때 지켜야 할 절차를 정한다.",
        "2. 반영 시간",
        "운영 반영은 평일 22시 이후에 한다.\t결제 기능 변경은 월말 정산일(매월 마지막 영업일)을 피한다.",
        "3. 점검",
        "※ 반영 전 회원 등급·주문 금액 계산을 테스트 서버에서 확인하고, 확인 결과를 변경요청서에 붙인다.",
    ]))
    for p in sorted(OUT.iterdir()):
        print(f"{p.stat().st_size:>8,}  {p.name}")


def hwp5(paras):
    """한글 97~2022 기본 형식(HWP 5.0) 시험 파일 — OLE 복합 문서에 FileHeader·DocInfo·BodyText/Section0 를 담는다.
    본문 문단 글(HWPTAG_PARA_TEXT)만 넣은 최소 구조라 리플의 HWP 읽기 시험용이다 (실제 한글로 만든 파일로도 따로 확인함)."""
    import struct
    import zlib

    def deflate(b):
        c = zlib.compressobj(9, zlib.DEFLATED, -15)   # 머리 없는 deflate (HWP 방식)
        return c.compress(b) + c.flush()

    def rec(tag, level, data):
        size = len(data)
        if size >= 0xFFF:
            return struct.pack("<II", tag | level << 10 | 0xFFF << 20, size) + data
        return struct.pack("<I", tag | level << 10 | size << 20) + data

    body = b""
    for t in paras:
        units = []
        for ch in t:
            if ch == "\t":   # 탭은 8글자짜리 조절 문자
                units += [9] + [0] * 6 + [9]
            else:
                units.append(ord(ch))
        units.append(13)      # 문단 끝
        text = struct.pack("<%dH" % len(units), *units)
        body += rec(0x10 + 50, 0, struct.pack("<IIHBB", len(units), 0, 0, 0, 0))   # PARA_HEADER (간단히)
        body += rec(0x10 + 51, 1, text)                                         # PARA_TEXT
    header = b"HWP Document File".ljust(32, b"\0") + struct.pack("<II", 0x05000300, 1)   # 버전 5.0.3.0, 압축
    header = header.ljust(256, b"\0")
    streams = [("FileHeader", header), ("DocInfo", deflate(b"")), ("Section0", deflate(body))]

    # 작은 스트림(4096 바이트 미만)은 미니 스트림에 64바이트 단위로 담는다
    mini, minifat, starts = b"", [], []
    for _, data in streams:
        n = max(1, -(-len(data) // 64))
        first = len(mini) // 64
        starts.append(first)
        mini += data.ljust(n * 64, b"\0")
        minifat += [first + i + 1 for i in range(n - 1)] + [-2]
    END, FATSECT = -2, -3
    mini_secs = -(-len(mini) // 512)
    minifat_bytes = struct.pack("<%di" % len(minifat), *minifat).ljust(512, b"\xff")
    # 섹터 배치: 0 = FAT, 1~2 = 목록(엔트리 5개), 3 = 미니 FAT, 4~ = 미니 스트림
    fat = [FATSECT, 2, END, END] + [5 + i if i < mini_secs - 1 else END for i in range(mini_secs)]
    fat_bytes = struct.pack("<%di" % len(fat), *fat).ljust(512, b"\xff")

    def entry(name, typ, left=-1, right=-1, child=-1, start=0, size=0):
        nm = (name + "\0").encode("utf-16-le") if name else b""
        return (nm.ljust(64, b"\0") + struct.pack("<HBBiii", len(nm), typ, 1, left, right, child)
                + b"\0" * 36 + struct.pack("<iII", start, size, 0))
    # 0 루트 · 1 BodyText(저장소) · 2 DocInfo · 3 FileHeader · 4 Section0 — 이름 길이 순 이진 트리
    d = (entry("Root Entry", 5, child=1, start=4, size=len(mini))
         + entry("BodyText", 1, left=2, right=3, child=4)
         + entry("DocInfo", 2, start=starts[1], size=len(streams[1][1]))
         + entry("FileHeader", 2, start=starts[0], size=len(streams[0][1]))
         + entry("Section0", 2, start=starts[2], size=len(streams[2][1])))
    d = d.ljust(1024, b"\0")
    hdr = bytes.fromhex("D0CF11E0A1B11AE1") + b"\0" * 16 + struct.pack("<HHHHH", 0x3E, 3, 0xFFFE, 9, 6) + b"\0" * 6
    hdr += struct.pack("<iiiIiiiii", 0, 1, 1, 0, 4096, 3, 1, -2, 0)
    hdr += struct.pack("<109i", *([0] + [-1] * 108))
    return hdr + fat_bytes + d + minifat_bytes + mini.ljust(mini_secs * 512, b"\0")


if __name__ == "__main__":
    main()
