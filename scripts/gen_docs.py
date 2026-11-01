"""가상 운영·설계 문서 생성 — 리플 분석이 근거로 쓰는 '현장 문서'를 채운다. 모두 가상.

sample-artifacts/ (xlsx, ID 로 정확히 조회)
  interface-definition.xlsx  인터페이스 정의서 — 외부 연계 4건 (관련 프로그램·배치·방화벽)
  batch-jobs.xlsx            배치 작업 목록 — 4건 (주기·서버·프로그램·요구사항)
  cr-register.xlsx           CR 관리대장 — 과거 CR(완료) + 이번 CR(접수)
  timesheet.xlsx             투입 실적(타임시트) — 과거 CR 별 역할·인원 MD (과거 CR 실적과 합계 일치)
knowledge/ (지식 검색 대상, YAML 머리말)
  design/      아키텍처 정의서 · 데이터 표준 사전
  incidents/   장애 이력 10건 (영향 프로그램·화면·구성요소·연계·배치)
  security/    연간 보안 점검 결과서 · 취약점 공지 3건 (영향 버전 범위)
  procedures/  배포 절차서 · 작업계획서·되돌리기 양식 · DB 작업 절차 · 개발 표준

계약 단가표·SLA 와 회의록 추가분은 gen_knowledge.py 에 있다 (같은 폴더를 그 스크립트가 다시 만들기 때문).
고정 내용이라 다시 실행해도 같은 결과(셀 내용 기준).
"""
import re
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "sample-artifacts"
K = ROOT / "knowledge"
HEAD = PatternFill("solid", fgColor="DDE7F3")


def save(name, sheet, header, rows, widths):
    wb = Workbook()
    ws = wb.active
    ws.title = sheet
    ws.append(header)
    for c in ws[1]:
        c.font = Font(bold=True)
        c.fill = HEAD
    for r in rows:
        ws.append(list(r))
    for i, w in enumerate(widths, start=1):
        ws.column_dimensions[chr(64 + i)].width = w
    for row in ws.iter_rows(min_row=2):
        for c in row:
            c.alignment = Alignment(wrap_text=True, vertical="top")
    wb.properties.creator = "ripple"
    wb.save(ART / name)
    print("written", name, len(rows), "rows")


def fm(meta):
    lines = ["---"]
    for k, v in meta.items():
        if isinstance(v, list):
            lines.append(f"{k}: [{', '.join(str(x) for x in v)}]")
        elif isinstance(v, str) and (":" in v or v.startswith("[") or v.startswith("*") or re.fullmatch(r"\d{4}-\d{2}-\d{2}", v)):
            lines.append(f'{k}: "{v}"')
        else:
            lines.append(f"{k}: {v}")
    lines.append("---")
    return "\n".join(lines)


def doc(folder, meta, body):
    d = K / folder
    d.mkdir(parents=True, exist_ok=True)
    meta = {"status": "approved", "baseline": "v1.0", **meta}
    (d / f"{meta['id']}.md").write_text(fm(meta) + "\n\n# " + meta["title"] + "\n\n" + body.strip() + "\n", encoding="utf-8")


# ====================================================================== 설계·연계 (xlsx)
INTERFACES = [
    ("IF-001", "결제 승인", "송신", "결제대행사(PG)", "HTTPS REST (JSON)", "실시간", "CardPaymentGateway, PaymentService", "", "FW-005, FW-105",
     "응답 제한 10초, 실패 시 1회 재시도. 규격 변경은 대행사 공문으로 통보"),
    ("IF-002", "결제 취소", "송신", "결제대행사(PG)", "HTTPS REST (JSON)", "실시간", "PaymentService, CancelService", "", "FW-005, FW-105",
     "부분 취소 미지원 (전체 취소만)"),
    ("IF-003", "배송 조회", "수신", "택배사", "HTTPS REST (JSON)", "실시간 (화면 조회 시)", "DeliveryService, DeliveryController", "", "FW-008",
     "택배사 API 키는 운영 설정에서 관리"),
    ("IF-004", "일 매출 전송", "송신", "회계 시스템", "SFTP (CSV)", "매일 05:00", "StatService, StatMapper.xml", "BAT-004", "FW-009",
     "전날 결제완료·취소 합계. 실패 시 운영자 재전송"),
]
save("interface-definition.xlsx", "인터페이스", ["인터페이스ID", "이름", "방향", "상대 시스템", "방식", "주기", "관련 프로그램", "관련 배치", "방화벽 정책", "비고"],
     INTERFACES, [12, 14, 8, 16, 18, 16, 36, 10, 14, 44])

