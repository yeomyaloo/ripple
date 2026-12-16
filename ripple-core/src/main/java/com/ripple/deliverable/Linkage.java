package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 연계 갱신 — 요구사항이 바뀌어 같은 변경요청을 다시 분석했을 때, 이전 분석으로 만든 산출물을 새 분석에 맞춘다.
 *
 * 하는 일은 둘이다.
 *  - plan  : 이전 분석과 무엇이 달라졌는지, 범위(문서·설계·시험)마다 무엇을 하게 되는지 보여 준다. 아무것도 바꾸지 않는다.
 *  - apply : 고른 범위만 갱신한다.
 *
 * 범위마다 하는 일
 *  - docs   : 새 분석으로 산출물 문서를 다시 만들어 저장한다 (내용이 바뀐 것과 같은 것을 구분해 알려 준다)
 *  - design : 이전 설계 가운데 대상과 바꿀 내용이 그대로인 것만 이어받는다. 바꿀 내용이 달라졌거나 대상이 사라진 설계는 이어받지 않는다
 *  - tests  : 이전 시험 스크립트만 이어받는다. 시험 결과와 캡처는 이어받지 않는다 — 기대 결과가 바뀌었을 수 있어 다시 시험해야 한다
 *
 * 이어받는 설계도 올릴 때와 같은 검사를 다시 받는다. 리플은 내용을 지어내지 않고, 프로젝트 기준 산출물(요구사항 정의서·화면설계서 원본)은 고치지 않는다.
 */
public final class Linkage {
    public static final List<String> SCOPES = List.of("docs", "design", "tests");

    private Linkage() {
    }

