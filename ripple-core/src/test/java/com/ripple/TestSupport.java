package com.ripple;

import com.ripple.engine.RippleEngine;
import com.ripple.spec.Spec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** 테스트 공용: 저장소 루트 찾기, 임시 작업 폴더·고정 시계 엔진. */
public final class TestSupport {
    private static Spec spec;

    private TestSupport() {
    }

    public static Path root() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null) {
            if (Files.isDirectory(p.resolve("ripple-spec"))) {
                return p;
            }
            p = p.getParent();
        }
        throw new IllegalStateException("ripple-spec 을 찾을 수 없습니다");
    }

    public static synchronized Spec spec() {
        if (spec == null) {
            spec = new Spec(root());
        }
        return spec;
    }

    public static RippleEngine engine() {
        try {
            Path work = Files.createTempDirectory("ripple-test");
            Clock fixed = Clock.fixed(Instant.parse("2026-10-25T00:00:00Z"), ZoneId.of("Asia/Seoul"));
            return new RippleEngine(spec(), work, fixed);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
