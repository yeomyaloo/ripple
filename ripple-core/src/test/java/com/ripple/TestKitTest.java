package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ripple.cli.Replayer;
import com.ripple.deliverable.TestKit;
import com.ripple.deliverable.TestScript;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/** 화면 시험 도구 묶음 — 시험 항목을 빠짐없이 알려 주고, 적어 둔 시험은 덮어쓰지 않는다. */
public class TestKitTest {
    @Test
    public void 시험_항목을_빠짐없이_적고_도구와_뼈대를_쓴다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Map<String, String> items = TestKit.items(s, e.index());
        // 결과서 채우기가 받는 번호와 같아야 한다 — 뼈대에 적힌 번호로 쓴 시험이 거부되면 안 된다
        assertEquals(TestScript.ids(s), items.keySet());
        assertTrue(items.values().stream().noneMatch(String::isBlank));

        Path dir = Files.createTempDirectory("kit");
        List<String> report = TestKit.write(dir, s, e.index(), "http://localhost:9999");
        assertTrue(report.toString(), report.contains("새로 씀: cases.spec.ts"));
        String spec = Files.readString(dir.resolve(TestKit.SPEC), StandardCharsets.UTF_8);
        items.keySet().forEach(id -> assertTrue(id, spec.contains("//   " + id + "  ")));
        assertTrue(spec.contains(s.id) && spec.contains("BASE_URL=http://localhost:9999"));
        assertTrue(spec.contains("from './ripple-step'"));
        // 뼈대에는 돌아가는 시험이 없다 — 그대로 돌리면 기록이 남지 않아 결과서를 만들 수 없다
        assertFalse(spec.lines().anyMatch(l -> l.startsWith("test(")));
        String helper = Files.readString(dir.resolve(TestKit.HELPER), StandardCharsets.UTF_8);
        for (String name : List.of("export function setup", "export function newCase", "export async function step", "export function save", "recordHar")) {
            assertTrue(name, helper.contains(name));
        }
        assertTrue(Files.exists(dir.resolve("playwright.config.ts")) && Files.exists(dir.resolve("package.json")));
    }

    @Test
    public void 이미_적어_둔_시험은_덮어쓰지_않고_도구만_새로_쓴다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Path dir = Files.createTempDirectory("kit");
        TestKit.write(dir, s, e.index(), null);
        Files.writeString(dir.resolve(TestKit.SPEC), "// 내가 적은 시험\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(TestKit.HELPER), "// 옛 도구\n", StandardCharsets.UTF_8);
        List<String> report = TestKit.write(dir, s, e.index(), null);
        assertTrue(report.toString(), report.contains("그대로 둠(이미 있음): cases.spec.ts"));
        assertEquals("// 내가 적은 시험\n", Files.readString(dir.resolve(TestKit.SPEC), StandardCharsets.UTF_8));
        assertTrue(Files.readString(dir.resolve(TestKit.HELPER), StandardCharsets.UTF_8).contains("export async function step"));
    }
}
