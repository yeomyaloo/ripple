package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Session;
import com.ripple.index.ArtifactIndex;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 화면 시험 도구 묶음 — 테스트케이스 → STEP → 캡처 3종 기록을 남기는 Playwright 폴더 하나.
 *
 * 리플이 만드는 것: 도구 파일(ripple-step.ts), 설정, 그리고 이 분석의 시험 항목이 적힌 시험 파일 뼈대(cases.spec.ts).
 * 리플이 만들지 않는 것: 무엇을 누르고 무엇을 확인할지. 그것은 화면을 아는 사람이나 AI가 뼈대에 적는다.
 * 뼈대를 그대로 돌리면 시험이 0건이라 기록이 남지 않고, 결과서 채우기(fill --run)가 "시험 기록이 없습니다"로 거부한다.
 * 이미 있는 시험 파일은 덮어쓰지 않는다 — 적어 둔 시험을 지우지 않기 위해.
 */
public final class TestKit {
    public static final String SPEC = "cases.spec.ts";
    public static final String HELPER = "ripple-step.ts";

    private TestKit() {
    }

    /** 시험 항목 번호 → 한 줄 설명. 번호는 {@link TestScript#ids} 와 같다. */
    public static Map<String, String> items(Session s, ArtifactIndex index) {
        Map<String, String> out = new LinkedHashMap<>();
        int n = 1;
        for (JsonNode im : s.trace.path("impacts")) {
            String target = im.path("target").asText();
            ArtifactIndex.Screen sc = index.screens.get(target);
            out.put(TestScript.unitId(n++), "[" + im.path("kind").asText() + "] " + target + (sc == null ? "" : " " + sc.name() + (blank(sc.url()) ? "" : " (" + sc.url() + ")"))
                    + " — " + one(im.path("change").asText()));
        }
        Set<String> modify = Set.copyOf(Json.strings(s.artifacts, "tcs"));
        for (String id : TestScript.ids(s)) {
            if (out.containsKey(id)) {
                continue;
            }
            ArtifactIndex.TestCase tc = index.testCases.get(id);
            if (tc == null) {
                out.put(id, "(인터페이스·배치·장애 이력 항목)");
                continue;
            }
            ArtifactIndex.Screen sc = index.screens.get(tc.screenId());
            out.put(id, (modify.contains(id) ? "[기존 TC · 내용 바뀜] " : "[기존 TC · 회귀] ") + one(tc.name()) + " · 요구사항 " + tc.requirementId()
                    + (sc == null ? "" : " · 화면 " + sc.id() + " " + sc.name() + (blank(sc.url()) ? "" : " (" + sc.url() + ")")));
        }
        return out;
    }

    /** 도구 묶음을 dir 에 쓴다. 돌려주는 것: 쓴 파일과 건너뛴 파일 설명. */
    public static List<String> write(Path dir, Session s, ArtifactIndex index, String baseUrl) {
        List<String> report = new ArrayList<>();
        // 도구 파일은 리플 판에 맞춰 늘 새로 쓴다
        Files2.write(dir.resolve(HELPER), resource("testkit/" + HELPER));
        report.add("도구: " + HELPER);
        writeOnce(dir.resolve("playwright.config.ts"), """
                import { defineConfig } from '@playwright/test';
                // 시험 기록이 서로 섞이지 않게 한 번에 하나씩 돌린다
                export default defineConfig({ testDir: '.', workers: 1, timeout: 60000, reporter: 'list', use: { viewport: { width: 1280, height: 900 }, locale: 'ko-KR' } });
                """, report);
        writeOnce(dir.resolve("package.json"), "{\"name\":\"ripple-screen-test\",\"private\":true,\"devDependencies\":{\"@playwright/test\":\"^1.49.1\"}}\n", report);
        writeOnce(dir.resolve(SPEC), spec(s, index, baseUrl), report);
        return report;
    }

    private static void writeOnce(Path p, String text, List<String> report) {
        if (Files.exists(p)) {
            report.add("그대로 둠(이미 있음): " + p.getFileName());
            return;
        }
        Files2.write(p, text);
        report.add("새로 씀: " + p.getFileName());
    }

