package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.ripple.engine.RippleEngine;
import com.ripple.ingest.DocParser;
import com.ripple.ingest.Extracted;
import com.ripple.ingest.Ingestor;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.spec.Spec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;

/**
 * 지식 문서 수집 — 여러 형식 읽기와 '읽기 어려운' 경우 (sample-docs/, scripts/gen_ingest_samples.py 로 만든 가상 문서).
 * 2단 PDF 읽는 순서, 머리말·꼬리말·쪽번호 빼기, 암호·스캔·손상·옛 형식 처리, 원본 위치 근거, 승인 전 검색 제외.
 */
public class IngestTest {

    private static Extracted parse(String name) throws IOException {
        Path p = TestSupport.root().resolve("sample-docs").resolve(name);
        return DocParser.parse(name, Files.readAllBytes(p));
    }

    private static List<String> texts(Extracted e) {
        return e.lines.stream().map(Extracted.Line::text).toList();
    }

    private static int indexOf(List<String> lines, String startsWith) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(startsWith)) {
                return i;
            }
        }
        return -1;
    }

    @Test
    public void 두단_PDF_는_왼쪽_단을_끝까지_읽고_오른쪽_단으로_간다() throws Exception {
        Extracted e = parse("contract-2col.pdf");
        assertEquals(Extracted.Status.OK, e.status);
        assertEquals(4, e.pages);
        assertEquals("유지보수 계약서 (가상)", e.title);
        List<String> t = texts(e);
        // 조항 순서가 그대로 (단이 섞이면 순서가 뒤집힌다)
        int prev = -1;
        for (int i = 1; i <= 27; i++) {
            int at = indexOf(t, "제" + i + "조 (");
            assertTrue("제" + i + "조 위치 " + at + " 가 앞 조항(" + prev + ") 뒤에 와야 함", at > prev);
            prev = at;
        }
        // 조항 제목 바로 다음 줄이 그 조항의 본문 (다른 단 글이 끼지 않음)
        assertTrue(t.get(indexOf(t, "제4조 (지체상금)") + 1).startsWith("납품이 늦어지면 지연 일수마다 계약 금액의 1천분의 1을 지체상금으로 낸다."));
        int sub = indexOf(t, "제19조 (하도급)");
        assertTrue(t.get(sub + 1).startsWith("하도급을 줄 때는 미리 서면 승인을 받는다."));
        assertTrue(String.join(" ", t.subList(sub + 1, sub + 3)).contains("Interoperability requirements apply to the subcontractor-provided components."));
        // 쪽마다 되풀이되는 머리말·꼬리말·쪽번호는 빠진다
        assertTrue(e.removedCount >= 8);
        assertTrue(t.stream().noneMatch(x -> x.contains("대외비 아님") || x.contains("계약번호 VM-2025-001") || x.matches("- \\d+ -")));
        // 표는 칸을 나눠 한 행씩
        assertTrue(t.contains("개발 | 550,000 | 야간·휴일 +50%"));
        assertTrue(e.brokenRatio() < 0.001);
    }

    @Test
    public void 크롬이_만든_PDF_의_날짜_경로_쪽번호_꼬리말은_들어오지_않는다() throws Exception {
        Extracted e = parse("minutes-chrome.pdf");
        assertEquals(Extracted.Status.OK, e.status);
        List<String> t = texts(e);
        assertTrue(t.stream().noneMatch(x -> x.contains("file:") || x.matches(".*\\d+/\\d+/\\d+, .*[AP]M.*")));
        assertTrue(t.contains("1. 결정 사항: 정산팀과는 구두로 합의했으며 회의록으로 남긴다. 담당: 가상PM2."));
        Extracted g = parse("ops-guide-chrome.pdf");
        List<String> gt = texts(g);
        assertTrue(indexOf(gt, "1. 지체상금") < indexOf(gt, "14. 서비스 수준 보고"));
        assertTrue(gt.contains("납품이 늦어지면 지연 일수마다 계약 금액의 1천분의 1을 지체상금으로 낸다. 운영 담당자는 이 지침을 분기마다 다시 읽고, 바뀐 내용이 있으면 변경 이력에 남긴다."));
    }

    @Test
    public void 암호_스캔_손상_잘림을_구분해_알려_준다() throws Exception {
        Extracted locked = parse("contract-print-locked.pdf");
        assertEquals("인쇄 제한만 걸린 PDF 는 읽는다", Extracted.Status.OK, locked.status);
        assertTrue(locked.warnings.stream().anyMatch(w -> w.contains("인쇄·복사 제한")));
        assertEquals(parse("contract-2col.pdf").chars(), locked.chars());

        Extracted open = parse("contract-open-locked.pdf");
        assertEquals(Extracted.Status.ENCRYPTED, open.status);
        assertTrue(open.lines.isEmpty());
        assertTrue(open.statusDetail.contains("암호를 풀고"));

        assertEquals("상호참조표가 깨져도 객체를 직접 훑어 읽는다", parse("contract-2col.pdf").chars(), parse("contract-broken-xref.pdf").chars());

        Extracted cut = parse("contract-truncated.pdf");
        assertEquals(Extracted.Status.WARN, cut.status);
        assertTrue(cut.statusDetail.contains("잘린 파일"));
        assertTrue(cut.chars() > 500);

        Extracted scan = parse("scanned.pdf");
        assertEquals(Extracted.Status.NEEDS_OCR, scan.status);
        assertTrue(scan.statusDetail.contains("OCR"));
    }

    @Test
    public void 오피스_한글_CSV_는_구조를_살려_읽는다() throws Exception {
        List<String> docx = texts(parse("requirements.docx"));
        assertTrue(docx.contains("요구사항 ID: REQ-MBR-004 · 내용: 회원 등급은 3단계로 운영한다 · 우선순위: 상"));
        assertTrue(parse("requirements.docx").lines.stream().anyMatch(l -> l.kind() == Extracted.Kind.LIST && l.text().startsWith("등급별 할인율")));

        Extracted x = parse("cr-register.xlsx");
        List<String> xt = texts(x);
        assertTrue(xt.contains("[4행] CR 번호: PCR-2025-001 · 제목: 다이아 등급 신설 · 요청일: 2025-02-02 · 공수(MD): 9.5 · 상태: 완료"));
        assertTrue("숨김 시트는 넣지 않는다", xt.stream().noneMatch(s -> s.contains("보이면 안 되는 칸")));
        assertTrue(x.warnings.stream().anyMatch(w -> w.contains("숨김 시트 '숨김'")));
        assertTrue(x.warnings.stream().anyMatch(w -> w.contains("수식 1칸")));
        assertEquals("시트 'CR 대장'", x.lines.stream().filter(l -> l.text().startsWith("[4행]")).findFirst().orElseThrow().loc());

        List<String> ppt = texts(parse("release-procedure.pptx"));
        assertTrue(ppt.contains("지표: 결제 오류율 · 롤백 기준: 1% 이상 10분 지속"));
        assertTrue(ppt.contains("(발표자 메모) 반영 전날 17시까지 작업계획서를 제출한다."));

        List<String> hwp = texts(parse("security-check.hwpx"));
        assertTrue(hwp.contains("웹 서버의 TLS 1.0 사용을 중지하고 TLS 1.2 이상만 허용한다."));
        assertTrue(hwp.contains("항목: 관리자 화면 · 조치: 접근 IP 제한"));

        Extracted csv = parse("timesheet-cp949.csv");
        assertTrue(csv.warnings.stream().anyMatch(w -> w.contains("MS949")));
        assertTrue(texts(csv).contains("[3행] 날짜: 2025-02-02 · 이름: 가상개발자 · CR: PCR-2025-001, 회의 · 시간: 6"));
    }

    @Test
    public void 한글_기본_형식_HWP를_읽는다() throws Exception {
        Extracted hwp = parse("ops-manual.hwp");
        assertEquals("hwp", hwp.format);
        assertEquals(Extracted.Status.OK, hwp.status);
        assertTrue("확장자 경고 없음: " + hwp.warnings, hwp.warnings.isEmpty());
        assertEquals("가상 운영 지침서 (가상 문서 — 실제 회사·고객사와 무관)", hwp.title);
        assertTrue(texts(hwp).contains("운영 반영은 평일 22시 이후에 한다. 결제 기능 변경은 월말 정산일(매월 마지막 영업일)을 피한다."));
        // 번호 붙은 짧은 줄은 제목, 그 아래 문단의 위치는 제목으로
        assertTrue(hwp.lines.stream().anyMatch(l -> l.kind() == Extracted.Kind.HEADING && l.text().equals("2. 반영 시간")));
        assertTrue(hwp.lines.stream().anyMatch(l -> l.text().startsWith("운영 반영은") && l.loc().equals("'2. 반영 시간'")));
        assertTrue(hwp.lines.stream().anyMatch(l -> l.kind() == Extracted.Kind.LIST && l.text().startsWith("※ 반영 전")));
        // 머리만 있는 손상 파일은 이유를 알려 주고 거절
        Extracted broken = parse("broken.hwp");
        assertEquals(Extracted.Status.FAIL, broken.status);
        assertTrue(broken.statusDetail.contains("한글 파일 구조"));
        // 같은 OLE 상자라도 한글이 아니면(옛 워드 등) 다른 형식으로 저장하라고 안내
        assertEquals(Extracted.Status.UNSUPPORTED, DocParser.parse("old.doc", java.util.Arrays.copyOf(Files.readAllBytes(TestSupport.root().resolve("sample-docs/ops-manual.hwp")), 512)).status);
    }

    @Test
    public void 확장자가_틀린_파일() throws Exception {
        Extracted wrong = parse("requirements-docx-named.pdf");
        assertEquals("docx", wrong.format);
        assertTrue(wrong.warnings.stream().anyMatch(w -> w.contains("실제 내용은 docx")));
        assertEquals(Extracted.Status.NEEDS_OCR, DocParser.parse("photo.jpg", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 1, 2}).status);
    }

    @Test
    public void 압축_폭탄과_외부_개체는_막는다() throws Exception {
        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bomb)) {
            z.putNextEntry(new ZipEntry("word/document.xml"));
            byte[] zeros = new byte[1 << 20];
            for (int i = 0; i < 70; i++) {
                z.write(zeros);
            }
            z.closeEntry();
        }
        Extracted b = DocParser.parse("bomb.docx", bomb.toByteArray());
        assertEquals(Extracted.Status.FAIL, b.status);
        assertTrue(b.statusDetail, b.statusDetail.contains("압축 폭탄"));

        ByteArrayOutputStream xxe = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(xxe)) {
            z.putNextEntry(new ZipEntry("word/document.xml"));
            z.write(("<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                    + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>&x;</w:t></w:r></w:p></w:body></w:document>")
                    .getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        Extracted x = DocParser.parse("xxe.docx", xxe.toByteArray());
        assertEquals(Extracted.Status.FAIL, x.status);
        assertTrue(x.lines.stream().noneMatch(l -> l.text().contains("root:")));
    }

    private static int count(String hay, String needle) {
        int n = 0;
        for (int i = hay.indexOf(needle); i >= 0; i = hay.indexOf(needle, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    public void 어절_단위로_줄을_바꾼_PDF_는_띄어쓰기를_살려_잇는다() throws Exception {
        Extracted e = parse("handbook-wordwrap.pdf");
        assertEquals(Extracted.Status.OK, e.status);
        String all = String.join("\n", texts(e));
        // 장마다 들어간 긴 문장 3개가 줄바꿈 자리에서 붙지 않고 원문 그대로 (예전에는 52문장 중 24문장이 "것을목적으로"처럼 붙었다)
        assertEquals(24, count(all, "세부 기준은 부속서에 따르며, 부속서와 본문이 다르면 본문을 우선한다."));
        assertEquals(24, count(all, "양 당사자는 이 조항의 이행 상황을 분기 보고회에서 함께 점검하고, 고칠 점이 있으면 회의록에 남긴 뒤 다음 분기부터 반영한다."));
        assertEquals(24, count(all, " 업무는 담당 부서가 월 단위로 실적을 정리하고, 예외가 생기면 운영 회의에 올려 처리 방향을 정한다."));
        assertTrue(all.contains("재해 시 목표 복구 시간은 24시간, 목표 복구 시점은 하루 전으로 한다."));
        // 문단 끝에서 다음 문단으로 넘어가지 않는다 (줄 끝 빈자리에 다음 줄 첫 어절이 들어갈 수 있었으면 문단 끝)
        assertTrue(texts(e).stream().anyMatch(t -> t.startsWith("비밀유지 업무는 담당 부서가")));
    }

    @Test
    public void 글자_단위로_꽉_채운_PDF_는_단어_가운데서_끊긴_한글을_붙인다() throws Exception {
        String all = String.join("\n", texts(parse("contract-2col.pdf")));
        assertTrue(all.contains("계약 금액의 1천분의 1을 지체상금으로 낸다."));
        assertFalse(all.contains("1천 분의"));
    }

    // ------------------------------------------------------------------ 수집 → 승인 → 검색

    /** 임시 저장소 (스펙·지식 문서 복사) — 실제 knowledge/ 를 건드리지 않게. */
    private static Path tempRepo() throws IOException {
        Path root = Files.createTempDirectory("ripple-ingest");
        for (String dir : List.of("ripple-spec", "knowledge")) {
            Path src = TestSupport.root().resolve(dir);
            try (Stream<Path> s = Files.walk(src)) {
                for (Path p : s.toList()) {
                    Path dst = root.resolve(dir).resolve(src.relativize(p).toString());
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(dst);
                    } else if (!p.toString().contains("ingested")) {
                        Files.copy(p, dst);
                    }
                }
            }
        }
        return root;
    }

    @Test
    public void 올린_문서는_승인해야_검색되고_원본_위치를_근거로_준다() throws Exception {
        Path root = tempRepo();
        RippleEngine engine = new RippleEngine(new Spec(root), Files.createTempDirectory("ripple-w"), java.time.Clock.systemUTC());
        Ingestor ing = engine.ingestor();
        byte[] pdf = Files.readAllBytes(TestSupport.root().resolve("sample-docs/contract-2col.pdf"));

        Ingestor.Result r = ing.ingest("contract-2col.pdf", pdf, Ingestor.Options.defaults());
        assertTrue(r.saved());
        assertEquals("draft", r.docStatus());
        assertTrue(r.docId().matches("DOC-[0-9A-F]{8}"));
        engine.reloadKnowledge();
        assertTrue("승인 전에는 검색되지 않는다", engine.knowledge().search("지체상금 1천분의 1", "doc", 5).isEmpty());
        assertTrue(engine.knowledge().errors().toString(), engine.knowledge().errors().isEmpty());

        assertTrue("같은 파일은 한 건", ing.ingest("다른이름.pdf", pdf, Ingestor.Options.defaults()).duplicate());

        ing.setStatusById(r.docId(), "approved");
        engine.reloadKnowledge();
        List<KnowledgeIndex.Hit> hits = engine.knowledge().search("지체상금 1천분의 1", null, 5);
        assertFalse(hits.isEmpty());
        KnowledgeIndex.Hit h = hits.get(0);
        assertEquals(r.docId(), h.doc().id);
        assertEquals("납품이 늦어지면 지연 일수마다 계약 금액의 1천분의 1을 지체상금으로 낸다.", h.quote());
        assertEquals("contract-2col.pdf 1쪽", h.source());
        assertNull("근거 인용 검사(KNOWLEDGE_QUOTE)를 그대로 통과", engine.knowledge().quoteError(h.doc().id, h.evidence(), h.quote()));

        // 엑셀은 시트·행까지
        Ingestor.Result xr = ing.ingest("cr-register.xlsx", Files.readAllBytes(TestSupport.root().resolve("sample-docs/cr-register.xlsx")),
                new Ingestor.Options("doc", true, "CR 접수 대장"));
        engine.reloadKnowledge();
        KnowledgeIndex.Hit xh = engine.knowledge().search("PCR-2025-027 회원 목록 엑셀", "doc", 3).get(0);
        assertEquals(xr.docId(), xh.doc().id);
        assertEquals("CR 접수 대장", xh.doc().title);
        assertEquals("cr-register.xlsx 시트 'CR 대장' 6행", xh.source());

        // 못 읽는 파일은 저장하지 않는다
        Ingestor.Result bad = ing.ingest("broken.hwp", Files.readAllBytes(TestSupport.root().resolve("sample-docs/broken.hwp")), Ingestor.Options.defaults());
        assertFalse(bad.saved());
        assertNull(bad.docId());

        // 필수 정보가 더 필요한 종류(과거 CR 등)는 파일만으로 만들지 않는다
        try {
            ing.ingest("x.txt", "글".getBytes(StandardCharsets.UTF_8), new Ingestor.Options("past-cr", false, null));
            fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("파일만으로 만들 수 없습니다"));
        }

        // 빼기 — 지우지 않고 작업 폴더로
        Path moved = ing.remove(r.docId());
        assertTrue(Files.exists(moved));
        engine.reloadKnowledge();
        assertNull(engine.knowledge().get(r.docId()));
        assertNotNull(engine.knowledge().get(xr.docId()));
    }

    @Test
    public void 긴_문서는_장마다_나눠_색인해_맞는_장을_근거로_준다() throws Exception {
        Path root = tempRepo();
        RippleEngine engine = new RippleEngine(new Spec(root), Files.createTempDirectory("ripple-w"), java.time.Clock.systemUTC());
        int before = engine.knowledge().unitCount();
        Ingestor.Result r = engine.ingestor().ingest("handbook-wordwrap.pdf",
                Files.readAllBytes(TestSupport.root().resolve("sample-docs/handbook-wordwrap.pdf")), new Ingestor.Options("doc", true, null));
        engine.reloadKnowledge();
        int added = engine.knowledge().unitCount() - before;
        assertTrue("24장짜리 안내서는 장마다 색인 단위가 된다: " + added, added >= 24);
        KnowledgeIndex.Hit h = engine.knowledge().search("재해 목표 복구 시간 24시간", "doc", 3).get(0);
        assertEquals(r.docId(), h.doc().id);
        assertTrue(h.quote(), h.quote().startsWith("재해 시 목표 복구 시간은 24시간"));
        assertTrue(h.source(), h.source().matches("handbook-wordwrap\\.pdf \\d쪽"));
        assertNull(engine.knowledge().quoteError(h.doc().id, h.evidence(), h.quote()));
        // 다른 장 내용으로 찾으면 그 장의 줄을 근거로
        KnowledgeIndex.Hit h2 = engine.knowledge().search("핵심 인력 교체 2주 전", "doc", 3).get(0);
        assertTrue(h2.quote(), h2.quote().startsWith("핵심 인력을 바꿀 때는 2주 전에 알리고"));
    }

    @Test
    public void 대시보드에서_올리고_승인하고_검색한다() throws Exception {
        Path root = tempRepo();
        RippleEngine engine = new RippleEngine(new Spec(root), Files.createTempDirectory("ripple-w"), java.time.Clock.systemUTC());
        com.ripple.web.DashboardServer server = new com.ripple.web.DashboardServer(engine);
        int port = server.start(0);
        java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().proxy(java.net.http.HttpClient.Builder.NO_PROXY).build();
        java.util.function.BiFunction<String, byte[], com.fasterxml.jackson.databind.JsonNode> call = (path, body) -> {
            try {
                var b = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + path));
                b = body == null && !path.startsWith("/api/knowledge/status") && !path.startsWith("/api/knowledge/remove") ? b.GET()
                        : b.POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(body == null ? new byte[0] : body)).header("X-Ripple", "1");
                return com.ripple.util.Json.parse(http.send(b.build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body());
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        };
        try {
            byte[] hwpx = Files.readAllBytes(TestSupport.root().resolve("sample-docs/security-check.hwpx"));
            var up = call.apply("/api/knowledge/ingest?name=" + java.net.URLEncoder.encode("보안점검.hwpx", StandardCharsets.UTF_8) + "&type=security", hwpx);
            assertEquals("OK", up.path("status").asText());
            assertTrue(up.path("saved").asBoolean());
            String id = up.path("docId").asText();

            var list = call.apply("/api/knowledge", null);
            var mine = java.util.stream.StreamSupport.stream(list.path("docs").spliterator(), false).filter(d -> d.path("ingested").asBoolean()).toList();
            assertEquals(1, mine.size());
            assertEquals("draft", mine.get(0).path("status").asText());
            assertEquals("OK", mine.get(0).path("parseStatus").asText());
            assertTrue(list.path("ingestTypes").toString().contains("doc"));

            String q = "/api/knowledge/search?q=" + java.net.URLEncoder.encode("관리자 화면 접근 IP", StandardCharsets.UTF_8) + "&type=security";
            assertFalse(call.apply(q, null).path("results").toString().contains(id));
            assertEquals("approved", call.apply("/api/knowledge/status?id=" + id + "&status=approved", null).path("status").asText());
            var hit = call.apply(q, null).path("results").get(0);
            assertEquals(id, hit.path("docId").asText());
            assertEquals("보안점검.hwpx", hit.path("source").asText());
            assertEquals("항목: 관리자 화면 · 조치: 접근 IP 제한", hit.path("quote").asText());

            var view = call.apply("/api/knowledge/doc?id=" + id, null);
            assertTrue(view.path("lines").toString().contains("TLS 1.2 이상만 허용한다"));

            var refused = call.apply("/api/knowledge/ingest?name=broken.hwp", Files.readAllBytes(TestSupport.root().resolve("sample-docs/broken.hwp")));
            assertEquals("FAIL", refused.path("status").asText());
            assertFalse(refused.path("saved").asBoolean());
            assertTrue(call.apply("/api/knowledge/status?id=PCR-2025-001&status=approved", null).path("error").asText().contains("수집한 문서가 아닙니다"));
        } finally {
            server.stop();
        }
    }
}
