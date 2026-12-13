package com.ripple.deliverable;

import com.ripple.ingest.Extracted;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 회사 산출물 양식(워드·엑셀·한글·PDF)을 읽어 양식 설정(deliverables.yaml) 초안을 만든다.
 * 문서 올리기와 같은 읽기 기능으로 제목(구역)과 표의 머리글 줄을 뽑고, 리플 산출물의 구역·열과 이름이 비슷한 것끼리 잇는다.
 *
 * 이름으로 잇는 어림이라 틀릴 수 있다. 그래서 결과는 '초안'이고, 못 이은 것은 버리지 않고 주석으로 남겨 사람이 고치게 한다.
 * AI 를 쓰지 않는다 — 같은 양식 파일이면 같은 초안이 나온다.
 */
public final class TemplateReader {
    /** 양식의 한 구역: 제목, 원본 위치, 그 아래 표들의 머리글 줄 */
    public record Block(String heading, String loc, List<List<String>> tables) {
    }

    /** 구역 키 → 이름에 자주 나오는 말 (제목이 달라도 잇기 위한 낱말) */
    private static final Map<String, List<String>> SECTION_WORDS = Map.ofEntries(
            Map.entry("overview", List.of("개요", "요청", "개괄")),
            Map.entry("changes", List.of("변경내역", "요구사항내역", "요구사항목록", "변경사항")),
            Map.entry("basis", List.of("근거", "판정")),
            Map.entry("questions", List.of("확인요청", "질의", "미결", "이슈", "협의")),
            Map.entry("linked", List.of("관련산출물", "영향산출물", "산출물")),
            Map.entry("schedule", List.of("일정", "스케줄")),
            Map.entry("targets", List.of("대상", "범위", "반영대상", "전환대상")),
            Map.entry("downtime", List.of("중단", "다운타임", "서비스영향")),
            Map.entry("precheck", List.of("사전", "점검", "준비")),
            Map.entry("procedure", List.of("절차", "작업순서", "수행절차", "시나리오")),
            Map.entry("rollback", List.of("롤백", "되돌리기", "복구", "원복", "비상계획")),
            Map.entry("contacts", List.of("연락", "비상연락", "체계", "조직")),
            Map.entry("unit", List.of("단위")),
            Map.entry("modify", List.of("수정", "테스트케이스")),
            Map.entry("integration", List.of("통합", "회귀")),
            Map.entry("prevention", List.of("재발", "장애")),
            Map.entry("summary", List.of("요약", "총괄", "집계")),
            Map.entry("evidence", List.of("증적", "캡처", "결과")),
            Map.entry("detail", List.of("상세설계", "프로그램설계", "설계내용", "변경설계")),
            Map.entry("excluded", List.of("제외", "미변경", "영향없음")),
            Map.entry("artifacts", List.of("관련산출물", "연관산출물")),
            Map.entry("risks", List.of("고려사항", "위험", "유의사항", "제약")));

    /** 열 키 → 머리글에 자주 나오는 말 */
    private static final Map<String, List<String>> COLUMN_WORDS = Map.ofEntries(
            Map.entry("seq", List.of("번호", "순번", "no", "순서", "항번")),
            Map.entry("owner", List.of("담당", "담당자", "작업자", "수행자")),
            Map.entry("time", List.of("시각", "시간", "일시", "예정")),
            Map.entry("result", List.of("결과", "판정", "pass")),
            Map.entry("date", List.of("수행일", "일자", "날짜", "시험일")),
            Map.entry("note", List.of("비고", "참고")),
            Map.entry("target", List.of("대상", "파일", "프로그램", "모듈")),
            Map.entry("change", List.of("변경내용", "수정내용", "작업내용")),
            Map.entry("reqId", List.of("요구사항id", "요구사항번호", "요구id")),
            Map.entry("reqName", List.of("요구사항명", "요구사항")),
            Map.entry("current", List.of("현행", "asis", "변경전")),
            Map.entry("after", List.of("변경후", "tobe")),
            Map.entry("request", List.of("요청", "요지")),
            Map.entry("expected", List.of("기대결과", "예상결과", "기대")),
            Map.entry("task", List.of("작업", "내용", "활동")),
            Map.entry("check", List.of("확인방법", "검증", "확인")),
            Map.entry("kind", List.of("구분", "유형", "종류")),
            Map.entry("name", List.of("명", "이름", "명칭")),
            Map.entry("id", List.of("id", "식별자")),
            Map.entry("evidence", List.of("근거", "출처", "증적")),
            Map.entry("server", List.of("서버", "장비", "호스트")),
            Map.entry("method", List.of("방식", "방법")),
            Map.entry("downtime", List.of("중단", "다운타임")),
            Map.entry("step", List.of("단계", "구분")),
            Map.entry("item", List.of("항목")),
            Map.entry("content", List.of("내용")));

