package com.ripple.deliverable;

import com.ripple.ingest.DocParser;
import com.ripple.ingest.Extracted;
import com.ripple.util.Files2;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 프로젝트에 등록한 산출물 양식 — 저장소(프로젝트) 최상위의 deliverable-templates.yaml 과 templates/ 폴더.
 *
 * 양식은 프로젝트마다 다르다. 리플은 프로젝트마다 폴더(분석 설정·기준선·소스 경로)가 따로 있으므로,
 * 등록한 양식도 그 폴더에 두어 "어느 프로젝트의 양식인가"를 폴더로 구분한다.
 * "어느 산출물의 양식인가"는 등록할 때 정해 적어 둔다 — 양식의 파일 이름·제목·구역·표 머리글로 먼저 맞춰 보고,
 * 애매하면 정하지 않고 후보를 돌려줘 사람이 고르게 한다.
 * 등록한 뒤에는 산출물을 워드로 뽑을 때 그 종류의 양식이 있으면 자동으로 그 양식에 채운다.
 *
 * <pre>
 * cutover:
 *   file: templates/cutover-전환계획서_양식.docx
 *   source: 전환계획서_양식.docx
 * testResult:
 *   file: templates/testResult-시험결과서.docx
 *   capture: required          # 양식에 캡처(증적) 칸이 있다
 * </pre>
 */
public final class TemplateRegistry {
    public static final String FILE = "deliverable-templates.yaml";
    public static final String DIR = "templates";

    /** 양식이 어느 산출물 것인지 맞춰 본 결과 — 점수 높은 순 */
    public record Guess(String type, double score, int sections, int tables, boolean nameMatch) {
    }

    private final Path root;
    private final Map<String, Object> config;

    private TemplateRegistry(Path root, Map<String, Object> config) {
        this.root = root;
        this.config = config;
    }

    public static TemplateRegistry load(Path root) {
        Path f = root.resolve(FILE);
        return new TemplateRegistry(root, Files.exists(f) ? Yaml.read(f) : Map.of());
    }

    /** 그 산출물에 등록한 양식 파일 (없거나 파일이 사라졌으면 null). */
    public Path fileFor(String type) {
        String rel = Yaml.str(config.get(type), "file");
        if (rel == null || rel.isBlank()) {
            return null;
        }
        Path p = root.resolve(rel).normalize();
        // 양식 파일에 직접 채우는 것은 워드만 — 엑셀 양식은 구역·열 구성으로 따른다 (layoutFor)
        return p.startsWith(root.normalize()) && Files.isRegularFile(p) && rel.toLowerCase().endsWith(".docx") ? p : null;
    }

    /** 그 산출물에 등록한 엑셀 양식 파일 (없으면 null) — 엑셀로 뽑을 때 이 파일에 직접 채운다. */
    public Path xlsxFor(String type) {
        String rel = Yaml.str(config.get(type), "file");
        if (rel == null || rel.isBlank() || !rel.toLowerCase().endsWith(".xlsx")) {
            return null;
        }
        Path p = root.resolve(rel).normalize();
        return p.startsWith(root.normalize()) && Files.isRegularFile(p) ? p : null;
    }

    /**
     * 산출물을 파일로 만든다 — 그 형식의 양식이 이 프로젝트에 등록되어 있으면 그 양식에 채우고, 없으면 리플 기본 양식으로.
     * 워드 양식은 워드로, 엑셀 양식은 엑셀로 뽑을 때만 쓴다.
     */
    public byte[] render(Doc d, String type, String format) {
        try {
            Path docx = "docx".equals(format) ? fileFor(type) : null;
            if (docx != null) {
                return TemplateFiller.fill(Files.readAllBytes(docx), d).docx();
            }
            Path xlsx = "xlsx".equals(format) ? xlsxFor(type) : null;
            if (xlsx != null) {
                return XlsxFiller.fill(Files.readAllBytes(xlsx), d).xlsx();
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return DocRenderer.render(d, format);
    }

    /** 엑셀 양식을 등록할 때 뽑아 둔 구역·열 구성 (없으면 null). */
    public Path layoutFor(String type) {
        String rel = Yaml.str(config.get(type), "layout");
        if (rel == null || rel.isBlank()) {
            return null;
        }
        Path p = root.resolve(rel).normalize();
        return p.startsWith(root.normalize()) && Files.isRegularFile(p) ? p : null;
    }

    /** 등록한 양식이 화면 캡처를 요구하는가. */
    public boolean captureRequired(String type) {
        return "required".equalsIgnoreCase(String.valueOf(Yaml.str(config.get(type), "capture")));
    }

    /** 등록된 것: 종류 → 양식 파일(프로젝트 폴더 기준 경로) */
    public Map<String, String> entries() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String type : config.keySet()) {
            String rel = Yaml.str(config.get(type), "file");
            if (rel != null) {
                out.put(type, rel + (captureRequired(type) ? "  (캡처 요구)" : ""));
            }
        }
        return out;
    }

