package com.ripple.ingest;

import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 파일 → 지식 문서(knowledge/ingested/DOC-xxxxxxxx.md).
 * <ul>
 *   <li>id 는 파일 내용의 지문(sha256 앞 8자리) — 같은 파일을 두 번 올려도 한 건</li>
 *   <li>기본은 draft (검색 안 됨). 사람이 내용을 보고 승인하면 approved → 검색·인용 대상</li>
 *   <li>본문 줄마다 원본 위치(쪽·시트·슬라이드)를 남겨, 검색 결과에 "계약서.pdf 3쪽" 처럼 보여 준다</li>
 *   <li>원본 파일은 작업 폴더(work/knowledge-originals)에만 둔다 — 저장소에 고객 원본이 섞여 올라가지 않게</li>
 * </ul>
 */
public final class Ingestor {
    public static final String FOLDER = "ingested";
    public static final String MARK = "<!-- 위치: ";
    private static final Set<String> AUTO = Set.of("id", "type", "status", "baseline", "updated", "title", "source");

    /** 결과 한 건 (화면·CLI 공용). */
    public record Result(String file, String status, String statusLabel, String detail, String docId, String path, String title,
                         String format, String docStatus, int pages, int chars, double broken, int removed, List<String> warnings,
                         List<String> removedExamples, boolean duplicate, boolean saved) {
    }

    public record Options(String type, boolean approve, String title) {
        public static Options defaults() {
            return new Options("doc", false, null);
        }
    }

    private final Spec spec;
    private final Path workDir;

    public Ingestor(Spec spec, Path workDir) {
        this.spec = spec;
        this.workDir = workDir;
    }

    public Path folder() {
        String f = Yaml.str(Yaml.map(spec.knowledgeSchema, "ingest"), "folder");
        return spec.knowledgeRoot().resolve(f == null || f.isBlank() ? FOLDER : f);
    }

    /** 파일 하나 수집. */
    public Result ingest(String fileName, byte[] data, Options opt) {
        String type = opt.type() == null || opt.type().isBlank() ? "doc" : opt.type();
        checkType(type);
        String name = Path.of(fileName == null ? "upload" : fileName).getFileName().toString();
        Extracted e = DocParser.parse(name, data);
        String sha = sha256(data);
        String id = "DOC-" + sha.substring(0, 8).toUpperCase(Locale.ROOT);
        Path existing = findBySha(sha);
        if (existing != null) {
            String st = statusOf(existing);
            if (opt.approve() && "draft".equals(st) && e.status.usable()) {
                setStatus(existing, "approved");
                st = "approved";
            }
            return result(name, e, idOf(existing), existing, st, true, false);
        }
        if (!e.status.usable()) {
            return result(name, e, null, null, null, false, false);
        }
        String title = opt.title() != null && !opt.title().isBlank() ? opt.title().strip()
                : e.title != null && !e.title.isBlank() ? e.title.strip() : stripExt(name);
        String status = opt.approve() ? "approved" : "draft";
        Path file = folder().resolve(id + ".md");
        Files2.write(file, render(id, type, status, title, name, sha, e));
        keepOriginal(id, name, data);
        return result(name, e, id, file, status, false, true);
    }

    /** 폴더 통째 (하위 폴더 포함, 숨김 파일 제외). */
    public List<Result> ingestFolder(Path dir, Options opt) {
        List<Result> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(Files::isRegularFile).filter(p -> !p.getFileName().toString().startsWith(".")).sorted().toList()) {
                out.add(ingest(p.getFileName().toString(), Files.readAllBytes(p), opt));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out;
    }

    /** 수집한 문서만 승인·되돌리기 (손으로 관리하는 다른 지식 문서는 건드리지 않음). */
    public Path setStatusById(String id, String status) {
        if (!Set.of("approved", "draft").contains(status)) {
            throw new IllegalArgumentException("상태는 approved 또는 draft 만 됩니다");
        }
        Path p = folder().resolve(id + ".md");
        if (!id.matches("DOC-[0-9A-F]{8}") || !Files.exists(p)) {
            throw new IllegalArgumentException("수집한 문서가 아닙니다: " + id);
        }
        setStatus(p, status);
        return p;
    }

