"""실제 코드로 검증 — Spring PetClinic(공개 오픈소스, Apache 2.0)을 리플 분석 대상으로 준비한다.

소스 코드·화면·DB 스키마·다국어 메시지·테스트는 **실제(사람이 만든 공개 코드)**.
요구사항 기준선·화면 목록·변경요청·정답은 실제 코드의 동작을 읽고 정리한 것 (고객사 자료 아님).

준비:   git clone https://github.com/spring-projects/spring-petclinic.git realdata/petclinic-src
        git -C realdata/petclinic-src checkout 500158f7   (실측에 쓴 버전, 2026-09-29)
사용법: python scripts/gen_realdata_petclinic.py <PetClinic 소스 폴더>
결과:   realdata/petclinic/ — 리플 저장소와 같은 구조(ripple-spec · sample-project · sample-artifacts · knowledge · cr ...)
        java -jar ripple-core/target/ripple.jar --root realdata/petclinic ...
"""
import json
import re
import shutil
import sys
from pathlib import Path

from openpyxl import Workbook

ROOT = Path(__file__).resolve().parent.parent
SRC = Path(sys.argv[1]).resolve()
OUT = ROOT / "realdata" / "petclinic"
PKG = "src/main/java/org/springframework/samples/petclinic"


def save(name, header, rows):
    wb = Workbook()
    ws = wb.active
    ws.append(header)
    for r in rows:
        ws.append(list(r))
    wb.properties.creator = "ripple"
    wb.save(OUT / "sample-artifacts" / name)


