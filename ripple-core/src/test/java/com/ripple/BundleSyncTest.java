package com.ripple;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.Test;

/**
 * 메시지 파일 동기화 — 실제 코드(공개 오픈소스 PetClinic)로 확인한다.
 * PetClinic 에는 모든 언어 파일의 키가 같은지 검사하는 시험(I18nPropertiesSyncTest)이 있고, 그 시험은 비어 있는 messages_en 을 건너뛴다.
 * 블라인드 검증 CR-108 에서 AI 가 메시지 파일 3개만 고친다고 하고 나머지 8개를 사유로 빼 통과한 구멍을 막는다.
 */
public class BundleSyncTest {
    private static final String MSG = "src/main/resources/messages/";
    private static final String CTRL = "src/main/java/org/springframework/samples/petclinic/owner/OwnerController.java";
    private static final List<String> LANGS = List.of("de", "es", "fa", "hi", "ja", "ko", "pt", "ru", "tr");

    private static RippleEngine petclinic() throws Exception {
        Path root = TestSupport.root().resolve("realdata/petclinic");
        Path work = Files.createTempDirectory("ripple-bundle");
        return new RippleEngine(new Spec(root), work, Clock.fixed(Instant.parse("2026-11-14T00:00:00Z"), ZoneId.of("Asia/Seoul")));
    }

    private static Session atTrace(RippleEngine e) {
        Session s = e.start("CR-108", "test");
        ObjectNode intent = Json.obj();
        intent.putArray("changeTypes").add("NEW_FEATURE").add("SCREEN_CHANGE");
        intent.putArray("keywords").add("owner").add("삭제").add("delete");
        intent.putArray("questions");
        assertTrue(e.submit(s.id, "INTENT", intent).accepted);
        return s;
    }

    private static void impact(ArrayNode a, String kind, String target, String ev) {
        a.addObject().put("kind", kind).put("target", target).put("change", "삭제 기능").put("evidence", ev);
    }

    /** 컨트롤러·상세 화면은 넣고, 메시지 파일은 주어진 것만 넣고 나머지 필수 후보는 사유를 적어 뺀다. */
    private static ObjectNode trace(Session s, List<String> bundlesIn) {
        ObjectNode p = Json.obj();
        ArrayNode im = p.putArray("impacts");
        impact(im, "SOURCE", CTRL, CTRL + ":142");
        impact(im, "SCREEN", "SCR-OWN-004", null);
        ((ObjectNode) im.get(1)).remove("evidence");
        for (String b : bundlesIn) {
            impact(im, "SOURCE", MSG + b, MSG + b + ":1");
        }
        ArrayNode ex = p.putArray("excluded");
        s.candidates.forEach(c -> {
            if (c.path("enforced").asBoolean()) {
                String k = c.path("key").asText();
                String t = k.substring(k.indexOf(':') + 1);
                if (!t.equals(CTRL) && bundlesIn.stream().noneMatch(b -> t.equals(MSG + b))) {
                    ex.addObject().put("target", t).put("reason", "기본 문구로 대체 표시되어 별도 번역은 후속 처리");
                }
            }
        });
        return p;
    }

    @Test
    public void 메시지_파일을_일부만_고친다고_하면_사유를_적어도_돌려보낸다() throws Exception {
        RippleEngine e = petclinic();
        Session s = atTrace(e);
        SubmitResult r = e.submit(s.id, "TRACE", trace(s, List.of("messages.properties", "messages_ko.properties")));
        assertFalse(r.accepted);
        String sync = r.errors.stream().filter(x -> x.contains("메시지 파일 동기화")).findFirst().orElse("");
        assertTrue(r.errors.toString(), sync.contains("I18nPropertiesSyncTest"));
        assertTrue("빠진 독일어 파일을 짚음", sync.contains("messages_de.properties"));
        assertFalse("시험이 건너뛰는 영어 파일은 요구하지 않음", sync.contains("8개가 빠졌습니다 [src/main/resources/messages/messages_en"));
        assertTrue(sync.contains("건너뛰는 파일") && sync.contains("messages_en.properties"));
    }

    @Test
    public void 시험이_검사하는_언어_파일을_모두_넣으면_통과한다() throws Exception {
        RippleEngine e = petclinic();
        Session s = atTrace(e);
        List<String> all = new java.util.ArrayList<>(List.of("messages.properties"));
        LANGS.forEach(l -> all.add("messages_" + l + ".properties"));
        SubmitResult r = e.submit(s.id, "TRACE", trace(s, all));
        assertTrue(r.errors.toString(), r.errors.stream().noneMatch(x -> x.contains("메시지 파일 동기화")));
    }

    @Test
    public void 문구를_바꾸지_않는_요청이면_메시지_파일을_빼도_된다() throws Exception {
        RippleEngine e = petclinic();
        Session s = atTrace(e);
        SubmitResult r = e.submit(s.id, "TRACE", trace(s, List.of()));   // 목록 건수만 바꾸는 요청처럼 메시지 파일을 하나도 고치지 않음
        assertTrue(r.errors.toString(), r.errors.stream().noneMatch(x -> x.contains("메시지 파일 동기화")));
    }
}
