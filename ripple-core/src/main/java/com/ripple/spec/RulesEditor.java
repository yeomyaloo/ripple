package com.ripple.spec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 단가·공수 기준을 화면에서 고친다 — {@code rules/rate-card.yaml} 의 계약 단가 참고값과
 * {@code rules/effort-reference.yaml} 의 단위 공수·산출물·회귀·관리 여유·역할 배분.
 *
 * <p>고치는 것은 '기준'이다. 금액 확정은 여전히 변경요청마다 담당자가 한다(단가표의 roles 는 건드리지 않는다).
 * 하나라도 검사에 걸리면 아무것도 저장하지 않는다. 저장하면 전 파일을 작업 폴더에 남기고 스펙 지문을 다시 만든다.
 * 파일의 다른 부분(주석, 인프라 단위, 현장 문서 연결)은 그대로 둔다.
 */
public final class RulesEditor {
    static final String RATE = "rules/rate-card.yaml";
    static final String EFFORT = "rules/effort-reference.yaml";
    private static final List<String> RANGE_KEYS = List.of("requirement", "screenDesign", "testcase");

    private RulesEditor() {
    }

    /** 화면에 보여 줄 지금 값 */
    public static ObjectNode view(Spec spec) {
        ObjectNode o = Json.obj();
        Map<String, Object> ref = Yaml.map(spec.rateCard, "reference");
        ObjectNode rates = o.putObject("rates");
        rates.put("source", str(ref, "source"));
        ObjectNode prices = rates.putObject("unitPrices");
        ArrayNode rateRoles = rates.putArray("roles");
        for (Object r : Yaml.list(spec.rateCard, "roles")) {
            String id = Yaml.str(r, "id");
            rateRoles.addObject().put("id", id).put("name", Yaml.str(r, "name"));
            Object v = Yaml.map(ref, "unitPrices").get(id);
            if (v instanceof Number n) {
                prices.put(id, n.longValue());
            } else {
                prices.putNull(id);
            }
        }
        rates.put("offHoursPremium", Yaml.num(ref, "offHoursPremium", 0));
        rates.put("emergencyPremium", Yaml.num(ref, "emergencyPremium", 0));

        Map<String, Object> e = spec.effortReference;
        ObjectNode effort = o.putObject("effort");
        ObjectNode units = effort.putObject("units");
        Yaml.map(e, "units").forEach((kind, v) -> {
            ObjectNode u = units.putObject(kind);
            u.set("change", range(Yaml.range(v, "change")));
            u.set("new", range(Yaml.range(v, "new")));
        });
        ObjectNode arts = effort.putObject("artifacts");
        for (String k : RANGE_KEYS) {
            arts.set(k, range(Yaml.range(Yaml.map(e, "artifacts"), k)));
        }
        effort.set("regressionPerTc", range(Yaml.range(e, "regressionPerTc")));
        effort.set("managementBuffer", range(Yaml.range(e, "managementBuffer")));
        ArrayNode roles = effort.putArray("roles");
        for (Object r : Yaml.list(e, "roles")) {
            roles.addObject().put("id", Yaml.str(r, "id")).put("name", Yaml.str(r, "name")).put("share", Yaml.num(r, "share", 0));
        }
        o.put("specHash", spec.specHash);
        return o;
    }

