package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.index.ArtifactIndex;
import com.ripple.infra.InfraIndex;
import com.ripple.knowledge.KnowledgeDoc;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.util.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 현장 문서 연결(하네스) — 이번 영향 범위와 겹치는 것을 문서에서 찾아 붙인다. AI 판단 없이 ID·이름 겹침으로만.
 * <ul>
 *   <li>인터페이스 정의서·배치 목록: 영향 프로그램·SQL·방화벽 정책·배치 서버와 겹치는 외부 연계·배치</li>
 *   <li>장애 이력: 같은 프로그램·화면·구성요소·연계·배치에서 났던 장애와 재발 방지 (근거 줄)</li>
 *   <li>취약점 공지: CR 의 CVE 또는 바꿀 구성요소의 공지 → 운영 환경 설치 버전이 영향 범위에 드는지</li>
 *   <li>절차·표준: 이번 작업에 적용되는 배포 절차서·작업계획 양식·DB 작업 절차·개발 표준</li>
 *   <li>타임시트: 유사 과거 CR 의 실제 역할 투입 비율</li>
 * </ul>
 */
public final class ContextLinker {
    private static final Pattern CVE = Pattern.compile("CVE-\\d{4}-\\d{3,}");

    private final ArtifactIndex index;
    private final KnowledgeIndex knowledge;
    private final InfraIndex infra;

    public ContextLinker(ArtifactIndex index, KnowledgeIndex knowledge, InfraIndex infra) {
        this.index = index;
        this.knowledge = knowledge;
        this.infra = infra;
    }

