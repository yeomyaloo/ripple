package com.ripple.spec;

import com.ripple.util.Files2;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 새 프로젝트 폴더를 리플 프로젝트로 만든다 — 분석 설정(ripple-spec)을 놓고, 소스 폴더를 살펴 project.yaml 을 쓴다.
 *
 * 만드는 것은 설정과 빈 폴더뿐이다. 소스는 복사하지 않고 경로만 적는다. 기준 산출물(요구사항·화면·프로그램 목록 등)은
 * 만들어 내지 않는다 — 넣을 자리만 project.yaml 에 적어 두고, 무엇이 아직 없는지 돌려준다.
 * 단가·공수 기준·위험 규칙은 기본값이다. 이 프로젝트의 것으로 고쳐야 한다고 알린다.
 */
public final class ProjectSetup {
    /** 기본 설정이 실려 있는 곳 (jar 안) */
    static final String BUNDLED = "/default-spec";

    /** 기준 산출물 — 키, 이름, 넣을 파일 */
    static final String[][] ARTIFACTS = {
            {"requirements", "요구사항 정의서 (기준선)", "requirements-baseline.xlsx"},
            {"screens", "화면 설계서", "screen-design.xlsx"},
            {"programs", "프로그램 목록", "program-list.xlsx"},
            {"tables", "테이블 정의서", "table-definition.xlsx"},
            {"testcases", "테스트 케이스", "test-cases.xlsx"},
            {"rtm", "요구사항 추적표", "rtm.xlsx"}};

    /** found: 찾아서 적은 것 / missing: 아직 없는 것 (사람이 채울 것) */
    public record Result(Path root, String name, List<String> found, List<String> missing) {
    }

    private ProjectSetup() {
    }

