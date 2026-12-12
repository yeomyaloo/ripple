package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * 테스트케이스 블록 양식 채우기 — "테스트케이스마다 블록을 복사하고, STEP 마다 캡처를 붙이는" 단위·통합 테스트 결과서 양식.
 *
 * 양식의 모양 (이름으로 알아본다)
 *  - 테스트케이스 블록: "TC-UT-001 (테스트명 입력)" 처럼 TC 번호로 시작하는 제목부터 다음 TC 제목(또는 다음 장 제목) 앞까지
 *  - STEP 블록: 그 안에서 "STEP 1" 제목부터 다음 STEP 제목(또는 "최종 판정") 앞까지. 캡처 자리는 "캡처 이미지" 라고 적힌 한 칸짜리 표
 *  - 요약 표(전체·성공·실패…), 목록 표(TC ID·테스트명·결과…), 이름 옆 빈 칸(작성일, 서버, 브라우저 …)
 *
 * 채우는 값은 시험 기록 폴더에서 온다 — cases/&lt;TC 번호&gt;.json (STEP 별 수행 내용·기대·실제·판정·캡처 3종), env.json, evidence/*.png.
 * 기록은 채우기 전에 검사한다: 분석의 시험 항목과 이어지지 않는 테스트케이스, 판정이 STEP 결과와 다른 것,
 * 성공인데 실행 화면 캡처가 없는 STEP, 그림이 아닌 캡처는 거부하고 하나라도 걸리면 채우지 않는다.
 * 리플은 시험을 하지 않고, 기대 결과나 판정을 지어내지 않는다. 양식의 결재란·결함 목록은 손대지 않는다.
 */