BATCHES = [
    ("BAT-001", "월 등급 재산정", "매월 1일 02:00", "PRD-BAT-01", "GradeService, MemberMapper.xml", "REQ-MBR-005", "", "약 20분 · 실패 시 다음 날 재실행"),
    ("BAT-002", "로그인 이력 삭제", "매일 03:00", "PRD-BAT-01", "LoginService, LoginHistMapper.xml", "REQ-LGN-002", "", "90일 지난 이력 삭제"),
    ("BAT-003", "일별 매출 집계", "매일 01:00", "PRD-BAT-01", "StatService, StatMapper.xml", "REQ-STA-002", "", "통계 화면 일별 매출의 원천"),
    ("BAT-004", "회계 매출 전송", "매일 05:00", "PRD-BAT-01", "StatService, StatMapper.xml", "REQ-STA-002", "IF-004", "BAT-003 완료 후 실행"),
]
save("batch-jobs.xlsx", "배치", ["배치ID", "이름", "주기", "실행 서버", "관련 프로그램", "관련 요구사항", "관련 인터페이스", "비고"],
     BATCHES, [10, 18, 16, 12, 34, 14, 14, 36])


# ====================================================================== CR 관리대장·타임시트 (과거 CR 문서에서)
def read_past():
    out = []
    for p in sorted((K / "past-crs").glob("PCR-*.md")):
        text = p.read_text(encoding="utf-8")
        meta = dict(re.findall(r"^(\w+): (.*)$", text.split("---")[1], re.M))
        out.append(meta)
    return out


PAST = read_past()
ROLE_SPLIT = {  # 변경유형 → 실제 투입 역할 비율 (가상 실적)
    "infra": [("INFRA", "가상인프라A", 0.55), ("QA", "가상테스터A", 0.25), ("PM", "가상PM", 0.20)],
    "app": [("DEV", "가상개발A", 0.40), ("DEV", "가상개발B", 0.25), ("QA", "가상테스터A", 0.22), ("PM", "가상PM", 0.13)],
}
INFRA_TYPES = {"SECURITY_PATCH", "INFRA_UPGRADE", "INFRA_CONFIG", "NETWORK_POLICY", "INFRA_CAPACITY"}
register = []
sheet = []
for m in PAST:
    types = [t.strip() for t in m["changeTypes"].strip("[]").split(",")]
    draft = m["status"] == "draft"
    md = None if draft else float(m["actualMd"])
    register.append((m["id"], m["title"].strip('"'), ", ".join(types), m["updated"], "보류(초안)" if draft else "완료",
                     "" if draft else md, m["risk"], "" if draft else int(m["defectsAfter"])))
    if draft:
        continue
    split = ROLE_SPLIT["infra" if set(types) & INFRA_TYPES else "app"]
    acc = 0.0
    for i, (role, person, share) in enumerate(split):
        v = round(md * share, 1) if i < len(split) - 1 else round(md - acc, 1)
        acc += v
        sheet.append((m["id"], m["updated"], person, role, v))
for p in sorted((ROOT / "cr/cases").glob("CR-*.json")):
    import json
    c = json.loads(p.read_text(encoding="utf-8"))
    register.append((c["crId"], c["title"], "", c["requestDate"], "접수 — 영향도 분석", "", "", ""))
