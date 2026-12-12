package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.EvidenceStore;
import com.ripple.deliverable.TestScript;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.Test;

/** 화면 시험 스크립트 뼈대, 시험 결과·캡처 올리기 검사, 테스트 결과서. */
public class EvidenceTest {

    private static byte[] image(String format, int w, int h) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), format, bos);
        return bos.toByteArray();
    }

    private static ObjectNode item(String id, String status, String file) {
        ObjectNode o = Json.obj();
        o.put("id", id);
        o.put("status", status);
        o.put("date", "2026-11-02");
        o.put("by", "가상시험자");
        o.put("file", file);
        return o;
    }

    private static Path folder(ArrayNode results) throws Exception {
        Path dir = Files.createTempDirectory("evidence");
        Files.createDirectories(dir.resolve("evidence"));
        // 윈도우에서 만든 파일처럼 앞에 BOM 을 붙여 둔다 — 그래도 읽혀야 한다
        Files.writeString(dir.resolve("results.json"), "\uFEFF" + Json.pretty(results), StandardCharsets.UTF_8);
        return dir;
    }

    @Test
    public void 스크립트는_화면_주소가_있는_항목만_만들고_확인을_안_적으면_통과가_되지_않게_한다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        List<TestScript.Case> cases = TestScript.cases(s, e.index());
        assertFalse(cases.isEmpty());
        Set<String> ids = TestScript.ids(s);
        // 시험 번호는 시험 시나리오 문서의 번호와 같다
        Doc scenario = new Deliverables(e.spec, e.index()).build(s, Deliverables.TEST);
        for (Doc.Section sec : scenario.sections) {
            for (Doc.Table t : sec.tables) {
                int c = t.key.equals("unit") ? t.columnKeys.indexOf("seq") : t.key.equals("incidents") ? t.columnKeys.indexOf("doc") : t.columnKeys.indexOf("id");
                if (c >= 0 && !t.key.equals("summary")) {
                    t.rows.forEach(r -> assertTrue(t.key + " " + r.get(c), ids.contains(r.get(c))));
                }
            }
        }
        String ts = TestScript.generate(s, e.index(), "http://시험서버:8080");
        for (TestScript.Case c : cases) {
            assertTrue(ids.contains(c.id()));
            assertTrue(c.url().startsWith("/"));
            assertTrue(ts.contains("test('" + c.id() + " "));
            assertTrue(ts.contains("await page.goto(BASE + '" + c.url() + "');"));
        }
        // 화면 주소는 화면설계서의 것
        assertTrue(ts.contains("BASE + '" + e.index().screens.get("SCR-MBR-001").url() + "'"));
        // 확인을 적기 전에는 written = false → 결과가 '캡처만'
        assertEquals(cases.size(), ts.split("const written = false;", -1).length - 1);
        assertTrue(ts.contains(": mark?.written ? 'PASS' : 'CAPTURE_ONLY';"));
        assertTrue(ts.contains("const BASE = process.env.BASE_URL ?? 'http://시험서버:8080';"));
        assertTrue(ts.contains("캡처 속 글자는 가릴 수 없습니다"));
        // 화면이 없는 항목(배치·장애 등)은 손으로 할 목록에
        assertTrue(ts.contains("화면 주소가 없어 여기에 못 넣은 항목"));
        assertTrue(ts.contains("BAT-001"));
        assertEquals(ts, TestScript.generate(s, e.index(), "http://시험서버:8080"));
    }

    @Test
    public void 인프라_변경은_화면_시험이_없다고_적는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        assertTrue(TestScript.cases(s, e.index()).isEmpty());
        assertTrue(TestScript.generate(s, e.index(), null).contains("화면 주소가 있는 시험 항목이 없습니다"));
    }

    @Test
    public void 증적_없는_통과와_모르는_번호_가짜_그림은_하나도_받지_않는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        EvidenceStore store = new EvidenceStore(e.workDir);
        Set<String> ids = TestScript.ids(s);
        String tc = Json.strings(s.artifacts, "tcs").get(0);

        ArrayNode bad = Json.arr();
        bad.add(item(tc, "PASS", ""));                          // 통과인데 캡처 없음
        bad.add(item("TC-없는번호", "PASS", "evidence/a.png"));     // 이 분석의 항목이 아님
        bad.add(item("UT-01", "OK", ""));                       // 모르는 결과 값
        bad.add(item("UT-02", "FAIL", "evidence/fake.png"));    // 그림이 아닌 파일
        bad.add(item("UT-03", "PASS", "../outside.png"));       // 폴더 밖
        ObjectNode noDate = item("UT-04", "FAIL", "");
        noDate.remove("date");
        bad.add(noDate);
        bad.add(item("UT-05", "PASS", "evidence/missing.png")); // 없는 파일
        Path dir = folder(bad);
        Files.writeString(dir.resolve("evidence/fake.png"), "그림 아님", StandardCharsets.UTF_8);
        Files.write(dir.getParent().resolve("outside.png"), image("png", 4, 4));
        EvidenceStore.Result r = store.importFrom(s.id, dir, ids);
        assertFalse(r.ok());
        assertEquals(7, r.errors().size());
        String all = String.join("\n", r.errors());
        assertTrue(all, all.contains(tc + " — 통과인데 캡처가 없습니다"));
        assertTrue(all, all.contains("TC-없는번호 — 이 분석의 시험 항목이 아닙니다"));
        assertTrue(all, all.contains("UT-01 — 결과는 PASS"));
        assertTrue(all, all.contains("UT-02 — 그림 파일(PNG·JPEG)이 아니거나"));
        assertTrue(all, all.contains("UT-03 — 결과 폴더 밖의 파일"));
        assertTrue(all, all.contains("UT-04 — 수행일"));
        assertTrue(all, all.contains("UT-05 — 캡처 파일이 없습니다"));
        // 양식이 캡처를 요구하지 않으면 캡처 없는 통과는 받는다 (나머지 검사는 그대로)
        ArrayNode noCapture = Json.arr();
        noCapture.add(item(tc, "PASS", ""));
        EvidenceStore other = new EvidenceStore(java.nio.file.Files.createTempDirectory("ev-nocapture"));
        assertFalse(other.importFrom(s.id, folder(noCapture), ids, true).ok());
        assertTrue(other.importFrom(s.id, folder(noCapture), ids, false).ok());
        noCapture.add(item("TC-없는번호", "PASS", ""));
        assertFalse(other.importFrom(s.id, folder(noCapture), ids, false).ok());
        assertFalse(com.ripple.deliverable.Layout.of(Map.of()).captureRequired());
        assertTrue(com.ripple.deliverable.Layout.of(Map.of("test", Map.of("capture", "required"))).captureRequired());
        // 하나라도 걸리면 전부 받지 않는다
        assertFalse(store.has(s.id));
        assertEquals(List.of(Deliverables.REQUIREMENTS, Deliverables.DESIGN, Deliverables.CUTOVER, Deliverables.TEST), new Deliverables(e.spec, e.index(), store).available(s));
        try {
            new Deliverables(e.spec, e.index(), store).build(s, Deliverables.TEST_RESULT);
            fail("결과를 올리기 전에는 결과서를 만들 수 없어야 한다");
        } catch (IllegalStateException ex) {
            assertTrue(ex.getMessage().contains("시험 결과를 먼저 올리세요"));
        }
    }

    @Test
    public void 받은_결과는_결과서에_채워지고_캡처는_워드에_들어간다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        EvidenceStore store = new EvidenceStore(e.workDir);
        String tc = Json.strings(s.artifacts, "tcs").get(0);
        String reg = Json.strings(s.artifacts, "regressionTcs").get(0);

        ArrayNode ok = Json.arr();
        ok.add(item(tc, "PASS", "evidence/tc.png"));
        ok.add(item(reg, "CAPTURE_ONLY", "evidence/reg.jpg"));
        ok.add(item("UT-01", "FAIL", "").put("note", "기대와 다름"));
        ObjectNode skip = item("BAT-001", "SKIP", "");
        skip.remove("date");
        ok.add(skip);
        Path dir = folder(ok);
        byte[] png = image("png", 1280, 2400);
        byte[] jpg = image("jpg", 800, 600);
        Files.write(dir.resolve("evidence/tc.png"), png);
        Files.write(dir.resolve("evidence/reg.jpg"), jpg);
        EvidenceStore.Result r = store.importFrom(s.id, dir, TestScript.ids(s));
        assertTrue(String.valueOf(r.errors()), r.ok());
        assertEquals(4, r.accepted());
        assertEquals(Integer.valueOf(1), r.byStatus().get("PASS"));

        // 기본(양식이 캡처를 요구하지 않음): 결과만 채우고 캡처는 문서에 넣지 않는다
        Doc plain = new Deliverables(e.spec, e.index(), store).build(s, Deliverables.TEST_RESULT);
        for (Doc.Section sec : plain.sections) {
            assertTrue(sec.images.isEmpty());
        }
        assertTrue(DocRenderer.markdown(plain).contains("이 양식은 화면 캡처를 요구하지 않아 결과만 적습니다"));
        // 양식이 캡처를 요구하면 (deliverables.yaml 의 testResult.capture: required) 캡처를 넣는다
        Deliverables dv = new Deliverables(e.spec, e.index(), store)
                .layout(com.ripple.deliverable.Layout.of(Map.of(Deliverables.TEST_RESULT, Map.of("capture", "required"))));
        assertTrue(dv.available(s).contains(Deliverables.TEST_RESULT));
        Doc d = dv.build(s, Deliverables.TEST_RESULT);
        assertEquals("테스트 결과서", d.title);
        Map<String, List<String>> rows = new LinkedHashMap<>();
        Doc.Section evidence = null;
        for (Doc.Section sec : d.sections) {
            if (sec.key.equals("evidence")) {
                evidence = sec;
            }
            for (Doc.Table t : sec.tables) {
                int rc = t.columnKeys.indexOf("result");
                if (rc >= 0 && !t.key.equals("evidence")) {
                    t.rows.forEach(row -> rows.put(row.get(0), List.of(row.get(rc), t.columnKeys.contains("date") ? row.get(t.columnKeys.indexOf("date")) : "")));
                }
            }
        }
        assertEquals(List.of("통과", ""), rows.get(tc));
        assertEquals(List.of("캡처만 (확인 미작성)", "2026-11-02"), rows.get(reg));
        assertEquals(List.of("실패", "2026-11-02"), rows.get("UT-01"));
        assertEquals("건너뜀", rows.get("BAT-001").get(0));
        // 올리지 않은 항목은 그대로 비어 있다
        assertEquals(Doc.AFTER, rows.get("UT-02").get(0));
        assertNotNull(evidence);
        assertEquals(4, evidence.tables.get(0).rows.size());
        assertEquals(2, evidence.images.size());
        assertEquals(1280, evidence.images.get(0).width());
        // 지문은 올린 파일의 sha256 앞 12자
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(png)).substring(0, 12);
        assertTrue(evidence.tables.get(0).rows.get(0).contains(hash));
        assertTrue(d.meta.stream().anyMatch(m -> m[0].equals("시험 결과") && m[1].contains("통과 1") && m[1].contains("4건 수행")));
        assertEquals("CR-001_테스트결과서_초안.docx", Deliverables.fileName(s, Deliverables.TEST_RESULT, "docx"));

        // 워드: 그림 두 장이 들어가고 XML 이 깨지지 않는다
        Map<String, byte[]> docx = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(DocRenderer.docx(d)))) {
            for (ZipEntry en = zip.getNextEntry(); en != null; en = zip.getNextEntry()) {
                docx.put(en.getName(), zip.readAllBytes());
            }
        }
        assertEquals(png.length, docx.get("word/media/image1.png").length);
        assertEquals(jpg.length, docx.get("word/media/image2.jpg").length);
        for (String part : List.of("word/document.xml", "word/_rels/document.xml.rels", "[Content_Types].xml")) {
            javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(docx.get(part)));
        }
        String xml = new String(docx.get("word/document.xml"), StandardCharsets.UTF_8);
        assertTrue(xml.contains("r:embed=\"rIdImg1\"") && xml.contains("r:embed=\"rIdImg2\""));
        // 세로로 긴 캡처는 한 쪽 높이(5,400,000)로 줄인다 — 비율 유지
        assertTrue(xml.contains("<wp:extent cx=\"2880000\" cy=\"5400000\"/>"));
        // 마크다운은 그림을 파일로 잇고, 엑셀은 파일 이름만
        assertTrue(DocRenderer.markdown(d).contains("](증적/" + tc + ".png)"));
        assertNotNull(DocRenderer.xlsx(d));

        // 같은 번호를 다시 올리면 새 결과로 바뀐다
        ArrayNode again = Json.arr();
        again.add(item("UT-01", "PASS", "evidence/tc.png"));
        Path dir2 = folder(again);
        Files.write(dir2.resolve("evidence/tc.png"), png);
        assertTrue(store.importFrom(s.id, dir2, TestScript.ids(s)).ok());
        assertEquals(4, store.load(s.id).size());
        assertEquals("PASS", store.load(s.id).stream().filter(x -> x.path("id").asText().equals("UT-01")).findFirst().orElseThrow().path("status").asText());
    }
}