    /**
     * @param root     프로젝트 폴더 (없으면 만든다). 이미 ripple-spec 이 있으면 만들지 않는다
     * @param name     프로젝트 이름
     * @param source   소스 폴더 — 절대 경로이거나 root 기준 경로. 있어야 한다
     * @param contract FIXED(정액) 또는 CHANGE_ORDER(변경 건별 협의). 비우면 CHANGE_ORDER
     * @param from     본뜰 설정 폴더(다른 프로젝트의 ripple-spec). null 이면 프로그램에 실린 기본 설정
     */
    public static Result create(Path root, String name, String source, String contract, Path from) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("프로젝트 이름을 적어 주세요");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("소스 폴더 경로를 적어 주세요 — 리플은 소스에서 고칠 곳을 찾습니다");
        }
        String type = contract == null || contract.isBlank() ? "CHANGE_ORDER" : contract.strip().toUpperCase();
        if (!type.equals("FIXED") && !type.equals("CHANGE_ORDER")) {
            throw new IllegalArgumentException("계약 방식은 FIXED(정액) 또는 CHANGE_ORDER(변경 건별 협의) 입니다");
        }
        root = root.toAbsolutePath().normalize();
        Path specDir = root.resolve("ripple-spec");
        if (Files.exists(specDir)) {
            throw new IllegalArgumentException("이미 리플 프로젝트입니다 — " + root + " 에 ripple-spec 이 있습니다. 만들지 말고 여세요");
        }
        Path given = Path.of(source.strip().replace("\"", ""));
        // 상대 경로는 명령을 친 자리 기준으로 먼저 찾고, 없으면 프로젝트 폴더 기준으로 찾는다
        Path here = given.toAbsolutePath().normalize();
        Path src = given.isAbsolute() || Files.isDirectory(here) ? here : root.resolve(given).normalize();
        if (!Files.isDirectory(src)) {
            throw new IllegalArgumentException("소스 폴더가 없습니다: " + (given.isAbsolute() ? src.toString() : here + " (프로젝트 폴더 기준 " + src + " 도 없음)"));
        }
        List<String> found = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        Map<String, String> layout = detect(src, found, missing);
        try {
            Files.createDirectories(root);
            copySpec(from, specDir);
            for (String d : List.of("artifacts", "knowledge", "cr/cases", "cr/gold", "cr/eval", "work")) {
                Files.createDirectories(root.resolve(d));
            }
            Files2.write(specDir.resolve("project.yaml"), projectYaml(name.strip(), root, src, layout, type));
            Files2.write(specDir.resolve("manifest.yaml"), Spec.renderManifest(specDir));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        List<String> names = new ArrayList<>();
        for (String[] a : ARTIFACTS) {
            names.add(a[1] + "(" + a[2] + ")");
        }
        missing.add("기준 산출물 " + ARTIFACTS.length + "종이 없습니다 — " + root.resolve("artifacts") + " 에 넣으세요: " + String.join(", ", names)
                + ". 없는 동안에는 소스만으로 분석하고, 요구사항·화면·프로그램 번호는 잇지 못해 [확인 필요] 로 남습니다. 화면의 '기준 산출물' 메뉴나 `ripple baseline add <종류> <파일.xlsx>` 로 올리면 열 이름으로 맞춰 읽습니다 (열 순서는 달라도 됩니다)");
        missing.add("단가·공수 기준·위험 규칙(ripple-spec/rules)은 기본값입니다 — 이 프로젝트의 계약 기준으로 고치세요");
        if (type.equals("FIXED")) {
            missing.add("정액 계약이면 맞교환할 기능 목록(artifacts/backlog)과 계약 문서 번호(contract.fixedDoc)를 project.yaml 에 적어야 맞교환안이 나옵니다");
        }
        missing.add("고객사·담당자 실명은 project.yaml 의 privacy.names 에 적어 두면 AI 에게 넘길 때 가립니다");
        return new Result(root, name.strip(), found, missing);
    }

    /** 소스 폴더에서 자바·매퍼·화면·DDL 위치를 찾는다. 못 찾은 것은 관례 경로를 적고 알린다. */
    private static Map<String, String> detect(Path src, List<String> found, List<String> missing) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("javaRoot", pick(src, "자바 소스", List.of("src/main/java", "src"), found, missing));
        m.put("mapperDir", pick(src, "SQL 매퍼", List.of("src/main/resources/mapper", "src/main/resources/mappers", "src/main/resources/mybatis",
                "src/main/resources/sqlmap"), found, missing));
        m.put("templateDir", pick(src, "화면 템플릿", List.of("src/main/resources/templates", "src/main/webapp/WEB-INF/views", "src/main/webapp/WEB-INF/jsp",
                "src/main/webapp"), found, missing));
        String ddl = null;
        String data = null;
        Path res = src.resolve("src/main/resources");
        if (Files.isDirectory(res)) {
            try (Stream<Path> s = Files.walk(res, 4)) {
                for (Path p : (Iterable<Path>) s.filter(f -> f.getFileName().toString().toLowerCase().endsWith(".sql")).sorted()::iterator) {
                    String n = p.getFileName().toString().toLowerCase();
                    String rel = src.relativize(p).toString().replace('\\', '/');
                    if (ddl == null && (n.contains("schema") || n.contains("ddl") || n.contains("create"))) {
                        ddl = rel;
                    } else if (data == null && (n.contains("data") || n.contains("code") || n.contains("init"))) {
                        data = rel;
                    }
                }
            } catch (IOException e) {
                // 못 읽으면 못 찾은 것으로 둔다
            }
        }
        note(ddl, "테이블 정의(DDL)", found, missing);
        m.put("ddl", ddl == null ? "src/main/resources/db/schema.sql" : ddl);
        // 공통코드는 찾은 것만 적는다 — 못 찾았는데 그럴듯한 파일·테이블 이름을 지어 적지 않는다
        String table = data == null ? null : codeTable(src.resolve(data));
        if (table != null) {
            found.add("공통코드 데이터 — " + data + " (테이블 " + table + ")");
            m.put("commonCodeData", data);
            m.put("commonCodeTable", table);
        } else {
            missing.add("공통코드 파일·테이블을 찾지 못해 project.yaml 에 적지 않았습니다 — 공통코드를 쓰는 프로젝트면 commonCodeData(INSERT 문이 든 SQL 파일)와"
                    + " commonCodeTable(테이블 이름)을 적으세요. 없는 동안에는 코드값 영향을 찾지 않습니다");
        }
        Path javaRoot = src.resolve(m.get("javaRoot"));
        if (!hasJava(javaRoot)) {
            missing.add("자바 소스 파일(.java)이 하나도 없습니다 — " + javaRoot + " · 소스 폴더가 맞는지 확인하세요. 이대로는 고칠 곳을 찾지 못합니다");
        }
        return m;
    }

    private static final java.util.regex.Pattern CODE_INSERT = java.util.regex.Pattern.compile(
            "INSERT INTO (\\w+) \\([^)]*\\) VALUES \\('[^']*', '[^']*', '[^']*'", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** 데이터 파일에서 공통코드 테이블 이름을 알아낸다 — (그룹, 코드, 이름) 꼴 INSERT 가 가장 많고 이름에 CODE·CD 가 든 테이블. 없으면 null. */
    private static String codeTable(Path data) {
        Map<String, Integer> count = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(data)) {
                java.util.regex.Matcher x = CODE_INSERT.matcher(line);
                if (x.find()) {
                    String t = x.group(1);
                    String u = t.toUpperCase();
                    if (u.contains("CODE") || u.contains("_CD") || u.startsWith("CD_")) {
                        count.merge(t, 1, Integer::sum);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    private static boolean hasJava(Path dir) {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.anyMatch(p -> p.getFileName().toString().endsWith(".java"));
        } catch (IOException e) {
            return false;
        }
    }

    private static String pick(Path src, String what, List<String> candidates, List<String> found, List<String> missing) {
        for (String c : candidates) {
            if (Files.isDirectory(src.resolve(c))) {
                found.add(what + " — " + c);
                return c;
            }
        }
        missing.add(what + " 폴더를 찾지 못했습니다 — project.yaml 에 '" + candidates.get(0) + "' 로 적어 두었습니다. 실제 위치로 고치세요");
        return candidates.get(0);
    }

    private static void note(String rel, String what, List<String> found, List<String> missing) {
        if (rel != null) {
            found.add(what + " — " + rel);
        } else {
            missing.add(what + " 파일을 찾지 못했습니다 — project.yaml 에서 실제 위치로 고치세요 (없으면 테이블·코드값 영향을 찾지 못합니다)");
        }
    }

    private static String projectYaml(String name, Path root, Path src, Map<String, String> layout, String type) {
        String source = (src.startsWith(root) ? root.relativize(src).toString() : src.toString()).replace('\\', '/');
        StringBuilder b = new StringBuilder();
        b.append("# 분석 대상 프로젝트와 산출물 위치 (이 폴더 기준) — ripple init 이 만들었습니다. 손으로 고쳐도 됩니다\n");
        b.append("version: \"1.0\"\n");
        b.append("name: ").append(q(name)).append('\n');
        b.append("sourceRoot: ").append(q(source.isEmpty() ? "." : source)).append('\n');
        layout.forEach((k, v) -> b.append(k).append(": ").append(q(v)).append('\n'));
        if (!layout.containsKey("commonCodeTable")) {
            b.append("# 공통코드 — 찾지 못해 비워 두었습니다. 쓰는 프로젝트면 아래 두 줄의 # 을 지우고 실제 값으로 적으세요\n");
            b.append("# commonCodeData: \"(공통코드 INSERT 문이 든 SQL 파일 — 소스 폴더 기준 경로)\"\n");
            b.append("# commonCodeTable: (공통코드 테이블 이름)\n");
        }
        b.append("# 기준 산출물 — 아래 자리에 파일을 넣으면 읽습니다. 없는 것은 비어 있는 것으로 봅니다\n");
        b.append("artifacts:\n");
        for (String[] a : ARTIFACTS) {
            b.append("  ").append(a[0]).append(": artifacts/").append(a[2]).append("   # ").append(a[1]).append('\n');
        }
        b.append("# 계약 방식 — FIXED: 정액(미착수 기능을 빼서 맞춤) / CHANGE_ORDER: 공수를 산정해 별도 협의\n");
        b.append("contract:\n  type: ").append(type).append('\n');
        b.append("cr:\n  cases: cr/cases\n  gold: cr/gold\n  eval: cr/eval/intent-keywords.json\n");
        b.append("knowledge: knowledge\n");
        b.append("work: work\n");
        b.append("# 개인정보 가리기 — AI 에게 넘기는 도구 결과에서 주민등록번호·이메일·전화번호와 아래 이름을 가린다\n");
        b.append("privacy:\n  mask: true\n  names: []\n");
        return b.toString();
    }

    private static String q(String s) {
        return "\"" + s.replace("\\", "/").replace("\"", "'") + "\"";
    }

    /** 설정 파일을 놓는다 — project.yaml 과 manifest.yaml 은 새로 쓴다. */
    private static void copySpec(Path from, Path specDir) throws IOException {
        if (from != null) {
            copyTree(from, specDir);
            return;
        }
        copyBundled(specDir);
        neutralize(specDir);
    }

    /**
     * 프로그램에 실린 기본 설정은 샘플 프로젝트의 것이다. 새 프로젝트에 그대로 놓으면 샘플의 요구사항 번호·계약 조항·단가가
     * 이 프로젝트의 사실처럼 보인다 — 그런 곳만 골라 중립 문구로 바꾼다. {파일, 원래 글, 바꿀 글}
     */
    static final String[][] NEUTRAL = {
            {"prompts/scope.md", "- 인프라·보안 요청은 비기능 요구사항(REQ-INF·REQ-SEC·REQ-OPR)과 계약 제8조(보안·인프라 작업)로 판정합니다.",
                    "- 인프라·보안 요청은 기준선의 비기능 요구사항(인프라·보안·운영)과 계약서의 보안·인프라 작업 조항으로 판정합니다. 해당 요구사항·조항을 찾지 못하면 지어내지 말고 [확인 필요] 로 남깁니다."},
            {"prompts/intent.md", "- `valueSet`: 코드값 추가면 값 집합 이름 (enum 이름, 예: MemberGrade)",
                    "- `valueSet`: 코드값 추가면 값 집합 이름 (enum 이름). enum 없이 문자열로 비교하는 코드(`\"GOLD\".equals(...)`)면 이미 있는 값 하나(예: GOLD)를 적습니다 — 그 값을 함께 나열한 곳이 필수 후보로 나옵니다"},
            {"taxonomy.yaml", "(운영 환경 sample-infra 대상)", "(운영 환경 대상)"},
            {"taxonomy.yaml", "# 앱(sample-project) 영향 5종 + 인프라(sample-infra) 영향 3종", "# 앱 영향 5종 + 인프라 영향 3종"},
            {"prompts/trace.md", "인프라 영향 (운영 환경 `sample-infra`)", "인프라 영향 (운영 환경 목록 — project.yaml 의 infra)"},
            {"prompts/trace.md", "**sample-infra 기준**", "**운영 환경 폴더 기준**"},
            {"tools.yaml", "운영 환경 구성 목록(sample-infra)을", "운영 환경 구성 목록(project.yaml 의 infra)을"},
            {"tools.yaml", "운영 환경 설정 파일(sample-infra 기준 경로,", "운영 환경 설정 파일(운영 환경 폴더 기준 경로,"},
            {"knowledge-schema.yaml", "(sample-artifacts 에서 ID 로 정확히 조회)", "(기준 산출물에서 ID 로 정확히 조회)"},
            {"rules/rate-card.yaml", "# 계약 단가표(knowledge/contracts/CON-RATE-2025.md)의 참고값 —", "# 계약 단가표의 참고값 (비어 있음 — 이 프로젝트의 계약 단가를 화면 '단가·공수 기준'에서 적으세요) —"},
            {"rules/rate-card.yaml", "  source: knowledge/contracts/CON-RATE-2025.md", "  source: \"\""},
            {"rules/rate-card.yaml", "  unitPrices: {DEV: 550000, QA: 450000, PM: 650000, INFRA: 600000}", "  unitPrices: {DEV: null, QA: null, PM: null, INFRA: null}"},
            {"rules/rate-card.yaml", "  offHoursPremium: 0.5", "  offHoursPremium: 0"},
            {"rules/rate-card.yaml", "  emergencyPremium: 0.2", "  emergencyPremium: 0"},
            {"rules/effort-reference.yaml", "고객사 부담 여부·견적은 사람이 확인 (계약 제8조③)", "고객사 부담 여부·견적은 사람이 확인"},
            {"rules/effort-reference.yaml", "  offHoursNote: 계약 단가표의 야간·휴일 할증 적용 대상 (계약 제8조⑤)", "  offHoursNote: 계약 단가표의 야간·휴일 할증 적용 대상인지 [확인 필요]"},
            {"rules/schedule-rules.yaml", "운영 환경 목록(sample-infra/inventory.yaml 의 maintenance)을 따른다.", "운영 환경 목록(project.yaml 의 infra → inventory.yaml 의 maintenance)을 따른다."},
            {"rules/schedule-rules.yaml", "version: \"1.0\"\nteam:", "version: \"1.0\"\nassumed: true              # 투입 인원·단계 기간이 기본 가정이라는 표시 — 이 프로젝트의 것으로 고친 뒤 false 로\nteam:"}};

    /** 바꾸지 못한 곳(원래 글이 달라진 곳)을 돌려준다 — 빈 목록이어야 정상. 테스트가 본다. */
    static List<String> neutralize(Path specDir) throws IOException {
        List<String> missed = new ArrayList<>();
        for (String[] n : NEUTRAL) {
            Path f = specDir.resolve(n[0]);
            if (!Files.isRegularFile(f)) {
                missed.add(n[0] + " 없음");
                continue;
            }
            String raw = Files.readString(f);
            boolean crlf = raw.contains("\r\n");
            String text = raw.replace("\r\n", "\n");
            if (!text.contains(n[1])) {
                missed.add(n[0] + ": " + n[1]);
                continue;
            }
            text = text.replace(n[1], n[2]);
            Files.writeString(f, crlf ? text.replace("\n", "\r\n") : text);
        }
        return missed;
    }

    private static void copyBundled(Path specDir) throws IOException {
        java.net.URL url = ProjectSetup.class.getResource(BUNDLED);
        if (url == null) {
            throw new IllegalStateException("프로그램에 기본 설정이 실려 있지 않습니다 — 다른 리플 프로젝트의 ripple-spec 폴더를 --from 으로 주세요");
        }
        try {
            URI uri = url.toURI();
            if ("jar".equals(uri.getScheme())) {
                try (FileSystem fs = FileSystems.newFileSystem(uri, Map.of())) {
                    copyTree(fs.getPath(BUNDLED), specDir);
                }
            } else {
                copyTree(Path.of(uri), specDir);
            }
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        if (!Files.isRegularFile(from.resolve("workflow.yaml"))) {
            throw new IllegalArgumentException("설정 폴더가 아닙니다 (workflow.yaml 없음): " + from);
        }
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s.sorted()::iterator) {
                String rel = from.relativize(p).toString().replace('\\', '/');
                if (rel.isEmpty() || rel.equals("project.yaml") || rel.equals("manifest.yaml")) {
                    continue;
                }
                Path dest = to.resolve(rel);
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.write(dest, Files.readAllBytes(p));
                }
            }
        }
    }
}