save("cr-register.xlsx", "CR관리대장", ["CR 번호", "제목", "변경유형", "일자", "상태", "실적 MD", "사후 위험도", "반영 후 결함"],
     register, [14, 36, 36, 12, 18, 10, 10, 10])
save("timesheet.xlsx", "투입실적", ["CR 번호", "일자", "작업자", "역할", "MD"], sheet, [14, 12, 14, 8, 8])


# ====================================================================== 지식 문서 — 설계
for sub in ("design", "incidents", "security", "procedures"):
    (K / sub).mkdir(parents=True, exist_ok=True)
    for old in (K / sub).glob("*.md"):
        old.unlink()

doc("design", {"id": "ARCH-001", "type": "design", "updated": "2025-01-10", "title": "아키텍처 정의서 (발췌, 가상)"}, """
## 1. 구성
- 고객 → 부하분산(PRD-LB-01, SSL 통과) → 웹(nginx, TLS 종료, 2대) → WAS(Spring Boot 실행 jar, 내장 Tomcat, 2대) → DB(MySQL 주·대기 복제)
- 배치 서버(PRD-BAT-01)는 같은 소스의 서비스·SQL 을 쓰는 배치 실행본을 돌린다. 단독 구성이며 배치가 없는 시간대에 작업한다.

## 2. 외부 연계
- 결제대행사(PG) 승인·취소: WAS → 대행사 HTTPS (IF-001, IF-002). 응답 제한 10초.
- 택배사 배송 조회: WAS → 택배사 HTTPS (IF-003).
- 회계 시스템 일 매출 전송: 배치 → 회계 SFTP (IF-004, BAT-004).

## 3. 설계 원칙
- 코드값(등급·상태·결제수단)은 공통코드로 관리하고 화면 표시는 공통코드 명칭을 쓴다.
- 금액 계산(할인·적립·배송비)은 서비스 계층 한 곳에서만 한다.
- 운영 전용 설정(DB 접속·외부 키)은 저장소에 두지 않고 서버 설정 파일로 관리한다.
""")

doc("design", {"id": "DIC-001", "type": "design", "updated": "2025-01-10", "title": "데이터 표준 사전 (발췌, 가상)"}, """
| 표준 용어 | 영문 약어 | 데이터 형식 | 설명 |
|---|---|---|---|
| 회원 등급 | GRADE | VARCHAR(10) | BRONZE·SILVER·GOLD (공통코드 MEMBER_GRADE) |
| 주문 상태 | ORDER_STATUS | VARCHAR(20) | 공통코드 ORDER_STATUS |
| 결제 수단 | PAYMENT_METHOD | VARCHAR(20) | 공통코드 PAYMENT_METHOD |
| 금액 | AMT | DECIMAL(12,0) | 원 단위, 소수 없음 |
| 연락처 | PHONE | VARCHAR(20) | 개인정보 — 화면 표시 시 가운데 마스킹 |
| 등록 일시 | REG_DT | TIMESTAMP | 서버 시간(KST) |

- 새 코드값은 공통코드 등록과 CHECK 제약 변경을 함께 한다.
- 개인정보 항목(연락처·이메일)을 화면·엑셀에 추가하면 마스킹과 다운로드 이력 기록을 함께 검토한다.
""")