    /** 같은 변경요청의, 이 분석보다 앞선 가장 최근의 끝난 분석. 없으면 null. */
    public static Session previous(RippleEngine engine, Session s) {
        Path dir = engine.workDir.resolve("sessions");
        if (!Files.isDirectory(dir)) {
            return null;
        }
        Session best = null;
        try (Stream<Path> st = Files.list(dir)) {
            for (Path p : st.filter(x -> x.toString().endsWith(".json")).toList()) {
                Session o;
                try {
                    o = engine.get(p.getFileName().toString().replace(".json", ""));
                } catch (RuntimeException e) {
                    continue;
                }
                if (o.id.equals(s.id) || !o.isComplete() || !String.valueOf(o.crId).equals(s.crId) || key(o).compareTo(key(s)) >= 0) {
                    continue;
                }
                if (best == null || key(o).compareTo(key(best)) > 0) {
                    best = o;
                }
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return best;
    }

    private static String key(Session s) {
        return (s.createdAt == null ? "" : s.createdAt) + "|" + s.id;
    }

    public static ObjectNode plan(RippleEngine engine, Session s) {
        return plan(engine, s, s.isComplete() ? previous(engine, s) : null);
    }

    /** 이전 분석(prev)과 비교한 갱신 계획. 아무것도 바꾸지 않는다. */
    public static ObjectNode plan(RippleEngine engine, Session s, Session prev) {
        ObjectNode o = Json.obj();
        o.put("sessionId", s.id);
        if (prev == null) {
            o.put("hasPrevious", false);
            o.put("note", s.isComplete() ? "이 변경요청의 이전 분석이 없습니다 — 이어받을 산출물이 없습니다" : "분석이 끝나야 비교할 수 있습니다");
            return o;
        }
        o.put("hasPrevious", true);
        o.put("previousId", prev.id);
        o.put("previousAt", prev.createdAt == null ? "" : prev.createdAt);

        // --- 무엇이 달라졌나
        ObjectNode ch = o.putObject("changes");
        ArrayNode req = ch.putArray("request");
        for (String[] f : new String[][] {{"title", "제목"}, {"content", "요청 내용"}, {"reason", "요청 사유"}, {"desiredDate", "희망 완료일"}}) {
            if (!text(prev.cr, f[0]).equals(text(s.cr, f[0]))) {
                req.add(f[1]);
            }
        }
        Map<String, JsonNode> now = impacts(s);
        // 같은 곳을 한 번은 파일 경로로, 한 번은 화면 번호·프로그램 번호로 적었으면 같은 대상으로 본다 (프로젝트 화면설계서·프로그램 목록 기준)
        Map<String, String> alias = samePlace(engine, impacts(prev).keySet(), now.keySet());
        Map<String, JsonNode> was = rekey(impacts(prev), alias);
        ArrayNode renamed = ch.putArray("renamed");
        alias.forEach((from, to) -> renamed.addObject().put("from", from).put("to", to)
                .put("note", placeNote(engine, from, to)));
        ArrayNode added = ch.putArray("added");
        ArrayNode removed = ch.putArray("removed");
        ArrayNode changed = ch.putArray("changed");
        now.forEach((t, im) -> {
            if (!was.containsKey(t)) {
                added.add(t);
            } else if (!norm(was.get(t).path("change").asText()).equals(norm(im.path("change").asText()))) {
                changed.add(t);
            }
        });
        was.keySet().forEach(t -> {
            if (!now.containsKey(t)) {
                removed.add(t);
            }
        });
        Set<String> changedSet = new LinkedHashSet<>();
        changed.forEach(x -> changedSet.add(x.asText()));
        boolean any = req.size() + added.size() + removed.size() + changed.size() > 0;
        ch.put("any", any);

        ArrayNode scopes = o.putArray("scopes");
        Deliverables dvNew = deliverables(engine);

        // --- 문서
        ObjectNode docs = scope(scopes, "docs", "산출물 문서 다시 만들기");
        int differ = 0;
        List<String> oldTypes = dvNew.available(prev);
        for (String type : dvNew.available(s)) {
            if (Deliverables.TEST_RESULT.equals(type)) {
                continue;   // 시험 결과는 시험 범위에서 다룬다
            }
            boolean same = oldTypes.contains(type) && body(dvNew.build(prev, type), prev, s).equals(body(dvNew.build(s, type), prev, s));
            ObjectNode it = ((ArrayNode) docs.get("items")).addObject();
            it.put("name", Deliverables.nameOf(type));
            it.put("type", type);
            it.put("state", same ? "same" : "changed");
            it.put("note", same ? "이전 분석과 내용이 같습니다" : oldTypes.contains(type) ? "이전 분석과 내용이 달라졌습니다 — 이전에 받은 파일은 낡았습니다" : "이전 분석에는 없던 문서입니다");
            differ += same ? 0 : 1;
        }
        docs.put("will", "새 분석으로 문서 " + docs.path("items").size() + "종을 다시 만들어 저장합니다 (내용이 달라진 것 " + differ + "종)");
        docs.put("count", differ);

        // --- 설계
        ObjectNode design = scope(scopes, "design", "설계 내용 이어받기");
        DesignStore ds = new DesignStore(engine.workDir);
        Map<String, JsonNode> oldDesigns = rekey(ds.load(prev.id), alias);
        Map<String, JsonNode> newDesigns = ds.load(s.id);
        int carry = 0;
        int redo = 0;
        for (Map.Entry<String, JsonNode> e : oldDesigns.entrySet()) {
            String t = e.getKey();
            ObjectNode it = ((ArrayNode) design.get("items")).addObject();
            it.put("name", t);
            if (newDesigns.containsKey(t)) {
                it.put("state", "same");
                it.put("note", "새 분석에 이미 설계가 있습니다 — 건드리지 않습니다");
            } else if (!now.containsKey(t)) {
                it.put("state", "drop");
                it.put("note", "새 분석에서는 고칠 대상이 아닙니다 — 이어받지 않습니다");
            } else if (changedSet.contains(t)) {
                it.put("state", "redo");
                it.put("note", "바꿀 내용이 달라졌습니다 — 설계를 다시 써야 합니다");
                redo++;
            } else {
                it.put("state", "carry");
                it.put("note", "대상과 바꿀 내용이 그대로입니다 — 이어받습니다");
                carry++;
            }
        }
        for (String t : now.keySet()) {
            if (!oldDesigns.containsKey(t) && !newDesigns.containsKey(t)) {
                ObjectNode it = ((ArrayNode) design.get("items")).addObject();
                it.put("name", t);
                it.put("state", "redo");
                it.put("note", was.containsKey(t) ? "이전 분석에서도 설계를 올리지 않은 대상입니다 — 설계를 써야 합니다" : "새로 생긴 대상입니다 — 설계를 써야 합니다");
                redo++;
            }
        }
        design.put("will", oldDesigns.isEmpty() ? "이전 분석에 올려 둔 설계가 없습니다" : "이전 설계 " + oldDesigns.size() + "건 중 " + carry + "건을 이어받습니다. 새로 써야 하는 설계가 " + redo + "건 남습니다");
        design.put("count", carry);

        // --- 시험
        ObjectNode tests = scope(scopes, "tests", "시험 스크립트 이어받기");
        Path oldKit = Catalog.kitDir(engine, prev);
        Path newKit = Catalog.kitDir(engine, s);
        boolean oldSpec = Files.exists(oldKit.resolve(TestKit.SPEC));
        boolean newSpec = Files.exists(newKit.resolve(TestKit.SPEC));
        int oldCases = count(oldKit.resolve("run").resolve("cases"));
        int newCases = count(newKit.resolve("run").resolve("cases"));
        if (oldCases > 0) {
            ObjectNode it = ((ArrayNode) tests.get("items")).addObject();
            it.put("name", "이전 시험 결과 " + oldCases + "건");
            it.put("state", any ? "redo" : "same");
            it.put("note", newCases > 0 ? "새 분석에 시험 기록 " + newCases + "건이 있습니다" : any
                    ? "분석이 달라졌습니다 — 결과와 캡처는 이어받지 않습니다. 다시 시험해야 합니다" : "분석이 같아도 결과는 이어받지 않습니다 — 새 분석 번호로 다시 시험합니다");
        }
        if (oldSpec) {
            ObjectNode it = ((ArrayNode) tests.get("items")).addObject();
            it.put("name", "이전 시험 스크립트 (" + TestKit.SPEC + ")");
            it.put("state", newSpec ? "same" : "carry");
            it.put("note", newSpec ? "새 분석에 이미 시험 스크립트가 있습니다 — 건드리지 않습니다" : "이어받습니다. 시험 항목 번호(covers)와 기대 결과를 새 분석에 맞게 고친 뒤 돌려야 합니다");
        }
        tests.put("will", !oldSpec ? "이전 분석에 시험 스크립트가 없습니다" : newSpec ? "새 분석에 이미 시험 스크립트가 있어 이어받지 않습니다"
                : "시험 스크립트만 이어받습니다. 시험 결과·캡처는 이어받지 않습니다 — 다시 시험해야 합니다");
        tests.put("count", oldSpec && !newSpec ? 1 : 0);

        // --- 리플이 고치지 않는 것: 프로젝트 기준 산출물
        ArrayNode base = o.putArray("baseline");
        for (String[] k : new String[][] {{"requirements", "요구사항 정의서"}, {"screens", "화면설계서"}, {"tables", "테이블 정의서"}, {"programs", "프로그램 목록"},
                {"tcs", "테스트케이스 (내용 바뀜)"}}) {
            List<String> ids = Json.strings(s.artifacts, k[0]);
            if (!ids.isEmpty()) {
                base.addObject().put("name", k[1]).put("ids", String.join(", ", ids));
            }
        }
        o.put("baselineNote", "프로젝트 기준 산출물 원본은 리플이 고치지 않습니다 — 위 항목은 담당자가 고쳐야 합니다");
        return o;
    }

    /** 고른 범위만 갱신한다. 돌려주는 것: 범위별로 한 일. */
    public static ObjectNode apply(RippleEngine engine, Session s, Set<String> scope, String ts) {
        Session prev = previous(engine, s);
        if (prev == null) {
            throw new IllegalArgumentException("이 변경요청의 이전 분석이 없습니다 — 이어받을 산출물이 없습니다");
        }
        for (String k : scope) {
            if (!SCOPES.contains(k)) {
                throw new IllegalArgumentException("모르는 범위: " + k + " (가능: " + String.join(", ", SCOPES) + ")");
            }
        }
        if (scope.isEmpty()) {
            throw new IllegalArgumentException("갱신할 범위를 하나 이상 고르세요 (" + String.join(", ", SCOPES) + ")");
        }
        ObjectNode plan = plan(engine, s, prev);
        ObjectNode out = Json.obj();
        out.put("sessionId", s.id);
        out.put("previousId", prev.id);
        ArrayNode done = out.putArray("done");

        if (scope.contains("docs")) {
            Deliverables dv = deliverables(engine);
            TemplateRegistry reg = TemplateRegistry.load(engine.spec.root);
            Path dir = engine.workDir.resolve("deliverables").resolve(s.id);
            List<String> files = new ArrayList<>();
            for (String type : dv.available(s)) {
                if (Deliverables.TEST_RESULT.equals(type)) {
                    continue;
                }
                Doc d = dv.build(s, type);
                try {
                    Files.createDirectories(dir);
                    byte[] docx = reg.render(d, type, "docx");
                    Path f = dir.resolve(Deliverables.fileName(s, type, "docx"));
                    Files.write(f, docx);
                    files.add(f.toString());
                    Path x = dir.resolve(Deliverables.fileName(s, type, "xlsx"));
                    Files.write(x, reg.render(d, type, "xlsx"));
                    files.add(x.toString());
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
            ObjectNode r = done.addObject();
            r.put("scope", "docs");
            r.put("summary", "문서 " + files.size() / 2 + "종을 새 분석으로 다시 만들었습니다 (워드·엑셀) → " + dir);
            r.set("files", Json.valueToTree(files));
        }

        if (scope.contains("design")) {
            DesignStore ds = new DesignStore(engine.workDir);
            // 이름만 달라진 같은 대상(화면·프로그램·파일)의 설계는 새 이름으로 바꿔 이어받는다
            Map<String, String> same = samePlace(engine, impacts(prev).keySet(), impacts(s).keySet());
            Map<String, JsonNode> old = new LinkedHashMap<>();
            ds.load(prev.id).forEach((t, d) -> {
                String to = same.get(t);
                if (to == null) {
                    old.put(t, d);
                } else {
                    ObjectNode copy = d.deepCopy();
                    copy.put("target", to);
                    old.put(to, copy);
                }
            });
            ObjectNode doc = Json.obj();
            ArrayNode items = doc.putArray("items");
            List<String> skipped = new ArrayList<>();
            for (JsonNode it : find(plan, "design").path("items")) {
                String t = it.path("name").asText();
                if ("carry".equals(it.path("state").asText())) {
                    items.add(old.get(t));
                } else if (!"same".equals(it.path("state").asText())) {
                    skipped.add(t + " — " + it.path("note").asText());
                }
            }
            ObjectNode r = done.addObject();
            r.put("scope", "design");
            if (items.isEmpty()) {
                r.put("summary", "이어받을 설계가 없습니다");
            } else {
                try {
                    Path tmp = Files.createTempFile("ripple-carry", ".json");
                    Files.writeString(tmp, Json.pretty(doc), StandardCharsets.UTF_8);
                    // 이어받는 설계도 올릴 때와 같은 검사를 받는다 — 근거 줄이 사라졌으면 여기서 걸린다
                    DesignStore.Result res = ds.importFrom(s, tmp, engine.spec, ts);
                    Files.deleteIfExists(tmp);
                    if (!res.ok()) {
                        r.put("summary", "설계를 이어받지 못했습니다 — 검사에 걸렸습니다 (소스가 바뀌어 근거 줄이 달라졌을 수 있습니다). 설계를 다시 올려야 합니다");
                        r.set("errors", Json.valueToTree(res.errors()));
                    } else {
                        r.put("summary", "설계 " + res.accepted() + "건을 이어받았습니다");
                    }
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
            r.set("skipped", Json.valueToTree(skipped));
        }

        if (scope.contains("tests")) {
            Path oldKit = Catalog.kitDir(engine, prev);
            Path newKit = Catalog.kitDir(engine, s);
            ObjectNode r = done.addObject();
            r.put("scope", "tests");
            if (!Files.exists(oldKit.resolve(TestKit.SPEC))) {
                r.put("summary", "이전 분석에 시험 스크립트가 없습니다");
            } else if (Files.exists(newKit.resolve(TestKit.SPEC))) {
                r.put("summary", "새 분석에 이미 시험 스크립트가 있어 건드리지 않았습니다");
            } else {
                StringBuilder head = new StringBuilder();
                head.append("// ⚠ 이전 분석(").append(prev.id).append(")에서 이어받은 시험 스크립트입니다. 새 분석 번호는 ").append(s.id).append(" 입니다.\n");
                head.append("// 돌리기 전에: 테스트케이스의 covers 번호와 기대 결과를 아래 새 시험 항목에 맞게 고치세요. 시험 결과·캡처는 이어받지 않았습니다.\n");
                head.append("// 새 분석의 시험 항목:\n");
                TestKit.items(s, engine.index()).forEach((id, d) -> head.append("//   ").append(id).append("  ").append(d).append('\n'));
                head.append("//\n");
                Files2.write(newKit.resolve(TestKit.SPEC), head + Files2.read(oldKit.resolve(TestKit.SPEC)));
                TestKit.write(newKit, s, engine.index(), null);
                r.put("summary", "시험 스크립트를 이어받았습니다 → " + newKit.resolve(TestKit.SPEC) + " · 다시 시험해야 합니다");
            }
        }
        List<String> lines = new ArrayList<>();
        done.forEach(d -> lines.add(d.path("summary").asText()));
        engine.decisions().record(ts, s.id, "LINK", "CARRY", String.join(",", scope), prev.id, String.join(" / ", lines));
        return out;
    }

    // ---------------------------------------------------------------- 도우미

    private static Deliverables deliverables(RippleEngine engine) {
        return new Deliverables(engine.spec, engine.index(), new EvidenceStore(engine.workDir)).designs(new DesignStore(engine.workDir));
    }

    private static ObjectNode scope(ArrayNode scopes, String key, String name) {
        ObjectNode x = scopes.addObject();
        x.put("key", key);
        x.put("name", name);
        x.putArray("items");
        return x;
    }

    private static JsonNode find(ObjectNode plan, String key) {
        for (JsonNode x : plan.path("scopes")) {
            if (key.equals(x.path("key").asText())) {
                return x;
            }
        }
        return Json.obj();
    }

    /**
     * 이전 분석의 대상 → 새 분석의 대상, 이름만 다르고 같은 화면인 것. 이전에만 있는 대상과 새로만 있는 대상 가운데
     * 프로젝트 화면설계서로 같은 화면 번호에 닿는 짝만 잇는다 (화면 번호 ↔ 그 화면의 템플릿 파일). 짝이 여럿이면 잇지 않는다.
     */
    public static Map<String, String> samePlace(RippleEngine engine, Set<String> oldTargets, Set<String> newTargets) {
        Map<String, String> out = new LinkedHashMap<>();
        com.ripple.index.ArtifactIndex index = engine.index();
        Map<String, List<String>> newByPlace = new LinkedHashMap<>();
        for (String n : newTargets) {
            String place = oldTargets.contains(n) ? null : placeOf(index, n);
            if (place != null) {
                newByPlace.computeIfAbsent(place, k -> new ArrayList<>()).add(n);
            }
        }
        Map<String, List<String>> oldByPlace = new LinkedHashMap<>();
        for (String t : oldTargets) {
            String place = newTargets.contains(t) ? null : placeOf(index, t);
            if (place != null) {
                oldByPlace.computeIfAbsent(place, k -> new ArrayList<>()).add(t);
            }
        }
        oldByPlace.forEach((place, olds) -> {
            List<String> news = newByPlace.getOrDefault(place, List.of());
            if (olds.size() == 1 && news.size() == 1) {
                out.put(olds.get(0), news.get(0));
            }
        });
        return out;
    }

    /** 같은 곳을 가리키는 두 이름을 사람이 읽을 말로 — "같은 화면입니다 (SCR-001)" */
    static String placeNote(RippleEngine engine, String from, String to) {
        String place = placeOf(engine.index(), to);
        String what = place == null ? "같은 대상" : place.startsWith("screen:") ? "같은 화면" : place.startsWith("program:") ? "같은 프로그램" : "같은 파일";
        String id = place == null || place.startsWith("file:") ? "" : " (" + place.substring(place.indexOf(':') + 1) + ")";
        return what + "입니다" + id + " — 이전 분석은 '" + from + "', 새 분석은 '" + to + "' 로 적었습니다";
    }

    /**
     * 대상이 가리키는 곳 — 화면 번호, 프로그램 번호, 파일 순서로 본다. 프로젝트의 화면설계서·프로그램 목록에 적힌 것만 잇고 추측하지 않는다.
     * SQL 구문(Mapper.구문)은 잇지 않는다 — 같은 매퍼 파일의 다른 구문을 같은 곳으로 보면 안 된다.
     */
    public static String placeOf(com.ripple.index.ArtifactIndex index, String target) {
        String sc = screenOf(index, target);
        if (sc != null) {
            return "screen:" + sc;
        }
        if (target == null || target.isBlank()) {
            return null;
        }
        if (index.programs.containsKey(target.strip())) {
            return "program:" + target.strip();
        }
        String path = com.ripple.index.ArtifactIndex.normPath(target);
        if (!path.contains("/") && !path.contains(".")) {
            return null;
        }
        String pgm = index.programOf(path);
        if (pgm == null && path.contains("/")) {
            // 프로그램 목록은 소스 기준 경로, 대상은 그보다 앞이 더 붙은 경로(또는 그 반대)일 때 — 폴더 경계에서 끝이 같아야 한다
            for (com.ripple.index.ArtifactIndex.Program p : index.programs.values()) {
                String pp = com.ripple.index.ArtifactIndex.normPath(p.path());
                if (pp.contains("/") && (path.endsWith("/" + pp) || pp.endsWith("/" + path))) {
                    if (pgm != null && !pgm.equals(p.id())) {
                        pgm = null;   // 둘 이상에 닿으면 잇지 않는다
                        break;
                    }
                    pgm = p.id();
                }
            }
        }
        return pgm != null ? "program:" + pgm : "file:" + path;
    }

    private static String screenOf(com.ripple.index.ArtifactIndex index, String target) {
        if (index.screens.containsKey(target)) {
            return target;
        }
        String path = target.replace('\\', '/');
        for (Map.Entry<String, String> e : index.templateToScreen.entrySet()) {
            String tpl = e.getKey() == null ? "" : e.getKey().replace('\\', '/');
            if (!tpl.isBlank() && (path.equals(tpl) || path.endsWith("/" + tpl))) {
                return e.getValue();
            }
        }
        return null;
    }

    private static Map<String, JsonNode> rekey(Map<String, JsonNode> m, Map<String, String> same) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(same.getOrDefault(k, k), v));
        return out;
    }

    private static Map<String, JsonNode> impacts(Session s) {
        Map<String, JsonNode> m = new LinkedHashMap<>();
        if (s.trace != null) {
            s.trace.path("impacts").forEach(im -> m.put(im.path("target").asText(), im));
        }
        return m;
    }

    /** 문서의 알맹이 — 분석 번호·만든 때처럼 분석마다 달라지는 표시는 빼고 비교한다. */
    private static String body(Doc d, Session a, Session b) {
        String md = DocRenderer.markdown(d);
        Set<String> strip = new LinkedHashSet<>();
        for (Session s : List.of(a, b)) {
            for (String v : new String[] {s.id, s.createdAt, s.completedAt}) {
                if (v != null && !v.isBlank()) {
                    strip.add(v);
                    if (v.length() >= 10 && v.matches("^\\d{4}-\\d{2}-\\d{2}.*")) {
                        strip.add(v.substring(0, 10));
                    }
                }
            }
        }
        for (String v : strip) {
            md = md.replace(v, "");
        }
        return md;
    }

    private static int count(Path dir) {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> st = Files.list(dir)) {
            return (int) st.filter(x -> x.toString().endsWith(".json")).count();
        } catch (IOException e) {
            return 0;
        }
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }

    private static String text(JsonNode n, String field) {
        String v = n == null ? null : Json.text(n, field);
        return v == null ? "" : v;
    }
}