    /**
     * 이 양식이 어느 산출물 것인지 맞춰 본다.
     * 점수 = 파일 이름·문서 제목이 산출물 이름과 닮은 정도(가장 크게 본다) + 이어지는 구역 수 + 이어지는 표 수.
     */
    public static List<Guess> guess(String fileName, Extracted x, Deliverables dv) {
        List<TemplateReader.Block> blocks = TemplateReader.outline(x);
        String name = fileName.replaceAll("\\.[A-Za-z]+$", "") + " " + (x.title == null ? "" : x.title);
        List<Guess> out = new ArrayList<>();
        List<String> types = new ArrayList<>(Deliverables.TYPES.keySet());
        types.add(Deliverables.TEST_RESULT);
        for (String type : types) {
            Doc base = dv.skeleton(type);
            String typeName = Deliverables.nameOf(type);
            boolean nameMatch = TemplateReader.norm(name).contains(TemplateReader.norm(typeName))
                    || TemplateReader.score(name, typeName, NAME_WORDS.getOrDefault(type, List.of())) >= 0.6;
            int sections = 0;
            int tables = 0;
            java.util.Set<String> usedSections = new java.util.HashSet<>();
            for (TemplateReader.Block b : blocks) {
                Doc.Section best = null;
                double bestScore = 0.34;
                for (Doc.Section s : base.sections) {
                    double sc = TemplateReader.sectionScore(b.heading(), s);
                    if (sc >= bestScore && !usedSections.contains(s.key)) {
                        best = s;
                        bestScore = sc;
                    }
                }
                if (best == null) {
                    continue;
                }
                usedSections.add(best.key);
                sections++;
                for (List<String> header : b.tables()) {
                    for (Doc.Table t : best.tables) {
                        if (TemplateReader.mapColumns(header, t).size() >= 2) {
                            tables++;
                            break;
                        }
                    }
                }
            }
            double score = (nameMatch ? 10 : 0) + sections + tables * 1.5;
            out.add(new Guess(type, score, sections, tables, nameMatch));
        }
        out.sort((a, b) -> Double.compare(b.score(), a.score()));
        return out;
    }

    /** 산출물 이름 말고 양식 이름에 자주 쓰는 말 */
    private static final Map<String, List<String>> NAME_WORDS = Map.of(
            Deliverables.REQUIREMENTS, List.of("요구사항정의서", "요구사항명세", "요구사항"),
            Deliverables.DESIGN, List.of("분석설계서", "설계서", "프로그램설계", "상세설계"),
            Deliverables.CUTOVER, List.of("전환계획서", "전환계획", "이행계획", "배포계획", "반영계획"),
            Deliverables.TEST, List.of("테스트시나리오", "시험시나리오", "테스트계획", "테스트케이스"),
            Deliverables.TEST_RESULT, List.of("테스트결과서", "시험결과서", "테스트결과", "시험결과"));

    /** 맞춰 본 결과가 뚜렷한가 — 1위가 이름까지 맞았거나, 2위보다 충분히 앞서야 한다. */
    public static boolean confident(List<Guess> guesses) {
        if (guesses.isEmpty() || guesses.get(0).score() < 2) {
            return false;
        }
        Guess a = guesses.get(0);
        double second = guesses.size() > 1 ? guesses.get(1).score() : 0;
        return a.nameMatch() ? a.score() > second : a.score() >= second + 2;
    }

