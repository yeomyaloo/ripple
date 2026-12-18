package com.ripple.index;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.Xlsx;
import com.ripple.util.XlsxWriter;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 기준 산출물 6종(요구사항·화면·프로그램·테이블·테스트 케이스·추적표) 올리기.
 *
 * 리플은 기준 산출물을 열 순서로 읽는다. 그래서 받은 엑셀을 그대로 두지 않고 —
 * 머리글 줄을 찾아 열 이름으로 맞춘 뒤, 리플이 읽는 열 순서로 다시 적어 둔다.
 * 꼭 있어야 하는 열을 못 찾으면 받지 않고, 무엇을 못 찾았는지와 그 파일의 머리글을 그대로 돌려준다.
 * 내용은 만들어 내지 않는다 — 없는 열은 빈 칸이다.
 */
public final class BaselineArtifacts {

    /** 열 하나 — 이름, 꼭 있어야 하는가, 같은 뜻으로 받는 다른 이름들. */
    public record Column(String name, boolean required, List<String> aliases) {
    }

    public record Kind(String key, String label, String usedFor, List<Column> columns) {
    }

    private static Column col(String name, boolean required, String... aliases) {
        return new Column(name, required, List.of(aliases));
    }

    public static final List<Kind> KINDS = List.of(
            new Kind("requirements", "요구사항 정의서 (기준선)", "요청이 기준 요구사항을 바꾸는 것인지 새로 더하는 것인지 가르고, 원문을 인용한다",
                    List.of(col("요구사항ID", true, "요구사항 ID", "요구사항번호", "요구사항 번호", "요건ID", "요건 ID", "REQ ID", "ID"),
                            col("분류", false, "구분", "업무", "업무구분", "업무 구분", "유형"),
                            col("요구사항명", true, "요구사항 명", "요구사항 명칭", "요건명", "제목", "명칭"),
                            col("요구사항 내용", true, "요구사항내용", "내용", "요구사항 설명", "설명", "상세 내용", "상세내용", "요건 내용"),
                            col("기준선 버전", false, "기준선", "버전", "version"))),
            new Kind("screens", "화면 설계서", "화면 파일을 화면 번호로 잇고, 화면 이름으로 후보를 찾는다",
                    List.of(col("화면ID", true, "화면 ID", "화면번호", "화면 번호", "ID"),
                            col("화면명", true, "화면 명", "화면 이름", "화면이름", "명칭"),
                            col("URL", false, "주소", "경로", "URI"),
                            col("템플릿", false, "템플릿 파일", "화면 파일", "화면파일", "파일", "파일명", "template"),
                            col("관련 요구사항", false, "관련요구사항", "요구사항ID", "요구사항 ID", "요구사항"),
                            col("주요 항목", false, "주요항목", "항목", "구성 항목", "설명", "비고"))),
            new Kind("programs", "프로그램 목록", "고칠 파일을 프로그램 번호로 잇는다",
                    List.of(col("프로그램ID", true, "프로그램 ID", "프로그램번호", "프로그램 번호", "PGM ID", "ID"),
                            col("프로그램명", true, "프로그램 명", "프로그램 이름", "클래스명", "명칭"),
                            col("유형", false, "구분", "종류", "타입", "type"),
                            col("경로", true, "파일 경로", "파일경로", "소스 경로", "소스경로", "파일", "파일명", "path"),
                            col("업무", false, "업무구분", "업무 구분", "모듈", "패키지"))),
            new Kind("tables", "테이블 정의서", "데이터 전환 결과서에 현행 컬럼을 싣는다",
                    List.of(col("테이블", true, "테이블ID", "테이블 ID", "테이블 영문명", "테이블영문명", "물리 테이블명", "물리명", "table"),
                            col("테이블명", false, "테이블 한글명", "테이블한글명", "논리 테이블명", "논리명", "엔티티명"),
                            col("컬럼", true, "컬럼ID", "컬럼 ID", "컬럼명", "컬럼 영문명", "컬럼영문명", "column"),
                            col("타입", false, "데이터 타입", "데이터타입", "자료형", "type"),
                            col("제약", false, "제약조건", "제약 조건", "비고", "설명"))),
            new Kind("testcases", "테스트 케이스", "바뀌는 요구사항·화면에 걸린 시험과 회귀 시험 대상을 고른다",
                    List.of(col("TC ID", true, "TCID", "테스트ID", "테스트 ID", "테스트케이스ID", "테스트케이스 ID", "케이스ID", "케이스 ID", "ID"),
                            col("요구사항ID", false, "요구사항 ID", "관련 요구사항", "관련요구사항", "요구사항"),
                            col("화면ID", false, "화면 ID", "관련 화면", "관련화면", "화면"),
                            col("테스트명", true, "테스트 명", "테스트케이스명", "테스트 케이스명", "시험명", "시나리오", "제목", "테스트 내용", "내용"),
                            col("기대결과", false, "기대 결과", "예상결과", "예상 결과", "결과"))),
            new Kind("rtm", "요구사항 추적표", "요구사항에서 화면·프로그램·시험으로 이어지는 줄을 잇는다",
                    List.of(col("요구사항ID", true, "요구사항 ID", "요구사항번호", "요구사항 번호", "요구사항"),
                            col("화면ID", false, "화면 ID", "화면"),
                            col("프로그램ID", false, "프로그램 ID", "프로그램"),
                            col("TC ID", false, "TCID", "테스트ID", "테스트 ID", "테스트케이스ID", "테스트케이스", "테스트"))));