    public ObjectNode link(JsonNode cr, JsonNode intent, JsonNode trace, JsonNode infraNode) {
        Set<String> programs = new LinkedHashSet<>();
        Set<String> screens = new LinkedHashSet<>();
        Set<String> components = new LinkedHashSet<>(Json.strings(intent, "infraComponents"));
        Set<String> servers = new LinkedHashSet<>();
        Set<String> networks = new LinkedHashSet<>();
        for (JsonNode im : trace.path("impacts")) {
            String kind = String.valueOf(Json.text(im, "kind"));
            String t = Json.text(im, "target");
            if (t == null) {
                continue;
            }
            switch (kind) {
                case "SOURCE" -> programs.add(stem(t));
                case "SQL" -> programs.add(t.contains(".") ? t.substring(0, t.indexOf('.')) : t);
                case "SCREEN" -> screens.add(t);
                case "COMPONENT" -> components.add(t);
                case "SERVER" -> servers.add(t);
                case "NETWORK" -> networks.add(t);
                default -> {
                }
            }
        }
        ObjectNode out = Json.obj();

        // ---------------- 인터페이스·배치
        ArrayNode ifs = out.putArray("interfaces");
        Set<String> ifIds = new LinkedHashSet<>();
        for (ArtifactIndex.Interface f : index.interfaces.values()) {
            List<String> why = new ArrayList<>();
            f.programs().stream().map(ContextLinker::stem).filter(programs::contains).forEach(p -> why.add("프로그램 " + p));
            f.firewalls().stream().filter(networks::contains).forEach(n -> why.add("방화벽 " + n));
            // 직접 = 연계를 호출하는 대표 프로그램(정의서 첫 프로그램)이나 방화벽 정책을 바꿈 → 상대 기관 시험 필요
            boolean direct = (!f.programs().isEmpty() && programs.contains(stem(f.programs().get(0))))
                    || f.firewalls().stream().anyMatch(networks::contains);
            if (!why.isEmpty()) {
                ifIds.add(f.id());
                ObjectNode o = ifs.addObject();
                o.put("id", f.id());
                o.put("name", f.name());
                o.put("partner", f.partner());
                o.put("method", f.method() + " · " + f.cycle());
                o.put("why", String.join(", ", why));
                o.put("direct", direct);
            }
        }
        ArrayNode bats = out.putArray("batches");
        Set<String> batIds = new LinkedHashSet<>();
        for (ArtifactIndex.BatchJob b : index.batches.values()) {
            List<String> why = new ArrayList<>();
            b.programs().stream().map(ContextLinker::stem).filter(programs::contains).forEach(p -> why.add("프로그램 " + p));
            if (servers.contains(b.server())) {
                why.add("실행 서버 " + b.server() + " 작업");
            }
            b.interfaces().stream().filter(ifIds::contains).forEach(i -> why.add("연계 " + i));
            if (!why.isEmpty()) {
                batIds.add(b.id());
                ObjectNode o = bats.addObject();
                o.put("id", b.id());
                o.put("name", b.name());
                o.put("cycle", b.cycle() + " · " + b.server());
                o.put("why", String.join(", ", why));
            }
        }

        // ---------------- 장애 이력
        List<ObjectNode> found = new ArrayList<>();
        for (KnowledgeDoc d : docs("incident")) {
            List<String> hit = new ArrayList<>();
            d.strings("programs").stream().filter(programs::contains).forEach(hit::add);
            d.strings("screens").stream().filter(screens::contains).forEach(hit::add);
            d.strings("components").stream().filter(components::contains).forEach(hit::add);
            d.strings("interfaces").stream().filter(ifIds::contains).forEach(hit::add);
            d.strings("batches").stream().filter(batIds::contains).forEach(hit::add);
            if (hit.isEmpty()) {
                continue;
            }
            ObjectNode o = Json.obj();
            found.add(o);
            o.put("docId", d.id);
            o.put("title", d.title);
            o.put("occurred", String.valueOf(d.meta.get("occurred")));
            Double sev = d.number("severity");
            o.put("severity", sev == null ? 0 : sev.intValue());
            Double dur = d.number("durationMinutes");
            o.put("durationMinutes", dur == null ? 0 : dur.intValue());
            o.set("overlap", Json.valueToTree(hit));
            int[] lesson = sectionLine(d, "재발 방지");
            if (lesson != null) {
                o.put("lesson", d.lines.get(lesson[0] - 1).strip());
                o.put("evidence", d.path + ":" + lesson[0]);
            }
        }

        // 심각한 것·많이 겹치는 것·최근 것 순으로 최대 5건 (전체 건수는 따로)
        found.sort((a, b) -> a.path("severity").asInt() != b.path("severity").asInt()
                ? Integer.compare(a.path("severity").asInt(), b.path("severity").asInt())
                : a.path("overlap").size() != b.path("overlap").size() ? Integer.compare(b.path("overlap").size(), a.path("overlap").size())
                : b.path("occurred").asText().compareTo(a.path("occurred").asText()));
        out.put("incidentTotal", found.size());
        ArrayNode inc = out.putArray("incidents");
        found.stream().limit(5).forEach(inc::add);

        // ---------------- 취약점 공지
        ArrayNode adv = out.putArray("advisories");
        Set<String> cves = new LinkedHashSet<>(Json.strings(intent, "cves"));
        Matcher m = CVE.matcher(Json.text(cr, "title") + " " + Json.text(cr, "content"));
        while (m.find()) {
            cves.add(m.group());
        }
        for (KnowledgeDoc d : docs("security")) {
            String comp = d.meta.get("component") == null ? null : String.valueOf(d.meta.get("component"));
            String cve = d.meta.get("cve") == null ? null : String.valueOf(d.meta.get("cve"));
            boolean byCve = cve != null && cves.contains(cve);
            boolean byComp = comp != null && components.contains(comp);
            if (comp == null || (!byCve && !byComp)) {
                continue;
            }
            ObjectNode o = adv.addObject();
            o.put("docId", d.id);
            o.put("title", d.title);
            if (cve != null) {
                o.put("cve", cve);
                Double cvss = d.number("cvss");
                if (cvss != null) {
                    o.put("cvss", cvss);
                }
            }
            o.put("component", comp);
            String from = String.valueOf(d.meta.get("affectedFrom"));
            String to = String.valueOf(d.meta.get("affectedTo"));
            o.put("affected", from + " ~ " + to);
            o.put("fixedIn", String.valueOf(d.meta.get("fixedIn")));
            InfraIndex.Component c = infra.components.get(comp);
            String installed = c == null ? null : c.version();
            o.put("installed", installed == null ? "[확인 필요]" : installed);
            String verdict = installed == null ? "UNKNOWN"
                    : compare(installed, from) >= 0 && compare(installed, to) <= 0 ? "AFFECTED" : "NOT_AFFECTED";
            o.put("verdict", verdict);
            o.put("verdictLabel", switch (verdict) {
                case "AFFECTED" -> "해당 — 운영 설치 버전이 영향 범위 안";
                case "NOT_AFFECTED" -> "해당 없음 — 영향 범위 밖";
                default -> "[확인 필요] 설치 버전 모름";
            });
            o.put("matchedBy", byCve ? "CVE " + cve : "구성요소 " + comp);
            o.put("evidence", d.path + ":" + titleLine(d));
        }
        for (String c : cves) {
            boolean known = false;
            for (JsonNode a : adv) {
                known |= c.equals(a.path("cve").asText());
            }
            if (!known) {
                ObjectNode o = adv.addObject();
                o.put("cve", c);
                o.put("verdict", "UNKNOWN");
                o.put("verdictLabel", "[확인 필요] 등록된 취약점 공지 없음 — 공지 원문 확인");
            }
        }

        // ---------------- 절차·표준
        ArrayNode proc = out.putArray("procedures");
        boolean isInfra = infraNode != null && infraNode.path("isInfra").asBoolean(false);
        List<String> types = Json.strings(intent, "changeTypes");
        Map<String, String> wanted = new LinkedHashMap<>();
        wanted.put("PRC-001", "운영 반영 순서·확인·되돌리기");
        if (isInfra) {
            wanted.put("PRC-002", "작업계획서·되돌리기 계획 작성");
        }
        if ((isInfra && infraNode.path("componentTypes").toString().contains("DB")) || types.contains("DATA_MIGRATION")) {
            wanted.put("PRC-003", "DB 백업·리허설·전환");
        }
        if (programs.size() + screens.size() > 0 && !programs.equals(Set.of("pom"))) {
            wanted.put("STD-001", "개발 표준 (코드값·정책값·연계·개인정보)");
        }
        for (Map.Entry<String, String> w : wanted.entrySet()) {
            KnowledgeDoc d = byId(w.getKey());
            if (d != null) {
                ObjectNode o = proc.addObject();
                o.put("docId", d.id);
                o.put("title", d.title);
                o.put("use", w.getValue());
                o.put("evidence", d.path + ":" + titleLine(d));
            }
        }
        return out;
    }