    /**
     * 양식을 이 프로젝트에 등록한다 — templates/ 에 복사하고 deliverable-templates.yaml 에 적는다.
     * 같은 종류를 다시 등록하면 바꾼다.
     */
    public static TemplateRegistry register(Path root, String type, Path source, boolean capture) {
        return register(root, type, source, source.getFileName().toString(), capture, null);
    }

    /**
     * @param name       양식의 원래 파일 이름 (올린 파일은 임시 이름으로 저장되어 있을 수 있다)
     * @param layoutYaml 엑셀 양식에서 뽑은 구역·열 구성 — 워드 양식이면 null
     */
    public static TemplateRegistry register(Path root, String type, Path source, String name, boolean capture, String layoutYaml) {
        if (!Deliverables.TYPES.containsKey(type) && !Deliverables.TEST_RESULT.equals(type)) {
            throw new IllegalArgumentException("모르는 산출물: " + type);
        }
        String lower = name.toLowerCase();
        if (!lower.endsWith(".docx") && !lower.endsWith(".xlsx")) {
            throw new IllegalArgumentException("워드(.docx)·엑셀(.xlsx) 양식만 등록합니다");
        }
        if (lower.endsWith(".xlsx") && layoutYaml == null) {
            throw new IllegalArgumentException("엑셀 양식은 구역·열 구성과 함께 등록해야 합니다");
        }
        String rel = DIR + "/" + type + "-" + name.replaceAll("[\\\\/:*?\"<>|]", "_");
        String layoutRel = layoutYaml == null ? null : DIR + "/" + type + ".layout.yaml";
        return Files2.withLock(root.resolve(FILE), () -> registerLocked(root, type, source, name, capture, layoutYaml, rel, layoutRel));
    }

    private static TemplateRegistry registerLocked(Path root, String type, Path source, String name, boolean capture, String layoutYaml,
                                                   String rel, String layoutRel) {
        try {
            Files.createDirectories(root.resolve(DIR));
            Files.copy(source, root.resolve(rel), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        if (layoutRel != null) {
            Files2.write(root.resolve(layoutRel), layoutYaml);
        }
        TemplateRegistry cur = load(root);
        Map<String, Map<String, String>> all = new LinkedHashMap<>();
        for (String t : cur.config.keySet()) {
            Map<String, String> m = new LinkedHashMap<>();
            // 다른 산출물의 줄은 손으로 적은 항목까지 그대로 옮긴다 (아는 네 항목만 남기고 버리지 않는다)
            Object entry = cur.config.get(t);
            if (entry instanceof Map<?, ?> em) {
                em.forEach((k, v) -> {
                    if (v != null && !(v instanceof Map) && !(v instanceof List)) {
                        m.put(String.valueOf(k), String.valueOf(v));
                    }
                });
            }
            all.put(t, m);
        }
        Map<String, String> m = new LinkedHashMap<>();
        m.put("file", rel);
        m.put("source", name);
        if (capture) {
            m.put("capture", "required");
        }
        if (layoutRel != null) {
            m.put("layout", layoutRel);
        }
        all.put(type, m);
        StringBuilder b = new StringBuilder("# 이 프로젝트에 등록한 산출물 양식 — `ripple template add <양식.docx>` 로 적는다 (손으로 고쳐도 된다)\n"
                + "# 워드로 산출물을 뽑을 때 그 종류의 양식이 있으면 자동으로 그 양식에 채운다.\n");
        all.forEach((t, v) -> {
            b.append(t).append(":\n");
            v.forEach((k, val) -> b.append("  ").append(k).append(": \"").append(val.replace("\\", "/").replace("\"", "'")).append("\"\n"));
        });
        Files2.write(root.resolve(FILE), b.toString());
        return load(root);
    }

    /** 양식 파일 읽기 (등록·맞춰 보기용). */
    public static Extracted read(Path source) {
        try {
            Extracted x = DocParser.parse(source.getFileName().toString(), Files.readAllBytes(source));
            if (!x.status.usable()) {
                throw new IllegalArgumentException("양식 파일을 읽지 못했습니다 — " + x.status.label + (x.statusDetail == null ? "" : ": " + x.statusDetail));
            }
            return x;
        } catch (IOException e) {
            throw new IllegalArgumentException("양식 파일을 읽지 못했습니다: " + e.getMessage());
        }
    }
}
