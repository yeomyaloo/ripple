package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ripple.cli.Main;
import java.util.List;
import org.junit.Test;

/** 명령줄은 어떤 실패에도 자바 오류 덩어리 대신 무엇을 하면 되는지 한 줄로 말한다. */
public class CliMessageTest {
    @Test
    public void 실패마다_사람이_읽을_한_줄() {
        assertEquals("사용법: x", Main.explain(new IllegalArgumentException("사용법: x")));
        assertTrue(Main.explain(new IllegalArgumentException("없는 세션: CR-1")).contains("ripple sessions"));
        String few = Main.explain(new IndexOutOfBoundsException("Index 0 out of bounds for length 0"));
        assertTrue(few, few.contains("ripple help"));
        assertFalse(few, few.contains("Index 0"));
        assertTrue(Main.explain(new NumberFormatException("For input string: \"abc\"")).startsWith("숫자가 와야 할 자리"));
        assertTrue(Main.explain(new java.io.UncheckedIOException(new java.nio.file.NoSuchFileException("a.xlsx"))).startsWith("파일이나 폴더가 없습니다: a.xlsx"));
        String odd = Main.explain(new NullPointerException("x"));
        assertTrue(odd, odd.contains("RIPPLE_DEBUG=1"));
        for (Exception e : List.of(new IllegalStateException("a"), new ClassCastException("b"), new UnsupportedOperationException())) {
            assertFalse(Main.explain(e).isBlank());
        }
    }
}
