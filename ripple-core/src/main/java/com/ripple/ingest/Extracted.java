package com.ripple.ingest;

import java.util.ArrayList;
import java.util.List;

/**
 * 파일 하나에서 뽑은 글 — 줄 단위 + 원본 위치 + 읽기 품질.
 * 파서(형식별)가 채우고, TextCleaner 가 다듬고, Ingestor 가 지식 문서(md)로 쓴다.
 */
public final class Extracted {

    /** 읽기 결과 상태. 화면에는 쉬운 말(label)로 보여 준다. */
    public enum Status {
        OK("잘 읽음"),
        WARN("읽었지만 확인 필요"),
        NEEDS_OCR("스캔 이미지 — 글자 인식(OCR) 필요"),
        ENCRYPTED("암호가 걸려 있음"),
        UNSUPPORTED("지원하지 않는 형식"),
        FAIL("읽기 실패");

        public final String label;

        Status(String label) {
            this.label = label;
        }

        /** 지식 문서로 저장할 수 있는 상태인가. */
        public boolean usable() {
            return this == OK || this == WARN;
        }
    }

    /** 줄 종류 — 제목·목록·표 행·일반 문단. */
    public enum Kind { HEADING, LIST, ROW, TEXT }

    /** 한 줄. y·edge·margin = PDF 쪽 안 세로 위치, 위(+1..)·아래(-1..)에서 몇 번째 줄인지, 본문과 뚝 떨어진 위·아래 띠인지 (머리말·꼬리말 판단용). loc = 원본 위치 ("p.3", "시트 '일정'", "슬라이드 2", "'3. 기능 요구사항'"). wrapped = PDF 에서 줄이 꽉 차 다음 줄로 이어짐. slack = 그 줄 끝에서 단 오른쪽 끝까지 남은 폭(글자 크기 단위, 모르면 -1). */
    public record Line(String text, String loc, Kind kind, int level, boolean wrapped, double y, int edge, boolean margin, double slack) {
        public Line(String text, String loc, Kind kind) {
            this(text, loc, kind, 0, false, 0, 0, false, -1);
        }

        public Line(String text, String loc, Kind kind, int level, boolean wrapped) {
            this(text, loc, kind, level, wrapped, 0, 0, false, -1);
        }

        Line withText(String t, boolean w, double s) {
            return new Line(t, loc, kind, level, w, y, edge, margin, s);
        }
    }

    public final String format;            // pdf · docx · xlsx · pptx · hwpx · csv · txt · md
    public String title;                   // 문서 속성·첫 제목에서 (없으면 파일 이름)
    public final List<Line> lines = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
    public final List<String> removed = new ArrayList<>();     // 머리말·꼬리말·쪽번호로 보고 뺀 줄 (중복 없이 예시)
    public int removedCount;
    public int pages;                      // PDF 쪽 수 · 시트 수 · 슬라이드 수
    public int imageOnlyPages;             // 글자 없이 이미지만 있는 쪽
    public int unmapped;                   // 글자로 바꾸지 못한 글리프 수
    public Status status = Status.OK;
    public String statusDetail;            // 사람이 할 일 (예: "PDF 로 다시 저장해 올려 주세요")

    public Extracted(String format) {
        this.format = format;
    }

    public void add(String text, String loc, Kind kind) {
        if (text != null && !text.isBlank()) {
            lines.add(new Line(text.strip(), loc, kind));
        }
    }

    public void heading(String text, String loc, int level) {
        if (text != null && !text.isBlank()) {
            lines.add(new Line(text.strip(), loc, Kind.HEADING, level, false));
        }
    }

    public void warn(String w) {
        if (!warnings.contains(w)) {
            warnings.add(w);
        }
    }

    /** 공백을 뺀 글자 수. */
    public int chars() {
        int n = 0;
        for (Line l : lines) {
            for (int i = 0; i < l.text().length(); i++) {
                if (!Character.isWhitespace(l.text().charAt(i))) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 깨진 글자 비율 (0~1) — U+FFFD·사용자 정의 영역 글자 / 전체 글자. */
    public double brokenRatio() {
        int total = chars() + 0;
        if (total == 0) {
            return 0;
        }
        int bad = 0;
        for (Line l : lines) {
            for (int i = 0; i < l.text().length(); i++) {
                char c = l.text().charAt(i);
                if (c == '�' || (c >= '' && c <= '')) {
                    bad++;
                }
            }
        }
        return bad * 1.0 / total;
    }

    public static Extracted refused(String format, Status status, String detail) {
        Extracted e = new Extracted(format);
        e.status = status;
        e.statusDetail = detail;
        return e;
    }
}
