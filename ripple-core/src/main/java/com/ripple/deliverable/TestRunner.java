package com.ripple.deliverable;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 화면에서 시험 돌리기 — 시험 도구 폴더에서 정해진 명령만 돌린다.
 *
 * <p>리플은 시험을 대신 하지 않는다. 사람(또는 AI)이 적은 {@code cases.spec.ts} 를 Playwright 로 돌려 줄 뿐이고,
 * 성공·실패는 그 스크립트의 expect 가 정한다. 돌릴 수 있는 명령은 두 가지로 고정이다:
 * 준비({@code npm i}, {@code npx playwright install chromium})와 실행({@code npx playwright test}).
 * 화면에서 받은 값은 명령줄이 아니라 환경 변수(BASE_URL, RIPPLE_TESTER)로만 넘긴다.
 */
public final class TestRunner {
    public static final String PREPARE = "prepare";
    public static final String RUN = "run";
    static final int LOG_LINES = 300;
    static final long TIMEOUT_MINUTES = 20;
    private static final Pattern ACTIVE_TEST = Pattern.compile("(?m)^\\s*test(\\.only)?\\s*\\(");
    private static final Pattern URL = Pattern.compile("^https?://[A-Za-z0-9._\\-\\[\\]:]+(/[^\\s\"'<>`|&;]*)?$");
    private static final Map<String, Job> JOBS = new ConcurrentHashMap<>();

    private TestRunner() {
    }

    /** 돌리는 중이거나 마지막으로 돌린 것 하나 (시험 도구 폴더마다) */
    static final class Job {
        final String step;
        final String startedAt = now();
        final Deque<String> log = new ArrayDeque<>();
        volatile String state = "RUNNING";
        volatile String finishedAt = "";
        volatile int exit = -1;
        volatile Process process;

        Job(String step) {
            this.step = step;
        }

        synchronized void line(String s) {
            log.addLast(s);
            while (log.size() > LOG_LINES) {
                log.removeFirst();
            }
        }

        synchronized List<String> lines() {
            return new ArrayList<>(log);
        }
    }

    /** 스크립트에 주석이 아닌 test( 가 몇 개인가 — 뼈대만 있으면 0 */
    public static int activeTests(String spec) {
        int n = 0;
        java.util.regex.Matcher m = ACTIVE_TEST.matcher(spec == null ? "" : spec);
        while (m.find()) {
            n++;
        }
        return n;
    }

    /** 지금 상태 — 도구가 있는지, 스크립트에 테스트케이스가 있는지, 준비됐는지, 돌리는 중인지 */
    public static ObjectNode status(Path kit) {
        ObjectNode o = Json.obj();
        Path spec = kit.resolve(TestKit.SPEC);
        boolean ready = Files.exists(spec);
        o.put("kitReady", ready);
        o.put("tests", ready ? activeTests(read(spec)) : 0);
        o.put("prepared", Files.isDirectory(kit.resolve("node_modules").resolve("@playwright").resolve("test")));
        Job j = JOBS.get(key(kit));
        o.put("state", j == null ? "IDLE" : j.state);
        if (j != null) {
            o.put("step", j.step);
            o.put("startedAt", j.startedAt);
            o.put("finishedAt", j.finishedAt);
            o.put("exit", j.exit);
            ArrayNode log = o.putArray("log");
            j.lines().forEach(log::add);
        }
        return o;
    }

