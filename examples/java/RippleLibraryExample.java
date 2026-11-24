import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.RippleEngine;
import com.ripple.spec.Spec;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

/**
 * 리플을 Java 라이브러리로 쓰는 예제 — ripple.jar 하나만 클래스패스에 넣으면 된다 (Jackson 등 포함).
 *
 * 컴파일·실행 (ripple 폴더에서):
 *   runtime\bin\javac.exe -cp ripple-core\target\ripple.jar -d examples\out examples\java\RippleLibraryExample.java
 *   runtime\bin\java.exe -Dsun.stdout.encoding=UTF-8 -cp "ripple-core\target\ripple.jar;examples\out" RippleLibraryExample .
 *   (Maven 프로젝트에 넣으려면: mvn install:install-file -Dfile=ripple-core\target\ripple.jar -DgroupId=com.ripple
 *    -DartifactId=ripple-core -Dversion=0.2.0 -Dpackaging=jar  →  pom.xml 에 com.ripple:ripple-core:0.2.0 의존성 추가)
 *
 * 도구 이름과 인자는 MCP·API 와 같다 (ripple-spec/tools.yaml, 17개). AI 판단 단계는 ripple_submit 으로 낸다.
 */
public class RippleLibraryExample {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args.length > 0 ? args[0] : ".");               // ripple-spec 이 있는 폴더
        Path work = Files.createTempDirectory("ripple-lib");                 // 분석 기록을 남길 폴더
        RippleEngine engine = new RippleEngine(new Spec(root), work, Clock.systemDefaultZone());
        RippleTools ripple = new RippleTools(engine, "lib");

        // 1) 변경요청 목록
        JsonNode crs = ripple.call("ripple_list_crs", Json.obj());
        System.out.println("변경요청 " + crs.size() + "건, 첫 번째: " + crs.get(0).path("title").asText());

        // 2) 문장 하나로 분석 시작 → 요청서 초안 + 다음 단계 지시문
        JsonNode s = ripple.call("ripple_start_session",
                Json.obj().put("request", "회원 목록 화면에 전화번호도 보여 주세요"));
        String sessionId = s.path("sessionId").asText();
        System.out.println("세션 " + sessionId + " → 다음 단계 " + s.path("phase").asText());

        // 3) 지식 문서 검색 (계약·회의록·과거 요청) — 근거로 인용할 원문과 위치가 함께 나온다
        JsonNode docs = ripple.call("ripple_search_docs", Json.obj().put("query", "전화번호 개인정보").put("k", 1));
        System.out.println("지식 검색: " + docs.path("results").path(0).path("evidence").asText("(없음)") + " — " + docs.path("results").path(0).path("quote").asText(""));

        // 4) AI 판단 단계 제출 예 — 형식이 틀리면 거부 사유가 돌아온다
        JsonNode r = ripple.call("ripple_submit", Json.obj().put("sessionId", sessionId).put("phase", "INTENT")
                .set("payload", Json.obj().put("changeTypes", "잘못된 형식")));
        System.out.println("제출 결과: accepted=" + r.path("accepted").asBoolean() + ", 사유 " + r.path("errors").size() + "개");
        System.out.println("기록 폴더: " + work);
    }
}