# ====================================================================== 지식 문서 — 장애 이력
INCIDENTS = [
    ("INC-2025-001", "결제 승인 지연으로 주문 실패", "2025-03-14", 2, 45, ["CardPaymentGateway", "PaymentService"], [], [], ["IF-001"], [],
     "결제대행사 응답이 30초까지 늘어 WAS 요청이 쌓였다.", "연계 응답 제한 10초·재시도 1회 적용. 결제 관련 변경 시 대행사 테스트 환경 시험 필수."),
    ("INC-2025-002", "주문 상세 할인 금액 중복 표시", "2025-04-02", 3, 0, ["DiscountPolicy", "OrderService"], ["SCR-ORD-002"], [], [], [],
     "등급 할인과 쿠폰 할인이 화면에서 두 번 빠져 보였다(결제 금액은 정상).", "금액 계산은 서비스 한 곳에서만 — 화면 계산 제거."),
    ("INC-2025-003", "월 등급 재산정 배치 시간 초과", "2025-06-01", 3, 120, ["GradeService", "MemberMapper"], [], [], [], ["BAT-001"],
     "회원 증가로 재산정 SQL 이 1시간을 넘겨 다음 배치와 겹쳤다.", "등급 기준·재산정 로직 변경 시 운영 규모 사본으로 수행 시간 측정."),
    ("INC-2025-004", "1회용 쿠폰 중복 사용", "2025-07-09", 3, 0, ["CouponService", "CouponMapper"], ["SCR-ORD-003"], [], [], [],
     "동시 주문에서 사용 여부 확인과 기록 사이에 틈이 있었다.", "사용 기록에 유일 제약 추가."),
    ("INC-2025-005", "DB 접속 풀 고갈로 전체 화면 지연", "2025-08-21", 1, 35, ["StatService", "StatMapper"], ["SCR-STA-001"], ["MYSQL57", "MYSQL_JDBC"], [], ["BAT-003"],
     "업무 시간에 집계 배치를 수동 재실행해 DB 접속이 모두 점유됐다.", "운영 DB 작업·배치 재실행은 점검 시간에만. 접속 풀 상한 30 유지."),
    ("INC-2025-006", "인증서 교체 후 일부 모바일 접속 오류", "2025-11-30", 2, 90, [], [], ["CERT_SHOP", "NGINX"], [], [],
     "새 인증서에 중간 인증서(체인)를 빠뜨렸다.", "인증서 교체 시 체인 확인(TC-SEC-003)과 구형 단말 접속 확인."),
    ("INC-2026-007", "동시 주문 시 재고 음수", "2026-01-15", 3, 0, ["StockService", "ProductMapper"], ["SCR-ORD-003"], [], [], [],
     "재고 확인과 차감이 따로 실행됐다.", "조건부 차감(재고 >= 수량)으로 변경."),
    ("INC-2026-008", "택배사 API 변경으로 배송 조회 실패", "2026-03-04", 3, 240, ["DeliveryService", "DeliveryController"], ["SCR-DLV-001"], [], ["IF-003"], [],
     "택배사가 응답 항목 이름을 바꿨는데 공지를 받지 못했다.", "외부 연계 규격 변경 공지 수신 담당 지정."),
    ("INC-2026-009", "회계 매출 전송 누락", "2026-05-02", 2, 0, ["StatService", "StatMapper"], [], [], ["IF-004"], ["BAT-004"],
     "집계 배치(BAT-003) 지연으로 전송 배치가 빈 파일을 보냈다.", "BAT-004 는 BAT-003 완료 확인 후 실행."),
    ("INC-2026-010", "통계 화면 응답 지연", "2026-08-11", 3, 0, ["StatMapper", "StatService"], ["SCR-STA-001"], [], [], ["BAT-003"],
     "일별 매출 조회가 집계 없이 원천 주문을 직접 읽었다.", "통계 조회는 집계 결과만 읽는다."),
]
for iid, title, date, sev, mins, progs, screens, comps, ifs, bats, cause, action in INCIDENTS:
    doc("incidents", {"id": iid, "type": "incident", "updated": date, "title": title, "occurred": date, "severity": sev,
                      "durationMinutes": mins, "programs": progs, "screens": screens, "components": comps, "interfaces": ifs,
                      "batches": bats}, f"""
- 발생일: {date} · 장애 등급: {sev}등급 · 서비스 영향 시간: {mins}분

## 원인
{cause}

## 재발 방지
{action}
""")