    /** 수집한 문서 빼기 — 지우지 않고 작업 폴더로 옮긴다 (되살릴 수 있게). */
    public Path remove(String id) {
        Path p = folder().resolve(id + ".md");
        if (!id.matches("DOC-[0-9A-F]{8}") || !Files.exists(p)) {
            throw new IllegalArgumentException("수집한 문서가 아닙니다: " + id);
        }
        try {
            Path dest = workDir.resolve("knowledge-removed").resolve(id + "-" + System.currentTimeMillis() + ".md");
            Files.createDirectories(dest.getParent());
            Files.move(p, dest);
            return dest;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** 원본 파일 (있으면). */
    public Path original(String id) {
        Path dir = workDir.resolve("knowledge-originals");
        if (!id.matches("DOC-[0-9A-F]{8}") || !Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().startsWith(id + "__")).findFirst().orElse(null);
        } catch (IOException ex) {
            return null;
        }
    }

    /** 파일만으로 만들 수 있는 종류 — 필수 정보가 자동 채움 항목(id·제목·날짜 등)뿐인 종류. */
    public List<String> ingestibleTypes() {
        List<String> out = new ArrayList<>();
        Map<String, Object> types = Yaml.map(spec.knowledgeSchema, "types");
        for (String t : types.keySet()) {
            if (AUTO.containsAll(Yaml.strings(types.get(t), "required"))) {
                out.add(t);
            }
        }
        return out;
    }

    private void checkType(String type) {
        if (!ingestibleTypes().contains(type)) {
            Map<String, Object> types = Yaml.map(spec.knowledgeSchema, "types");
            if (!types.containsKey(type)) {
                throw new IllegalArgumentException("알 수 없는 문서 종류: " + type + " — 가능: " + ingestibleTypes());
            }
            List<String> extra = new ArrayList<>(Yaml.strings(types.get(type), "required"));
            extra.removeAll(AUTO);
            throw new IllegalArgumentException("'" + type + "' 종류는 " + extra + " 정보가 필요해 파일만으로 만들 수 없습니다 — 가능: " + ingestibleTypes());
        }
    }

    // ------------------------------------------------------------------ md 만들기

    static String render(String id, String type, String status, String title, String source, String sha, Extracted e) {
        StringBuilder sb = new StringBuilder("---\n");
        sb.append("id: ").append(id).append('\n');
        sb.append("type: ").append(type).append('\n');
        sb.append("status: ").append(status).append('\n');
        sb.append("baseline: v1.0\n");
        sb.append("updated: ").append(LocalDate.now(ZoneId.of("Asia/Seoul"))).append('\n');
        sb.append("title: ").append(q(title)).append('\n');
        sb.append("source: ").append(q(source)).append('\n');
        sb.append("format: ").append(e.format).append('\n');
        sb.append("sha256: ").append(sha).append('\n');
        sb.append("pages: ").append(e.pages).append('\n');
        sb.append("parse: {status: ").append(e.status.name()).append(", chars: ").append(e.chars())
                .append(", broken: ").append(String.format(Locale.ROOT, "%.4f", e.brokenRatio()))
                .append(", removed: ").append(e.removedCount).append(", warnings: ").append(e.warnings.size()).append("}\n");
        if (!e.warnings.isEmpty()) {
            sb.append("parseWarnings:\n");
            for (String w : e.warnings) {
                sb.append("  - ").append(q(w)).append('\n');
            }
        }
        sb.append("---\n\n# ").append(title.replace('\n', ' ')).append("\n\n");
        sb.append("> 원본: ").append(source).append(" (").append(describe(e)).append(") · 읽기 상태: ").append(e.status.label);
        if (e.removedCount > 0) {
            sb.append(" · 머리말·꼬리말·쪽번호 ").append(e.removedCount).append("줄 뺌");
        }
        sb.append("\n\n");
        String loc = null;
        Extracted.Kind prev = null;
        for (Extracted.Line l : e.lines) {
            if (!l.loc().isEmpty() && !l.loc().equals(loc)) {
                sb.append(prev == null && loc == null ? "" : "\n").append(MARK).append(l.loc().replace("--", "—")).append(" -->\n");
                loc = l.loc();
                prev = null;
            }
            String t = l.text().replace('\n', ' ').strip();
            switch (l.kind()) {
                case HEADING -> {
                    sb.append(prev == null ? "" : "\n").append(l.level() <= 2 ? "## " : "### ").append(t).append('\n');
                }
                case LIST, ROW -> {
                    if (prev == Extracted.Kind.TEXT || prev == Extracted.Kind.HEADING) {
                        sb.append('\n');
                    }
                    sb.append("- ").append(t.replaceFirst("^[-•·*]\\s*", "")).append('\n');
                }
                default -> {
                    if (prev != null) {
                        sb.append('\n');
                    }
                    // 긴 문단은 문장마다 한 줄 (근거 인용이 짧고 정확해짐 — 마크다운에서는 한 문단으로 보임)
                    for (String sentence : sentences(t)) {
                        sb.append(sentence.startsWith("#") || sentence.startsWith(">") || sentence.startsWith("<!--") || sentence.startsWith("---")
                                || sentence.startsWith("- ") ? "\\" + sentence : sentence).append('\n');
                    }
                }
            }
            prev = l.kind();
        }
        return sb.toString();
    }

    /** 문장 나누기 — 120자 넘는 문단만. "1. " 같은 번호 뒤에서는 자르지 않는다. */
    static List<String> sentences(String t) {
        if (t.length() <= 120) {
            return List.of(t);
        }
        List<String> out = new ArrayList<>();
        for (String s : t.split("(?<=[^\\d\\s.][.?!。])\\s+(?=\\S)")) {
            if (!s.isBlank()) {
                out.add(s.strip());
            }
        }
        return out;
    }

    private static String describe(Extracted e) {
        return switch (e.format) {
            case "pdf" -> "PDF " + e.pages + "쪽";
            case "xlsx" -> "엑셀 시트 " + e.pages + "개";
            case "pptx" -> "파워포인트 " + e.pages + "장";
            case "docx" -> "워드";
            case "hwp", "hwpx" -> "한글";
            case "csv" -> "CSV";
            case "md" -> "마크다운";
            default -> "글";
        };
    }

    static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"";
    }

