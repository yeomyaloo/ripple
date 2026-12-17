package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 시험 결과와 증적(화면 캡처) 보관 — work/evidence/{분석 번호}/.
 *
 * 시험은 리플이 하지 않는다. Playwright 든 사람 손이든 밖에서 하고, 결과 파일과 캡처를 리플에 올린다.
 * 리플은 올린 것을 그대로 믿지 않고 검사한다 (분석 단계의 자동 검사와 같은 생각):
 *  - 이 분석의 시험 항목에 없는 번호는 거부
 *  - '통과'인데 캡처가 없으면 거부 — 증적 없는 통과는 받지 않는다
 *  - 캡처가 실제 그림 파일(PNG·JPEG)이 아니거나 비었으면 거부, 결과 폴더 밖의 파일을 가리키면 거부
 *  - 하나라도 걸리면 전부 받지 않고 이유를 돌려준다
 * 받은 캡처는 지문(sha256)과 크기를 남겨, 나중에 같은 파일인지 확인할 수 있게 한다.
 *
 * 캡처 속 글자는 가리지 못한다. 그래서 캡처는 AI 에게 보내지 않으며, 시험 환경의 가짜 데이터로만 찍어야 한다.
 */
public final class EvidenceStore {
    public static final Map<String, String> STATUS = statusNames();
    public static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