# ====================================================================== 지식 문서 — 보안
doc("security", {"id": "SEC-CHK-2025", "type": "security", "updated": "2025-11-10", "title": "연간 보안 점검 결과서 (발췌, 가상)",
                 "components": ["NGINX", "CERT_SHOP", "MYSQL57", "MYSQL_JDBC", "OPENSSL"]}, """
| 번호 | 점검 항목 | 결과 | 위험 | 조치 기한 |
|---|---|---|---|---|
| S-01 | 전송 구간 암호화 | 운영 웹 서버가 TLS 1.0·1.1 접속을 허용함 | 중 | 2026-11-30 |
| S-02 | 지원 종료 제품 | MySQL 5.7(2023-10 지원 종료), JDBC 드라이버 5.1 사용 | 상 | 2026-12-31 |
| S-03 | 지원 종료 제품 | OpenSSL 1.1.1(2023-09 지원 종료) 사용 | 중 | 2027-03-31 |
| S-04 | 인증서 관리 | 와일드카드 인증서 만료 예정(2026-11-30) | 중 | 2026-10-31 |
| S-05 | 관리자 화면 접근 | 관리자 화면 접속 IP 제한 없음 | 중 | 2027-03-31 |

- 위험 '상'은 연내, '중'은 다음 점검 전까지 조치한다.
- 조치 결과는 다음 정기 점검에서 다시 확인한다.
""")
ADVISORIES = [
    ("ADV-2026-031", "내장 Tomcat 원격 코드 실행 취약점 (가상)", "CVE-2026-31337", 9.8, "TOMCAT_EMBED", "10.1.0", "10.1.24", "10.1.25",
     "Spring Boot 3.2.6 이상(같은 메이저 패치)으로 올리면 내장 Tomcat 10.1.25 가 포함된다."),
    ("ADV-2026-012", "OpenSSL 서비스 거부 취약점 (가상)", "CVE-2026-1200", 7.5, "OPENSSL", "1.1.1a", "1.1.1w", "3.0.14",
     "1.1.1 계열은 지원이 끝나 3.0 계열로 올려야 한다."),
    ("ADV-2025-077", "MySQL 5.7 지원 종료 공지 (가상)", "", 0, "MYSQL57", "5.7.0", "5.7.44", "8.0",
     "5.7 은 보안 패치가 나오지 않는다. 8.0 이상으로 업그레이드한다."),
]
for aid, title, cve, cvss, comp, a, b, fixed, note in ADVISORIES:
    meta = {"id": aid, "type": "security", "updated": "2026-10-15" if aid.startswith("ADV-2026") else "2025-10-31", "title": title,
            "component": comp, "affectedFrom": a, "affectedTo": b, "fixedIn": fixed}
    if cve:
        meta["cve"] = cve
        meta["cvss"] = cvss
    doc("security", meta, f"""
- 대상 구성요소: {comp}
- 영향 버전: {a} ~ {b}
- 해결 버전: {fixed}{f'''
- {cve} · CVSS {cvss}''' if cve else ''}

## 조치
{note}
""")

