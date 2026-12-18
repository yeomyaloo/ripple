package com.ripple.web;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * PDF 출력 — PC 에 이미 있는 Edge·Chrome(Chromium)을 화면 없이(headless) 띄워 보고서 화면(KPI 차트 포함)을 그대로 PDF 로 인쇄한다.
 * 외부 라이브러리 없음. 브라우저를 못 찾으면 null 을 돌려주고 화면은 인쇄창(PDF 로 저장)으로 대체한다.
 * 사용자의 브라우저 프로필과 섞이지 않게 임시 프로필 폴더를 쓴다.
 */
public final class PdfRenderer {
    private PdfRenderer() {
    }

    /** 브라우저 실행 파일 — 환경변수 RIPPLE_BROWSER 우선, 그다음 OS 별 기본 위치. */
    public static Path findBrowser() {
        List<Path> c = new ArrayList<>();
        String env = System.getenv("RIPPLE_BROWSER");
        if (env != null && !env.isBlank()) {
            c.add(Path.of(env));
        }
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            for (String base : new String[] {System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA")}) {
                if (base != null) {
                    c.add(Path.of(base, "Microsoft", "Edge", "Application", "msedge.exe"));
                    c.add(Path.of(base, "Google", "Chrome", "Application", "chrome.exe"));
                }
            }
        } else if (os.contains("mac")) {
            c.add(Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"));
            c.add(Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"));
            c.add(Path.of("/Applications/Chromium.app/Contents/MacOS/Chromium"));
        } else {
            for (String n : new String[] {"google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge"}) {
                for (String dir : System.getenv().getOrDefault("PATH", "/usr/bin").split(File.pathSeparator)) {
                    c.add(Path.of(dir, n));
                }
            }
            // Playwright 가 받아 둔 Chromium (개발·Docker 환경)
            for (String root : new String[] {System.getenv("PLAYWRIGHT_BROWSERS_PATH"), System.getProperty("user.home") + "/.cache/ms-playwright"}) {
                if (root != null && Files.isDirectory(Path.of(root))) {
                    try (Stream<Path> s = Files.walk(Path.of(root), 3)) {
                        // 인쇄 전용 headless shell 을 먼저 (컨테이너에서 전체 Chrome 은 멈추는 경우가 있음)
                        c.addAll(s.filter(p -> !Files.isDirectory(p) && Files.isExecutable(p)
                                        && (p.getFileName().toString().equals("chrome-headless-shell") || p.getFileName().toString().equals("chrome")))
                                .sorted((a, b) -> Boolean.compare(b.getFileName().toString().contains("headless"), a.getFileName().toString().contains("headless")))
                                .toList());
                    } catch (IOException e) {
                        // 무시 — 다음 후보
                    }
                }
            }
        }
        return c.stream().filter(Files::isRegularFile).findFirst().orElse(null);
    }

    /** HTML 글을 PDF 로 (쪽 크기·방향은 HTML 의 @page 를 따른다). 브라우저가 없으면 null. */
    public static byte[] renderHtml(String html) throws IOException, InterruptedException {
        if (findBrowser() == null) {
            return null;
        }
        Path dir = Files.createTempDirectory("ripple-doc");
        Path file = dir.resolve("doc.html");
        try {
            Files.writeString(file, html, java.nio.charset.StandardCharsets.UTF_8);
            return render(file.toUri().toString());
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }

    /** url 을 A4 PDF 로. 브라우저가 없으면 null. */
    public static byte[] render(String url) throws IOException, InterruptedException {
        Path browser = findBrowser();
        if (browser == null) {
            return null;
        }
        Path tmp = Files.createTempDirectory("ripple-pdf");
        Path out = tmp.resolve("report.pdf");
        try {
            boolean shell = browser.getFileName().toString().contains("headless-shell");
            List<String> cmd = new ArrayList<>(List.of(browser.toString(), shell ? "--headless" : "--headless=new", "--disable-gpu", "--no-first-run",
                    "--no-default-browser-check", "--disable-extensions", "--hide-scrollbars", "--no-pdf-header-footer",
                    "--run-all-compositor-stages-before-draw", "--virtual-time-budget=15000",
                    "--user-data-dir=" + tmp.resolve("profile"), "--print-to-pdf=" + out));
            if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
                cmd.add(1, "--no-sandbox");
            }
            cmd.add(url);
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(tmp.resolve("browser.log").toFile()).start();
            if (!p.waitFor(90, TimeUnit.SECONDS)) {
                // 브라우저는 자식 프로세스를 여럿 띄운다 — 부모만 끝내면 남아서 임시 폴더를 붙잡는다
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
                throw new IOException("PDF 만들기 시간 초과 (90초) — 브라우저를 끝냈습니다. 다시 해 보고, 계속되면 환경변수 RIPPLE_BROWSER 로 다른 브라우저를 지정하세요");
            }
            if (!Files.exists(out) || Files.size(out) < 1000) {
                throw new IOException("PDF 를 만들지 못했습니다 — 브라우저 " + browser + " 로그: "
                        + (Files.exists(tmp.resolve("browser.log")) ? Files.readString(tmp.resolve("browser.log")).lines().limit(3).toList() : ""));
            }
            return Files.readAllBytes(out);
        } finally {
            try (Stream<Path> s = Files.walk(tmp)) {
                s.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(x -> x.toFile().delete());
            } catch (IOException e) {
                // 임시 폴더 정리 실패는 무시
            }
        }
    }
}
