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
        Path src = Path.of(source.strip().replace("\"", ""));
        src = (src.isAbsolute() ? src : root.resolve(src)).normalize();
        if (!Files.isDirectory(src)) {
            throw new IllegalArgumentException("소스 폴더가 없습니다: " + src);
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
        note(data, "공통코드 데이터", found, missing);
        m.put("ddl", ddl == null ? "src/main/resources/db/schema.sql" : ddl);
        m.put("commonCodeData", data == null ? "src/main/resources/db/data.sql" : data);
        return m;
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
        b.append("commonCodeTable: TB_COMMON_CODE\n");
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
