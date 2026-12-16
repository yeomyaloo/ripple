package com.ripple.deliverable;

import java.util.ArrayList;
import java.util.List;

/**
 * 산출물 한 건 — 파일 형식과 무관한 내용. 엑셀·워드·한글·PDF·마크다운이 같은 Doc 을 그린다.
 * 분석 결과에 없는 칸은 지어내지 않고 {@link #TBD} 로 남기고, 작업 뒤에야 생기는 칸은 {@link #AFTER} 로 남긴다.
 */
public final class Doc {
    /** 분석 결과만으로는 알 수 없어 사람이 채워야 하는 칸 */
    public static final String TBD = "[확인 필요]";
    /** 테스트·반영을 실제로 한 뒤에 적는 칸 */
    public static final String AFTER = "[수행 후 기재]";

    public final String type;
    /** 문서 이름 (양식 설정으로 바꿀 수 있다) */
    public String title;
    /** 무엇에 대한 문서인지 — 변경요청 번호와 제목. 양식 설정으로 바뀌지 않는다. */
    public String subject = "";
    /** 표지 항목 (이름, 값) */
    public final List<String[]> meta = new ArrayList<>();
    public final List<Section> sections = new ArrayList<>();

    public Doc(String type, String title) {
        this.type = type;
        this.title = title;
    }

    /** 맨 위에 적는 제목 — 문서 이름 + 대상 */
    public String heading() {
        return subject.isBlank() ? title : title + " — " + subject;
    }

    public Doc meta(String label, String value) {
        meta.add(new String[] {label, value == null || value.isBlank() ? TBD : value});
        return this;
    }

    public Section section(String key, String title) {
        Section s = new Section(key, title);
        sections.add(s);
        return s;
    }

    public static final class Section {
        public final String key;
        public String title;
        public final List<String> paragraphs = new ArrayList<>();
        public final List<Table> tables = new ArrayList<>();
        /** 그림 (화면 캡처) — 워드에는 넣고, 마크다운은 파일로 잇고, 엑셀은 파일 이름만 적는다 */
        public final List<Image> images = new ArrayList<>();

        Section(String key, String title) {
            this.key = key;
            this.title = title;
        }

        public Section text(String paragraph) {
            if (paragraph != null && !paragraph.isBlank()) {
                paragraphs.add(paragraph);
            }
            return this;
        }

        public Table table(String key, String caption) {
            Table t = new Table(key, caption);
            tables.add(t);
            return t;
        }
    }

    /** 그림 하나: 설명, 파일 이름, 내용, 크기(픽셀) */
    public record Image(String caption, String fileName, byte[] bytes, int width, int height) {
    }

    public static final class Table {
        public final String key;
        public String caption;
        /** 열 키 — 양식 설정에서 고르고 순서를 바꾸는 이름 */
        public List<String> columnKeys = new ArrayList<>();
        public List<String> headers = new ArrayList<>();
        public List<List<String>> rows = new ArrayList<>();
        /** 행이 없을 때 표 대신 보일 말 */
        public String emptyNote = "해당 없음";

        Table(String key, String caption) {
            this.key = key;
            this.caption = caption;
        }

        /** 열 정의: 키, 머리글 을 번갈아 준다. */
        public Table columns(String... keyAndHeader) {
            for (int i = 0; i + 1 < keyAndHeader.length; i += 2) {
                // YAML 이 참·거짓으로 읽는 낱말은 열 키로 쓰지 않는다 (양식 설정 파일에서 글자로 안 읽힌다)
                if (java.util.Set.of("no", "yes", "on", "off", "y", "n", "true", "false", "null").contains(keyAndHeader[i].toLowerCase())) {
                    throw new IllegalArgumentException("열 키로 쓸 수 없는 낱말: " + keyAndHeader[i]);
                }
                columnKeys.add(keyAndHeader[i]);
                headers.add(keyAndHeader[i + 1]);
            }
            return this;
        }

        public Table row(String... cells) {
            if (cells.length != columnKeys.size()) {
                throw new IllegalArgumentException("표 " + key + ": 열 " + columnKeys.size() + "개인데 값 " + cells.length + "개");
            }
            List<String> r = new ArrayList<>();
            for (String c : cells) {
                r.add(c == null || c.isBlank() ? TBD : c);
            }
            rows.add(r);
            return this;
        }

        public Table empty(String note) {
            this.emptyNote = note;
            return this;
        }
    }

    /** 사람이 채워야 하는 칸 수 (표지·문단·표 모두). */
    public int countTbd() {
        return count(TBD);
    }

    /** 작업 뒤에 적을 칸 수. */
    public int countAfter() {
        return count(AFTER);
    }

    private int count(String mark) {
        int n = 0;
        for (String[] m : meta) {
            n += occurrences(m[1], mark);
        }
        for (Section s : sections) {
            for (String p : s.paragraphs) {
                n += occurrences(p, mark);
            }
            for (Table t : s.tables) {
                for (List<String> r : t.rows) {
                    for (String c : r) {
                        n += occurrences(c, mark);
                    }
                }
            }
        }
        return n;
    }

    private static int occurrences(String text, String mark) {
        int n = 0;
        for (int i = text.indexOf(mark); i >= 0; i = text.indexOf(mark, i + mark.length())) {
            n++;
        }
        return n;
    }
}
