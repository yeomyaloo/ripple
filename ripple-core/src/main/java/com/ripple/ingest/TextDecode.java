package com.ripple.ingest;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** 글자 파일(txt·csv·md) 인코딩 판별 — BOM → UTF-8(엄격) → MS949(한글 윈도우). */
final class TextDecode {
    static final Charset MS949 = Charset.forName("x-windows-949");

    private TextDecode() {
    }

    record Result(String text, String charset) {
    }

    static Result decode(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
            return new Result(new String(b, 3, b.length - 3, StandardCharsets.UTF_8), "UTF-8(BOM)");
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            return new Result(new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE), "UTF-16LE");
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
            return new Result(new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE), "UTF-16BE");
        }
        try {
            String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
            return new Result(s, "UTF-8");
        } catch (CharacterCodingException e) {
            return new Result(new String(b, MS949), "MS949");
        }
    }
}