    /** 한 줄을 글자로 — Node 도구는 UTF-8 로 쓰지만 윈도우 명령창이 직접 내는 말(없는 명령 등)은 그 PC 의 글자표(CP949)다 */
    public static String decode(byte[] line) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(line)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return new String(line, nativeCharset());
        }
    }

    private static java.nio.charset.Charset nativeCharset() {
        for (String prop : List.of("native.encoding", "sun.jnu.encoding")) {
            String name = System.getProperty(prop);
            try {
                if (name != null && !name.equalsIgnoreCase("UTF-8")) {
                    return java.nio.charset.Charset.forName(name);
                }
            } catch (RuntimeException e) {
                // 모르는 이름 — 다음 것을 본다
            }
        }
        return java.nio.charset.Charset.defaultCharset();
    }

    /** 윈도우에서 그 이름의 명령을 찾을 수 있는가 (where) */
    static boolean onPath(String tool) {
        try {
            Process w = new ProcessBuilder("where", tool).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return w.waitFor(10, TimeUnit.SECONDS) && w.exitValue() == 0;
        } catch (IOException e) {
            return true;   // 확인할 수 없으면 그대로 돌려 본다
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    /** 돌리기 전에 걸러야 할 것. 문제없으면 null */
    public static String check(Path kit, String step, String baseUrl) {
        if (!PREPARE.equals(step) && !RUN.equals(step)) {
            return "할 수 있는 일은 준비(prepare)와 실행(run)뿐입니다";
        }
        if (!Files.exists(kit.resolve(TestKit.SPEC))) {
            return "시험 도구가 없습니다 — 먼저 '시험 도구 만들기'를 누르세요";
        }
        if (RUN.equals(step)) {
            if (baseUrl == null || !URL.matcher(baseUrl.strip()).matches()) {
                return "앱 주소는 http:// 또는 https:// 로 시작하는 주소여야 합니다 (예: http://localhost:8080)";
            }
            if (activeTests(read(kit.resolve(TestKit.SPEC))) == 0) {
                return "스크립트에 테스트케이스가 없습니다 — 무엇을 누르고 무엇을 확인할지 적어야 돌릴 수 있습니다 (리플은 시험을 지어내지 않습니다)";
            }
            if (!Files.isDirectory(kit.resolve("node_modules").resolve("@playwright").resolve("test"))) {
                return "Playwright 가 아직 깔려 있지 않습니다 — 먼저 '준비'를 누르세요";
            }
        }
        return null;
    }

    /** 정해진 명령 — 준비는 내려받기 두 개, 실행은 시험 하나 */
    public static List<List<String>> commands(String step) {
        boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        List<List<String>> raw = PREPARE.equals(step)
                ? List.of(List.of("npm", "install", "--no-audit", "--no-fund"), List.of("npx", "playwright", "install", "chromium"))
                : List.of(List.of("npx", "playwright", "test"));
        List<List<String>> out = new ArrayList<>();
        for (List<String> c : raw) {
            List<String> x = new ArrayList<>();
            if (win) {
                x.add("cmd");
                x.add("/c");
            }
            x.addAll(c);
            out.add(x);
        }
        return out;
    }

    /** 돌리기 시작한다 (끝나기를 기다리지 않는다). 이미 돌리는 중이면 거부. */
    public static ObjectNode start(Path kit, String step, String baseUrl, String tester) {
        String why = check(kit, step, baseUrl);
        if (why != null) {
            throw new IllegalArgumentException(why);
        }
        return start(kit, step, baseUrl, tester, commands(step));
    }

    /** 명령을 받아 돌린다 — 시험(단위 테스트)에서 다른 명령으로 바꿔 넣을 수 있게 나눠 두었다 */
    static ObjectNode start(Path kit, String step, String baseUrl, String tester, List<List<String>> commands) {
        String key = key(kit);
        Job job = new Job(step);
        // 확인과 등록을 한 번에 — 단추를 두 번 누르거나 화면 두 개에서 동시에 눌러도 하나만 돈다
        synchronized (JOBS) {
            Job prev = JOBS.get(key);
            if (prev != null && "RUNNING".equals(prev.state)) {
                throw new IllegalStateException("이미 돌리는 중입니다 (" + ("prepare".equals(prev.step) ? "준비" : "시험 실행") + ", " + prev.startedAt + " 시작)");
            }
            JOBS.put(key, job);
        }
        Thread t = new Thread(() -> runAll(kit, job, baseUrl, tester, commands), "ripple-test-" + step);
        t.setDaemon(true);
        t.start();
        return status(kit);
    }

    private static void runAll(Path kit, Job job, String baseUrl, String tester, List<List<String>> commands) {
        int exit = 0;
        try {
            for (List<String> cmd : commands) {
                job.line("$ " + String.join(" ", cmd.subList(cmd.get(0).equals("cmd") ? 2 : 0, cmd.size())));
                // 윈도우에서는 cmd 가 대신 돌리므로 npm 이 없어도 '시작 실패'가 나지 않는다 — 먼저 있는지 본다
                if (cmd.get(0).equals("cmd") && cmd.size() > 2 && !onPath(cmd.get(2))) {
                    job.line("'" + cmd.get(2) + "' 을 찾지 못했습니다 — Node.js 를 깔고(nodejs.org, LTS) 리플을 다시 시작하세요. 이미 깔았다면 PATH 에 있는지 확인하세요");
                    exit = 127;
                    break;
                }
                ProcessBuilder pb = new ProcessBuilder(cmd).directory(kit.toFile()).redirectErrorStream(true);
                if (baseUrl != null && !baseUrl.isBlank()) {
                    pb.environment().put("BASE_URL", baseUrl.strip());
                }
                if (tester != null && !tester.isBlank()) {
                    pb.environment().put("RIPPLE_TESTER", tester.strip());
                }
                pb.environment().put("CI", "1");
                pb.environment().put("FORCE_COLOR", "0");
                Process p = pb.start();
                job.process = p;
                Thread reader = new Thread(() -> {
                    try (java.io.InputStream in = p.getInputStream()) {
                        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                        int b;
                        while ((b = in.read()) != -1) {
                            if (b == '\n') {
                                job.line(decode(buf.toByteArray()).replaceAll("\\u001B\\[[;\\d]*[A-Za-z]", "").replace("\r", ""));
                                buf.reset();
                            } else {
                                buf.write(b);
                            }
                        }
                        if (buf.size() > 0) {
                            job.line(decode(buf.toByteArray()).replaceAll("\\u001B\\[[;\\d]*[A-Za-z]", "").replace("\r", ""));
                        }
                    } catch (IOException e) {
                        // 프로세스가 끝나면 닫힌다
                    }
                });
                reader.setDaemon(true);
                reader.start();
                if (!p.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                    p.descendants().forEach(ProcessHandle::destroyForcibly);
                    p.destroyForcibly();
                    job.line("시간 초과(" + TIMEOUT_MINUTES + "분) — 멈췄습니다");
                    exit = 124;
                    break;
                }
                reader.join(3000);
                exit = p.exitValue();
                if (exit != 0) {
                    break;
                }
            }
        } catch (IOException e) {
            job.line("명령을 돌리지 못했습니다: " + e.getMessage() + " — Node.js(npm·npx)가 깔려 있고 PATH 에 있는지 확인하세요");
            exit = 127;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            exit = 130;
        }
        job.exit = exit;
        job.finishedAt = now();
        // 시험 실행의 종료 값 1 은 '실패한 테스트케이스가 있음'이지 돌리기 실패가 아니다 — 기록은 남는다
        job.state = exit == 0 ? "DONE" : "FAILED";
    }

    /** 끝날 때까지 기다린다 (시험용) */
    static ObjectNode await(Path kit, long millis) throws InterruptedException {
        long until = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < until) {
            Job j = JOBS.get(key(kit));
            if (j == null || !"RUNNING".equals(j.state)) {
                break;
            }
            Thread.sleep(50);
        }
        return status(kit);
    }

    private static String key(Path kit) {
        return kit.toAbsolutePath().normalize().toString();
    }

    private static String read(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static String now() {
        return LocalDateTime.now().withNano(0).toString().replace('T', ' ');
    }
}