    static String spec(Session s, ArtifactIndex index, String baseUrl) {
        Map<String, String> items = items(s, index);
        String base = blank(baseUrl) ? "http://localhost:8080" : baseUrl;
        StringBuilder b = new StringBuilder();
        b.append("// 화면 시험 — ").append(s.crId).append(' ').append(one(text(s.cr, "title"))).append('\n');
        b.append("// 리플이 분석 결과에서 만든 뼈대입니다 (분석 번호 ").append(s.id).append("). 아래에 테스트케이스를 적습니다.\n");
        b.append("//\n");
        b.append("// 이 분석의 시험 항목 ").append(items.size()).append("건 — 테스트케이스의 covers 에는 이 번호만 쓸 수 있습니다:\n");
        items.forEach((id, d) -> b.append("//   ").append(id).append("  ").append(d).append('\n'));
        b.append("//\n");
        b.append("// 적는 법\n");
        b.append("//   - 테스트케이스 하나 = test() 하나. 제목은 'TC-UT-001 이름' 처럼 번호로 시작 (단위 TC-UT-nnn, 통합 TC-IT-nnn).\n");
        b.append("//   - STEP 하나 = step() 하나. 수행 내용·입력·기대 결과를 글로 적고, 그 안에서 조작하고 expect 로 확인합니다.\n");
        b.append("//     expect 가 실패하면 그 STEP 은 실패로 기록됩니다. 확인 없이 '성공'이 되지 않게 STEP 마다 expect 를 하나 이상 둡니다.\n");
        b.append("//   - 기대 결과는 요청서·설계에 적힌 대로. 화면에 나온 것을 보고 거꾸로 맞추지 않습니다.\n");
        b.append("//   - 화면으로 확인할 수 없는 항목은 적지 않습니다. 결과서의 '제외 범위'에 번호가 그대로 남습니다.\n");
        b.append("//\n");
        b.append("// 돌리는 법\n");
        b.append("//   npm i && npx playwright install chromium\n");
        b.append("//   BASE_URL=").append(base).append(" RIPPLE_TESTER=이름 npx playwright test\n");
        b.append("//   java -jar ripple.jar fill ").append(s.id).append(" <결과서 양식.docx> --run run\n");
        b.append("//\n");
        b.append("// 주의: 캡처 속 글자는 가릴 수 없습니다. 반드시 시험 환경의 가짜 데이터로만 돌립니다.\n");
        b.append("import { test, expect } from '@playwright/test';\n");
        b.append("import { BASE, setup, newCase, step, save, open, send } from './ripple-step';\n\n");
        b.append("// 시험 환경 — 아는 만큼 적습니다. 모르면 비워 둡니다.\n");
        b.append("setup({ server: BASE, db: '' });\n\n");
        b.append("""
                // 예시 — 지우고 실제 테스트케이스를 적으세요.
                // test('TC-UT-001 로그인 — 틀린 비밀번호 거부', async ({ page }) => {
                //   const c = newCase({ id: 'TC-UT-001', kind: '단위', name: '로그인 — 틀린 비밀번호 거부', covers: ['UT-01'],
                //     requirementId: 'REQ-001', screen: 'SCR-001 / 로그인', api: 'POST /login', data: '아이디 test@example.com', precondition: '로그인하지 않은 상태' });
                //   await step(page, c, { action: '로그인 화면을 연다', input: '없음', expected: '아이디·비밀번호 입력란이 보인다' }, async () => {
                //     const req = await open(page, '/login');
                //     await expect(page.locator('input[name="password"]')).toBeVisible();
                //     return { actual: '입력란이 표시됨', req };
                //   });
                //   await step(page, c, { action: '틀린 비밀번호로 로그인한다', input: '비밀번호 = wrong', expected: '로그인되지 않고 오류 문구가 보인다' }, async () => {
                //     await page.fill('input[name="loginId"]', 'test@example.com');
                //     await page.fill('input[name="password"]', 'wrong');
                //     const req = await send(page, '/login', () => page.click('button[type="submit"]'));
                //     await expect(page.locator('.error')).toBeVisible();
                //     return { actual: '오류 문구가 표시됨', req };
                //   });
                //   save(c);
                // });
                """);
        return b.toString();
    }

    private static String resource(String name) {
        try (InputStream in = TestKit.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("리플 꾸러미에 " + name + " 이 없습니다");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String one(String s) {
        return s == null ? "" : s.replace("\r", " ").replace("\n", " ").strip();
    }

    private static String text(JsonNode n, String field) {
        String v = n == null ? null : Json.text(n, field);
        return v == null ? "" : v;
    }
}