    /** 유사 과거 CR 들의 실제 역할 투입 비율 (타임시트). 없으면 null. */
    public ObjectNode roleSplit(List<String> crIds) {
        Map<String, Double> byRole = new LinkedHashMap<>();
        double total = 0;
        for (ArtifactIndex.TimesheetRow r : index.timesheet) {
            if (crIds.contains(r.crId())) {
                byRole.merge(r.role(), r.md(), Double::sum);
                total += r.md();
            }
        }
        if (total <= 0) {
            return null;
        }
        ObjectNode o = Json.obj();
        o.put("totalMd", Math.round(total * 10) / 10.0);
        ObjectNode sh = o.putObject("shares");
        for (Map.Entry<String, Double> e : byRole.entrySet()) {
            sh.put(e.getKey(), Math.round(e.getValue() / total * 100) / 100.0);
        }
        o.set("crIds", Json.valueToTree(crIds));
        return o;
    }

    // ------------------------------------------------------------------ 보조

    private List<KnowledgeDoc> docs(String type) {
        List<KnowledgeDoc> out = new ArrayList<>();
        for (KnowledgeDoc d : knowledge.indexed()) {
            if (type.equals(d.type)) {
                out.add(d);
            }
        }
        return out;
    }

    private KnowledgeDoc byId(String id) {
        for (KnowledgeDoc d : knowledge.indexed()) {
            if (id.equals(d.id)) {
                return d;
            }
        }
        return null;
    }

    private static int titleLine(KnowledgeDoc d) {
        for (int i = d.bodyStartLine - 1; i < d.lines.size(); i++) {
            if (d.lines.get(i).startsWith("# ")) {
                return i + 1;
            }
        }
        return Math.max(1, d.bodyStartLine);
    }

    /** "## 제목" 아래 첫 내용 줄 번호. */
    private static int[] sectionLine(KnowledgeDoc d, String heading) {
        for (int i = 0; i < d.lines.size(); i++) {
            if (d.lines.get(i).startsWith("#") && d.lines.get(i).contains(heading)) {
                for (int j = i + 1; j < d.lines.size(); j++) {
                    if (!d.lines.get(j).isBlank()) {
                        return new int[] {j + 1};
                    }
                }
            }
        }
        return null;
    }

    static String stem(String path) {
        String f = path.substring(path.lastIndexOf('/') + 1);
        return f.replaceAll("\\.(java|xml|html)$", "");
    }

    /** 버전 비교 — 숫자는 숫자로, 글자는 글자로 (1.1.1k < 1.1.1w, 10.1.20 < 10.1.25). */
    static int compare(String a, String b) {
        List<String> x = tokens(a);
        List<String> y = tokens(b);
        for (int i = 0; i < Math.max(x.size(), y.size()); i++) {
            String p = i < x.size() ? x.get(i) : "0";
            String q = i < y.size() ? y.get(i) : "0";
            int c;
            if (p.chars().allMatch(Character::isDigit) && q.chars().allMatch(Character::isDigit)) {
                c = Long.compare(Long.parseLong(p), Long.parseLong(q));
            } else {
                c = p.compareTo(q);
            }
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    private static List<String> tokens(String v) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\d+|[a-z]+").matcher(v.toLowerCase(Locale.ROOT));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }
}