    /** 양식이 화면 캡처를 원한다고 볼 말 */
    private static final java.util.regex.Pattern CAPTURE = java.util.regex.Pattern.compile("캡처|캡쳐|스크린\\s*샷|화면\\s*(증적|첨부|이미지)|증적|screenshot|capture", java.util.regex.Pattern.CASE_INSENSITIVE);

    private TemplateReader() {
    }

    /** 양식에서 구역과 표 머리글을 뽑는다. 제목이 하나도 없으면(엑셀 등) 원본 위치(시트)를 구역으로 본다. */
    public static List<Block> outline(Extracted x) {
        boolean hasHeading = x.lines.stream().anyMatch(l -> l.kind() == Extracted.Kind.HEADING);
        List<Block> out = new ArrayList<>();
        Block cur = null;
        boolean inTable = false;
        String lastLoc = null;
        for (Extracted.Line l : x.lines) {
            boolean newBlock = hasHeading ? l.kind() == Extracted.Kind.HEADING : !String.valueOf(l.loc()).equals(lastLoc);
            lastLoc = String.valueOf(l.loc());
            if (newBlock) {
                String title = hasHeading ? l.text() : lastLoc.replaceAll("^시트\\s*'(.*)'$", "$1");
                cur = new Block(title, lastLoc, new ArrayList<>());
                out.add(cur);
                inTable = false;
                if (hasHeading) {
                    continue;
                }
            }
            if (l.kind() == Extracted.Kind.ROW) {
                if (!inTable && cur != null) {
                    cur.tables().add(cells(l.text()));
                }
                inTable = true;
            } else {
                inTable = false;
            }
        }
        return out;
    }

    private static List<String> cells(String row) {
        List<String> out = new ArrayList<>();
        for (String c : row.replaceFirst("^\\[\\d+행\\]\\s*", "").split("\\s*\\|\\s*")) {
            if (!c.isBlank()) {
                out.add(c.strip());
            }
        }
        return out;
    }

    /** 양식 설정 초안 (YAML 글). base 는 그 산출물의 기본 구역·열 (Deliverables.skeleton). */
    public static String suggest(String fileName, List<Block> blocks, Doc base) {
        // 1) 구역 잇기 — 점수 높은 짝부터, 한 구역은 한 번만
        record Pair(int block, Doc.Section section, double score) {
        }
        List<Pair> pairs = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            for (Doc.Section s : base.sections) {
                double sc = score(blocks.get(i).heading(), s.title, SECTION_WORDS.getOrDefault(s.key, List.of()));
                if (sc >= 0.34) {
                    pairs.add(new Pair(i, s, sc));
                }
            }
        }
        pairs.sort((a, b) -> Double.compare(b.score(), a.score()));
        Map<Integer, Doc.Section> matched = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        for (Pair p : pairs) {
            if (!matched.containsKey(p.block()) && used.add(p.section().key)) {
                matched.put(p.block(), p.section());
            }
        }

