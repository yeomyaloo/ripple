package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.ripple.engine.RippleEngine;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.Spec;
import com.ripple.util.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** 새 프로젝트 만들기 — 설정을 놓고 소스 위치를 찾아 적는다. 기준 산출물은 만들어 내지 않는다. */
public class ProjectSetupTest {
    private static Path source() throws Exception {
        Path src = Files.createTempDirectory("new-src");
        Files.createDirectories(src.resolve("src/main/java/com/example"));
        Files.writeString(src.resolve("src/main/java/com/example/MemberService.java"),
                "package com.example;\npublic class MemberService {\n    public int minPasswordLength() { return 8; }\n}\n");
        Files.createDirectories(src.resolve("src/main/resources/db"));
        Files.writeString(src.resolve("src/main/resources/db/schema.sql"), "CREATE TABLE TB_MEMBER (MEMBER_ID BIGINT PRIMARY KEY, GRADE_CD VARCHAR(10));\n");
        return src;
    }

    @Test
    public void 만든_프로젝트는_기준_산출물_없이도_열리고_지문이_맞는다() throws Exception {
        Path root = Files.createTempDirectory("new-root").resolve("프로젝트");
        Path src = source();
        ProjectSetup.Result r = ProjectSetup.create(root, "새 프로젝트", src.toString(), null, TestSupport.engine().spec.root.resolve("ripple-spec"));

        Spec spec = new Spec(r.root());
        assertTrue(String.join("|", spec.verifyManifest()), spec.verifyManifest().isEmpty());
        assertEquals("새 프로젝트", Yaml.str(spec.project, "name"));
        assertEquals("CHANGE_ORDER", Yaml.str(Yaml.map(spec.project, "contract"), "type"));
        assertEquals(src.toRealPath(), spec.sourceRoot().toRealPath());
        // 소스에서 찾은 것과 못 찾은 것을 가른다
        assertTrue(String.join("|", r.found()).contains("자바 소스 — src/main/java"));
        assertTrue(String.join("|", r.found()).contains("테이블 정의(DDL) — src/main/resources/db/schema.sql"));
        assertTrue(String.join("|", r.missing()).contains("SQL 매퍼 폴더를 찾지 못했습니다"));
        // 기준 산출물은 만들어 내지 않는다 — 자리만 적고 없다고 알린다
        assertTrue(String.join("|", r.missing()).contains("기준 산출물 6종이 없습니다"));
        try (var s = Files.list(r.root().resolve("artifacts"))) {
            assertEquals(0, s.count());
        }
        // 그대로 열린다 (기준 산출물은 빈 것으로)
        RippleEngine e = new RippleEngine(spec);
        assertTrue(e.index().requirements.isEmpty());
        // 원래 프로젝트의 project.yaml 을 베끼지 않는다
        assertFalse(Files.readString(r.root().resolve("ripple-spec/project.yaml")).contains("sample-artifacts"));
    }

    @Test
    public void 이미_있는_프로젝트와_없는_소스_폴더는_거절하고_아무것도_만들지_않는다() throws Exception {
        Path from = TestSupport.engine().spec.root.resolve("ripple-spec");
        Path root = Files.createTempDirectory("new-root2").resolve("p");
        try {
            ProjectSetup.create(root, "x", root.resolve("없는-소스").toString(), null, from);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("소스 폴더가 없습니다"));
        }
        assertFalse(Files.exists(root));
        ProjectSetup.create(root, "x", source().toString(), "fixed", from);
        try {
            ProjectSetup.create(root, "y", source().toString(), null, from);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("이미 리플 프로젝트입니다"));
        }
        assertEquals("x", Yaml.str(new Spec(root).project, "name"));
        try {
            ProjectSetup.create(root.resolveSibling("q"), "z", source().toString(), "월정액", from);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("계약 방식"));
        }
    }

    @Test
    public void 프로그램에_실린_기본_설정으로도_만든다() throws Exception {
        // 테스트에서는 빌드한 classes 폴더의 default-spec 을 읽는다 (jar 에서는 jar 안의 것)
        Path root = Files.createTempDirectory("new-root3").resolve("p");
        ProjectSetup.Result r = ProjectSetup.create(root, "기본 설정", source().toString(), null, null);
        assertTrue(new Spec(r.root()).verifyManifest().isEmpty());
        assertTrue(Files.isRegularFile(r.root().resolve("ripple-spec/prompts/intent.md")));
    }
}