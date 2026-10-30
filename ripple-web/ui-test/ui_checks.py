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

    # ------------------------------------------------------------ 공통
    def watch(self, page: Page):
        page.on("console", lambda m: self.console.append(f"[{m.type}] {m.text}") if m.type in ("error", "warning") else None)
        page.on("pageerror", lambda e: self.console.append(f"[pageerror] {e}"))
        page.on("response", lambda r: self.api_fail.append(f"{r.status} {r.request.method} {r.url}")
                if "/api/" in r.url and r.status >= 400 and not r.url.endswith("/api/upload") else None)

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
            ok, detail = False, f"{type(e).__name__}: {str(e).splitlines()[0][:200]}"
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

        def overview():
            self.go(page, "#/")
            assert page.locator("main h1").first.inner_text().strip() == "개요"
            for h in ["위험도 점수 — 규칙 vs 사람 판정", "계약 범위 판정", "CR별 정확도"]:
                assert page.get_by_role("heading", name=h).count() > 0, f"'{h}' 영역 없음"
            n = page.locator("main a[href^='#/session/']").count()
            assert n >= 15, f"세션 링크 {n}개"
            return f"지표 카드·차트 표시, 세션 링크 {n}개"
        self.check("UI-01", "개요", "지표 카드·차트·CR별 정확도 표시", overview)
        self.shot(page, "00-hero-overview.png", "개요 — 첫 화면")
        self.shot(page, "01-overview.png", "개요 — 정확도 지표와 위험도 규칙 vs 사람 판정", full=True)

        def crlist():
            self.go(page, "#/crs")
            rows = page.locator("main tbody tr")
            n = rows.count()
            assert n == 15, f"CR {n}건"
            return f"CR {n}건"
        self.check("UI-02", "CR 목록", "CR 15건 목록 표시", crlist)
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
        self.check("UI-05", "세션 상세", "목록 행 클릭 → 세션 상세 이동", open_session)
        self.shot(page, "00-hero-session.png", "세션 상세 — 첫 화면 (10단계 진행·판정 요약)")

        tabs = ["영향 범위", "계약 범위", "위험도·소요", "산출물", "정합성·확인", "하네스 기록", "분석서"]
        files = {"영향 범위": "03-session-impact.png", "위험도·소요": "04-session-risk-effort.png",
                 "계약 범위": "05-session-scope.png", "분석서": "06-session-report.png",
                 "하네스 기록": "07-session-harness.png"}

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
            self.check(f"UI-06{chr(97 + i)}", "세션 상세", f"탭 '{t}'", each_tab(t))
            if t in files:
                self.shot(page, files[t], f"세션 상세 — {t}", full=True)

        def precedent():
            page.get_by_role("tab", name="위험도·소요").click()
            card = page.locator(".card", has_text="유사 과거 CR 실적")
            card.wait_for(timeout=3000)
            n = card.locator("tbody tr").count()
            assert n >= 1, "유사 과거 CR 0건"
            assert card.locator(".prec-dot").count() >= 1, "실적 점 없음"
            return f"유사 과거 CR {n}건 · 실적 vs 참고 범위 표시"
        self.check("UI-06h", "세션 상세", "유사 과거 CR 실적(PRECEDENT) 카드", precedent)

        def log():
            self.go(page, "#/log")
            total = page.locator("main tbody tr").count()
            page.get_by_label("결정 필터").select_option("HARNESS")
            page.wait_for_timeout(200)
            h = page.locator("main tbody tr").count()
            assert 0 < h <= total, f"전체 {total}, 하네스 {h}"
            page.get_by_label("결정 필터").select_option("")
            return f"기록 {total}행 중 하네스 계산 {h}행 필터"
        self.check("UI-07", "하네스 기록", "결정 기록 표·필터", log)
        self.shot(page, "08-harness-log.png", "하네스 기록 — 모든 접수·제출·거부·계산 (decisions.tsv)")

        def guide():
            self.go(page, "#/guide")
            page.locator("main button", has_text="TRACE").first.click()
            page.wait_for_timeout(200)
            assert page.get_by_role("heading", name="TRACE · 영향 추적").count() > 0
            return "10단계 버튼 → TRACE 지침·게이트·도구 표시"
        self.check("UI-08", "하네스 지침", "단계별 지침 전환", guide)
        self.shot(page, "09-harness-guide.png", "하네스 지침 — 10단계, 단계별 게이트·도구·지시문", full=True)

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
            page.locator("input[type=file]").set_input_files(str(self.root / "cr" / "cases" / "CR-001.xlsx"))
            page.get_by_text("양식 검증 통과").wait_for(timeout=5000)
            return "CR-001.xlsx → 양식 검증 통과"
        self.check("UI-09", "CR 접수", "정상 요청서 업로드 → 검증 통과", intake_ok)
        self.shot(page, "10-intake.png", "CR 접수·실행 — xlsx 요청서 양식 검증 후 실행 방식 선택")

        def intake_bad():
            bad = self.report_dir / "_invalid-cr.json"
            bad.write_text(json.dumps({"crId": "CR-X", "title": ""}, ensure_ascii=False), encoding="utf-8")
            try:
                page.locator("input[type=file]").set_input_files(str(bad))
                page.get_by_text("양식 오류").wait_for(timeout=5000)
            finally:
                bad.unlink(missing_ok=True)
            n = page.locator(".note.err li").count()
            return f"필수 칸 빠진 요청서 → 양식 오류 {n}건 표시"
        self.check("UI-10", "CR 접수", "잘못된 요청서 → 오류 사유 표시", intake_bad)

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
        self.shot(page, "11-overview-dark.png", "개요 — 다크 테마")
        page.evaluate("try{localStorage.removeItem('ripple-theme')}catch(e){}")

    def mobile(self, page: Page):
        print("[모바일 390×844]")
        for i, (h, name, file) in enumerate([("#/", "개요", "12-mobile-overview.png"),
                                             ("#/crs", "CR 목록", "13-mobile-cr-list.png"),
                                             ("#/log", "하네스 기록", None), ("#/guide", "하네스 지침", None),
                                             ("#/intake", "CR 접수", None)]):
            def f(h=h):
                self.go(page, h)
                return self.no_hscroll(page)
            self.check(f"UI-12{chr(97 + i)}", "모바일", f"{name} 가로 넘침 없음", f)
            if file:
                self.shot(page, file, f"모바일 — {name}")

    # ------------------------------------------------------------ 보고서
    def finish(self, started: float, meta: dict):
        self.check("UI-13", "공통", "브라우저 콘솔 오류 없음",
                   lambda: (_ for _ in ()).throw(AssertionError("; ".join(self.console[:3]))) if self.console else "0건")
        self.check("UI-14", "공통", "API 실패 응답 없음",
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
              "테스트 데이터는 매번 임시 작업 폴더에 정답셋 15건을 재생해서 만든다 (`work/` 는 건드리지 않음)."]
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