    /** 저장 — 돌려주는 것: ok, errors(걸린 것), changed(바뀐 값), backups(전 파일을 둔 곳). */
    public static ObjectNode save(Spec spec, JsonNode body, Path workDir, String stamp) {
        ObjectNode before = view(spec);
        List<String> errors = new ArrayList<>();
        JsonNode rates = body.path("rates");
        JsonNode effort = body.path("effort");

        // ---- 검사: 하나라도 걸리면 아무것도 쓰지 않는다
        Map<String, Long> prices = new LinkedHashMap<>();
        for (JsonNode r : before.path("rates").path("roles")) {
            String id = r.path("id").asText();
            JsonNode v = rates.path("unitPrices").path(id);
            if (v.isMissingNode() || v.isNull() || (v.isTextual() && v.asText().isBlank())) {
                prices.put(id, null);
            } else if (!v.isNumber() && !v.asText().matches("\\d+")) {
                errors.add("[단가] " + r.path("name").asText() + " — 숫자(원)만 적습니다: \"" + v.asText() + "\"");
            } else if (v.asLong() < 0 || v.asLong() > 100_000_000L) {
                errors.add("[단가] " + r.path("name").asText() + " — 0 원 이상 1억 원 이하여야 합니다: " + v.asText());
            } else {
                prices.put(id, v.asLong());
            }
        }
        double off = ratio(rates.path("offHoursPremium"), "[단가] 야간·휴일 할증", 3, errors);
        double emg = ratio(rates.path("emergencyPremium"), "[단가] 긴급 할증", 3, errors);

        Map<String, double[][]> units = new LinkedHashMap<>();
        before.path("effort").path("units").fieldNames().forEachRemaining(kind -> units.put(kind, new double[][] {
                pair(effort.path("units").path(kind).path("change"), "[단위 공수] " + kind + " 수정", 100, errors),
                pair(effort.path("units").path(kind).path("new"), "[단위 공수] " + kind + " 신규", 100, errors)}));
        Map<String, double[]> arts = new LinkedHashMap<>();
        for (String k : RANGE_KEYS) {
            arts.put(k, pair(effort.path("artifacts").path(k), "[산출물 수정] " + k, 100, errors));
        }
        double[] reg = pair(effort.path("regressionPerTc"), "[회귀 시험] 시험 한 건", 100, errors);
        double[] buf = pair(effort.path("managementBuffer"), "[관리 여유]", 1, errors);
        Map<String, Double> shares = new LinkedHashMap<>();
        double sum = 0;
        for (JsonNode r : before.path("effort").path("roles")) {
            String id = r.path("id").asText();
            double v = ratio(effort.path("shares").path(id), "[역할 배분] " + r.path("name").asText(), 1, errors);
            shares.put(id, v);
            sum += v;
        }
        if (errors.stream().noneMatch(x -> x.startsWith("[역할 배분]")) && Math.abs(sum - 1.0) > 0.0005) {
            errors.add("[역할 배분] 합이 100% 여야 합니다 — 지금 " + fmt(sum * 100) + "%");
        }
        ObjectNode out = Json.obj();
        ArrayNode errs = out.putArray("errors");
        if (!errors.isEmpty()) {
            errors.forEach(errs::add);
            out.put("ok", false);
            out.set("view", before);
            return out;
        }

        // ---- 쓰기: 우리가 맡은 구역만 바꾸고 나머지 글자는 그대로
        Path rateFile = spec.root.resolve("ripple-spec").resolve(RATE);
        Path effortFile = spec.root.resolve("ripple-spec").resolve(EFFORT);
        String rateText = Files2.read(rateFile);
        String effortText = Files2.read(effortFile);
        StringBuilder ref = new StringBuilder("reference:\n");
        String source = before.path("rates").path("source").asText("");
        if (!source.isBlank()) {
            ref.append("  source: ").append(source).append('\n');
        }
        StringBuilder up = new StringBuilder();
        prices.forEach((id, v) -> up.append(up.length() == 0 ? "" : ", ").append(id).append(": ").append(v == null ? "null" : v));
        ref.append("  unitPrices: {").append(up).append("}\n");
        ref.append("  offHoursPremium: ").append(fmt(off)).append('\n');
        ref.append("  emergencyPremium: ").append(fmt(emg)).append('\n');
        String newRate = replaceBlock(rateText, "reference", ref.toString());

        StringBuilder ub = new StringBuilder("units:\n");
        units.forEach((kind, v) -> ub.append("  ").append(kind).append(": {change: ").append(arr(v[0])).append(", new: ").append(arr(v[1])).append("}\n"));
        StringBuilder ab = new StringBuilder("artifacts:\n");
        arts.forEach((k, v) -> ab.append("  ").append(k).append(": ").append(arr(v)).append('\n'));
        StringBuilder rb = new StringBuilder("roles:\n");
        for (JsonNode r : before.path("effort").path("roles")) {
            rb.append("  - {id: ").append(r.path("id").asText()).append(", name: ").append(r.path("name").asText())
                    .append(", share: ").append(fmt(shares.get(r.path("id").asText()))).append("}\n");
        }
        String newEffort = replaceBlock(effortText, "units", ub.toString());
        newEffort = replaceBlock(newEffort, "artifacts", ab.toString());
        newEffort = replaceBlock(newEffort, "regressionPerTc", "regressionPerTc: " + arr(reg) + "\n");
        newEffort = replaceBlock(newEffort, "managementBuffer", "managementBuffer: " + arr(buf) + "\n");
        newEffort = replaceBlock(newEffort, "roles", rb.toString());

        // ---- 쓰기 전에 검증: 고친 글을 임시 폴더에서 실제로 읽어 본다. 손으로 고친 파일의 모양 때문에 구역을
        //      잘못 잘라 냈거나 읽히지 않는 글이 되면, 아무것도 쓰지 않고 이유를 돌려준다
        Map<String, String> rateBlocks = new LinkedHashMap<>();
        rateBlocks.put("reference", ref.toString());
        Map<String, String> effortBlocks = new LinkedHashMap<>();
        effortBlocks.put("units", ub.toString());
        effortBlocks.put("artifacts", ab.toString());
        effortBlocks.put("regressionPerTc", "regressionPerTc: " + arr(reg) + "\n");
        effortBlocks.put("managementBuffer", "managementBuffer: " + arr(buf) + "\n");
        effortBlocks.put("roles", rb.toString());
        for (String problem : new String[] {unsafe(RATE, rateText, newRate, rateBlocks), unsafe(EFFORT, effortText, newEffort, effortBlocks)}) {
            if (problem != null) {
                errs.add("[저장 안 함] " + problem + " — 아무것도 쓰지 않았습니다. 이 파일을 손으로 고쳤다면 구역의 들여쓰기를 확인하세요");
            }
        }
        if (!errs.isEmpty()) {
            out.put("ok", false);
            out.set("view", before);
            return out;
        }

        ArrayNode backups = out.putArray("backups");
        Path specDir = spec.root.resolve("ripple-spec");
        String manifestText = Files2.read(specDir.resolve("manifest.yaml"));
        // 같은 초에 두 번 저장해도 앞의 백업을 덮어쓰지 않는다
        Path keep = workDir.resolve("rules-history");
        String tag = stamp;
        for (int n = 2; Files.exists(keep.resolve(tag + "-rate-card.yaml")) || Files.exists(keep.resolve(tag + "-effort-reference.yaml")); n++) {
            tag = stamp + "-" + n;
        }
        try {
            if (!newRate.equals(rateText)) {
                Files2.write(keep.resolve(tag + "-rate-card.yaml"), rateText);
                backups.add(keep.resolve(tag + "-rate-card.yaml").toString());
                Files2.write(rateFile, newRate);
            }
            if (!newEffort.equals(effortText)) {
                Files2.write(keep.resolve(tag + "-effort-reference.yaml"), effortText);
                backups.add(keep.resolve(tag + "-effort-reference.yaml").toString());
                Files2.write(effortFile, newEffort);
            }
            Files2.write(specDir.resolve("manifest.yaml"), Spec.renderManifest(specDir));
            new Spec(spec.root);   // 실제로 열리는지
        } catch (RuntimeException e) {
            // 중간에 실패하면 세 파일을 전 내용으로 되돌린다 — 반만 바뀐 설정을 남기지 않는다
            Files2.write(rateFile, rateText);
            Files2.write(effortFile, effortText);
            Files2.write(specDir.resolve("manifest.yaml"), manifestText);
            throw new IllegalStateException("저장하지 못해 전 내용으로 되돌렸습니다 — " + e.getMessage(), e);
        }
        Spec next = new Spec(spec.root);
        ObjectNode after = view(next);
        ArrayNode changed = out.putArray("changed");
        changes(before, after, changed);
        out.put("ok", true);
        out.set("view", after);
        return out;
    }