    private static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }

    // ------------------------------------------------------------------ 파일 도우미

    private void keepOriginal(String id, String name, byte[] data) {
        try {
            Path dir = workDir.resolve("knowledge-originals");
            Files.createDirectories(dir);
            Files.write(dir.resolve(id + "__" + name.replaceAll("[\\\\/:*?\"<>|]", "_")), data);
        } catch (IOException ex) {
            // 원본 보관 실패는 수집 실패가 아님
        }
    }

    private Path findBySha(String sha) {
        Path dir = folder();
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".md")).toList()) {
                for (String line : head(p)) {
                    if (line.equals("sha256: " + sha)) {
                        return p;
                    }
                }
            }
        } catch (IOException ex) {
            return null;
        }
        return null;
    }

    private static List<String> head(Path p) {
        List<String> out = new ArrayList<>();
        List<String> all = Files2.lines(p);
        for (int i = 0; i < all.size() && i < 40; i++) {
            out.add(all.get(i));
            if (i > 0 && all.get(i).equals("---")) {
                break;
            }
        }
        return out;
    }

    private static String statusOf(Path p) {
        for (String l : head(p)) {
            if (l.startsWith("status: ")) {
                return l.substring(8).strip();
            }
        }
        return null;
    }

    private static String idOf(Path p) {
        String n = p.getFileName().toString();
        return n.substring(0, n.length() - 3);
    }

    private static void setStatus(Path p, String status) {
        List<String> lines = new ArrayList<>(Files2.lines(p));
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).equals("---")) {
                break;
            }
            if (lines.get(i).startsWith("status: ")) {
                lines.set(i, "status: " + status);
                break;
            }
        }
        Files2.write(p, String.join("\n", lines) + "\n");
    }

    private Result result(String name, Extracted e, String id, Path file, String docStatus, boolean dup, boolean saved) {
        String rel = file == null ? null : Files2.slash(spec.root.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize()));
        return new Result(name, e.status.name(), e.status.label, e.statusDetail, id, rel, e.title, e.format, docStatus, e.pages,
                e.chars(), Math.round(e.brokenRatio() * 10000) / 10000.0, e.removedCount, List.copyOf(e.warnings),
                List.copyOf(e.removed), dup, saved);
    }

    static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