public final class TestRunFiller {
    private static final String W = TemplateFiller.W;
    private static final Pattern TC_TITLE = Pattern.compile("^(TC-[A-Za-z]+-\\d+)\\b.*");
    private static final Pattern STEP_TITLE = Pattern.compile("^STEP\\s*\\d+.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHAPTER = Pattern.compile("^\\d+\\.\\s+\\S.*");
    private static final Map<String, String> VERDICT = Map.of("PASS", "성공", "FAIL", "실패", "HOLD", "보류");

    public record Result(byte[] docx, List<String> errors, List<String> report) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private TestRunFiller() {
    }

    // ---------------------------------------------------------------- 시험 기록 읽기·검사

    /** 시험 기록 폴더의 테스트케이스들 (번호 순). 검사에 걸린 것은 errors 에. */
    static List<JsonNode> loadCases(Path run, Set<String> knownIds, List<String> errors) {
        List<JsonNode> cases = new ArrayList<>();
        Path dir = run.resolve("cases");
        if (!Files.isDirectory(dir)) {
            errors.add("시험 기록이 없습니다 — " + dir + " 에 <TC 번호>.json 이 있어야 합니다");
            return cases;
        }
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.filter(x -> x.getFileName().toString().endsWith(".json")).sorted().toList()) {
                String text = Files.readString(p, StandardCharsets.UTF_8);
                cases.add(Json.parse(text.startsWith("﻿") ? text.substring(1) : text));
            }
        } catch (IOException | RuntimeException e) {
            errors.add("시험 기록을 읽지 못했습니다: " + e.getMessage());
            return cases;
        }
        if (cases.isEmpty()) {
            errors.add("시험 기록이 없습니다 — " + dir + " 가 비어 있습니다");
        }
        Path base = run.toAbsolutePath().normalize();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode c : cases) {
            String id = c.path("id").asText("");
            String label = id.isBlank() ? "(번호 없음)" : id;
            if (id.isBlank() || !seen.add(id)) {
                errors.add("[테스트케이스] " + label + " — 번호가 없거나 겹칩니다");
                continue;
            }
            if (!List.of("단위", "통합").contains(c.path("kind").asText())) {
                errors.add("[테스트케이스] " + label + " — 구분(kind)은 단위 또는 통합이어야 합니다");
            }
            // 분석의 시험 항목과 이어져야 한다 — 분석 범위 밖을 시험했다고 적는 것을 막는다
            if (c.path("covers").size() == 0) {
                errors.add("[항목 확인] " + label + " — 어느 시험 항목을 확인한 것인지(covers) 없습니다");
            }
            for (JsonNode k : c.path("covers")) {
                if (!knownIds.contains(k.asText())) {
                    errors.add("[항목 확인] " + label + " — 이 분석의 시험 항목이 아닙니다: " + k.asText());
                }
            }
            if (c.path("steps").size() == 0) {
                errors.add("[STEP] " + label + " — STEP 이 없습니다");
            }
            boolean allPass = true;
            for (JsonNode st : c.path("steps")) {
                String sl = label + " STEP " + st.path("no").asInt();
                String v = st.path("verdict").asText("");
                if (!VERDICT.containsKey(v)) {
                    errors.add("[판정] " + sl + " — 판정은 PASS · FAIL · HOLD 중 하나여야 합니다: \"" + v + "\"");
                }
                allPass &= "PASS".equals(v);
                for (String f : List.of("action", "expected", "actual")) {
                    if (st.path(f).asText("").isBlank()) {
                        errors.add("[STEP] " + sl + " — " + Map.of("action", "수행 내용", "expected", "기대 결과", "actual", "실제 결과").get(f) + "이 비어 있습니다");
                    }
                }
                String screen = st.path("captures").path("screen").asText("");
                if ("PASS".equals(v) && screen.isBlank()) {
                    errors.add("[증적 확인] " + sl + " — 성공인데 실행 화면 캡처가 없습니다. 증적 없는 성공은 받지 않습니다");
                }
                for (String k : List.of("screen", "request", "response")) {
                    String file = st.path("captures").path(k).asText("");
                    if (file.isBlank()) {
                        continue;
                    }
                    Path p = base.resolve(file).normalize();
                    if (!p.startsWith(base) || !Files.isRegularFile(p)) {
                        errors.add("[증적 확인] " + sl + " — 캡처 파일이 없거나 시험 기록 폴더 밖입니다: " + file);
                        continue;
                    }
                    try {
                        if (Files.size(p) > EvidenceStore.MAX_IMAGE_BYTES || EvidenceStore.imageSize(Files.readAllBytes(p)) == null) {
                            errors.add("[증적 확인] " + sl + " — 그림 파일(PNG·JPEG)이 아니거나 너무 큽니다: " + file);
                        }
                    } catch (IOException e) {
                        errors.add("[증적 확인] " + sl + " — 캡처를 읽지 못했습니다: " + file);
                    }
                }
            }
            String cv = c.path("verdict").asText("");
            if (!VERDICT.containsKey(cv)) {
                errors.add("[판정] " + label + " — 최종 판정은 PASS · FAIL · HOLD 중 하나여야 합니다: \"" + cv + "\"");
            } else if (allPass && c.path("steps").size() > 0 && !"PASS".equals(cv)) {
                errors.add("[판정] " + label + " — STEP 이 모두 성공인데 최종 판정이 " + VERDICT.get(cv) + "입니다");
            }
            if (!allPass && "PASS".equals(cv)) {
                errors.add("[판정] " + label + " — 실패·보류 STEP 이 있는데 최종 판정이 성공입니다");
            }
        }
        return cases;
    }

    // ---------------------------------------------------------------- 채우기

    public static Result fill(byte[] template, Session s, String projectName, Path run, Set<String> knownIds) {
        List<String> errors = new ArrayList<>();
        List<String> report = new ArrayList<>();
        List<JsonNode> cases = loadCases(run, knownIds, errors);
        if (!errors.isEmpty()) {
            return new Result(null, errors, report);
        }
        // 양식의 순서대로 — 단위 먼저, 그다음 통합. 같은 구분 안에서는 번호 순
        cases.sort((a, b) -> {
            int ka = "통합".equals(a.path("kind").asText()) ? 1 : 0;
            int kb = "통합".equals(b.path("kind").asText()) ? 1 : 0;
            return ka != kb ? ka - kb : a.path("id").asText().compareTo(b.path("id").asText());
        });
        JsonNode env =Files.exists(run.resolve("env.json")) ? Json.read(run.resolve("env.json")) : Json.obj();
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(template))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                parts.put(e.getName(), zip.readAllBytes());
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("양식 파일을 읽지 못했습니다: " + e.getMessage());
        }
        if (!parts.containsKey("word/document.xml")) {
            throw new IllegalArgumentException("워드 양식(docx)이 아닙니다 — word/document.xml 이 없습니다");
        }
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document xml = f.newDocumentBuilder().parse(new ByteArrayInputStream(parts.get("word/document.xml")));
            Element body = TemplateFiller.first(xml.getDocumentElement(), "body");
            Images images = new Images(run, parts);

            // (1) 테스트케이스 블록 — 양식의 블록을 본으로 시험 수만큼 복사해 채운다
            int blocks = fillBlocks(xml, body, cases, images, report);

            // (2) 블록 밖: 표지·환경·요약·목록
            Map<String, String> scalars = scalars(s, projectName, cases, env, knownIds);
            String heading = "";
            for (Node n : TemplateFiller.children(body)) {
                if (!(n instanceof Element el)) {
                    continue;
                }
                if (el.getLocalName().equals("p")) {
                    String text = TemplateFiller.text(el).strip();
                    if (isHeading(el) && !text.isEmpty()) {
                        heading = text;
                        if (TC_TITLE.matcher(text).matches()) {
                            heading = "TC";   // 블록 안은 이미 채웠다
                        }
                        continue;
                    }
                    if (heading.equals("TC")) {
                        continue;
                    }
                    fillParagraph(el, heading, scalars, report);
                } else if (el.getLocalName().equals("tbl") && !heading.equals("TC")) {
                    fillOuterTable(el, heading, cases, scalars, report);
                }
            }
            images.finish();
            // 쪽 머리글·바닥글의 자리 표시도 바꾼다 (글자가 한 묶음으로 적혀 있을 때)
            for (String name : new ArrayList<>(parts.keySet())) {
                if (name.matches("word/(header|footer)\\d*\\.xml")) {
                    // 워드는 한 문장을 여러 글자 묶음으로 쪼개 적으므로 문단 단위로 본다. 쪽 번호 같은 필드가 든 문단은 건드리지 않는다
                    Document hx = f.newDocumentBuilder().parse(new ByteArrayInputStream(parts.get(name)));
                    org.w3c.dom.NodeList ps = hx.getElementsByTagNameNS(W, "p");
                    boolean changed = false;
                    for (int i = 0; i < ps.getLength(); i++) {
                        Element hp = (Element) ps.item(i);
                        String t = TemplateFiller.text(hp);
                        String r = t.replace("(프로젝트명)", scalars.get("(프로젝트명)")).replace("(CR-YYYY-NNN)", scalars.get("(CR-YYYY-NNN)"));
                        if (!r.equals(t) && hp.getElementsByTagNameNS(W, "fldChar").getLength() == 0 && hp.getElementsByTagNameNS(W, "fldSimple").getLength() == 0) {
                            TemplateFiller.setParagraph(hp, r);
                            changed = true;
                        }
                    }
                    if (changed) {
                        parts.put(name, TemplateFiller.serialize(hx));
                        report.add("채운 머리글·바닥글: " + name.substring(5));
                    }
                }
            }
            // 목차·쪽 번호는 워드가 열 때 다시 계산하게 한다
            String settings = parts.containsKey("word/settings.xml") ? new String(parts.get("word/settings.xml"), StandardCharsets.UTF_8) : null;
            if (settings != null && !settings.contains("updateFields")) {
                parts.put("word/settings.xml", settings.replaceFirst("(<w:settings[^>]*>)", "$1<w:updateFields w:val=\"true\"/>").getBytes(StandardCharsets.UTF_8));
            }
            parts.put("word/document.xml", TemplateFiller.serialize(xml));
            report.add(0, "테스트케이스 " + cases.size() + "건을 양식 블록 " + blocks + "개로 채움 · 캡처 " + images.count + "장");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("양식을 채우지 못했습니다: " + e.getMessage(), e);
        }
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
            zip.finish();
            return new Result(bos.toByteArray(), errors, report);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 표지·환경에 넣을 값 — 시험 기록과 분석에 있는 것만. */
    private static Map<String, String> scalars(Session s, String project, List<JsonNode> cases, JsonNode env, Set<String> knownIds) {
        Map<String, String> m = new LinkedHashMap<>();
        String date = cases.stream().map(c -> c.path("at").asText("")).filter(x -> x.length() >= 10).map(x -> x.substring(0, 10)).max(String::compareTo).orElse("");
        String by = cases.stream().map(c -> c.path("by").asText("")).filter(x -> !x.isBlank()).findFirst().orElse("");
        m.put("(프로젝트명)", project);
        m.put("(CR-YYYY-NNN)", s.crId);
        m.put("작성일", date);
        m.put("일자", date);
        m.put("작성자", by);
        m.put("서버", env.path("server").asText(""));
        m.put("빌드 버전", env.path("build").asText(""));
        m.put("DB", env.path("db").asText(""));
        m.put("브라우저", env.path("browser").asText(""));
        m.put("테스트 기간", env.path("period").asText(""));
        m.put("수행 인원", env.path("people").asText(""));
        List<String> unit = new ArrayList<>();
        List<String> integ = new ArrayList<>();
        Set<String> covered = new LinkedHashSet<>();
        for (JsonNode c : cases) {
            ("통합".equals(c.path("kind").asText()) ? integ : unit).add(c.path("id").asText() + " " + c.path("name").asText());
            c.path("covers").forEach(k -> covered.add(k.asText()));
        }
        m.put("단위 테스트", String.join("\n", unit));
        m.put("통합 테스트", integ.isEmpty() ? "해당 없음" : String.join("\n", integ));
        List<String> rest = new ArrayList<>();
        knownIds.forEach(k -> {
            if (!covered.contains(k)) {
                rest.add(k);
            }
        });
        m.put("제외 범위", rest.isEmpty() ? "없음 — 분석의 시험 항목을 모두 확인함"
                : "분석의 시험 항목 " + knownIds.size() + "건 중 이 화면 시험이 확인하지 않은 " + rest.size() + "건: " + String.join(", ", rest) + " (화면이 없는 프로그램 단위·회귀 항목 — 별도 시험 필요)");
        long pass = cases.stream().filter(c -> "PASS".equals(c.path("verdict").asText())).count();
        m.put("목적", s.crId + " (" + TemplateFiller.clean(text(s.cr, "title")) + ") 변경 사항이 요청대로 구현되었는지 실제 화면에서 확인한다.");
        m.put("종합 의견", "전체 " + cases.size() + "건 중 " + pass + "건 성공" + (pass == cases.size() ? "." : ", " + (cases.size() - pass) + "건은 실패 또는 보류 — 아래 상세와 결함 목록 참조.")
                + " 분석의 시험 항목 " + knownIds.size() + "건 중 " + covered.size() + "건을 이 시험으로 확인했다.");
        return m;
    }

    private static String text(JsonNode n, String field) {
        String v = n == null ? null : Json.text(n, field);
        return v == null ? "" : v;
    }

    /** 블록 밖 문단 — (프로젝트명) 같은 자리 표시와, 목적·종합 의견의 "(예: …)" 문단. */
    private static void fillParagraph(Element p, String heading, Map<String, String> scalars, List<String> report) {
        String text = TemplateFiller.text(p);
        String out = text;
        for (String token : List.of("(프로젝트명)", "(CR-YYYY-NNN)")) {
            if (out.contains(token) && !scalars.get(token).isBlank()) {
                out = out.replace(token, scalars.get(token));
            }
        }
        if (text.strip().startsWith("(예:")) {
            if (heading.contains("목적")) {
                out = scalars.get("목적");
                report.add("채운 문단: " + heading);
            } else if (heading.contains("종합 의견")) {
                out = scalars.get("종합 의견");
                report.add("채운 문단: " + heading);
            }
        }
        if (!out.equals(text)) {
            TemplateFiller.setParagraph(p, out);
        }
    }

    /** 블록 밖 표 — 요약, 목록, 개정 이력, 이름 옆 빈 칸. 그 밖의 표(결함 목록·승인)는 손대지 않는다. */
    private static void fillOuterTable(Element tbl, String heading, List<JsonNode> cases, Map<String, String> scalars, List<String> report) {
        List<Element> rows = TemplateFiller.kids(tbl, "tr");
        if (rows.isEmpty()) {
            return;
        }
        List<String> header = cellTexts(rows.get(0));
        // 요약 표
        if (header.contains("전체") && header.contains("성공") && header.contains("실패")) {
            for (Element r : rows.subList(1, rows.size())) {
                List<Element> cells = TemplateFiller.kids(r, "tc");
                String kind = TemplateFiller.text(cells.get(0)).strip();
                List<JsonNode> of = cases.stream().filter(c -> kind.startsWith("합계") || kind.startsWith(c.path("kind").asText())).toList();
                if (!kind.startsWith("합계") && !kind.startsWith("단위") && !kind.startsWith("통합")) {
                    continue;
                }
                long total = of.size();
                long pass = of.stream().filter(c -> "PASS".equals(c.path("verdict").asText())).count();
                long hold = of.stream().filter(c -> "HOLD".equals(c.path("verdict").asText())).count();
                long fail = total - pass - hold;
                long defects = of.stream().filter(c -> !c.path("defectId").asText("").isBlank()).count();
                Map<String, String> v = Map.of("전체", String.valueOf(total), "성공", String.valueOf(pass), "실패", String.valueOf(fail), "보류", String.valueOf(hold),
                        "통과율", total == 0 ? "—" : Math.round(pass * 100.0 / total) + " %", "결함 수", String.valueOf(defects));
                for (int i = 1; i < cells.size() && i < header.size(); i++) {
                    if (v.containsKey(header.get(i))) {
                        TemplateFiller.setCell(cells.get(i), v.get(header.get(i)));
                    }
                }
            }
            report.add("채운 표: " + heading + " (요약)");
            return;
        }
        // 목록 표
        if (header.contains("TC ID") && header.contains("결과") && header.size() >= 4) {
            Element model = rows.size() > 1 ? rows.get(1) : rows.get(0);
            Node after = rows.get(rows.size() - 1).getNextSibling();
            for (int i = 1; i < rows.size(); i++) {
                tbl.removeChild(rows.get(i));
            }
            for (JsonNode c : cases) {
                Element row = (Element) model.cloneNode(true);
                List<Element> cells = TemplateFiller.kids(row, "tc");
                for (int i = 0; i < cells.size() && i < header.size(); i++) {
                    String h = header.get(i);
                    String v = h.equals("TC ID") ? c.path("id").asText() : h.equals("구분") ? c.path("kind").asText()
                            : h.startsWith("요구사항") ? c.path("requirementId").asText() : h.startsWith("화면") ? c.path("screen").asText()
                            : h.startsWith("테스트명") ? c.path("name").asText() : h.equals("결과") ? VERDICT.getOrDefault(c.path("verdict").asText(), "")
                            : h.equals("비고") ? c.path("note").asText("") : "";
                    TemplateFiller.setCell(cells.get(i), v);
                }
                tbl.insertBefore(row, after);
            }
            report.add("채운 표: " + heading + " (목록 " + cases.size() + "행)");
            return;
        }
        // 개정 이력 — 머리글 아래 첫 줄의 빈 칸만
        if (header.contains("버전") && header.contains("변경 내용")) {
            if (rows.size() > 1) {
                List<Element> cells = TemplateFiller.kids(rows.get(1), "tc");
                for (int i = 0; i < cells.size() && i < header.size(); i++) {
                    String v = scalars.get(header.get(i));
                    if (v != null && !v.isBlank() && hint(TemplateFiller.text(cells.get(i)))) {
                        TemplateFiller.setCell(cells.get(i), v);
                    }
                }
            }
            return;
        }
        // 이름 옆 빈 칸 (표지, 범위, 환경)
        int filled = 0;
        for (Element r : rows) {
            List<Element> cells = TemplateFiller.kids(r, "tc");
            for (int i = 0; i + 1 < cells.size(); i++) {
                String name = TemplateFiller.text(cells.get(i)).strip();
                String v = scalars.get(name);
                if (v != null && !v.isBlank() && hint(TemplateFiller.text(cells.get(i + 1)))) {
                    TemplateFiller.setCell(cells.get(i + 1), v);
                    filled++;
                    i++;
                }
            }
        }
        if (filled > 0) {
            report.add("채운 항목 칸: " + (heading.isBlank() ? "표지" : heading) + " " + filled + "개");
        }
    }

    /** 비었거나, "(예: …)" 같은 안내, "2026-  -  " 같은 날짜 자리 */
    private static boolean hint(String s) {
        String t = s.strip();
        return t.isEmpty() || t.matches("^\\(.*\\)$") || t.matches("^[.…·\\-–—_ ]+$") || t.matches("^\\d{4}-\\s+-.*") || t.matches("^\\d{4}-\\s+-\\s+~.*");
    }

    private static boolean isHeading(Element p) {
        Element ppr = TemplateFiller.first(p, "pPr");
        return ppr != null && (TemplateFiller.first(ppr, "pStyle") != null || TemplateFiller.first(ppr, "outlineLvl") != null);
    }

    private static List<String> cellTexts(Element row) {
        List<String> out = new ArrayList<>();
        TemplateFiller.kids(row, "tc").forEach(c -> out.add(TemplateFiller.text(c).strip()));
        return out;
    }

    // ---------------------------------------------------------------- 테스트케이스 블록

    private static int fillBlocks(Document xml, Element body, List<JsonNode> cases, Images images, List<String> report) throws Exception {
        List<Node> nodes = TemplateFiller.children(body);
        // 블록 경계 찾기
        List<int[]> ranges = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < nodes.size(); i++) {
            if (!(nodes.get(i) instanceof Element el) || !el.getLocalName().equals("p")) {
                if (nodes.get(i) instanceof Element e2 && e2.getLocalName().equals("sectPr") && start >= 0) {
                    ranges.add(new int[] {start, i});
                    start = -1;
                }
                continue;
            }
            String text = TemplateFiller.text(el).strip();
            boolean tc = isHeading(el) && TC_TITLE.matcher(text).matches();
            boolean chapter = isHeading(el) && CHAPTER.matcher(text).matches();
            if ((tc || chapter) && start >= 0) {
                ranges.add(new int[] {start, i});
                start = -1;
            }
            if (tc) {
                start = i;
            }
        }
        if (start >= 0) {
            ranges.add(new int[] {start, nodes.size()});
        }
        if (ranges.isEmpty()) {
            throw new IllegalArgumentException("양식에서 테스트케이스 블록(TC 번호로 시작하는 제목)을 찾지 못했습니다");
        }
        // 구분별 본 — 제목이나 표에 '통합'·'-IT-' 가 있으면 통합 블록, 아니면 단위 블록
        List<Node> unitModel = null;
        List<Node> integModel = null;
        for (int[] r : ranges) {
            List<Node> block = new ArrayList<>(nodes.subList(r[0], r[1]));
            StringBuilder all = new StringBuilder();
            block.forEach(n -> {
                if (n instanceof Element e) {
                    all.append(TemplateFiller.text(e)).append(' ');
                }
            });
            boolean integ = TemplateFiller.text((Element) block.get(0)).toUpperCase().contains("-IT-") || all.indexOf("통합") >= 0 && all.indexOf("단위") < 0;
            if (integ && integModel == null) {
                integModel = block;
            } else if (!integ && unitModel == null) {
                unitModel = block;
            }
        }
        if (unitModel == null) {
            unitModel = integModel;
        }
        if (integModel == null) {
            integModel = unitModel;
        }
        Node anchor = ranges.get(ranges.size() - 1)[1] < nodes.size() ? nodes.get(ranges.get(ranges.size() - 1)[1]) : null;
        int made = 0;
        for (JsonNode c : cases) {
            List<Node> model = "통합".equals(c.path("kind").asText()) ? integModel : unitModel;
            for (Node n : buildBlock(xml, model, c, images)) {
                body.insertBefore(n, anchor);
            }
            made++;
        }
        for (int[] r : ranges) {
            for (int i = r[0]; i < r[1]; i++) {
                body.removeChild(nodes.get(i));
            }
        }
        report.add("채운 블록: 테스트케이스 상세 " + made + "개 (양식의 예시 블록 " + ranges.size() + "개를 본으로 복사)");
        return made;
    }

    /** 본 블록을 복사해 테스트케이스 하나를 채운다 — 머리(제목·정보 표) + STEP 블록 × STEP 수 + 꼬리(최종 판정). */
    private static List<Node> buildBlock(Document xml, List<Node> model, JsonNode c, Images images) throws Exception {
        int firstStep = -1;
        int secondStep = -1;
        int tail = model.size();
        for (int i = 0; i < model.size(); i++) {
            if (!(model.get(i) instanceof Element el) || !el.getLocalName().equals("p")) {
                continue;
            }
            String text = TemplateFiller.text(el).strip();
            if (STEP_TITLE.matcher(text).matches()) {
                if (firstStep < 0) {
                    firstStep = i;
                } else if (secondStep < 0) {
                    secondStep = i;
                }
            } else if (text.contains("최종 판정") && firstStep >= 0 && tail == model.size()) {
                tail = i;
            }
        }
        if (firstStep < 0) {
            throw new IllegalArgumentException("양식의 테스트케이스 블록에 STEP 제목이 없습니다");
        }
        int stepEnd = secondStep > 0 ? secondStep : tail;
        String id = c.path("id").asText();
        List<Node> out = new ArrayList<>();

        // 머리
        Map<String, String> info = new LinkedHashMap<>();
        info.put("TC ID", id);
        info.put("테스트 구분", c.path("kind").asText());
        info.put("요구사항 ID", c.path("requirementId").asText(""));
        info.put("화면 ID / 명", c.path("screen").asText(""));
        info.put("API", c.path("api").asText(""));
        info.put("테스트 데이터", c.path("data").asText(""));
        info.put("사전 조건", c.path("precondition").asText(""));
        info.put("수행자", c.path("by").asText(""));
        info.put("수행 일시", c.path("at").asText(""));
        for (int i = 0; i < firstStep; i++) {
            Node n = model.get(i).cloneNode(true);
            if (n instanceof Element el) {
                if (i == 0) {
                    TemplateFiller.setParagraph(el, id + "  " + c.path("name").asText());
                } else if (el.getLocalName().equals("tbl")) {
                    fillLabels(el, info);
                }
            }
            out.add(n);
        }
        // STEP
        for (JsonNode st : c.path("steps")) {
            int no = st.path("no").asInt();
            Map<String, String> sv = new LinkedHashMap<>();
            sv.put("수행 내용", st.path("action").asText());
            sv.put("입력 데이터", st.path("input").asText(""));
            sv.put("기대 결과", st.path("expected").asText());
            sv.put("실제 결과", st.path("actual").asText());
            sv.put("판정", mark("□ 성공    □ 실패    □ 보류", st.path("verdict").asText()));
            String slot = "";
            int letter = 0;
            for (int i = firstStep; i < stepEnd; i++) {
                Node n = model.get(i).cloneNode(true);
                if (n instanceof Element el) {
                    String text = TemplateFiller.text(el).strip();
                    if (i == firstStep) {
                        TemplateFiller.setParagraph(el, "STEP " + no);
                    } else if (el.getLocalName().equals("p") && text.startsWith("▣")) {
                        slot = text.contains("요청") ? "request" : text.contains("응답") ? "response" : "screen";
                    } else if (el.getLocalName().equals("p") && text.startsWith("[그림")) {
                        String what = Map.of("screen", "실행 화면 캡처", "request", "요청 Payload 캡처", "response", "응답 데이터 캡처").getOrDefault(slot, "캡처");
                        String file = st.path("captures").path(slot).asText("");
                        TemplateFiller.setParagraph(el, "[그림 " + id + "-" + no + "-" + (char) ('a' + letter - 1) + "] " + what + " — "
                                + (file.isBlank() ? "캡처 없음" : st.path("action").asText()));
                    } else if (el.getLocalName().equals("tbl") && text.contains("캡처")) {
                        letter++;
                        String file = st.path("captures").path(slot).asText("");
                        Element cell = TemplateFiller.kids(TemplateFiller.kids(el, "tr").get(0), "tc").get(0);
                        if (file.isBlank()) {
                            TemplateFiller.setCell(cell, "(캡처 없음)");
                        } else {
                            images.put(xml, cell, file);
                        }
                    } else if (el.getLocalName().equals("tbl")) {
                        fillLabels(el, sv);
                    }
                }
                out.add(n);
            }
        }
        // 꼬리
        Map<String, String> tv = new LinkedHashMap<>();
        tv.put("최종 판정", mark("□ 성공  □ 실패  □ 보류", c.path("verdict").asText()));
        tv.put("결함 ID", c.path("defectId").asText("").isBlank() ? "—" : c.path("defectId").asText());
        tv.put("비고", c.path("note").asText(""));
        for (int i = tail; i < model.size(); i++) {
            Node n = model.get(i).cloneNode(true);
            if (n instanceof Element el && el.getLocalName().equals("tbl")) {
                fillLabels(el, tv);
            }
            out.add(n);
        }
        return out;
    }

    /** 블록 안의 이름·값 표 — 이름이 맞으면 옆 칸을 그 값으로 (양식의 예시 값은 바꿔 쓴다). */
    private static void fillLabels(Element tbl, Map<String, String> values) {
        for (Element r : TemplateFiller.kids(tbl, "tr")) {
            List<Element> cells = TemplateFiller.kids(r, "tc");
            for (int i = 0; i + 1 < cells.size(); i++) {
                String v = values.get(TemplateFiller.text(cells.get(i)).strip());
                if (v != null) {
                    TemplateFiller.setCell(cells.get(i + 1), v);
                    i++;
                }
            }
        }
    }

    /** "□ 성공 □ 실패 □ 보류" 에서 해당하는 것만 ■ 로. */
    static String mark(String boxes, String verdict) {
        String word = VERDICT.get(verdict);
        return word == null ? boxes : boxes.replace("□ " + word, "■ " + word);
    }

    // ---------------------------------------------------------------- 그림

    private static final class Images {
        final Path run;
        final Map<String, byte[]> parts;
        final StringBuilder rels = new StringBuilder();
        int count;

        Images(Path run, Map<String, byte[]> parts) {
            this.run = run;
            this.parts = parts;
        }

        /** 칸의 내용을 그림으로 바꾼다. 세로 A4 본문 폭(약 16cm)에 맞춰 줄인다. */
        void put(Document xml, Element cell, String file) throws Exception {
            byte[] bytes = Files.readAllBytes(run.resolve(file));
            int[] size = EvidenceStore.imageSize(bytes);
            count++;
            String ext = (bytes[0] & 0xFF) == 0x89 ? "png" : "jpg";
            String part = "media/ripple-capture-" + count + "." + ext;
            String rid = "rIdRippleCap" + count;
            parts.put("word/" + part, bytes);
            rels.append("<Relationship Id=\"").append(rid).append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"")
                    .append(part).append("\"/>");
            String name = Path.of(file).getFileName().toString();
            String frag = "<root xmlns:w=\"" + W + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                    + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
                    + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                    // 칸 가운데에 놓는다
                    + DocRenderer.picture(new Doc.Image(name, name, bytes, size[0], size[1]), 8000 + count, rid, 5_800_000L, 6_400_000L)
                            .replaceFirst("^<w:p>", "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>") + "</root>";
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            Document fd = f.newDocumentBuilder().parse(new ByteArrayInputStream(frag.getBytes(StandardCharsets.UTF_8)));
            for (Element p : TemplateFiller.kids(cell, "p")) {
                cell.removeChild(p);
            }
            for (Node n : TemplateFiller.children(fd.getDocumentElement())) {
                cell.appendChild(xml.importNode(n, true));
            }
        }

        void finish() {
            if (count == 0) {
                return;
            }
            String relsName = "word/_rels/document.xml.rels";
            String cur = parts.containsKey(relsName) ? new String(parts.get(relsName), StandardCharsets.UTF_8)
                    : "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>";
            parts.put(relsName, cur.replace("</Relationships>", rels + "</Relationships>").getBytes(StandardCharsets.UTF_8));
            String ct = new String(parts.get("[Content_Types].xml"), StandardCharsets.UTF_8);
            for (String[] e : new String[][] {{"png", "image/png"}, {"jpg", "image/jpeg"}}) {
                if (!ct.contains("Extension=\"" + e[0] + "\"")) {
                    ct = ct.replace("</Types>", "<Default Extension=\"" + e[0] + "\" ContentType=\"" + e[1] + "\"/></Types>");
                }
            }
            parts.put("[Content_Types].xml", ct.getBytes(StandardCharsets.UTF_8));
        }
    }
}