    public static Kind kind(String key) {
        return KINDS.stream().filter(k -> k.key().equals(key)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("없는 기준 산출물 종류입니다: " + key + " — "
                        + KINDS.stream().map(Kind::key).toList()));
    }

    private BaselineArtifacts() {
    }

    // ================================================================== 머리글 맞추기

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-·./()\\[\\]*:]", "");
    }

    /** 머리글 줄 하나를 열에 맞춘다 — 열 번호(없으면 -1). 같은 머리글 칸을 두 열에 쓰지 않는다. */
    static int[] match(Kind kind, List<String> header) {
        int[] at = new int[kind.columns().size()];
        java.util.Arrays.fill(at, -1);
        Set<Integer> used = new LinkedHashSet<>();
        List<String> h = header.stream().map(BaselineArtifacts::norm).toList();
        // 1) 열 이름 그대로 2) 다른 이름 그대로 3) 열 이름을 품은 머리글 ('요구사항ID(필수)')
        for (int pass = 0; pass < 3; pass++) {
            for (int c = 0; c < at.length; c++) {
                if (at[c] >= 0) {
                    continue;
                }
                Column col = kind.columns().get(c);
                for (int i = 0; i < h.size() && at[c] < 0; i++) {
                    if (used.contains(i) || h.get(i).isEmpty()) {
                        continue;
                    }
                    String cell = h.get(i);
                    boolean hit = switch (pass) {
                        case 0 -> cell.equals(norm(col.name()));
                        case 1 -> col.aliases().stream().anyMatch(a -> cell.equals(norm(a)));
                        default -> cell.contains(norm(col.name()));
                    };
                    if (hit) {
                        at[c] = i;
                        used.add(i);
                    }
                }
            }
        }
        return at;
    }

    private static List<String> missingRequired(Kind kind, int[] at) {
        List<String> out = new ArrayList<>();
        for (int c = 0; c < at.length; c++) {
            if (at[c] < 0 && kind.columns().get(c).required()) {
                out.add(kind.columns().get(c).name());
            }
        }
        return out;
    }

    /** 읽은 결과 — 맞춘 열과 옮길 행. */
    public record Read(Kind kind, int headerRow, List<String> header, int[] at, List<List<String>> rows, int skipped) {
    }

    /**
     * 첫 시트에서 머리글 줄을 찾아 읽는다 (위 20줄 안 — 제목·결재란이 위에 있어도 된다).
     * 꼭 있어야 하는 열을 다 가진 줄이 없으면 받지 않는다.
     */
    public static Read read(Kind kind, List<List<String>> sheet) {
        int best = -1;
        int bestMissing = Integer.MAX_VALUE;
        for (int i = 0; i < Math.min(20, sheet.size()); i++) {
            int miss = missingRequired(kind, match(kind, sheet.get(i))).size();
            if (miss < bestMissing) {
                bestMissing = miss;
                best = i;
            }
            if (miss == 0) {
                break;
            }
        }
        if (best < 0) {
            throw new IllegalArgumentException("빈 시트입니다 — " + kind.label() + " 은(는) 첫 시트에 머리글 줄과 내용이 있어야 합니다");
        }
        List<String> header = sheet.get(best);
        int[] at = match(kind, header);
        List<String> missing = missingRequired(kind, at);
        if (!missing.isEmpty()) {
            List<String> seen = header.stream().filter(x -> x != null && !x.isBlank()).toList();
            throw new IllegalArgumentException(kind.label() + " 으로 읽지 못했습니다 — 꼭 있어야 하는 열 " + missing + " 을(를) 찾지 못했습니다. "
                    + "가장 가까운 줄(" + (best + 1) + "행)의 머리글: " + seen + ". "
                    + "리플이 읽는 열: " + kind.columns().stream().map(c -> c.name() + (c.required() ? "(필수)" : "")).toList()
                    + " — 열 순서는 달라도 되지만 열 이름은 이와 같거나 비슷해야 합니다. 첫 시트만 읽습니다");
        }
        List<List<String>> rows = new ArrayList<>();
        int skipped = 0;
        for (int i = best + 1; i < sheet.size(); i++) {
            List<String> src = sheet.get(i);
            List<String> r = new ArrayList<>();
            for (int c : at) {
                r.add(c < 0 ? "" : Xlsx.cell(src, c).strip());
            }
            if (r.stream().allMatch(String::isEmpty)) {
                continue;
            }
            if (r.get(0).isEmpty()) {
                skipped++;   // 번호 칸이 빈 줄 — 리플은 번호로 잇기 때문에 읽지 않는다
                continue;
            }
            rows.add(r);
        }
        if (rows.isEmpty()) {
            throw new IllegalArgumentException(kind.label() + " 의 머리글(" + (best + 1) + "행)은 찾았지만 그 아래에 내용이 없습니다");
        }
        return new Read(kind, best + 1, header, at, rows, skipped);
    }

    // ================================================================== 올리기

    private static String relOf(Spec spec, String key) {
        String rel = Yaml.str(Yaml.map(spec.project, "artifacts"), key);
        if (rel == null || rel.isBlank()) {
            throw new IllegalArgumentException("project.yaml 의 artifacts 에 " + key + " 자리가 없습니다 — 예: `" + key + ": artifacts/" + key + ".xlsx` 를 적어 주세요");
        }
        return rel;
    }

    /**
     * 받은 엑셀을 읽어 그 종류의 자리에 둔다. 이미 있던 파일은 지우지 않고 `이전/` 으로 옮기고, 받은 원본은 `원본/` 에 그대로 둔다.
     * 돌려주는 것: 어느 열을 어느 머리글에서 가져왔는지, 못 찾아 비운 열, 읽은 행 수.
     */
    public static ObjectNode add(Spec spec, String key, String fileName, byte[] data, String stamp) {
        Kind kind = kind(key);
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".xlsx")) {
            throw new IllegalArgumentException("엑셀(.xlsx) 파일만 올릴 수 있습니다"
                    + (lower.endsWith(".xls") ? " — 옛 형식(.xls)은 엑셀에서 .xlsx 로 저장해 올려 주세요" : ""));
        }
        Path target = spec.root.resolve(relOf(spec, key));
        Read r;
        try {
            Path tmp = Files.createTempFile("ripple-baseline", ".xlsx");
            try {
                Files.write(tmp, data);
                r = read(kind, Xlsx.readFirstSheet(tmp));
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            // 자바 오류 이름은 보이지 않는다 — 무엇을 하면 되는지를 말한다
            String why = String.valueOf(e.getMessage());
            throw new IllegalArgumentException("엑셀 파일을 읽지 못했습니다 — "
                    + (why.contains("Exception") || why.contains("zip") ? "엑셀(.xlsx) 파일이 아니거나 손상됐습니다. 엑셀에서 다시 저장해 올려 주세요" : why));
        }

        XlsxWriter w = new XlsxWriter();
        XlsxWriter.Sheet sh = w.sheet(kind.label());
        sh.styled(XlsxWriter.HEADER, kind.columns().stream().map(Column::name).toArray());
        r.rows().forEach(row -> sh.row(row.toArray()));
        sh.freeze(1);

        ObjectNode o = Json.obj();
        try {
            Files.createDirectories(target.getParent());
            String safe = Path.of(fileName).getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
            // 순서: 새 내용을 먼저 다 만든다 → 옛 파일은 `이전/` 에 복사해 둔다 → 새 파일로 바꿔치기.
            // 어느 단계에서 실패해도 기준 산출물 자리가 비지 않는다
            byte[] fresh = w.toBytes();
            Path orig = target.getParent().resolve("원본").resolve(key + "-" + safe);
            Files2.writeBytes(orig, data);
            if (Files.isRegularFile(target)) {
                Path old = target.getParent().resolve("이전").resolve(stamp + "-" + target.getFileName());
                Files.createDirectories(old.getParent());
                Files.copy(target, old, StandardCopyOption.REPLACE_EXISTING);
                o.put("replaced", Files2.slash(spec.root.relativize(old)));
            }
            Files2.writeBytes(target, fresh);
            o.put("original", Files2.slash(spec.root.relativize(orig)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        o.put("key", key);
        o.put("label", kind.label());
        o.put("file", Files2.slash(spec.root.relativize(target)));
        o.put("rows", r.rows().size());
        o.put("headerRow", r.headerRow());
        o.put("skipped", r.skipped());
        ArrayNode mapped = o.putArray("mapped");
        ArrayNode empty = o.putArray("empty");
        for (int c = 0; c < r.at().length; c++) {
            String name = kind.columns().get(c).name();
            if (r.at()[c] >= 0) {
                mapped.addObject().put("column", name).put("from", Xlsx.cell(r.header(), r.at()[c]).strip());
            } else {
                empty.add(name);
            }
        }
        ArrayNode unused = o.putArray("unused");
        Set<Integer> used = new LinkedHashSet<>();
        for (int c : r.at()) {
            used.add(c);
        }
        for (int i = 0; i < r.header().size(); i++) {
            if (!used.contains(i) && !r.header().get(i).isBlank()) {
                unused.add(r.header().get(i).strip());
            }
        }
        return o;
    }

    /** 빈 양식 — 리플이 읽는 열 이름만 적힌 엑셀. */
    public static byte[] form(String key) {
        Kind kind = kind(key);
        XlsxWriter w = new XlsxWriter();
        XlsxWriter.Sheet sh = w.sheet(kind.label());
        sh.styled(XlsxWriter.HEADER, kind.columns().stream().map(c -> c.name()).toArray());
        sh.freeze(1);
        return w.toBytes();
    }

    // ================================================================== 지금 상태

    /**
     * 6종이 지금 어떤 상태인가 — 파일이 있는지, 몇 행인지, 그리고 소스와 맞는지.
     * 소스와 맞는지: 화면 설계서의 템플릿·프로그램 목록의 경로가 실제 소스에 있는 파일인가 (없으면 분석이 번호로 잇지 못한다),
     * 산출물끼리: 추적표·테스트 케이스가 가리키는 요구사항·화면 번호가 있는 번호인가.
     */
    public static ObjectNode status(Spec spec, ArtifactIndex ix) {
        ObjectNode o = Json.obj();
        ArrayNode items = o.putArray("items");
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("requirements", ix.requirements.size());
        counts.put("screens", ix.screens.size());
        counts.put("programs", ix.programs.size());
        counts.put("tables", ix.tables.values().stream().mapToInt(Set::size).sum());
        counts.put("testcases", ix.testCases.size());
        counts.put("rtm", ix.rtm.size());
        Map<String, Object> arts = Yaml.map(spec.project, "artifacts");
        int have = 0;
        for (Kind k : KINDS) {
            ObjectNode it = items.addObject();
            it.put("key", k.key());
            it.put("label", k.label());
            it.put("usedFor", k.usedFor());
            String rel = Yaml.str(arts, k.key());
            it.put("file", rel == null ? "" : rel);
            boolean exists = rel != null && Files.isRegularFile(spec.root.resolve(rel));
            it.put("exists", exists);
            it.put("rows", exists ? counts.get(k.key()) : 0);
            if ("tables".equals(k.key()) && exists) {
                it.put("note", "테이블 " + ix.tables.size() + "개");
            }
            ArrayNode cols = it.putArray("columns");
            k.columns().forEach(c -> cols.addObject().put("name", c.name()).put("required", c.required()));
            have += exists ? 1 : 0;
        }
        o.put("have", have);
        o.put("total", KINDS.size());

        ArrayNode checks = o.putArray("checks");
        Path src = spec.sourceRoot();
        if (!ix.screens.isEmpty()) {
            String tdir = spec.projectPath("templateDir");
            Path dir = tdir == null ? null : src.resolve(tdir);
            List<String> gone = new ArrayList<>();
            int blank = 0;
            for (ArtifactIndex.Screen s : ix.screens.values()) {
                if (s.template().isBlank()) {
                    blank++;
                } else if (dir == null || !Files.isRegularFile(dir.resolve(s.template()))) {
                    gone.add(s.id() + " " + s.template());
                }
            }
            int ok = ix.screens.size() - gone.size() - blank;
            check(checks, gone.isEmpty() && blank == 0, "화면 설계서의 템플릿 — " + ix.screens.size() + "건 가운데 소스에 있는 파일 " + ok + "건"
                    + (blank > 0 ? ", 템플릿 칸이 빈 화면 " + blank + "건" : "")
                    + (gone.isEmpty() ? "" : " · 소스에 없는 경로 " + gone.size() + "건 (화면 템플릿 폴더 `" + tdir + "` 아래 경로로 적어야 합니다)"), gone);
        }
        if (!ix.programs.isEmpty()) {
            List<String> gone = new ArrayList<>();
            for (ArtifactIndex.Program p : ix.programs.values()) {
                if (p.path().isBlank() || !Files.isRegularFile(src.resolve(p.path()))) {
                    gone.add(p.id() + " " + p.path());
                }
            }
            check(checks, gone.isEmpty(), "프로그램 목록의 경로 — " + ix.programs.size() + "건 가운데 소스에 있는 파일 " + (ix.programs.size() - gone.size()) + "건"
                    + (gone.isEmpty() ? "" : " · 소스에 없는 경로 " + gone.size() + "건 (소스 폴더 기준 경로로 적어야 합니다)"), gone);
        }
        if (!ix.rtm.isEmpty() && !ix.requirements.isEmpty()) {
            List<String> gone = ix.rtm.keySet().stream().filter(id -> !ix.requirements.containsKey(id)).toList();
            check(checks, gone.isEmpty(), "추적표의 요구사항 번호 — " + ix.rtm.size() + "건 가운데 요구사항 정의서에 있는 번호 " + (ix.rtm.size() - gone.size()) + "건", gone);
        }
        if (!ix.testCases.isEmpty() && !ix.requirements.isEmpty()) {
            List<String> gone = ix.testCases.values().stream()
                    .filter(t -> !t.requirementId().isBlank() && !ix.requirements.containsKey(t.requirementId()))
                    .map(t -> t.id() + " → " + t.requirementId()).toList();
            check(checks, gone.isEmpty(), "테스트 케이스의 요구사항 번호 — 요구사항 정의서에 없는 번호를 가리키는 것 " + gone.size() + "건", gone);
        }
        if (!ix.testCases.isEmpty() && !ix.screens.isEmpty()) {
            List<String> gone = ix.testCases.values().stream()
                    .filter(t -> !t.screenId().isBlank() && !ix.screens.containsKey(t.screenId()))
                    .map(t -> t.id() + " → " + t.screenId()).toList();
            check(checks, gone.isEmpty(), "테스트 케이스의 화면 번호 — 화면 설계서에 없는 번호를 가리키는 것 " + gone.size() + "건", gone);
        }
        return o;
    }

    private static void check(ArrayNode checks, boolean ok, String text, List<String> examples) {
        ObjectNode c = checks.addObject();
        c.put("ok", ok);
        c.put("text", text);
        ArrayNode ex = c.putArray("examples");
        examples.stream().limit(5).forEach(ex::add);
        c.put("more", Math.max(0, examples.size() - 5));
    }
}