    private static Map<String, String> statusNames() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("PASS", "통과");
        m.put("FAIL", "실패");
        m.put("CAPTURE_ONLY", "캡처만 (확인 미작성)");
        m.put("SKIP", "건너뜀");
        return m;
    }

    /** 올리기 결과 — errors 가 비어 있어야 받은 것 */
    public record Result(List<String> errors, int accepted, Map<String, Integer> byStatus) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private final Path root;

    public EvidenceStore(Path workDir) {
        this.root = workDir.resolve("evidence");
    }

    private Path dir(String sessionId) {
        return root.resolve(sessionId.replaceAll("[^A-Za-z0-9._-]", "_"));
    }

    public boolean has(String sessionId) {
        return Files.exists(dir(sessionId).resolve("results.json"));
    }

    /** 받아 둔 결과 (없으면 빈 목록). 항목: id, status, date, by, note, file, sha256, bytes, width, height */
    public List<JsonNode> load(String sessionId) {
        List<JsonNode> out = new ArrayList<>();
        if (has(sessionId)) {
            Json.read(dir(sessionId).resolve("results.json")).forEach(out::add);
        }
        return out;
    }

    public byte[] image(String sessionId, String file) {
        try {
            return Files.readAllBytes(dir(sessionId).resolve(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 결과 폴더를 올린다. 폴더 안의 results.json (배열) 또는 results/*.json (항목마다 하나) 을 읽는다.
     * knownIds = 이 분석의 시험 항목 번호. 같은 번호를 다시 올리면 새 것으로 바꾼다.
     */
    public Result importFrom(String sessionId, Path from, Set<String> knownIds) {
        return importFrom(sessionId, from, knownIds, true);
    }

    /** captureRequired = 양식이 화면 캡처를 증적으로 요구하는가. 요구하지 않으면 캡처 없는 통과도 받는다 (올린 캡처는 검사하고 보관). */
    public Result importFrom(String sessionId, Path from, Set<String> knownIds, boolean captureRequired) {
        List<String> errors = new ArrayList<>();
        List<JsonNode> items = new ArrayList<>();
        try {
            Path single = from.resolve("results.json");
            Path many = from.resolve("results");
            if (Files.isRegularFile(single)) {
                JsonNode n = readJson(single);
                if (!n.isArray()) {
                    errors.add("results.json 은 배열이어야 합니다");
                } else {
                    n.forEach(items::add);
                }
            }
            if (Files.isDirectory(many)) {
                try (Stream<Path> s = Files.list(many)) {
                    for (Path p : s.filter(x -> x.getFileName().toString().endsWith(".json")).sorted().toList()) {
                        items.add(readJson(p));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            errors.add("결과 파일을 읽지 못했습니다: " + e.getMessage());
        }
        if (items.isEmpty() && errors.isEmpty()) {
            errors.add("결과가 없습니다 — " + from + " 에 results.json 또는 results/*.json 이 있어야 합니다");
        }

        Map<String, ObjectNode> accepted = new LinkedHashMap<>();
        Map<String, byte[]> images = new LinkedHashMap<>();
        Path base = from.toAbsolutePath().normalize();
        for (JsonNode it : items) {
            String id = it.path("id").asText("");
            String status = it.path("status").asText("");
            String file = it.path("file").asText("");
            String label = id.isBlank() ? "(번호 없음)" : id;
            if (!knownIds.contains(id)) {
                errors.add("[항목 확인] " + label + " — 이 분석의 시험 항목이 아닙니다");
                continue;
            }
            if (!STATUS.containsKey(status)) {
                errors.add("[결과 값] " + label + " — 결과는 " + String.join(" · ", STATUS.keySet()) + " 중 하나여야 합니다: \"" + status + "\"");
                continue;
            }
            if (!"SKIP".equals(status) && !it.path("date").asText("").matches("^\\d{4}-\\d{2}-\\d{2}.*")) {
                errors.add("[수행일] " + label + " — 수행일(date)이 없거나 날짜 형식(2026-01-31)이 아닙니다");
                continue;
            }
            if (captureRequired && "PASS".equals(status) && file.isBlank()) {
                errors.add("[증적 확인] " + label + " — 통과인데 캡처가 없습니다. 증적 없는 통과는 받지 않습니다");
                continue;
            }
            if ("CAPTURE_ONLY".equals(status) && file.isBlank()) {
                errors.add("[증적 확인] " + label + " — 캡처만이라고 했는데 캡처 파일이 없습니다");
                continue;
            }
            ObjectNode o = Json.obj();
            o.put("id", id);
            o.put("status", status);
            o.put("date", it.path("date").asText(""));
            o.put("by", it.path("by").asText(""));
            o.put("note", it.path("note").asText(""));
            if (!file.isBlank()) {
                Path p = base.resolve(file).normalize();
                if (!p.startsWith(base)) {
                    errors.add("[증적 확인] " + label + " — 결과 폴더 밖의 파일입니다: " + file);
                    continue;
                }
                if (!Files.isRegularFile(p)) {
                    errors.add("[증적 확인] " + label + " — 캡처 파일이 없습니다: " + file);
                    continue;
                }
                byte[] b;
                try {
                    if (Files.size(p) > MAX_IMAGE_BYTES) {
                        errors.add("[증적 확인] " + label + " — 캡처가 너무 큽니다 (최대 " + (MAX_IMAGE_BYTES >> 20) + "MB): " + file);
                        continue;
                    }
                    b = Files.readAllBytes(p);
                } catch (IOException e) {
                    errors.add("[증적 확인] " + label + " — 캡처를 읽지 못했습니다: " + file);
                    continue;
                }
                int[] size = imageSize(b);
                if (size == null) {
                    errors.add("[증적 확인] " + label + " — 그림 파일(PNG·JPEG)이 아니거나 비어 있습니다: " + file);
                    continue;
                }
                String ext = b[0] == (byte) 0x89 ? "png" : "jpg";
                String name = id.replaceAll("[^A-Za-z0-9._-]", "_") + "." + ext;
                o.put("file", name);
                o.put("sha256", sha256(b));
                o.put("bytes", b.length);
                o.put("width", size[0]);
                o.put("height", size[1]);
                images.put(name, b);
            }
            accepted.put(id, o);   // 같은 번호가 두 번 오면 뒤의 것
        }
        if (!errors.isEmpty()) {
            return new Result(errors, 0, Map.of());
        }

        // 저장 — 앞서 올린 것과 합치되 같은 번호는 새 것으로
        Path d = dir(sessionId);
        com.ripple.util.Files2.withLock(d.resolve("results.json"), () -> {
            Map<String, JsonNode> merged = new LinkedHashMap<>();
            load(sessionId).forEach(x -> merged.put(x.path("id").asText(), x));
            merged.putAll(accepted);
            for (Map.Entry<String, byte[]> e : images.entrySet()) {
                com.ripple.util.Files2.writeBytes(d.resolve(e.getKey()), e.getValue());
            }
            ArrayNode arr = Json.arr();
            merged.values().forEach(arr::add);
            Json.write(d.resolve("results.json"), arr);
            return null;
        });
        Map<String, Integer> by = new LinkedHashMap<>();
        accepted.values().forEach(x -> by.merge(x.path("status").asText(), 1, Integer::sum));
        return new Result(errors, accepted.size(), by);
    }

    /** 결과 파일 읽기 — 윈도우 편집기·PowerShell 이 앞에 붙이는 BOM 은 떼고 읽는다. */
    private static JsonNode readJson(Path p) throws IOException {
        String text = Files.readString(p, java.nio.charset.StandardCharsets.UTF_8);
        return Json.parse(text.startsWith("\uFEFF") ? text.substring(1) : text);
    }

    /** PNG·JPEG 의 [너비, 높이]. 그림이 아니면 null. */
    static int[] imageSize(byte[] b) {
        if (b.length >= 24 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            int w = int32(b, 16);
            int h = int32(b, 20);
            return w > 0 && h > 0 ? new int[] {w, h} : null;
        }
        if (b.length >= 4 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) {
            int i = 2;
            while (i + 9 < b.length) {
                if ((b[i] & 0xFF) != 0xFF) {
                    return null;
                }
                int marker = b[i + 1] & 0xFF;
                int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                // 크기가 적힌 조각 (SOF0~SOF15, 표 정의 조각 제외)
                if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    int h = ((b[i + 5] & 0xFF) << 8) | (b[i + 6] & 0xFF);
                    int w = ((b[i + 7] & 0xFF) << 8) | (b[i + 8] & 0xFF);
                    return w > 0 && h > 0 ? new int[] {w, h} : null;
                }
                if (len < 2) {
                    return null;
                }
                i += 2 + len;
            }
        }
        return null;
    }

    private static int int32(byte[] b, int at) {
        return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    static String sha256(byte[] b) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) {
                s.append(String.format("%02x", x));
            }
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