def main():
    for d in ("sample-project", "sample-artifacts", "knowledge", "cr", "ripple-spec", "sample-infra"):
        shutil.rmtree(OUT / d, ignore_errors=True)
    (OUT / "sample-artifacts").mkdir(parents=True)
    # ── 실제 소스 (공개 오픈소스) — src·라이선스·안내만
    shutil.copytree(SRC / "src", OUT / "sample-project" / "src")
    for f in ("LICENSE.txt", "readme.md"):
        if (SRC / f).exists():
            shutil.copy(SRC / f, OUT / "sample-project" / f)

    # ── 규칙 원본은 리플 것을 그대로, 프로젝트 설정만 PetClinic 으로
    shutil.copytree(ROOT / "ripple-spec", OUT / "ripple-spec")
    (OUT / "ripple-spec" / "manifest.yaml").unlink()
    (OUT / "ripple-spec" / "project.yaml").write_text("""# 실제 코드 검증 — Spring PetClinic (공개 오픈소스, Apache 2.0)
version: "1.0"
name: Spring PetClinic (공개 오픈소스)
sourceRoot: sample-project
javaRoot: src/main/java
mapperDir: src/main/resources/mapper
templateDir: src/main/resources/templates
ddl: src/main/resources/db/h2/schema.sql
commonCodeData: src/main/resources/db/h2/data.sql
commonCodeTable: TB_COMMON_CODE
artifacts:
  requirements: sample-artifacts/requirements-baseline.xlsx
  screens: sample-artifacts/screen-design.xlsx
  programs: sample-artifacts/program-list.xlsx
  tables: sample-artifacts/table-definition.xlsx
  testcases: sample-artifacts/test-cases.xlsx
  rtm: sample-artifacts/rtm.xlsx
contract:
  type: CHANGE_ORDER
cr:
  cases: cr/cases
  gold: cr/gold
  eval: cr/eval/intent-keywords.json
knowledge: knowledge
infra:
  root: sample-infra
  inventory: inventory.yaml
work: work
""", encoding="utf-8")
    shutil.copytree(ROOT / "sample-infra", OUT / "sample-infra")       # 인프라 요청은 이번 검증 대상 아님 (색인만)
    (OUT / "knowledge" / "contracts").mkdir(parents=True)
    shutil.copy(ROOT / "knowledge" / "contracts" / "CON-MAINT-2025.md", OUT / "knowledge" / "contracts")  # 가상 유지보수 계약 조항
    shutil.copy(ROOT / "knowledge" / "README.md", OUT / "knowledge" / "README.md")
    (OUT / "cr" / "cases").mkdir(parents=True)
    (OUT / "cr" / "gold").mkdir(parents=True)
    shutil.copytree(ROOT / "cr" / "template", OUT / "cr" / "template")
    shutil.copytree(ROOT / "cr" / "eval", OUT / "cr" / "eval")

    # ── 요구사항 기준선 — 실제 동작을 읽고 정리 (근거: 소스 위치)
    reqs = [
        ("REQ-OWN-001", "소유자", "소유자 검색", "성(last name)으로 소유자를 검색하고, 결과는 한 쪽에 5건씩 보여 준다. 한 명이면 바로 상세로 간다."),
        ("REQ-OWN-002", "소유자", "소유자 등록·수정", "이름, 성, 주소, 도시, 전화번호를 입력해 등록·수정한다. 모든 칸은 필수다."),
        ("REQ-OWN-003", "소유자", "전화번호 형식", "전화번호는 숫자 10자리로 입력한다."),
        ("REQ-OWN-004", "소유자", "소유자 상세", "소유자 기본 정보와 반려동물 목록, 반려동물별 방문 이력을 보여 준다."),
        ("REQ-PET-001", "반려동물", "반려동물 등록·수정", "반려동물의 이름, 생년월일, 종류를 입력해 등록·수정한다."),
        ("REQ-PET-002", "반려동물", "반려동물 입력 검증", "이름과 생년월일은 필수이고, 같은 소유자 안에서 이름이 겹칠 수 없으며, 생년월일은 미래일 수 없다."),
        ("REQ-PET-003", "반려동물", "반려동물 종류", "반려동물 종류는 등록된 종류 목록에서 고른다."),
        ("REQ-VIS-001", "방문", "방문 등록", "반려동물별로 방문 날짜와 설명을 등록한다. 설명은 필수다."),
        ("REQ-VIS-002", "방문", "방문 이력 정렬", "방문 이력은 날짜 오름차순으로 보여 준다."),
        ("REQ-VET-001", "수의사", "수의사 목록", "수의사 이름과 전문분야를 한 쪽에 5건씩 보여 주고, 같은 목록을 JSON 으로도 제공한다."),
        ("REQ-SYS-001", "공통", "다국어", "화면 문구와 오류 메시지는 언어별 메시지 파일로 제공한다."),
        ("REQ-SYS-002", "공통", "오류 화면", "처리 중 오류가 나면 오류 화면을 보여 준다."),
    ]
    save("requirements-baseline.xlsx", ["요구사항ID", "분류", "요구사항명", "요구사항 내용", "기준선 버전"], [(*r, "v1.0") for r in reqs])

    screens = [
        ("SCR-OWN-001", "소유자 찾기", "/owners/find", "owners/findOwners.html", "REQ-OWN-001", "성 입력, 찾기·등록 버튼"),
        ("SCR-OWN-002", "소유자 목록", "/owners", "owners/ownersList.html", "REQ-OWN-001", "이름·주소·도시·전화번호·반려동물, 쪽 이동"),
        ("SCR-OWN-003", "소유자 등록·수정", "/owners/new", "owners/createOrUpdateOwnerForm.html", "REQ-OWN-002", "이름·성·주소·도시·전화번호"),
        ("SCR-OWN-004", "소유자 상세", "/owners/{id}", "owners/ownerDetails.html", "REQ-OWN-004", "소유자 정보, 반려동물·방문 이력"),
        ("SCR-PET-001", "반려동물 등록·수정", "/owners/{id}/pets/new", "pets/createOrUpdatePetForm.html", "REQ-PET-001", "이름·생년월일·종류"),
        ("SCR-VIS-001", "방문 등록", "/owners/{id}/pets/{petId}/visits/new", "pets/createOrUpdateVisitForm.html", "REQ-VIS-001", "날짜·설명, 이전 방문"),
        ("SCR-VET-001", "수의사 목록", "/vets.html", "vets/vetList.html", "REQ-VET-001", "이름·전문분야, 쪽 이동"),
        ("SCR-SYS-001", "첫 화면", "/", "welcome.html", "REQ-SYS-001", "환영 문구"),
        ("SCR-SYS-002", "오류 화면", "/oups", "error.html", "REQ-SYS-002", "오류 메시지"),
    ]
    save("screen-design.xlsx", ["화면ID", "화면명", "URL", "템플릿", "관련 요구사항", "주요 항목"], screens)

    # 프로그램 목록 — 실제 소스 파일에서
    progs = []
    for i, p in enumerate(sorted((OUT / "sample-project").rglob("src/main/java/**/*.java")), start=1):
        rel = p.relative_to(OUT / "sample-project").as_posix()
        n = p.stem
        kind = "컨트롤러" if n.endswith("Controller") else "저장소" if n.endswith("Repository") else "설정" if "Config" in n else "모델"
        progs.append((f"PGM-{i:03d}", n, kind, rel, rel.split("/")[-2]))
    save("program-list.xlsx", ["프로그램ID", "프로그램명", "구분", "경로", "모듈"], progs)

    # 테이블 정의서 — 실제 DDL 에서
    rows, cur = [], None
    for line in (OUT / "sample-project" / "src/main/resources/db/h2/schema.sql").read_text(encoding="utf-8").splitlines():
        m = re.match(r"\s*CREATE TABLE (\w+)", line, re.I)
        if m:
            cur = m.group(1).upper()
            continue
        if cur and line.strip().startswith(");"):
            cur = None
            continue
        if cur and line.strip():
            parts = line.strip().rstrip(",").split()
            rows.append((cur, cur.lower(), parts[0].upper(), parts[1] if len(parts) > 1 else "", " ".join(parts[2:])))
    save("table-definition.xlsx", ["테이블", "테이블명", "컬럼", "타입", "제약"], rows)

    # 테스트케이스 — 실제 테스트 메서드 이름에서
    owner_map = {"OwnerControllerTests": ("REQ-OWN-002", "SCR-OWN-003"), "OwnerTests": ("REQ-OWN-004", "SCR-OWN-004"),
                 "PetControllerTests": ("REQ-PET-001", "SCR-PET-001"), "PetValidatorTests": ("REQ-PET-002", "SCR-PET-001"),
                 "PetTypeFormatterTests": ("REQ-PET-003", "SCR-PET-001"), "VisitControllerTests": ("REQ-VIS-001", "SCR-VIS-001"),
                 "VetControllerTests": ("REQ-VET-001", "SCR-VET-001"), "VetTests": ("REQ-VET-001", "SCR-VET-001"),
                 "ValidatorTests": ("REQ-OWN-002", "SCR-OWN-003"), "I18nPropertiesSyncTest": ("REQ-SYS-001", "SCR-SYS-001"),
                 "CrashControllerTests": ("REQ-SYS-002", "SCR-SYS-002"), "WelcomeControllerTests": ("REQ-SYS-001", "SCR-SYS-001")}
    tcs, k = [], 0
    for p in sorted((OUT / "sample-project").rglob("src/test/java/**/*.java")):
        if p.stem not in owner_map:
            continue
        req, scr = owner_map[p.stem]
        for m in re.finditer(r"@Test[\s\S]*?void (\w+)\(", p.read_text(encoding="utf-8")):
            k += 1
            tcs.append((f"TC-{k:03d}", req, scr, f"{p.stem}.{m.group(1)}", "통과"))
    save("test-cases.xlsx", ["TC ID", "요구사항ID", "화면ID", "테스트명", "결과"], tcs)

    pid = {r[1]: r[0] for r in progs}
    rtm_prog = {"REQ-OWN": ["Owner", "OwnerController", "OwnerRepository"], "REQ-PET": ["Pet", "PetController", "PetValidator", "PetType",
                "PetTypeFormatter", "PetTypeRepository"], "REQ-VIS": ["Visit", "VisitController"], "REQ-VET": ["Vet", "VetController",
                "VetRepository", "Specialty", "Vets"], "REQ-SYS": ["WelcomeController", "CrashController", "WebConfiguration"]}
    rtm = []
    for r in reqs:
        scr = ", ".join(s[0] for s in screens if s[4] == r[0])
        pg = ", ".join(pid[n] for n in rtm_prog[r[0][:7]] if n in pid)
        tc = ", ".join(t[0] for t in tcs if t[1] == r[0])
        rtm.append((r[0], scr, pg, tc))
    save("rtm.xlsx", ["요구사항ID", "화면ID", "프로그램ID", "TC ID"], rtm)

    # ── 변경요청 — 실제 앱에 있을 법한 요청
    cases = [
        ("CR-101", "반려동물 몸무게를 기록하고 싶어요", "반려동물 등록·수정할 때 몸무게(kg)를 입력하고, 소유자 상세 화면의 반려동물 정보에도 보여 주세요.", "진료 기록 관리", "중"),
        ("CR-102", "해외 고객 전화번호를 받을 수 있게 해 주세요", "지금은 전화번호를 숫자 10자리만 받는데, +82 같은 국가번호와 하이픈을 포함해 최대 15자리까지 받게 해 주세요. 오류 문구도 바꿔 주세요.", "해외 고객 증가", "상"),
        ("CR-103", "수의사를 전문분야로 찾고 싶어요", "수의사 목록에서 전문분야(방사선·수술·치과)를 골라 그 분야 수의사만 볼 수 있게 해 주세요.", "예약 안내 효율화", "하"),
        # ── 블라인드 검증용 (11.14) — 리플 후보 규칙을 고친 뒤에 만든 CR. 정답을 먼저 정하고 돌렸으며, 결과를 보고 규칙을 고치지 않았다
        ("CR-104", "방문 이력을 최신 날짜부터 보고 싶어요", "소유자 상세와 방문 등록 화면의 방문 이력이 오래된 날짜부터 나와서 최근 진료를 찾기 어렵습니다. 최신 날짜가 위로 오게 해 주세요.", "최근 진료 확인", "하"),
        ("CR-105", "소유자 검색 결과를 한 번에 더 보고 싶어요", "소유자를 성으로 찾으면 한 쪽에 5명씩만 나옵니다. 10명씩 보이게 해 주세요.", "검색 편의", "하"),
        ("CR-106", "방문 기록에 담당 수의사를 남기고 싶어요", "방문을 등록할 때 담당 수의사를 목록에서 고르게 하고, 소유자 상세 화면의 방문 이력에도 담당 수의사 이름이 보이게 해 주세요.", "진료 책임 추적", "중"),
        ("CR-107", "반려동물 생년월일에 미래 날짜가 들어가요", "반려동물을 등록할 때 내년 날짜를 생년월일로 넣어도 그대로 저장됩니다. 미래 날짜는 막고 '생년월일은 오늘 이후일 수 없습니다'라는 오류 문구를 보여 주세요.", "입력 오류 방지", "중"),
        ("CR-108", "소유자를 삭제할 수 있게 해 주세요", "이사 간 고객 정보를 지울 방법이 없습니다. 소유자 상세 화면에 삭제 버튼을 두고, 누르면 확인 문구를 보여 준 뒤 소유자와 반려동물·방문 기록을 함께 지워 주세요.", "개인정보 정리", "중"),
    ]
    for cid, title, content, reason, urg in cases:
        (OUT / "cr" / "cases" / f"{cid}.json").write_text(json.dumps({
            "crId": cid, "title": title, "requestDate": "2026-11-14", "department": "운영팀", "requester": "가상요청자",
            "content": content, "reason": reason, "desiredDate": "2026-12-31", "urgency": urg, "attachments": ""}, ensure_ascii=False, indent=2),
            encoding="utf-8")

    # ── 정답 — 실제 코드를 읽고 정한 '고칠 곳' (사람 검토용 기준, 이번 핵심 지표인 일치도·근거 오류에는 쓰지 않음)
    # messages_en 은 비어 있고 기본 파일(messages.properties)로 대신 씀 — 원본 I18nPropertiesSyncTest 도 검사에서 뺌. 그래서 정답에서도 뺌
    msgs = sorted(p.relative_to(OUT / "sample-project").as_posix() for p in (OUT / "sample-project" / "src/main/resources/messages").glob("*.properties")
                  if p.name != "messages_en.properties")
    gold = {
        "CR-101": ("CHANGE", "MEDIUM", ["REQ-PET-001", "REQ-OWN-004"],
                   [f"sources:{PKG}/owner/Pet.java", f"sources:{PKG}/owner/PetValidator.java", "tables:PETS",
                    "screens:SCR-PET-001", "screens:SCR-OWN-004",
                    "sources:src/main/resources/db/h2/data.sql", "sources:src/main/resources/db/mysql/schema.sql",
                    "sources:src/main/resources/db/mysql/data.sql", "sources:src/main/resources/db/postgres/schema.sql"]
                   # postgres/data.sql 은 열 이름을 적어 넣으므로(INSERT INTO pets (name, ...)) 열을 더해도 깨지지 않음 — 정답에서 뺌
                   + [f"sources:{m}" for m in msgs]),
        "CR-102": ("CHANGE", "LOW", ["REQ-OWN-003"],
                   [f"sources:{PKG}/owner/Owner.java", "screens:SCR-OWN-003"] + [f"sources:{m}" for m in msgs]),
        "CR-103": ("NEW", "LOW", ["REQ-VET-001"],
                   [f"sources:{PKG}/vet/VetController.java", f"sources:{PKG}/vet/VetRepository.java", "screens:SCR-VET-001"]
                   + [f"sources:{m}" for m in msgs]),
        # ── 블라인드 검증용 정답 (실측 전에 확정)
        # CR-104: 방문 정렬은 Pet.visits 의 @OrderBy("date ASC") 한 곳 — 두 화면 모두 pet.visits 를 그대로 보여 줌
        "CR-104": ("CHANGE", "LOW", ["REQ-VIS-002"],
                   [f"sources:{PKG}/owner/Pet.java", "screens:SCR-OWN-004", "screens:SCR-VIS-001"]),
        # CR-105: 소유자 목록 pageSize = 5 (수의사 목록의 pageSize 는 별개라 건드리지 않음)
        "CR-105": ("CHANGE", "LOW", ["REQ-OWN-001"],
                   [f"sources:{PKG}/owner/OwnerController.java", "screens:SCR-OWN-002"]),
        # CR-106: visits 에 수의사 열 추가 — 엔티티·컨트롤러·두 화면·다른 DB 스키마·열 순서 INSERT(h2·mysql)·새 문구(메시지 파일)
        "CR-106": ("CHANGE", "MEDIUM", ["REQ-VIS-001", "REQ-OWN-004"],
                   [f"sources:{PKG}/owner/Visit.java", f"sources:{PKG}/owner/VisitController.java", "tables:VISITS",
                    "screens:SCR-VIS-001", "screens:SCR-OWN-004",
                    "sources:src/main/resources/db/h2/data.sql", "sources:src/main/resources/db/mysql/data.sql",
                    "sources:src/main/resources/db/mysql/schema.sql", "sources:src/main/resources/db/postgres/schema.sql"]
                   + [f"sources:{m}" for m in msgs]),
        # CR-107: 기준선 REQ-PET-002 는 '생년월일은 미래일 수 없다'인데 PetValidator 에 검사가 없음 — 결함. 새 오류 문구는 모든 언어 파일에
        # [실측 중 오류 발견] 미래 생년월일은 PetController(등록·수정 두 곳)가 이미 막고 있어 위 판단은 틀림 — 리플 없는 쪽 AI가 찾아냄.
        #   실측 전에 확정·지문을 남긴 정답이라 여기서는 그대로 두고, 바로잡은 정답은 docs/experiment-blind/gold-corrected/CR-107.json
        "CR-107": ("IN_SCOPE", "LOW", ["REQ-PET-002"],
                   [f"sources:{PKG}/owner/PetValidator.java", "screens:SCR-PET-001"] + [f"sources:{m}" for m in msgs]),
        # CR-108: 기준선에 없는 삭제 기능 — 컨트롤러·상세 화면 버튼·확인 문구(메시지 파일). Owner 의 cascade = ALL 이라 엔티티는 그대로
        "CR-108": ("NEW", "MEDIUM", ["REQ-OWN-004"],
                   [f"sources:{PKG}/owner/OwnerController.java", "screens:SCR-OWN-004"] + [f"sources:{m}" for m in msgs]),
    }
    for cid, (scope, risk, rq, targets) in gold.items():
        (OUT / "cr" / "gold" / f"{cid}.json").write_text(json.dumps({
            "crId": cid, "note": "실제 PetClinic 코드를 읽고 정한 기준. 다국어 메시지 파일(영어 빼고 10개)은 I18nPropertiesSyncTest 가 키 동기화를 검사하므로 함께 고쳐야 한다. 영어 파일은 비어 있고 기본 파일로 대신 써서 원본 테스트도 검사하지 않는다.",
            "expected": {"scope": scope, "risk": risk, "artifacts": {"requirements": rq}, "modifyTargets": sorted(targets), "newTargets": []}},
            ensure_ascii=False, indent=2), encoding="utf-8")
    print("written", OUT, "— 프로그램", len(progs), "· 테이블 컬럼", len(rows), "· TC", len(tcs), "· 메시지 파일", len(msgs))


if __name__ == "__main__":
    main()
