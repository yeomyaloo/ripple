package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Session;
import com.ripple.index.ArtifactIndex;
import com.ripple.util.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 화면 시험 스크립트 뼈대 (Playwright) — 이 변경요청의 시험 항목 가운데 화면이 있는 것마다 시험 하나.
 *
 * 리플이 아는 것만 적는다: 시험 번호, 이름, 열 화면 주소(화면설계서), 관련 요구사항, 바꾸는 내용.
 * 무엇을 누르고 무엇을 확인할지는 리플이 모른다. 그 자리는 [확인 필요] 로 비워 두고,
 * 비워 둔 채 돌리면 결과가 '통과'가 아니라 '캡처만'으로 남는다 — 화면만 열고 통과라고 적히는 일을 막는다.
 * 돌린 결과(results/*.json, evidence/*.png)는 `ripple evidence` 로 올려 검사를 받는다.
 */
public final class TestScript {
    public static final String FILE = "ripple-evidence.spec.ts";

    /** 시험 하나: 번호, 이름, 화면 주소, 설명 줄들 */
    public record Case(String id, String name, String url, List<String> notes) {
    }

    private TestScript() {
    }

    /** 이 분석의 시험 항목 번호 전부 — 시험 시나리오 문서의 번호와 같다 (결과를 올릴 때 이 번호만 받는다). */
    public static Set<String> ids(Session s) {
        Set<String> ids = new LinkedHashSet<>();
        int n = 1;
        for (JsonNode ignored : s.trace.path("impacts")) {
            ids.add(unitId(n++));
        }
        ids.addAll(Json.strings(s.artifacts, "tcs"));
        ids.addAll(Json.strings(s.artifacts, "regressionTcs"));
        JsonNode ctx = s.context == null ? Json.obj() : s.context;
        ctx.path("interfaces").forEach(x -> ids.add(x.path("id").asText()));
        ctx.path("batches").forEach(x -> ids.add(x.path("id").asText()));
        ctx.path("incidents").forEach(x -> ids.add(x.path("docId").asText()));
        ids.remove("");
        return ids;
    }

    public static String unitId(int n) {
        return "UT-" + String.format("%02d", n);
    }

    /** 화면이 있어 스크립트로 만들 수 있는 시험. */
    public static List<Case> cases(Session s, ArtifactIndex index) {
        Map<String, Case> out = new LinkedHashMap<>();
        int n = 1;
        for (JsonNode im : s.trace.path("impacts")) {
            String id = unitId(n++);
            if (!"SCREEN".equals(im.path("kind").asText())) {
                continue;
            }
            ArtifactIndex.Screen sc = index.screens.get(im.path("target").asText());
            if (sc != null && sc.url() != null && !sc.url().isBlank()) {
                out.put(id, new Case(id, "단위 — " + sc.name(), sc.url(), List.of("화면 " + sc.id() + " " + sc.name(), "변경 내용: " + im.path("change").asText())));
            }
        }
        List<String> tcs = new ArrayList<>(Json.strings(s.artifacts, "tcs"));
        Set<String> modify = Set.copyOf(tcs);
        tcs.addAll(Json.strings(s.artifacts, "regressionTcs"));
        for (String id : tcs) {
            ArtifactIndex.TestCase tc = index.testCases.get(id);
            ArtifactIndex.Screen sc = tc == null ? null : index.screens.get(tc.screenId());
            if (sc != null && sc.url() != null && !sc.url().isBlank()) {
                out.put(id, new Case(id, tc.name(), sc.url(), List.of("화면 " + sc.id() + " " + sc.name(), "요구사항 " + tc.requirementId(),
                        modify.contains(id) ? "이번 변경으로 내용이 달라지는 테스트케이스 — 고친 기대 결과로 확인" : "회귀 — 기존 동작이 그대로인지 확인")));
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Playwright 스크립트 글. */
    public static String generate(Session s, ArtifactIndex index, String baseUrl) {
        List<Case> cases = cases(s, index);
        Set<String> all = ids(s);
        Set<String> scripted = new LinkedHashSet<>();
        cases.forEach(c -> scripted.add(c.id()));
        List<String> manual = new ArrayList<>();
        all.forEach(id -> {
            if (!scripted.contains(id)) {
                manual.add(id);
            }
        });

        StringBuilder b = new StringBuilder();
        b.append("// 화면 시험 뼈대 — ").append(s.crId).append(' ').append(js(text(s.cr, "title"))).append('\n');
        b.append("// 리플이 분석 결과에서 만들었습니다 (분석 번호 ").append(s.id).append("). 시험 ").append(cases.size()).append("건.\n");
        b.append("//\n");
        b.append("// 쓰는 법\n");
        b.append("//   1) 시험마다 [확인 필요] 자리에 조작과 확인(expect)을 적고, written 을 true 로 바꿉니다.\n");
        b.append("//      적지 않고 돌리면 결과가 '통과'가 아니라 '캡처만'으로 남습니다.\n");
        b.append("//   2) npm i -D @playwright/test && npx playwright install chromium\n");
        b.append("//   3) BASE_URL=http://시험서버 RIPPLE_TESTER=이름 npx playwright test ").append(FILE).append('\n');
        b.append("//   4) java -jar ripple.jar evidence ").append(s.id).append(" <이 폴더>   ← 결과와 캡처를 올려 검사받기\n");
        b.append("//\n");
        b.append("// 주의: 캡처 속 글자는 가릴 수 없습니다. 반드시 시험 환경의 가짜 데이터로만 찍으세요.\n");
        if (!manual.isEmpty()) {
            b.append("//\n// 화면 주소가 없어 여기에 못 넣은 항목 ").append(manual.size()).append("건 — 손으로 시험하고 results/<번호>.json 을 직접 만듭니다:\n");
            b.append("//   ").append(String.join(", ", manual)).append('\n');
        }
        b.append("""
                import { test, type Page, type TestInfo } from '@playwright/test';
                import * as fs from 'fs';
                import * as path from 'path';

                """);
        b.append("const BASE = process.env.BASE_URL ?? '").append(js(baseUrl == null || baseUrl.isBlank() ? "http://localhost:8080" : baseUrl)).append("';\n");
        b.append("""
                const OUT = __dirname;
                type Mark = { id: string; written: boolean; file: string };

                /** 화면 전체를 찍어 evidence/<번호>.png 로 남긴다. written = 조작·확인을 적었는가. */
                async function capture(page: Page, info: TestInfo, id: string, written: boolean) {
                  fs.mkdirSync(path.join(OUT, 'evidence'), { recursive: true });
                  const file = `evidence/${id}.png`;
                  await page.screenshot({ path: path.join(OUT, file), fullPage: true });
                  info.annotations.push({ type: 'ripple', description: JSON.stringify({ id, written, file } satisfies Mark) });
                }

                // 시험이 끝날 때마다 results/<번호>.json 을 쓴다 — 리플이 읽는 형식
                test.afterEach(async ({ page }, info) => {
                  const id = info.title.split(' ')[0];
                  const raw = info.annotations.find((a) => a.type === 'ripple')?.description;
                  let mark: Mark | null = raw ? JSON.parse(raw) : null;
                  if (!mark && info.status !== 'skipped') {
                    // 캡처 전에 실패 — 실패한 화면이라도 남긴다
                    try {
                      fs.mkdirSync(path.join(OUT, 'evidence'), { recursive: true });
                      await page.screenshot({ path: path.join(OUT, `evidence/${id}.png`), fullPage: true });
                      mark = { id, written: false, file: `evidence/${id}.png` };
                    } catch { /* 화면을 못 찍음 */ }
                  }
                  const status = info.status === 'skipped' ? 'SKIP'
                    : info.status !== 'passed' ? 'FAIL'
                    : mark?.written ? 'PASS' : 'CAPTURE_ONLY';
                  fs.mkdirSync(path.join(OUT, 'results'), { recursive: true });
                  fs.writeFileSync(path.join(OUT, 'results', `${id}.json`), JSON.stringify({
                    id, status,
                    date: new Date().toISOString().slice(0, 10),
                    by: process.env.RIPPLE_TESTER ?? '',
                    file: mark?.file ?? '',
                    note: info.error?.message?.split('\\n')[0] ?? '',
                  }, null, 2));
                });

                """);
        for (Case c : cases) {
            b.append("test('").append(js(c.id())).append(' ').append(js(c.name())).append("', async ({ page }, info) => {\n");
            c.notes().forEach(nt -> b.append("  // ").append(nt.replace("\n", " ")).append('\n'));
            b.append("  const written = false; // [확인 필요] 아래를 적은 뒤 true 로\n");
            b.append("  await page.goto(BASE + '").append(js(c.url())).append("');\n");
            b.append("  // [확인 필요] 조작과 확인을 적으세요. 예: await expect(page.getByText('...')).toBeVisible();\n");
            b.append("  await capture(page, info, '").append(js(c.id())).append("', written);\n");
            b.append("});\n\n");
        }
        if (cases.isEmpty()) {
            b.append("// 화면 주소가 있는 시험 항목이 없습니다 (인프라 변경이거나 화면설계서에 주소가 없음).\n");
        }
        return b.toString();
    }

    private static String text(JsonNode n, String field) {
        String v = n == null ? null : Json.text(n, field);
        return v == null ? "" : v;
    }

    /** 작은따옴표 글자 안에 넣을 수 있게 */
    private static String js(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\r", " ").replace("\n", " ");
    }
}
