package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * 실시간 반영 — 채팅(MCP)과 대시보드는 서로 다른 프로그램이고 같은 작업 폴더를 쓴다.
 * ① 한쪽이 분석을 진행하면 다른 쪽이 새로 읽는다 ② 자동 갱신(목록 읽기)이 도는 중에도 분석이 깨지지 않는다.
 */
public class LiveRefreshTest {
    private static RippleEngine engineOn(Path work) {
        return new RippleEngine(TestSupport.spec(), work, Clock.fixed(Instant.parse("2026-10-25T00:00:00Z"), ZoneId.of("Asia/Seoul")));
    }

    @Test
    public void dashboardSeesProgressMadeByAnotherProcess() throws Exception {
        Path work = Files.createTempDirectory("ripple-live");
        RippleEngine chat = engineOn(work);        // 채팅(MCP) 쪽
        RippleEngine dashboard = engineOn(work);   // 대시보드 쪽
        Session s = chat.start("CR-001", "chat");
        assertEquals("대시보드가 새 분석을 바로 봄", "INTENT", dashboard.get(s.id).phase);

        JsonNode gold = Json.read(TestSupport.root().resolve("cr/gold/CR-001.json"));
        Thread.sleep(20);   // 파일 시각이 바뀌도록
        assertTrue(chat.submit(s.id, "INTENT", gold.get("intent")).accepted);
        assertEquals("다른 프로그램이 진행한 단계가 반영됨", "TRACE", dashboard.get(s.id).phase);
    }

    @Test
    public void autoRefreshDuringReplayDoesNotBreakIt() throws Exception {
        Path work = Files.createTempDirectory("ripple-live");
        RippleEngine e = engineOn(work);
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread poller = new Thread(() -> {   // 화면 자동 갱신처럼 세션 파일을 계속 읽음
            while (!stop.get()) {
                try (Stream<Path> st = Files.list(work.resolve("sessions"))) {
                    for (Path p : st.toList()) {
                        try {
                            e.get(p.getFileName().toString().replace(".json", ""));
                        } catch (RuntimeException ignore) {
                            // 쓰는 중인 파일은 건너뛴다 (대시보드와 같음)
                        }
                    }
                } catch (Exception ignore) {
                    // 폴더가 아직 없음
                }
            }
        });
        poller.start();
        try {
            for (String cr : List.of("CR-001", "CR-005", "CR-010", "CR-016", "CR-019")) {
                Session s = Replayer.replay(e, cr, "dashboard");
                assertTrue(cr + " 재생이 끝까지 감 (현재 " + s.phase + ")", s.isComplete());
            }
        } catch (Throwable t) {
            err.set(t);
        } finally {
            stop.set(true);
            poller.join();
        }
        if (err.get() != null) {
            throw new AssertionError("자동 갱신 중 재생 실패: " + err.get(), err.get());
        }
    }
}
