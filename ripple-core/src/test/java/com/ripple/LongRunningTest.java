package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.deliverable.TestRunner;
import com.ripple.engine.RippleEngine;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.RulesEditor;
import com.ripple.spec.Spec;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

/** 오래 떠 있는 채팅 서버·명령줄이 낡은 내용이나 반쪽 답을 내지 않는다. */
public class LongRunningTest {

    private static ObjectNode body(Spec spec) {
        JsonNode v = RulesEditor.view(spec);
        ObjectNode b = Json.obj();
        b.set("rates", v.path("rates").deepCopy());
        ObjectNode e = (ObjectNode) v.path("effort").deepCopy();
        ObjectNode shares = e.putObject("shares");
        v.path("effort").path("roles").forEach(r -> shares.put(r.path("id").asText(), r.path("share").asDouble()));
        b.set("effort", e);
        return b;
    }

    @Test
    public void 채팅_서버는_다른_곳에서_바꾼_단가를_다음_호출_때_다시_읽는다() throws Exception {
        Path root = Files.createTempDirectory("reload").resolve("p");
        Spec base = TestSupport.spec();
        ProjectSetup.create(root, "다시 읽기", base.sourceRoot().toString(), null, base.root.resolve("ripple-spec"));
        RippleTools chat = new RippleTools(new RippleEngine(new Spec(root)), "chat");
        RippleTools api = new RippleTools(new RippleEngine(new Spec(root)), "api");
        chat.call("ripple_list_crs", Json.obj());
        String before = chat.specHash();

        // 대시보드(다른 프로세스)가 단가를 고친다
        Spec other = new Spec(root);
        ObjectNode b = body(other);
        ((ObjectNode) b.path("rates").path("unitPrices")).put("DEV", 777000);
        assertTrue(RulesEditor.save(other, b, root.resolve("work"), "r1").path("ok").asBoolean());

        chat.call("ripple_list_crs", Json.obj());
        assertNotEquals("채팅 서버가 새 설정을 읽었다", before, chat.specHash());
        assertEquals(new Spec(root).specHash, chat.specHash());
        // API 한 번 실행은 도중에 설정을 바꾸지 않는다
        api.call("ripple_list_crs", Json.obj());
        assertEquals(before, api.specHash());

        // 깨진 설정이 끼어들면 전 설정으로 계속한다
        Path rate = root.resolve("ripple-spec/rules/rate-card.yaml");
        String good = Files.readString(rate);
        Files.writeString(rate, "unitPrices: [이건\n  : 깨진 글\n");
        String kept = chat.specHash();
        assertFalse(chat.call("ripple_list_crs", Json.obj()).has("error"));
        assertEquals(kept, chat.specHash());
        Files.writeString(rate, good);
    }

    @Test
    public void 초안_요청서는_통과라고만_하지_않고_모르는_칸을_센다() {
        RippleEngine e = TestSupport.engine();
        JsonNode start = new RippleTools(e, "mcp").call("ripple_start_session", Json.obj().put("request", "회원 목록에 전화번호 보여 주세요"));
        JsonNode cr = start.path("cr");
        assertEquals(List.of(), e.crValidator().validate(cr));
        List<String> unsure = e.crValidator().unsure(cr);
        assertEquals(unsure.toString(), 4, unsure.size());
        assertTrue(unsure.toString(), unsure.containsAll(List.of("요청 부서", "요청자", "희망 완료일", "긴급도")));
        assertEquals(List.of(), e.crValidator().unsure(e.crValidator().load("CR-001")));
    }

    @Test
    public void 시험_출력은_UTF8_이_아니어도_깨뜨리지_않는다() {
        assertEquals("1 passed (3.2s) — 통과", TestRunner.decode("1 passed (3.2s) — 통과".getBytes(StandardCharsets.UTF_8)));
        // 윈도우 명령창이 내는 말(CP949) — UTF-8 로 읽으면 깨지는 바이트열
        byte[] cp949 = {(byte) 0xB3, (byte) 0xBB, (byte) 0xBA, (byte) 0xCE};   // "내부"
        String s = TestRunner.decode(cp949);
        assertFalse(s.isEmpty());
        if ("MS949".equalsIgnoreCase(System.getProperty("native.encoding")) || "x-windows-949".equalsIgnoreCase(System.getProperty("native.encoding"))) {
            assertEquals("내부", s);
        }
    }
}