        StringBuilder b = new StringBuilder();
        b.append("# 양식 파일 '").append(fileName).append("' 에서 뽑은 초안입니다. 이름이 비슷한 것끼리 이은 어림이니 확인하고 고쳐 쓰세요.\n");
        b.append("# 구역 ").append(blocks.size()).append("개 중 ").append(matched.size()).append("개를 리플 구역과 이었습니다.\n");
        b.append(base.type).append(":\n");
        // 양식에 캡처(증적) 칸이 있으면 화면 캡처를 요구하는 양식으로 본다
        boolean wantsCapture = false;
        for (Block blk : blocks) {
            wantsCapture |= CAPTURE.matcher(blk.heading()).find();
            for (List<String> header : blk.tables()) {
                for (String h : header) {
                    wantsCapture |= CAPTURE.matcher(h).find();
                }
            }
        }
        if (wantsCapture) {
            b.append("  capture: required   # 양식에 화면 캡처(증적) 칸이 있습니다 — 캡처 없는 통과는 받지 않고 결과서에 캡처를 넣습니다\n");
        } else {
            b.append("  # 양식에 화면 캡처 칸이 없어 캡처를 요구하지 않습니다 (필요하면 capture: required)\n");
        }
        b.append("  sections:\n");
        List<String> onlyTemplate = new ArrayList<>();
        StringBuilder cols = new StringBuilder();
        List<String> unmatchedCols = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Block blk = blocks.get(i);
            Doc.Section s = matched.get(i);
            if (s == null) {
                onlyTemplate.add(blk.heading() + " (" + blk.loc() + ")");
                continue;
            }
            b.append("    - {key: ").append(s.key).append(", title: \"").append(q(blk.heading())).append("\"}   # 리플 '").append(s.title).append("'\n");
            // 2) 표 잇기 — 양식 표마다 머리글이 가장 많이 맞는 리플 표 하나
            Set<String> usedTables = new HashSet<>();
            for (List<String> header : blk.tables()) {
                Doc.Table best = null;
                List<String[]> bestMap = List.of();
                for (Doc.Table t : s.tables) {
                    if (usedTables.contains(t.key)) {
                        continue;
                    }
                    List<String[]> m = mapColumns(header, t);
                    if (m.size() > bestMap.size()) {
                        best = t;
                        bestMap = m;
                    }
                }
                if (best == null || bestMap.size() < 2) {
                    unmatchedCols.add("'" + blk.heading() + "' 의 표 [" + String.join(", ", header) + "] — 맞는 리플 표를 못 찾음");
                    continue;
                }
                usedTables.add(best.key);
                cols.append("    ").append(best.key).append(":\n");
                Set<String> hit = new HashSet<>();
                for (String[] kv : bestMap) {
                    cols.append("      - {key: ").append(kv[0]).append(", label: \"").append(q(kv[1])).append("\"}\n");
                    hit.add(kv[1]);
                }
                for (String h : header) {
                    if (!hit.contains(h)) {
                        unmatchedCols.add("'" + blk.heading() + "' 의 열 '" + h + "' — 리플 표 " + best.key + " 에 맞는 열 없음 (가능: " + String.join(", ", best.columnKeys) + ")");
                    }
                }
            }
        }
        if (matched.isEmpty()) {
            b.append("    []   # 이은 구역이 없습니다 — 아래 목록을 보고 직접 적으세요\n");
        }
        if (cols.length() > 0) {
            b.append("  columns:\n").append(cols);
        }
        b.append("\n# 양식에만 있는 구역 — 리플 분석 결과에 넣을 내용이 없습니다 (사람이 쓰는 구역):\n");
        onlyTemplate.forEach(t -> b.append("#   - ").append(t).append('\n'));
        if (onlyTemplate.isEmpty()) {
            b.append("#   (없음)\n");
        }
        b.append("# 리플에만 있는 구역 — 양식에 자리가 없어 뺐습니다. 넣으려면 sections 에 추가하세요:\n");
        boolean any = false;
        for (Doc.Section s : base.sections) {
            if (!used.contains(s.key)) {
                b.append("#   - {key: ").append(s.key).append("}   # ").append(s.title).append('\n');
                any = true;
            }
        }
        if (!any) {
            b.append("#   (없음)\n");
        }
        b.append("# 못 이은 표·열:\n");
        unmatchedCols.forEach(t -> b.append("#   - ").append(t).append('\n'));
        if (unmatchedCols.isEmpty()) {
            b.append("#   (없음)\n");
        }
        return b.toString();
    }

    /** 양식 머리글 → 리플 열. [열 키, 양식 머리글] 을 양식 순서대로. 한 열은 한 번만. */
    static List<String[]> mapColumns(List<String> header, Doc.Table t) {
        List<String[]> out = new ArrayList<>();
        Set<String> usedKeys = new HashSet<>();
        for (String h : header) {
            String bestKey = null;
            double best = 0.5;
            for (int i = 0; i < t.columnKeys.size(); i++) {
                String key = t.columnKeys.get(i);
                if (usedKeys.contains(key)) {
                    continue;
                }
                // 양식의 열 이름이 리플 열 이름을 품고 있으면 같은 열로 본다 ('이슈 내용' ⊃ '내용', '진행 상태' ⊃ '상태')
                List<String> words = new ArrayList<>(COLUMN_WORDS.getOrDefault(key, List.of()));
                words.add(t.headers.get(i));
                double sc = score(h, t.headers.get(i), words);
                if (sc > best) {
                    best = sc;
                    bestKey = key;
                }
            }
            if (bestKey != null) {
                usedKeys.add(bestKey);
                out.add(new String[] {bestKey, h});
            }
        }
        return out;
    }

    /** 양식에 화면 캡처(증적) 칸이나 구역이 있는가. */
    public static boolean wantsCapture(List<Block> blocks) {
        for (Block blk : blocks) {
            if (CAPTURE.matcher(blk.heading()).find()) {
                return true;
            }
            for (List<String> header : blk.tables()) {
                for (String h : header) {
                    if (CAPTURE.matcher(h).find()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 양식의 구역 제목이 리플 구역과 얼마나 맞는가. */
    static double sectionScore(String heading, Doc.Section s) {
        return score(heading, s.title, SECTION_WORDS.getOrDefault(s.key, List.of()));
    }

    /** 이름이 얼마나 비슷한가 (0~1+). 글자 두 개씩 겹치는 정도에, 자주 쓰는 낱말이 들어 있으면 더한다. */
    static double score(String a, String b, List<String> words) {
        String x = norm(a);
        String y = norm(b);
        if (x.isEmpty() || y.isEmpty()) {
            return 0;
        }
        double s = x.equals(y) ? 1 : bigram(x, y);
        for (String w : words) {
            String n = norm(w);
            if (x.equals(n)) {
                s = Math.max(s, 1);
            } else if (n.length() >= 2 && x.contains(n)) {
                s = Math.max(s, 0.6 + Math.min(0.3, n.length() * 0.05));
            }
        }
        return s;
    }

    private static double bigram(String x, String y) {
        Set<String> a = grams(x);
        Set<String> b = grams(y);
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        Set<String> both = new HashSet<>(a);
        both.retainAll(b);
        Set<String> all = new HashSet<>(a);
        all.addAll(b);
        return (double) both.size() / all.size();
    }

    private static Set<String> grams(String s) {
        Set<String> g = new HashSet<>();
        for (int i = 0; i + 2 <= s.length(); i++) {
            g.add(s.substring(i, i + 2));
        }
        return g;
    }

    /** 번호·기호·띄어쓰기를 빼고 소문자로 — "3. 전환 일정" → "전환일정", "No." → "no" */
    static String norm(String s) {
        return s.toLowerCase().replaceFirst("^\\s*(제?\\s*\\d+\\s*[장절항.)]|[가-하]\\s*[.)]|[ivx]+\\s*[.)]|\\d+(\\.\\d+)*\\s*[.)]?)\\s*", "")
                .replaceAll("[^0-9a-z가-힣]", "");
    }

    private static String q(String s) {
        return s.replace("\\", "\\\\").replace("\"", "'");
    }
}
