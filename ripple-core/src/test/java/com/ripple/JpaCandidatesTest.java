package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ripple.engine.RippleEngine;
import com.ripple.graph.CodeGraph;
import com.ripple.graph.GraphBuilder;
import com.ripple.graph.GraphQueries;
import com.ripple.graph.GraphQueries.Candidate;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.Spec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * SQL 매퍼가 없는 JPA 프로젝트에서도 고칠 곳이 후보로 나오는가 —
 * 화면 입력 칸 → 받는 컨트롤러 → 입력 항목 정의를 따라가고, 테이블은 엔티티에서 읽는다 (DDL 파일 없음).
 */
public class JpaCandidatesTest {
    private static RippleEngine engine;

    private static void put(Path src, String rel, String text) throws Exception {
        Path p = src.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @BeforeClass
    public static void setUp() throws Exception {
        Path src = Files.createTempDirectory("jpa-src");
        String j = "src/main/java/shop/";
        put(src, j + "member/SignUpRequestDTO.java", """
                package shop.member;
                public class SignUpRequestDTO {
                    @NotBlank
                    private String loginId;
                    @NotBlank @Size(min = 4, max = 20)
                    private String password;
                }
                """);
        put(src, j + "member/MemberUpdateDTO.java", """
                package shop.member;
                public class MemberUpdateDTO {
                    private String password;
                }
                """);
        put(src, j + "member/Member.java", """
                package shop.member;
                @Entity
                @Table(name = "members")
                public class Member {
                    @Id
                    private Long memberId;
                    @Column(name = "login_id")
                    private String loginId;
                    private String password;
                    @OneToMany(mappedBy = "member")
                    private List<Order> orders;
                }
                """);
        put(src, j + "member/Order.java", """
                package shop.member;
                @Entity
                public class Order {
                    @Id
                    private Long orderId;
                    @JoinColumn(name = "member_id")
                    private Member member;
                }
                """);
        put(src, j + "member/JpaMemberRepository.java", """
                package shop.member;
                public interface JpaMemberRepository extends JpaRepository<Member, Long> {
                    Member findByLoginId(String loginId);
                }
                """);
        put(src, j + "member/MemberService.java", """
                package shop.member;
                public interface MemberService {
                    void signUp(SignUpRequestDTO dto);
                }
                """);
        put(src, j + "member/MemberServiceImpl.java", """
                package shop.member;
                @Service
                public class MemberServiceImpl implements MemberService {
                    private final JpaMemberRepository jpaMemberRepository;
                    public void signUp(SignUpRequestDTO dto) {
                        jpaMemberRepository.findByLoginId("x");
                    }
                }
                """);
        put(src, j + "web/AuthController.java", """
                package shop.web;
                @Controller
                @RequestMapping("/auth")
                public class AuthController {
                    private final MemberService memberService;
                    @GetMapping("/signup")
                    public String form() {
                        return "auth/signup";
                    }
                    @PostMapping("/register")
                    public String register(SignUpRequestDTO dto) {
                        memberService.signUp(dto);
                        return "redirect:/";
                    }
                }
                """);
        put(src, j + "web/RestMemberController.java", """
                package shop.web;
                @RestController
                @RequestMapping("/api/members")
                public class RestMemberController {
                    private final MemberService memberService;
                    @PostMapping("/signUp")
                    public void signUp(@Valid @RequestBody SignUpRequestDTO dto) {
                        memberService.signUp(dto);
                    }
                    @PostMapping("/update/{id}")
                    public void update(@RequestBody MemberUpdateDTO dto) {
                    }
                }
                """);
        put(src, "src/main/resources/templates/auth/signup.html", """
                <html><body>
                <form th:action="@{/auth/register}" method="post">
                  <input type="text" name="loginId" required>
                  <input type="password" name="password" required minlength="4">
                  <button>가입</button>
                </form>
                <form action="/search" method="get">
                  <input type="text" name="password">
                </form>
                </body></html>
                """);
        Path root = Files.createTempDirectory("jpa-root").resolve("p");
        ProjectSetup.create(root, "JPA 프로젝트", src.toString(), null, TestSupport.engine().spec.root.resolve("ripple-spec"));
        engine = new RippleEngine(new Spec(root));
    }

    private static List<Candidate> ask(String... keywords) {
        return engine.queries().candidates(new GraphQueries.IntentInput(List.of("SCREEN_CHANGE"), List.of(keywords), null, null));
    }

    private static Candidate find(List<Candidate> list, String suffix) {
        return list.stream().filter(c -> c.key.endsWith(suffix)).findFirst().orElse(null);
    }

    @Test
    public void 입력_항목이_지나는_길이_필수_후보로_나온다() {
        List<Candidate> list = ask("signUp", "password");

        Candidate dto = find(list, "member/SignUpRequestDTO.java");
        assertNotNull(dto);
        assertTrue(dto.enforced);
        // 지금 걸린 검증을 그대로 보여 주고, 근거는 그 필드 선언이 시작하는 줄(검증 애너테이션 줄)이다
        assertTrue(dto.reasons.get(0), dto.reasons.get(0).startsWith("입력 항목 SignUpRequestDTO.password — 지금 검증 @NotBlank @Size(min = 4, max = 20)"));
        assertTrue(dto.evidence, dto.evidence.endsWith("SignUpRequestDTO.java:5"));

        // 같은 입력을 받는 곳이 둘 — 하나는 검증 없이 받는다는 것까지 알린다
        Candidate auth = find(list, "web/AuthController.java");
        assertTrue(auth.enforced);
        assertTrue(auth.reasons.get(0), auth.reasons.get(0).contains("AuthController#register (POST /auth/register)"));
        assertTrue(auth.reasons.get(0), auth.reasons.get(0).contains("검증 없이 받음(@Valid 없음)"));
        assertTrue(auth.evidence, auth.evidence.endsWith("AuthController.java:10"));
        Candidate rest = find(list, "web/RestMemberController.java");
        assertTrue(rest.enforced);
        assertTrue(String.join("|", rest.reasons), rest.reasons.stream().anyMatch(r -> r.contains("RestMemberController#signUp (POST /api/members/signUp)") && r.contains("@Valid 로 검증해 받음")));

        // 그 요청으로 보내는 화면의 같은 이름 입력 칸 — 지금 걸린 제한과 함께. 다른 폼(/search)의 같은 이름 칸은 아니다
        Candidate tpl = find(list, "templates/auth/signup.html");
        assertTrue(tpl.enforced);
        assertEquals(1, tpl.reasons.stream().filter(r -> r.startsWith("입력 칸")).count());
        assertTrue(tpl.reasons.get(0), tpl.reasons.get(0).contains("name=password (지금 제한 required minlength=4) → POST /auth/register"));
        assertTrue(tpl.evidence, tpl.evidence.endsWith("signup.html:4"));

        // 필수 후보가 맨 앞에 온다
        int firstOptional = 0;
        while (firstOptional < list.size() && list.get(firstOptional).enforced) {
            firstOptional++;
        }
        assertEquals(4, firstOptional);
        assertTrue(list.stream().skip(firstOptional).noneMatch(c -> c.enforced));
    }

    @Test
    public void 어느_입력인지_가리는_낱말이_없으면_후보로만_올린다() {
        List<Candidate> list = ask("password");
        Candidate dto = find(list, "member/SignUpRequestDTO.java");
        assertNotNull(dto);
        assertFalse(dto.enforced);
        assertTrue(dto.reasons.get(0).startsWith("입력 항목"));
        // 검증이 없는 입력 항목은 없다고 적는다
        Candidate upd = find(list, "member/MemberUpdateDTO.java");
        assertTrue(upd.reasons.get(0), upd.reasons.get(0).contains("지금 검증 없음"));
        assertTrue(list.stream().noneMatch(c -> c.enforced));
    }

    @Test
    public void 테이블은_DDL이_없으면_엔티티에서_읽는다() {
        CodeGraph g = engine.graph();
        CodeGraph.Table members = g.tables.get("MEMBERS");
        assertNotNull(members);
        assertTrue(members.columns.keySet().toString(), members.columns.keySet().containsAll(List.of("MEMBER_ID", "LOGIN_ID", "PASSWORD")));
        // @OneToMany 는 이 테이블의 컬럼이 아니다
        assertFalse(members.columns.containsKey("ORDERS"));
        assertTrue(g.tableFile(members).endsWith("member/Member.java"));
        // @Table 이 없으면 클래스 이름, @JoinColumn 의 name 이 컬럼
        assertTrue(g.tables.get("ORDER").columns.containsKey("MEMBER_ID"));

        Candidate t = ask("password").stream().filter(c -> c.key.equals("tables:MEMBERS")).findFirst().orElse(null);
        assertNotNull(t);
        assertTrue(t.evidence, t.evidence.contains("member/Member.java:"));
    }

    @Test
    public void 인터페이스로_부른_호출도_컨트롤러까지_거슬러_간다() {
        // 리포지토리 → 구현체(MemberServiceImpl) → 인터페이스(MemberService)로 부른 컨트롤러
        var reached = engine.queries().reachingControllerMethods(java.util.Set.of("JpaMemberRepository#findByLoginId"));
        assertTrue(reached.toString(), reached.contains("AuthController#register"));
        assertTrue(reached.toString(), reached.contains("RestMemberController#signUp"));
    }

    @Test
    public void 화면_단면은_폼이_보내는_요청을_받는_곳과_그_뒤의_서비스_테이블까지_잇는다() throws Exception {
        // 화면 설계서를 올린 같은 소스의 새 프로젝트
        Path root = Files.createTempDirectory("jpa-root2").resolve("p");
        ProjectSetup.create(root, "JPA 화면", engine.spec.sourceRoot().toString(), null, TestSupport.engine().spec.root.resolve("ripple-spec"));
        com.ripple.util.XlsxWriter w = new com.ripple.util.XlsxWriter();
        w.sheet("화면").row("화면ID", "화면명", "URL", "템플릿").row("SCR-001", "회원가입", "/auth/signup", "auth/signup.html");
        com.ripple.index.BaselineArtifacts.add(new Spec(root), "screens", "s.xlsx", w.toBytes(), "s");
        java.util.Map<String, Object> slice = new RippleEngine(new Spec(root)).queries().screenSlice("SCR-001");
        String text = slice.toString();
        // 화면을 여는 메서드(GET /auth/signup)와 폼을 받는 메서드(POST /auth/register) 둘 다
        assertTrue(text, text.contains("AuthController.form"));
        assertTrue(text, text.contains("AuthController.register — 폼이 보내는 POST /auth/register 를 받음"));
        // 인터페이스로 부른 서비스의 구현체, 그 뒤의 리포지토리가 다루는 엔티티의 테이블
        assertTrue(text, text.contains("MemberServiceImpl.signUp"));
        assertTrue(slice.get("tables").toString(), slice.get("tables").toString().contains("MEMBERS"));
        assertTrue(slice.get("inputs").toString(), slice.get("inputs").toString().contains("name=password (required minlength=4) → POST /auth/register"));
    }

    @Test
    public void 경로는_견줄_수_있게_다듬는다() {
        assertEquals("/auth/register", GraphBuilder.normalizePath("@{/auth/register}"));
        assertEquals("/api/members/update/*", GraphBuilder.normalizePath("/api/members/update/{id}"));
        assertEquals("/board/*/edit", GraphBuilder.normalizePath("@{/board/{id}/edit(id=${board.id})}"));
        assertEquals("/search", GraphBuilder.normalizePath("/search?q=1"));
    }
}
