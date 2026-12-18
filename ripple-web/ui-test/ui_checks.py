"""리플 대시보드 화면 테스트 — webapp-testing 스킬 방식(Playwright, 헤드리스 Chromium).

서버는 run_ui_test.py 가 with_server.py 로 띄운다. 이 파일은 화면 점검만 한다.
  - 시나리오별 통과/실패, 콘솔 오류, /api 실패 응답을 모은다
  - 산출물: docs/screenshots/*.png, docs/ui-test/ui-test-report.md, docs/ui-test/results.json

사용: python ui_checks.py --base http://127.0.0.1:8787 --out <저장소 루트>
"""
import argparse
import json
import time
from datetime import datetime
from pathlib import Path

from playwright.sync_api import sync_playwright, Page

DESKTOP = {"width": 1440, "height": 900}
MOBILE = {"width": 390, "height": 844}
CR_FILE = 'input[type=file][accept=".xlsx,.json"]'   # 접수 화면의 요청서 넣는 곳 (산출물 템플릿 넣는 곳과 구분)


class Run:
    def __init__(self, base: str, root: Path):
        self.base = base.rstrip("/")
        self.root = root
        self.shots = root / "docs" / "screenshots"
        self.report_dir = root / "docs" / "ui-test"
        self.shots.mkdir(parents=True, exist_ok=True)
        self.report_dir.mkdir(parents=True, exist_ok=True)
        self.results = []          # {id, area, name, ok, detail, ms}
        self.console = []          # 콘솔 error/warning, pageerror
        self.api_fail = []         # /api 4xx·5xx
        self.screens = []          # {file, caption}
        self.expect_400 = False    # 일부러 잘못 넣는 시험(반려 확인) 동안만 400 응답을 오류로 세지 않음

    # ------------------------------------------------------------ 공통
    def watch(self, page: Page):
        page.on("console", lambda m: self.console.append(f"[{m.type}] {m.text}")
                if m.type in ("error", "warning") and not (self.expect_400 and "400" in m.text) else None)
        page.on("pageerror", lambda e: self.console.append(f"[pageerror] {e}"))
        page.on("response", lambda r: self.api_fail.append(f"{r.status} {r.request.method} {r.url}")
                if "/api/" in r.url and r.status >= 400 and not r.url.endswith("/api/upload") and not (self.expect_400 and r.status == 400) else None)

        # 프로젝트 목록은 시험하는 PC 의 실제 폴더 목록이다 — 캡처·보고서에 남지 않게 가상 값으로 바꿔 보여 준다
        def projects(route):
            real = route.fetch().json()
            name = real.get("currentName") or "가상 회원·주문 관리 시스템"
            route.fulfill(json={**real, "current": r"C:\work\ripple", "currentName": name, "projects": [
                {"root": r"C:\work\ripple", "name": name, "current": True, "ok": True},
                {"root": r"C:\work\order-renewal", "name": "주문 시스템 개편 (가상)", "current": False, "ok": True}]})
        page.route("**/api/projects", projects)

        # 테스트 탭의 시험 폴더도 시험하는 PC 의 임시 폴더다 — 같은 이유로 가상 경로로 바꾼다
        def catalog(route):
            real = route.fetch().json()
            if isinstance(real.get("test"), dict) and real["test"].get("kitDir"):
                tail = real["test"]["kitDir"].replace("/", "\\").split("\\")[-1]
                real["test"]["kitDir"] = "C:\\work\\ripple\\work\\screen-test\\" + tail
            route.fulfill(json=real)
        page.route("**/api/catalog*", catalog)

    def go(self, page: Page, hash_: str):
        page.goto(f"{self.base}/{hash_}")
        page.wait_for_load_state("networkidle")
        page.wait_for_timeout(300)

    def check(self, id_: str, area: str, name: str, fn):
        t0 = time.time()
        try:
            detail = fn() or ""
            ok = True
        except Exception as e:  # noqa: BLE001 — 실패 사유를 보고서에 그대로 남긴다
            ok, detail = False, f"{type(e).__name__}: {(str(e).splitlines() or [repr(e)])[0][:200]}"
        self.results.append({"id": id_, "area": area, "name": name, "ok": ok,
                             "detail": str(detail), "ms": int((time.time() - t0) * 1000)})
        print(("  PASS " if ok else "  FAIL ") + f"{id_} {name} {detail}")

    def shot(self, page: Page, file: str, caption: str, full=False):
        page.wait_for_timeout(250)
        page.screenshot(path=str(self.shots / file), full_page=full)
        self.screens.append({"file": file, "caption": caption})
        if full:  # README 갤러리용 — 같은 크기의 첫 화면
            (self.shots / "thumbs").mkdir(exist_ok=True)
            page.evaluate("window.scrollTo(0, 0)")
            page.screenshot(path=str(self.shots / "thumbs" / file))

    @staticmethod
    def no_hscroll(page: Page):
        sw, cw = page.evaluate("[document.documentElement.scrollWidth, document.documentElement.clientWidth]")
        assert sw <= cw + 1, f"가로 넘침 scrollWidth={sw} > {cw}"
        return f"scrollWidth={sw}, clientWidth={cw}"

    # ------------------------------------------------------------ 시나리오
    def desktop(self, page: Page):
        print("[데스크톱 1440×900]")

        def home():
            self.go(page, "#/")
            assert page.locator("main h1").first.inner_text().strip() == "요청함"
            kpi = page.locator(".seg-filter button").count()
            assert kpi == 4, f"거르기 {kpi}개"
            todo = page.locator("table.inbox tbody tr").count()
            assert todo >= 1, "요청 없음"
            first = page.locator("table.inbox tbody tr").first.inner_text()
            assert "분석 중" in first or "검토 전" in first, first[:80]
            page.locator(".seg-filter button", has_text="일정 위험").click()
            page.wait_for_timeout(150)
            late = page.locator("table.inbox tbody tr").count()
            assert 0 < late < todo, f"일정 위험 {late}"
            page.locator(".seg-filter button", has_text="검토 대기").click()
            page.wait_for_timeout(150)
            assert page.locator("main a[href^='#/report/']").count() >= 1, "보고서 링크 없음"
            body = page.locator("main").inner_text()
            for word in ["하네스", "INTENT", "TRACE", "재현율", "게이트"]:
                assert word not in body, f"업무 화면에 개발 용어 '{word}'"
            return f"요청함 — 거르기 {kpi}개 · 검토 대기 {todo}건(급한 순) · 일정 위험 {late}건 · 개발 용어 없음"
        self.check("UI-01", "요청함", "급한 순 요청함(거르기·한 줄 결론), 개발 용어 없음", home)
        self.shot(page, "00-hero-overview.png", "요청함 — 급한 순서, 한 줄에 비용·위험·공수·반영일")
        self.shot(page, "01-overview.png", "요청함 — 전체", full=True)

        def dev_menu():
            nav = page.locator(".side")
            assert nav.get_by_text("처리 기록").count() == 0 or not nav.get_by_text("처리 기록").first.is_visible(), "개발자 메뉴가 펼쳐져 있음"
            nav.get_by_role("button", name="개발자").click()
            for t in ["처리 기록", "분석 규칙", "품질 지표"]:
                assert nav.get_by_text(t).first.is_visible(), f"{t} 메뉴 없음"
            return "개발자 묶음(처리 기록·분석 규칙·품질 지표) 접힘 → 펼침"
        self.check("UI-01b", "공통", "개발자 메뉴 묶음", dev_menu)

        def quality():
            self.go(page, "#/quality")
            page.get_by_role("heading", name="위험도 — 리플 계산 vs 담당자 판단").first.wait_for(timeout=15000)
            for h in ["위험도 — 리플 계산 vs 담당자 판단", "CR별 판정 비교", "수정 위치 찾기 — CR별"]:
                assert page.get_by_role("heading", name=h).count() > 0, f"'{h}' 영역 없음"
            assert page.get_by_text("읽는 법").count() > 0
            return "품질 지표 — 쉬운 설명·읽는 법"
        self.check("UI-01c", "품질 지표", "정확도 지표를 쉬운 말로", quality)
        self.shot(page, "01b-quality.png", "품질 지표 — 리플이 얼마나 정확한지 (개발자 메뉴)", full=True)

        def crlist():
            self.go(page, "#/crs")
            rows = page.locator("main tbody tr")
            n = rows.count()
            assert n == 20, f"CR {n}건"
            infra = page.locator("main tbody .badge.cat-SEC, main tbody .badge.cat-INF").count()
            assert infra == 5, f"인프라·보안 배지 {infra}개"
            return f"CR {n}건 (인프라·보안 배지 {infra})"
        self.check("UI-02", "CR 목록", "CR 20건 목록 표시 (앱 15 + 인프라·보안 5)", crlist)
        self.shot(page, "02-cr-list.png", "CR 목록 — 범위 판정·위험도·참고 소요", full=True)

        def search():
            page.get_by_label("CR 검색").fill("CR-005")
            page.wait_for_timeout(200)
            n = page.locator("main tbody tr").count()
            assert n == 1, f"검색 결과 {n}건"
            page.get_by_label("CR 검색").fill("")
            return "CR-005 검색 → 1건"
        self.check("UI-03", "CR 목록", "번호 검색", search)

        def risk_filter():
            page.get_by_label("위험도 필터").select_option("HIGH")
            page.wait_for_timeout(200)
            rows = page.locator("main tbody tr")
            n = rows.count()
            assert n >= 1, "위험도 상 0건"
            for i in range(n):
                assert "상" in rows.nth(i).inner_text(), f"{i}번째 행이 상이 아님"
            page.get_by_label("위험도 필터").select_option("")
            return f"위험도 상 {n}건만 표시"
        self.check("UI-04", "CR 목록", "위험도 필터", risk_filter)

        def open_session():
            page.locator("main tbody tr.click").first.click()
            page.wait_for_load_state("networkidle")
            assert "#/session/" in page.url, page.url
            return page.url.split("#")[1]
        self.check("UI-05", "분석 상세", "목록 행 클릭 → 분석 상세 이동", open_session)
        self.session_hash = page.url.split("#")[1]
        def verdict():
            v = page.locator(".verdict").inner_text()
            for k in ["비용", "예상 공수", "운영 반영", "위험도", "고객 확인"]:
                assert k in v, f"결론에 '{k}' 없음"
            assert page.locator(".steps").count() == 0, "첫 화면에 단계 막대"
            t = page.locator(".trust").inner_text()
            assert "AI 답변" in t and "소스 코드로 위치 확인" in t, t
            return "결론 한 줄(비용·공수·반영일·위험도·고객 확인) + AI 검사 한 줄, 단계 막대는 기록 탭"
        self.check("UI-05b", "분석 상세", "맨 위 결론", verdict)
        self.shot(page, "00-hero-session.png", "분석 상세 — 결론 한 줄 + 요약 (요청·비용 판단·확인할 것·주의할 것)")

        tabs = ["요약", "고칠 곳", "비용·일정", "검토·승인", "기록"]
        files = {"고칠 곳": "03-session-impact.png", "비용·일정": "04-session-risk-effort.png",
                 "요약": "05-session-scope.png", "기록": "07-session-harness.png", "검토·승인": "07b-session-review.png"}

        def each_tab(t):
            def f():
                page.get_by_role("tab", name=t).click()
                page.wait_for_timeout(250)
                assert page.get_by_role("tab", name=t).get_attribute("aria-selected") == "true"
                body = page.locator("main").inner_text()
                assert len(body) > 200, "내용이 비어 있음"
                return f"본문 {len(body)}자"
            return f
        for i, t in enumerate(tabs):
            self.check(f"UI-06{chr(97 + i)}", "분석 상세", f"탭 '{t}'", each_tab(t))
            if t in files:
                self.shot(page, files[t], f"분석 상세 — {t}", full=True)

        def precedent():
            page.get_by_role("tab", name="비용·일정").click()
            card = page.locator(".card", has_text="유사 과거 CR 실적")
            card.wait_for(timeout=3000)
            n = card.locator("tbody tr").count()
            assert n >= 1, "유사 과거 CR 0건"
            assert card.locator(".prec-dot").count() >= 1, "실적 점 없음"
            return f"유사 과거 CR {n}건 · 실적 vs 참고 범위 표시"
        self.check("UI-06m", "분석 상세", "유사 과거 CR 실적 카드", precedent)

        def tradeoff():
            page.get_by_role("tab", name="비용·일정").click()
            box = page.locator("[data-testid=tradeoff-approval]")
            box.wait_for(timeout=3000)
            text = box.inner_text()
            assert "발주처" in text and "과업 변경 확인서" in text, text[:160]
            card = page.locator(".card", has=box)
            card.scroll_into_view_if_needed()
            page.wait_for_timeout(250)
            card.screenshot(path=str(self.shots / "21-tradeoff.png"))
            self.screens.append({"file": "21-tradeoff.png", "caption": "정액 계약 — 빼서 맞출 기능과 확정까지 거칠 승인 절차"})
            rows = card.locator("tbody tr").count()
            return f"빼는 기능 {rows}개 · 승인 절차 4단계(발주처 검토 → PM 합의 → 과업 변경 확인서)"
        self.check("UI-21", "분석 상세", "정액 조정안 — 제안 + 발주처 승인 절차", tradeoff)

        def tab_export():
            page.get_by_role("tab", name="고칠 곳").click()
            bar = page.locator(".tab-export")
            assert "고칠 곳" in bar.inner_text()
            with page.expect_download(timeout=15000) as dl:
                bar.get_by_role("button", name="엑셀").click()
            name = dl.value.suggested_filename
            path = self.report_dir / "_tab.xlsx"
            dl.value.save_as(str(path))
            import zipfile
            with zipfile.ZipFile(path) as z:
                sheets = [n for n in z.namelist() if n.startswith("xl/worksheets/")]
            path.unlink(missing_ok=True)
            assert "영향범위" in name and len(sheets) == 2, f"{name} 시트 {len(sheets)}"
            return f"'고칠 곳' 탭 → {name} (요약 + 영향 범위 시트)"
        self.check("UI-06j", "분석 상세", "탭별 내려받기(엑셀)", tab_export)

        def review():
            page.get_by_role("tab", name="검토·승인").click()
            f = page.locator(".review-form").first
            f.get_by_placeholder("이름").fill("가상검토자")
            f.get_by_placeholder("예: 가상 고객사").fill("가상 고객사")
            f.get_by_label("위험도").select_option("MEDIUM")
            self.expect_400 = True
            f.get_by_role("button", name="승인").click()
            page.get_by_text("이유가 필요").or_(page.get_by_text("사유가 필요")).first.wait_for(timeout=5000)
            page.wait_for_timeout(200)
            self.expect_400 = False
            inputs = f.locator("input:not([disabled])")
            f.locator("input").nth(3).fill("과거 유사 사례 결함 이력 반영 (UI 시험)")
            f.get_by_label("확정 공수").fill("10")
            f.get_by_label("개발 단가").fill("500000")
            f.get_by_label("테스트 단가").fill("400000")
            f.get_by_label("PM·산출물 단가").fill("600000")
            f.get_by_role("button", name="승인").click()
            page.get_by_text("승인했습니다").wait_for(timeout=5000)
            page.locator(".head .badge", has_text="확정").first.wait_for(timeout=5000)
            return "사유 없이 위험도 수정 → 거부, 사유·공수·단가 입력 후 승인 → 확정"
        self.check("UI-06k", "분석 상세", "검토·승인 (수정 사유 필수)", review)
        self.shot(page, "07b-session-review.png", "분석 상세 — 담당자 검토·승인 (판정 수정·공수·단가·확인 답변)", full=True)

        def report():
            self.go(page, "#/report/" + self.session_hash.split("/session/")[1] + "/summary")
            page.locator(".paper[data-ready]").wait_for(timeout=8000)
            kpis = page.locator(".kpi").count()
            stamp = page.locator(".stamp").inner_text()
            amount = page.locator(".kpi.k-amount .kpi-value").inner_text()
            assert kpis == 8 and stamp == "확정" and "4,950,000" in amount, f"KPI {kpis} · {stamp} · {amount}"
            assert page.locator(".watermark").count() == 0
            body = page.locator(".paper").inner_text()
            for word in ["하네스", "세션", "게이트", "INTENT"]:
                assert word not in body, f"보고서에 내부 용어 '{word}'"
            return f"KPI {kpis}개 · 상태 {stamp} · 예상 금액 {amount} · 내부 용어 없음"
        self.check("UI-12", "고객 보고서", "KPI·차트·확정 도장", report)
        self.shot(page, "12-client-report.png", "고객 보고서 — KPI·차트 + 본문 (PDF·엑셀 출력)", full=True)

        def export(kind):
            def f():
                with page.expect_download(timeout=90000) as dl:
                    page.locator(".report-toolbar").get_by_role("button", name=kind.upper() if kind == "pdf" else "엑셀").click()
                path = self.report_dir / f"_report.{kind}"
                dl.value.save_as(str(path))
                head = path.read_bytes()[:4]
                size = path.stat().st_size
                if kind == "pdf":
                    import shutil
                    shutil.copy(path, self.root / "docs" / "samples" / "CR-001-고객보고서.pdf")
                path.unlink(missing_ok=True)
                assert (head == b"%PDF") if kind == "pdf" else (head[:2] == b"PK"), head
                return f"{dl.value.suggested_filename} {size // 1024}KB"
            return f
        self.check("UI-13a", "고객 보고서", "PDF 내려받기 (KPI 화면 포함)", export("pdf"))
        self.check("UI-13b", "고객 보고서", "엑셀 내려받기", export("xlsx"))

        def open_cr(cr):
            self.go(page, "#/crs")
            page.get_by_label("CR 검색").fill(cr)
            page.wait_for_timeout(200)
            page.locator("main tbody tr.click").first.click()
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(300)

        def infra_impact():
            open_cr("CR-019")
            assert "#/session/CR-019" in page.url, page.url
            tiles = page.locator(".verdict").inner_text()
            assert "운영 반영" in tiles and "서비스 중단" in tiles, tiles[:120]
            page.get_by_role("tab", name="고칠 곳").click()
            card = page.locator(".card", has_text="운영 환경 영향")
            card.wait_for(timeout=3000)
            text = card.inner_text()
            assert "서비스 중단 약 10분" in text and "PRD-DB-01" in text, text[:120]
            rows = card.locator("tbody tr").count()
            return f"DB 업그레이드 — 서버 {rows}대, 중단 10분(대기 서버 전환), 결론에 운영 반영·서비스 중단"
        self.check("UI-14a", "인프라·보안", "운영 환경 영향 (서버별 작업 방식·서비스 중단)", infra_impact)
        self.shot(page, "15-infra-impact.png", "인프라 CR — 운영 환경 영향 (서버별 작업 방식·서비스 중단)", full=True)

        def infra_schedule():
            page.get_by_role("tab", name="비용·일정").click()
            page.wait_for_timeout(250)
            page.locator("summary", has_text="일정 계산 근거").click()
            bars = page.locator(".gantt-row").count()
            main = page.locator("main").inner_text()
            assert bars >= 6 and "변경관리위원회 승인" in main and "점검 2회" in main, f"막대 {bars}"
            return f"단계 막대 {bars - 1}개 · 위원회 승인 → 점검 2회"
        self.check("UI-14b", "인프라·보안", "일정 탭 (단계 막대·운영 반영일)", infra_schedule)
        self.shot(page, "16-infra-schedule.png", "인프라 CR — 작업 일정 (점검 시간·위원회·희망일 대비)", full=True)

        def freeze():
            open_cr("CR-020")
            page.get_by_role("tab", name="비용·일정").click()
            page.wait_for_timeout(250)
            main = page.locator("main").inner_text()
            assert "변경 동결" in main and "서버 자원 준비" in main, main[:200]
            return "증설 — 서버 자원 준비 + 변경 동결(12/21~1/4) 연기 표시"
        self.check("UI-14c", "인프라·보안", "변경 동결·서버 준비 기간 반영", freeze)

        def emergency():
            open_cr("CR-016")
            tiles = page.locator(".verdict").inner_text()
            assert "긴급 변경" in tiles, tiles[:160]
            assert page.locator("h1 .badge.cat-SEC").count() == 1
            return "보안 CRITICAL — 긴급 변경(평일 야간), 보안 배지"
        self.check("UI-14d", "인프라·보안", "보안 긴급 변경 표시", emergency)

        def advisory():
            assert "ADV-2026-031" in page.locator(".panel", has_text="주의할 것").inner_text(), "요약 '주의할 것'에 공지 없음"
            page.get_by_role("tab", name="고칠 곳").click()
            card = page.locator(".card", has_text="취약점 공지 대조")
            card.wait_for(timeout=3000)
            t = card.inner_text()
            assert "ADV-2026-031" in t and "10.1.20" in t and "해당" in t, t[:160]
            return "CVE → 등록 공지 → 운영 설치 10.1.20 영향 범위 안 (해당)"
        self.check("UI-14e", "현장 문서", "취약점 공지와 운영 설치 버전 대조", advisory)

        def context_cards():
            open_cr("CR-005")
            page.get_by_role("tab", name="고칠 곳").click()
            links = page.locator(".card", has_text="외부 연계·배치 영향")
            links.wait_for(timeout=3000)
            assert "IF-001" in links.inner_text() and "상대 시험" in links.inner_text()
            inc = page.locator(".card", has_text="같은 곳에서 난 과거 장애")
            assert "INC-2025-001" in inc.inner_text() and "재발 방지" in inc.inner_text()
            return "결제 연계 IF-001·002(상대 시험) + 결제 지연 장애 이력·재발 방지"
        self.check("UI-14f", "현장 문서", "연계·배치 영향과 과거 장애 이력", context_cards)
        self.shot(page, "17-doc-context.png", "현장 문서 연결 — 외부 연계·배치 영향, 같은 곳에서 난 과거 장애", full=True)

        def load_rates():
            page.get_by_role("tab", name="검토·승인").click()
            page.wait_for_timeout(250)
            page.get_by_role("button", name="계약 단가 불러오기").click()
            v = page.get_by_label("개발 단가").input_value()
            assert v == "550000", v
            return "계약 단가표(CON-RATE-2025) 값 채움 — 저장 전까지 확정 아님"
        self.check("UI-14g", "현장 문서", "계약 단가 불러오기", load_rates)

        def log():
            self.go(page, "#/log")
            total = page.locator("main tbody tr").count()
            page.get_by_label("결정 필터").select_option("HARNESS")
            page.wait_for_timeout(200)
            h = page.locator("main tbody tr").count()
            assert 0 < h <= total, f"전체 {total}, 하네스 {h}"
            page.get_by_label("결정 필터").select_option("")
            return f"기록 {total}행 중 하네스 계산 {h}행 필터"
        self.check("UI-07", "처리 기록", "처리 기록 표·필터", log)
        self.shot(page, "08-harness-log.png", "처리 기록 — 접수·AI 답변·반려·계산·승인·출력 (개발자 메뉴)")

        def guide():
            self.go(page, "#/guide")
            page.locator("main button", has_text="영향 위치 찾기").first.click()
            page.wait_for_timeout(200)
            assert page.get_by_role("heading", name="영향 위치 찾기").count() > 0
            assert page.get_by_text("빠뜨린 곳 없나").count() > 0
            return "단계 버튼 → '영향 위치 찾기' 설명·자동 검사 항목 표시"
        self.check("UI-08", "분석 규칙", "단계별 규칙 전환", guide)
        self.shot(page, "09-harness-guide.png", "분석 규칙 — 10단계, 단계마다 리플이 자동 검사하는 것 (개발자 메뉴)", full=True)

        def free_text():
            self.go(page, "#/intake")
            page.get_by_label("변경 요청").fill("골드 위에 VIP 등급을 하나 더 만들 건데 어디어디 바뀌는지 찾아 주세요")
            page.get_by_role("button", name="요청서 초안 만들고 분석 시작").click()
            page.get_by_text("요청서 초안").first.wait_for(timeout=8000)
            page.locator(".note.okn", has_text="CR-9").wait_for(timeout=8000)
            box = page.locator(".copybox pre").first.inner_text()
            assert "ripple_get_status" in box, box[:80]
            page.locator("summary", has_text="첫 지시문").click()
            body = page.locator(".freetext").inner_text()
            assert "MemberGrade" in body, "용어집 코드 용어가 지시문에 없음"
            return "자유 문장 → 요청서 초안 CR-9xx + 붙여넣기 문구 + 맥락 조립 지시문(MemberGrade)"
        self.check("UI-09a", "CR 접수", "자유 문장 접수 → 초안·세션·복사 문구", free_text)
        self.shot(page, "10b-intake-freetext.png", "CR 접수 — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 + 자동 조립 지시문", full=True)

        def intake_ok():
            self.go(page, "#/intake")
            page.locator(CR_FILE).set_input_files(str(self.root / "cr" / "cases" / "CR-001.xlsx"))
            page.get_by_text("양식 검증 통과").wait_for(timeout=5000)
            return "CR-001.xlsx → 양식 검증 통과"
        self.check("UI-09", "CR 접수", "정상 요청서 업로드 → 검증 통과", intake_ok)
        self.shot(page, "10-intake.png", "CR 접수 — 엑셀 요청서 형식 확인 후 분석 방식 선택")

        def intake_bad():
            bad = self.report_dir / "_invalid-cr.json"
            bad.write_text(json.dumps({"crId": "CR-X", "title": ""}, ensure_ascii=False), encoding="utf-8")
            try:
                page.locator(CR_FILE).set_input_files(str(bad))
                page.get_by_text("양식 오류").wait_for(timeout=5000)
            finally:
                bad.unlink(missing_ok=True)
            n = page.locator(".note.err li").count()
            return f"필수 칸 빠진 요청서 → 양식 오류 {n}건 표시"
        self.check("UI-10", "CR 접수", "잘못된 요청서 → 오류 사유 표시", intake_bad)

        def template_box():
            box = page.get_by_test_id("template-drop")
            box.scroll_into_view_if_needed()
            assert "산출물 템플릿" in box.inner_text()
            assert page.get_by_test_id("template-file").get_attribute("accept") == ".docx,.xlsx"
            return "회사 양식(워드·엑셀) 올리는 곳 표시"
        self.check("UI-10b", "CR 접수", "산출물 템플릿 올리는 곳", template_box)
        self.shot(page, "22-intake-template.png", "새 변경 요청 — 회사 양식(워드·엑셀)을 산출물 템플릿으로 올리는 곳", full=True)
        self.deliverables(page)

        self.knowledge(page)

        def dark():
            self.go(page, "#/")
            btn = page.locator("button", has_text="테마")
            for _ in range(3):
                if "다크" in btn.inner_text():
                    break
                btn.click()
                page.wait_for_timeout(150)
            assert page.evaluate("document.documentElement.dataset.theme") == "dark"
            bg = page.evaluate("getComputedStyle(document.body).backgroundColor")
            return f"다크 테마 배경 {bg}"
        self.check("UI-11", "공통", "다크 테마 전환", dark)
        self.shot(page, "11-overview-dark.png", "홈 — 다크 테마")
        page.evaluate("try{localStorage.removeItem('ripple-theme')}catch(e){}")

        def wrong_address():
            self.expect_400 = True      # 없는 분석을 일부러 연다 — 이 400 은 실패가 아니다
            try:
                self.go(page, "#/session/CR-NOPE-000")
                note = page.locator("[data-testid=error-note]")
                note.wait_for(timeout=10000)
                text = note.inner_text()
            finally:
                self.expect_400 = False
            assert "이 분석을 찾을 수 없습니다" in text and "요청함으로 돌아가기" in text, text
            self.go(page, "#/zzz-nope")
            page.locator("[data-testid=not-found]").wait_for(timeout=10000)
            return "없는 분석은 찾을 수 없다고, 없는 메뉴는 없는 화면이라고 안내"
        self.check("UI-11b", "공통", "없는 분석·없는 화면 주소 안내", wrong_address)

    def knowledge(self, page: Page):
        """지식 문서 — 여러 형식 올리기 → 읽기 상태 → 승인 → 검색(원본 위치) → 내용 보기. 끝나면 올린 문서를 뺀다(저장소를 더럽히지 않게)."""
        docs = self.root / "sample-docs"
        files = ["contract-2col.pdf", "cr-register.xlsx", "release-procedure.pptx", "ops-manual.hwp", "scanned.pdf", "broken.hwp", "contract-open-locked.pdf"]
        ids = []

        def upload():
            self.go(page, "#/knowledge")
            page.locator("[data-testid=knowledge-file]").set_input_files([str(docs / f) for f in files])
            page.locator("[data-testid=ingest-results] li").nth(len(files) - 1).wait_for(timeout=20000)
            text = page.locator("[data-testid=ingest-results]").inner_text()
            for want in ("잘 읽음", "스캔본", "읽기 실패", "암호 걸림", "머리말·꼬리말·쪽번호", "한글 파일 구조"):
                assert want in text, f"'{want}' 없음"
            listed = page.evaluate("fetch('/api/knowledge').then(r=>r.json()).then(j=>j.docs.filter(d=>d.ingested).map(d=>d.id))")
            ids.extend(listed)
            return f"{len(files)}개 올림 → 저장 {len(listed)}건, 못 읽는 3건은 사유 표시"
        self.check("UI-18a", "지식 문서", "여러 형식 올리기 → 읽기 상태·못 읽는 사유", upload)
        self.shot(page, "18-knowledge-upload.png", "지식 문서 — PDF·엑셀·파워포인트·한글(HWP)을 올리면 읽기 상태를 보여 주고, 스캔본·암호·손상 파일은 사유와 할 일을 알려 줌", full=True)

        def approve():
            row = page.locator("[data-testid=knowledge-table] tr", has_text="유지보수 계약서")
            row.get_by_role("button", name="승인").click()
            page.locator("[data-testid=knowledge-table] tr", has_text="유지보수 계약서").wait_for(state="detached", timeout=5000)
            page.locator(".seg-filter button", has_text="검색에 쓰는 중").click()
            page.locator("[data-testid=knowledge-table] tr", has_text="유지보수 계약서").get_by_text("검색에 쓰는 중").wait_for(timeout=5000)
            return "확인 기다림 → 승인 → 검색에 쓰는 중"
        self.check("UI-18b", "지식 문서", "담당자 승인 후에만 검색에 들어감", approve)

        def search():
            page.locator("[data-testid=knowledge-q]").fill("지체상금 1천분의 1")
            page.get_by_role("button", name="찾기").click()
            hits = page.locator("[data-testid=knowledge-hits]")
            hits.wait_for(timeout=5000)
            t = hits.inner_text()
            assert "contract-2col.pdf 1쪽" in t, t[:200]
            assert "납품이 늦어지면" in t
            return "원본 위치 'contract-2col.pdf 1쪽' + 원문 인용"
        self.check("UI-18c", "지식 문서", "검색 결과에 원본 파일·쪽 표시", search)
        self.shot(page, "19-knowledge-search.png", "지식 문서 — 검색해 보기: 원문 그대로 인용 + 원본 위치(파일·쪽)", full=False)

        def view():
            page.locator("[data-testid=knowledge-hits] a").first.click()
            v = page.locator("[data-testid=doc-viewer]")
            v.wait_for(timeout=5000)
            page.locator(".doc-page-where", has_text="3쪽").first.wait_for(timeout=5000)
            n = page.locator(".doc-line").count()
            pages = page.locator(".doc-page").count()
            body = v.inner_text()
            assert "것을 목적으로" in body or "목적으로" in body
            return f"뽑은 글 {n}줄을 원본 {pages}쪽 묶음으로"
        self.check("UI-18d", "지식 문서", "뽑은 내용 확인 (원본 쪽마다 묶음)", view)
        self.shot(page, "20-knowledge-doc.png", "지식 문서 — 내용 확인: 2단 계약서를 읽는 순서대로, 원본 쪽마다 묶어 보고 바로 승인", full=False)

        def cleanup():
            for i in ids:
                page.evaluate("id => fetch('/api/knowledge/remove?id=' + id, {method: 'POST', headers: {'X-Ripple': '1'}})", i)
            left = page.evaluate("fetch('/api/knowledge').then(r=>r.json()).then(j=>j.docs.filter(d=>d.ingested).length)")
            assert left == 0, f"남은 문서 {left}"
            return f"올린 {len(ids)}건 정리"
        self.check("UI-18e", "지식 문서", "시험으로 올린 문서 빼기", cleanup)

    # ------------------------------------------------------------ 0.3 이후 화면: 산출물·테스트·기준 산출물·프로젝트·실제 AI 분석
    def deliverables(self, page: Page):
        print("[산출물·기준 산출물·프로젝트 1440×900]")

        def catalog():
            self.go(page, "#" + self.session_hash)
            page.get_by_role("tab", name="산출물").click()
            card = page.get_by_test_id("catalog")
            card.wait_for(timeout=8000)
            rows = card.locator("tbody tr").count()
            assert rows >= 10, f"산출물 {rows}종뿐"
            text = card.inner_text()
            assert "[확인 필요]" in text and "지금 받을 수 있는 것" in text, text[:120]
            # 연계 갱신 카드는 같은 CR 의 이전 분석이 있을 때만 나온다 (재생한 정답셋은 CR 마다 한 번씩이라 없다)
            link = "있음" if page.get_by_test_id("link").count() else "없음(이전 분석이 없는 CR)"
            return f"산출물 {rows}종 — 받을 수 있는 것·더 필요한 것·못 만드는 것 구분 · 연계 갱신 카드 {link}"
        self.check("UI-22a", "산출물", "산출물 탭 — 단계별 목록과 상태", catalog)
        self.shot(page, "23-session-deliverables.png", "분석 상세 — 산출물: 무엇을 받을 수 있고 무엇이 더 필요한지", full=True)

        def catalog_download():
            btn = page.get_by_test_id("catalog").locator("button.btn.xs", has_text="워드").first
            with page.expect_download(timeout=20000) as dl:
                btn.click()
            name = dl.value.suggested_filename
            assert name.endswith(".docx"), name
            size = Path(dl.value.path()).stat().st_size
            assert size > 2000, f"{size}바이트"
            return f"{name} ({size:,}바이트)"
        self.check("UI-22b", "산출물", "산출물 내려받기 (워드)", catalog_download)

        def catalog_hwpx():
            import zipfile
            btn = page.get_by_test_id("catalog").locator("button.btn.xs", has_text="한글").first
            with page.expect_download(timeout=20000) as dl:
                btn.click()
            name = dl.value.suggested_filename
            assert name.endswith(".hwpx"), name
            with zipfile.ZipFile(dl.value.path()) as z:
                names = z.namelist()
                assert names[0] == "mimetype" and z.read("mimetype") == b"application/hwp+zip", names[:2]
                body = z.read("Contents/section0.xml").decode("utf-8")
            assert "<hp:tbl" in body and "CR-" in body, body[:200]
            return f"{name} — 꾸러미 {len(names)}개 파일, 표 {body.count('<hp:tbl')}개 (한글 프로그램으로 여는 것은 이 시험이 보지 못함)"
        self.check("UI-22f", "산출물", "산출물 내려받기 (한글 .hwpx)", catalog_hwpx)

        def catalog_pdf():
            btn = page.get_by_test_id("catalog").locator("button.btn.xs", has_text="PDF").first
            with page.expect_download(timeout=120000) as dl:
                btn.click()
            name = dl.value.suggested_filename
            data = Path(dl.value.path()).read_bytes()
            assert name.endswith(".pdf") and data[:4] == b"%PDF", name
            import re
            pages = len(re.findall(rb"/Type\s*/Page[^s]", data))
            assert pages >= 1 and b"842" in data or b"841.9" in data, "가로 A4 가 아님"
            return f"{name} — {pages}쪽, {len(data):,}바이트 (가로 A4)"
        self.check("UI-22g", "산출물", "산출물 내려받기 (PDF)", catalog_pdf)

        def design():
            card = page.get_by_test_id("design")
            card.scroll_into_view_if_needed()
            before = card.get_by_test_id("design-count").inner_text()
            page.get_by_test_id("design-open").click()
            real = page.get_by_test_id("design-refs-0").get_attribute("placeholder")
            page.get_by_test_id("design-tobe-0").fill("화면 테스트가 적은 설계 — 새 등급 상수를 더한다")
            page.get_by_test_id("design-refs-0").fill("src/main/java/없는/파일.java:9999")
            page.get_by_test_id("design-by").fill("화면테스트")
            page.get_by_test_id("design-save").click()
            err = page.get_by_test_id("design-errors")
            err.wait_for(timeout=8000)
            assert "근거 파일이 없습니다" in err.inner_text(), err.inner_text()[:160]
            assert card.get_by_test_id("design-count").inner_text() == before, "거부했는데 작성 수가 바뀜"
            page.get_by_test_id("design-refs-0").fill(real)
            page.get_by_test_id("design-save").click()
            page.get_by_test_id("design-ok").wait_for(timeout=8000)
            after = card.get_by_test_id("design-count").inner_text()
            assert after != before, after
            return f"없는 줄을 근거로 → 받지 않음 · 실제 줄로 고쳐 저장 → {before} → {after}"
        self.check("UI-22d", "산출물", "설계 내용 적기 — 틀린 근거는 받지 않고, 고치면 받음", design)
        self.shot(page, "28-design.png", "분석 상세 — 설계 내용: 분석이 찾은 곳마다 '어떻게 고칠지'를 화면에서 적는다", full=True)

        def tests_tab():
            page.get_by_role("tab", name="테스트").click()
            box = page.get_by_test_id("tests")
            box.wait_for(timeout=8000)
            text = box.inner_text()
            assert "리플은 시험을 하지 않습니다" in text, text[:120]
            assert "Users" not in text, "실제 폴더 경로가 화면에 보임 (가상 값으로 바꾸지 못함)"
            assert "시험 항목" in text or "시험 시키기" in text or box.locator(".note").count() > 0, text[:200]
            btn = box.get_by_role("button", name="테스트 결과서 받기 (워드)")
            state = "없음" if btn.count() == 0 else ("받을 수 있음" if btn.is_enabled() else "시험 기록이 없어 잠김")
            return f"시험 항목·기록·결과서 템플릿 안내, 결과서 받기 단추 {state}"
        self.check("UI-22c", "산출물", "테스트 탭 — 시험 항목과 결과서", tests_tab)

        def test_run_card():
            card = page.get_by_test_id("test-run")
            card.scroll_into_view_if_needed()
            assert page.get_by_test_id("test-start").is_disabled(), "도구도 없는데 시험 돌리기가 열려 있음"
            page.get_by_test_id("test-kit").click()
            page.get_by_test_id("test-spec-open").click()
            ta = page.get_by_test_id("test-spec")
            ta.wait_for(timeout=8000)
            assert page.get_by_test_id("test-count").inner_text().strip() == "0건", "뼈대인데 테스트케이스가 있다고 함"
            ta.fill(ta.input_value() + "\ntest('TC-UT-001 화면 테스트가 넣은 예', async ({ page }) => {});\n")
            page.get_by_test_id("test-spec-save").click()
            page.wait_for_function("document.querySelector('[data-testid=test-count]').innerText.trim() === '1건'", timeout=8000)
            # 준비(Playwright 내려받기)를 하지 않았으므로 실행은 잠겨 있어야 한다 — 여기서 실제로 돌리지는 않는다
            assert page.get_by_test_id("test-start").is_disabled(), "준비 전인데 시험 돌리기가 열려 있음"
            page.get_by_test_id("test-spec-open").click()
            return "도구 만들기 → 뼈대 0건 → 스크립트 저장 1건 → 준비 전에는 실행 잠김 (실제 실행은 하지 않음)"
        self.check("UI-22e", "산출물", "시험 돌리기 — 도구 만들기·스크립트 저장·실행 잠금", test_run_card)
        self.shot(page, "24-session-tests.png", "분석 상세 — 테스트: 시험 도구·스크립트·준비·실행, 시험 기록, 결과서 받기", full=True)

        def baseline():
            self.go(page, "#/baseline")
            count = page.get_by_test_id("baseline-count").inner_text()
            for k in ["requirements", "screens", "programs", "tables", "testcases", "rtm"]:
                assert page.get_by_test_id(f"baseline-{k}").count() == 1, f"{k} 칸 없음"
            checks = page.get_by_test_id("baseline-checks").locator("li").count()
            assert "6종" in count, count
            return f"{' '.join(count.split())} · 소스와 맞는지 점검 {checks}건"
        self.check("UI-23a", "기준 산출물", "6종 현황과 소스 대조", baseline)
        self.shot(page, "25-baseline.png", "기준 산출물 — 6종이 있는지, 소스·산출물끼리 맞는지", full=True)

        def baseline_reject():
            # 프로그램 목록 자리에 CR 요청서를 넣는다 — 필요한 열이 없어 받지 않는다 (아무것도 저장하지 않음)
            self.expect_400 = True
            try:
                page.get_by_test_id("baseline-file-programs").set_input_files(str(self.root / "cr" / "cases" / "CR-001.xlsx"))
                err = page.get_by_test_id("baseline-err-programs")
                err.wait_for(timeout=8000)
                msg = err.inner_text()
                page.wait_for_timeout(300)
            finally:
                self.expect_400 = False
            assert "열" in msg or "머리글" in msg, msg
            return "다른 파일 → 받지 않음: " + " ".join(msg.split())[:90]
        self.check("UI-23b", "기준 산출물", "맞지 않는 파일은 사유와 함께 받지 않음", baseline_reject)
        self.shot(page, "25b-baseline-reject.png", "기준 산출물 — 열이 맞지 않는 파일은 무엇이 없는지 알려 주고 받지 않는다")

        def baseline_form():
            r = page.request.get(f"{self.base}/api/baseline/form?key=requirements")
            assert r.status == 200 and r.body()[:2] == b"PK", r.status
            return f"요구사항 정의서 빈 양식 {len(r.body()):,}바이트 (xlsx)"
        self.check("UI-23c", "기준 산출물", "빈 양식 내려받기", baseline_form)

        def rules():
            self.go(page, "#/rules")
            page.get_by_test_id("rules-save").wait_for()
            before = page.get_by_test_id("rules-hash").inner_text()
            assert page.get_by_test_id("rules-save").is_disabled(), "고친 것이 없는데 저장이 열려 있음"
            units = page.get_by_test_id("rules-units").locator("tbody tr").count()
            # 한 글자씩 쳐도 칸이 유지되는지 (fill 이 아니라 type)
            cell = page.get_by_test_id("unit-SCREEN-change-max")
            cell.click()
            cell.press("Control+a")
            page.keyboard.type("1.75")
            assert cell.input_value() == "1.75", cell.input_value()
            return f"단가 {page.get_by_test_id('rules-rates').locator('input').count()}칸, 단위 공수 {units}종, 규칙 버전 {before}"
        self.check("UI-23d", "단가·공수 기준", "지금 기준을 보여 주고 고칠 수 있음", rules)

        def rules_reject():
            # 걸리는 값만 넣는다 — 이 시험은 저장소의 설정을 바꾸지 않는다
            before = page.get_by_test_id("rules-hash").inner_text()
            page.get_by_test_id("share-DEV").fill("80")
            page.get_by_test_id("unit-SOURCE-change-min").fill("3")
            assert "115" in page.get_by_test_id("share-sum").inner_text()
            page.get_by_test_id("rules-save").click()
            err = page.get_by_test_id("rules-errors")
            err.wait_for()
            text = err.inner_text()
            assert "합이 100%" in text and "최소가 최대보다" in text, text
            assert page.get_by_test_id("rules-hash").inner_text() == before, "거부했는데 규칙 버전이 바뀜"
            assert page.get_by_test_id("rules-saved").count() == 0
            return f"사유 {err.locator('li').count()}건, 규칙 버전 그대로"
        self.check("UI-23e", "단가·공수 기준", "걸리는 값이 있으면 사유와 함께 아무것도 저장하지 않음", rules_reject)
        self.shot(page, "29-rules.png", "단가·공수 기준 — 계약 단가·단위 공수·역할 배분을 고친다 (걸리면 저장하지 않는다)", full=True)

        def project_box():
            self.go(page, "#/")
            box = page.get_by_test_id("project-box")
            box.locator("button.project-cur").click()
            menu = box.locator(".project-menu")
            menu.wait_for(timeout=5000)
            assert menu.locator(".project-item.on").count() == 1, "지금 프로젝트 표시 없음"
            assert "Users" not in menu.inner_text(), "실제 폴더 경로가 화면에 보임 (가상 값으로 바꾸지 못함)"
            page.get_by_test_id("project-new").click()
            form = page.get_by_test_id("project-create")
            form.wait_for(timeout=5000)
            assert form.get_by_role("button", name="만들기").is_disabled(), "빈 칸인데 만들기가 열려 있음"
            assert "만들어 내지 않고" in form.inner_text()
            return "프로젝트 목록·폴더 열기·새 프로젝트 만들기 (빈 칸이면 만들기 잠김) — 만들지는 않음"
        self.check("UI-24", "프로젝트", "프로젝트 고르기·새로 만들기 칸", project_box)
        self.shot(page, "26-project-box.png", "프로젝트 — 여러 프로젝트를 오가고, 새 프로젝트의 설정을 화면에서 만든다")
        page.get_by_test_id("project-box").locator("button.project-cur").click()

        def ai_runs():
            self.go(page, "#/ai")
            page.get_by_test_id("ai-runs").locator("tbody tr").first.wait_for(timeout=20000)
            rows = page.get_by_test_id("ai-runs").locator("tbody tr").count()
            assert page.get_by_test_id("ai-live-howto").count() == 1
            extra = " · 리플 있고 없고 비교" if page.get_by_test_id("ai-consistency").count() else ""
            return f"실제 AI 분석 기록 {rows}건{extra}"
        self.check("UI-25", "실제 AI 분석", "AI가 실제로 분석한 기록", ai_runs)
        self.shot(page, "27-ai-runs.png", "실제 AI 분석 — AI가 실제로 한 분석 기록과 리플이 거부한 답", full=True)

    def mobile(self, page: Page):
        print("[모바일 390×844]")
        for i, (h, name, file) in enumerate([("#/", "홈", "12-mobile-overview.png"),
                                             ("#/crs", "CR 목록", "13-mobile-cr-list.png"),
                                             ("#/log", "처리 기록", None), ("#/guide", "분석 규칙", None),
                                             ("#/intake", "CR 접수", None), ("#/knowledge", "지식 문서", None),
                                             ("#/baseline", "기준 산출물", None), ("#/rules", "단가·공수 기준", None), ("#/ai", "실제 AI 분석", None),
                                             ("#/" + getattr(self, "session_hash", "/").lstrip("/").replace("session/", "report/", 1) + "/summary", "고객 보고서", "14-mobile-report.png")]):
            def f(h=h):
                self.go(page, h)
                return self.no_hscroll(page)
            self.check(f"UI-15{chr(97 + i)}", "모바일", f"{name} 가로 넘침 없음", f)
            if file:
                self.shot(page, file, f"모바일 — {name}")

    # ------------------------------------------------------------ 보고서
    def finish(self, started: float, meta: dict):
        self.check("UI-16", "공통", "브라우저 콘솔 오류 없음",
                   lambda: (_ for _ in ()).throw(AssertionError("; ".join(self.console[:3]))) if self.console else "0건")
        self.check("UI-17", "공통", "API 실패 응답 없음",
                   lambda: (_ for _ in ()).throw(AssertionError("; ".join(self.api_fail[:3]))) if self.api_fail else "0건")
        passed = sum(r["ok"] for r in self.results)
        total = len(self.results)
        data = {"runAt": datetime.now().strftime("%Y-%m-%d %H:%M"), "seconds": round(time.time() - started, 1),
                "passed": passed, "total": total, **meta,
                "results": self.results, "console": self.console, "apiFailures": self.api_fail, "screenshots": self.screens}
        (self.report_dir / "results.json").write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")

        L = ["# 화면 테스트 결과", "",
             f"> {data['runAt']} · Playwright {meta.get('playwright', '')} · 헤드리스 Chromium · {data['seconds']}초",
             f"> 도구: [`webapp-testing` 스킬](../../skills/webapp-testing/SKILL.md) (`with_server.py` 로 서버 실행) + "
             "[`ripple-web/ui-test/`](../../ripple-web/ui-test/)", "",
             f"## 요약: **{passed} / {total} 통과**" + (" ✅" if passed == total else " ❌"), "",
             "| 영역 | 점검 | 결과 |", "|---|---|---|"]
        areas = {}
        for r in self.results:
            areas.setdefault(r["area"], []).append(r)
        for a, rs in areas.items():
            ok = sum(x["ok"] for x in rs)
            L.append(f"| {a} | {len(rs)}건 | {ok}/{len(rs)} {'✅' if ok == len(rs) else '❌'} |")
        L += ["", "## 상세", "", "| ID | 영역 | 시나리오 | 결과 | 확인 내용 |", "|---|---|---|---|---|"]
        for r in self.results:
            L.append(f"| {r['id']} | {r['area']} | {r['name']} | {'PASS' if r['ok'] else '**FAIL**'} | {r['detail'].replace('|', '/')} |")
        L += ["", "## 화면 캡처", ""]
        for s in self.screens:
            L += [f"### {s['caption']}", "", f"![{s['caption']}](../screenshots/{s['file']})", ""]
        L += ["## 다시 돌리기", "", "```bash",
              "pip install playwright && python -m playwright install chromium   # 처음 한 번",
              "python ripple-web/ui-test/run_ui_test.py                          # 또는 scripts\\ui-test.bat", "```", "",
              "테스트 데이터는 매번 임시 작업 폴더에 정답셋 15건을 재생해서 만든다 (`work/` 는 건드리지 않음).", "",
              "화면 테스트가 하지 않는 것: 시험을 실제로 돌리기(준비는 인터넷에서 내려받고, 실행은 떠 있는 앱이 있어야 한다), 프로젝트를 실제로 만들거나 바꾸기, 기준 산출물·산출물 템플릿을 실제로 올려 저장하기 "
              "(저장소 파일이 바뀌므로 시험하지 않는다 — 올리기는 받지 않는 경우만 확인한다)."]
        (self.report_dir / "ui-test-report.md").write_text("\n".join(L) + "\n", encoding="utf-8")
        print(f"\n결과: {passed}/{total} 통과 → docs/ui-test/ui-test-report.md")
        return passed == total


def main():
    ap = argparse.ArgumentParser(description="리플 대시보드 화면 테스트")
    ap.add_argument("--base", default="http://127.0.0.1:8787")
    ap.add_argument("--out", default=str(Path(__file__).resolve().parents[2]))
    args = ap.parse_args()
    run = Run(args.base, Path(args.out))
    started = time.time()
    from importlib.metadata import version
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        meta = {"playwright": version("playwright"), "browser": browser.version}
        for vp, fn in ((DESKTOP, run.desktop), (MOBILE, run.mobile)):
            ctx = browser.new_context(viewport=vp, device_scale_factor=2 if vp is MOBILE else 1,
                                      color_scheme="light", locale="ko-KR")
            page = ctx.new_page()
            run.watch(page)
            fn(page)
            ctx.close()
        browser.close()
    raise SystemExit(0 if run.finish(started, meta) else 1)


if __name__ == "__main__":
    main()