# ====================================================================== 지식 문서 — 절차·표준
doc("procedures", {"id": "PRC-001", "type": "procedure", "updated": "2025-02-01", "title": "운영 배포 절차서 (발췌, 가상)"}, """
## 1. 사전 준비
- 변경관리위원회(매주 목) 승인을 받고, 고객사에 3영업일 전 작업을 공지한다.
- 검증 환경(STG)에서 같은 산출물로 시험을 끝낸다.

## 2. 반영
- 운영 반영은 정기 점검 시간(일요일 02:00~05:00)에 한다.
- WAS 는 부하분산에서 한 대를 빼고 배포·재기동·점검한 뒤 다시 넣고, 나머지 한 대를 같은 방법으로 반영한다.
- 배치 서버는 배치가 돌지 않는 시간대에 반영한다.

## 3. 확인과 되돌리기
- 반영 후 주요 화면 점검(스모크 시험)을 하고 결과를 기록한다.
- 이상이 있으면 직전 산출물로 되돌리고 원인을 기록한다.
""")
doc("procedures", {"id": "PRC-002", "type": "procedure", "updated": "2025-02-01", "title": "작업계획서·되돌리기 계획 양식 (가상)"}, """
## 작업계획서 항목
1. 작업 개요 (CR 번호, 목적)
2. 대상 서버·구성요소·방화벽 정책
3. 작업 순서와 예상 시간
4. 서비스 영향 (중단 여부·시간, 공지 대상)
5. 되돌리기 계획 (판단 기준, 순서, 소요 시간)
6. 작업 후 확인 항목과 담당자

- 운영 서비스 중단이 있는 작업은 고객사 사전 승인을 받는다.
""")
doc("procedures", {"id": "PRC-003", "type": "procedure", "updated": "2025-03-01", "title": "운영 DB 작업 절차 (가상)"}, """
- 운영 DB 작업 전 전체 백업을 받고 복원 시험을 한다.
- 메이저 업그레이드는 운영 규모 사본으로 리허설을 두 번 한다.
- 대기 서버를 먼저 작업하고 복제 정상 확인 후 전환한다. 전환 중 짧은 중단을 공지한다.
- 배치 재실행과 대량 데이터 작업은 점검 시간에만 한다.
""")
doc("procedures", {"id": "STD-001", "type": "procedure", "updated": "2025-01-15", "title": "개발 표준 (발췌, 가상)"}, """
- 코드값을 소스에 하드코딩하지 않는다. 공통코드를 쓰고, 불가피하면 상수 한 곳에 둔다.
- 화면 문구에 정책 값(금액·기간)을 직접 쓰지 않는다. 정책 상수를 화면에 넘겨 표시한다.
- 외부 연계 호출은 응답 제한 시간과 재시도 횟수를 설정한다.
- 개인정보 항목을 내려받기에 넣으면 마스킹과 다운로드 이력 기록을 함께 구현한다.
- SQL 변경 시 운영 규모 데이터로 실행 계획을 확인한다.
""")

(K / "README.md").write_text("""# knowledge/ — 지식 검색(RAG) 대상 문서 (가상)

| 폴더 | 유형(type) | 내용 |
|---|---|---|
| past-crs/ | past-cr | 과거 CR 이력 — 요청·실적 MD·사후 위험도·반영 후 결함·회고 |
| glossary/ | glossary | 업무 용어 ↔ 코드·DB 용어 |
| minutes/ | minutes | 협의 회의록 |
| contracts/ | contract | 계약 조항 · SLA · 단가표 |
| design/ | design | 아키텍처 정의서 · 데이터 표준 사전 |
| incidents/ | incident | 장애 이력 — 영향 프로그램·화면·구성요소·연계·배치 (리플이 영향 범위와 겹치는 장애를 찾아 보여 줌) |
| security/ | security | 보안 점검 결과서 · 취약점 공지(영향 버전 범위 — 리플이 운영 환경 버전과 대조) |
| procedures/ | procedure | 배포 절차서 · 작업계획서 양식 · DB 작업 절차 · 개발 표준 |

- 문서마다 YAML 머리말(메타데이터) 필수 — 규칙: `ripple-spec/knowledge-schema.yaml`
- `status: approved` 문서만 검색 색인에 들어간다 (`draft` 는 제외)
- 요구사항 기준선·인터페이스·배치·CR 관리대장·타임시트는 여기 넣지 않는다 — `sample-artifacts/` 에서 ID 로 정확히 조회
- 모두 가상 데이터. 재생성: `python scripts/gen_knowledge.py` → `python scripts/gen_docs.py`
""", encoding="utf-8")
print("docs:", len(INCIDENTS), "incidents,", len(ADVISORIES) + 1, "security, 4 procedures, 2 design")