    /**
     * 고친 글이 안전한지 — 읽히는지, 우리가 맡지 않은 구역이 그대로인지, 맡은 구역이 적으려던 값 그대로인지.
     * 문제가 있으면 이유, 없으면 null. 실제 파일은 건드리지 않는다 (임시 폴더에서 읽어 본다).
     */
    public static String unsafe(String name, String oldText, String newText, Map<String, String> blocks) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("ripple-rules");
            Map<String, Object> was = readText(dir, "old.yaml", oldText);
            Map<String, Object> now;
            try {
                now = readText(dir, "new.yaml", newText);
            } catch (RuntimeException e) {
                return name + " 을 고치면 읽을 수 없는 파일이 됩니다 (" + e.getMessage() + ")";
            }
            for (String k : was.keySet()) {
                if (!now.containsKey(k)) {
                    return name + " 의 '" + k + "' 구역이 사라집니다";
                }
                if (!blocks.containsKey(k) && !java.util.Objects.equals(was.get(k), now.get(k))) {
                    return name + " 의 '" + k + "' 구역(고치지 않는 곳)이 달라집니다";
                }
            }
            for (String k : now.keySet()) {
                if (!was.containsKey(k) && !blocks.containsKey(k)) {
                    return name + " 에 모르는 구역 '" + k + "' 이 생깁니다";
                }
            }
            for (Map.Entry<String, String> b : blocks.entrySet()) {
                Object want = readText(dir, "block.yaml", b.getValue()).get(b.getKey());
                if (!java.util.Objects.equals(want, now.get(b.getKey()))) {
                    return name + " 의 '" + b.getKey() + "' 구역이 적으려던 값과 다르게 읽힙니다 (구역 끝을 잘못 찾음)";
                }
            }
            return null;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } finally {
            if (dir != null) {
                for (String f : List.of("old.yaml", "new.yaml", "block.yaml")) {
                    try {
                        Files.deleteIfExists(dir.resolve(f));
                    } catch (IOException ignore) {
                        // 임시 파일
                    }
                }
                try {
                    Files.deleteIfExists(dir);
                } catch (IOException ignore) {
                    // 임시 폴더
                }
            }
        }
    }

    private static Map<String, Object> readText(Path dir, String name, String text) throws IOException {
        Files.writeString(dir.resolve(name), text, StandardCharsets.UTF_8);
        return Yaml.read(dir.resolve(name));
    }

    /**
     * 맨 왼쪽에서 시작하는 key: 구역을 block 으로 바꾼다. 없으면 끝에 붙인다. 줄바꿈 방식은 원문을 따른다.
     * 구역 = 그 줄 + 뒤따르는 들여쓴 줄과 맨 왼쪽의 목록 줄(`- `). 사이에 낀 빈 줄·주석 줄도 구역에 든다
     * (구역 뒤에 붙은 빈 줄·주석은 다음 구역의 것으로 보고 남긴다).
     */
    static String replaceBlock(String text, String key, String block) {
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = text.split("\r?\n", -1);
        int start = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith(key + ":")) {
                start = i;
                break;
            }
        }
        String body = block.strip().replace("\n", nl);
        if (start < 0) {
            return (text.endsWith("\n") || text.isEmpty() ? text : text + nl) + body + nl;
        }
        int end = start + 1;
        for (int i = end; i < lines.length; i++) {
            String l = lines[i];
            boolean inside = !l.isBlank() && (l.startsWith(" ") || l.startsWith("\t") || l.startsWith("- ") || l.equals("-"));
            if (inside) {
                end = i + 1;
            } else if (!l.isBlank() && !l.startsWith("#")) {
                break;
            }
        }
        List<String> out = new ArrayList<>(List.of(lines).subList(0, start));
        out.add(body);
        out.addAll(List.of(lines).subList(end, lines.length));
        return String.join(nl, out);
    }

    private static final Map<String, String> KIND = Map.of("SOURCE", "소스", "SQL", "SQL", "SCREEN", "화면", "TABLE", "테이블", "CODE", "공통코드");
    private static final Map<String, String> ART = Map.of("requirement", "요구사항 정의서 한 건 고치기", "screenDesign", "화면 설계서 한 화면 고치기",
            "testcase", "테스트 케이스 한 건 고치기");

    /** 바뀐 값을 사람이 읽는 말로 — "단가 개발: 550,000 → 700,000 원" */
    private static void changes(JsonNode a, JsonNode b, ArrayNode out) {
        for (JsonNode r : a.path("rates").path("roles")) {
            String id = r.path("id").asText();
            JsonNode x = a.path("rates").path("unitPrices").path(id);
            JsonNode y = b.path("rates").path("unitPrices").path(id);
            if (!x.equals(y)) {
                out.add("단가 " + r.path("name").asText() + ": " + won(x) + " → " + won(y));
            }
        }
        same("야간·휴일 할증", a.path("rates").path("offHoursPremium"), b.path("rates").path("offHoursPremium"), true, out);
        same("긴급 할증", a.path("rates").path("emergencyPremium"), b.path("rates").path("emergencyPremium"), true, out);
        JsonNode ea = a.path("effort");
        JsonNode eb = b.path("effort");
        ea.path("units").fieldNames().forEachRemaining(k -> {
            same(KIND.getOrDefault(k, k) + " 고칠 때 (MD)", ea.path("units").path(k).path("change"), eb.path("units").path(k).path("change"), false, out);
            same(KIND.getOrDefault(k, k) + " 새로 만들 때 (MD)", ea.path("units").path(k).path("new"), eb.path("units").path(k).path("new"), false, out);
        });
        ea.path("artifacts").fieldNames().forEachRemaining(k ->
                same(ART.getOrDefault(k, k) + " (MD)", ea.path("artifacts").path(k), eb.path("artifacts").path(k), false, out));
        same("회귀 시험 한 건 (MD)", ea.path("regressionPerTc"), eb.path("regressionPerTc"), false, out);
        same("관리·여유", ea.path("managementBuffer"), eb.path("managementBuffer"), true, out);
        for (int i = 0; i < ea.path("roles").size(); i++) {
            same("역할 배분 " + ea.path("roles").get(i).path("name").asText(), ea.path("roles").get(i).path("share"), eb.path("roles").get(i).path("share"), true, out);
        }
    }

    private static void same(String label, JsonNode x, JsonNode y, boolean percent, ArrayNode out) {
        if (!x.equals(y)) {
            out.add(label + ": " + show(x, percent) + " → " + show(y, percent));
        }
    }

    private static String show(JsonNode n, boolean percent) {
        if (n.isArray()) {
            return one(n.path(0).asDouble(), percent) + "~" + one(n.path(1).asDouble(), percent);
        }
        return one(n.asDouble(), percent);
    }

    private static String one(double v, boolean percent) {
        return percent ? java.math.BigDecimal.valueOf(Math.round(v * 1000) / 10.0).stripTrailingZeros().toPlainString() + "%" : fmt(v);
    }

    private static String won(JsonNode n) {
        return n.isNull() || n.isMissingNode() ? "(비움)" : String.format("%,d 원", n.asLong());
    }

    private static double[] pair(JsonNode n, String label, double max, List<String> errors) {
        if (!n.isArray() || n.size() != 2 || !num(n.get(0)) || !num(n.get(1))) {
            errors.add(label + " — 최소·최대 두 숫자를 적어야 합니다");
            return new double[] {0, 0};
        }
        double a = n.get(0).asDouble();
        double b = n.get(1).asDouble();
        if (a < 0 || b < 0 || a > max || b > max) {
            errors.add(label + " — 0 이상 " + fmt(max) + " 이하여야 합니다: " + fmt(a) + "~" + fmt(b));
        } else if (a > b) {
            errors.add(label + " — 최소가 최대보다 큽니다: " + fmt(a) + "~" + fmt(b));
        }
        return new double[] {a, b};
    }

    private static double ratio(JsonNode n, String label, double max, List<String> errors) {
        if (!num(n)) {
            errors.add(label + " — 숫자를 적어야 합니다");
            return 0;
        }
        double v = n.asDouble();
        if (v < 0 || v > max) {
            errors.add(label + " — 0 이상 " + fmt(max * 100) + "% 이하여야 합니다: " + fmt(v * 100) + "%");
        }
        return v;
    }

    private static boolean num(JsonNode n) {
        return n != null && (n.isNumber() || (n.isTextual() && n.asText().strip().matches("\\d+(\\.\\d+)?")));
    }

    private static ArrayNode range(double[] r) {
        return Json.arr().add(r[0]).add(r[1]);
    }

    private static String arr(double[] r) {
        return "[" + fmt(r[0]) + ", " + fmt(r[1]) + "]";
    }

    /** 0.25 → 0.25, 1 → 1.0, 0.30000000004 → 0.3 */
    static String fmt(double v) {
        String s = java.math.BigDecimal.valueOf(Math.round(v * 10000) / 10000.0).stripTrailingZeros().toPlainString();
        return s.contains(".") ? s : s + ".0";
    }

    private static String str(Object m, String key) {
        String v = Yaml.str(m, key);
        return v == null ? "" : v;
    }
}
