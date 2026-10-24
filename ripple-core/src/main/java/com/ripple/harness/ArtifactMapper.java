package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.index.ArtifactIndex;
import com.ripple.util.Json;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * 산출물 매핑(rule-v1) — 범위 판정과 영향 화면·프로그램에서 수정할 요구사항·화면설계서·TC·회귀 TC 를 규칙으로 뽑는다.
 * IN_SCOPE(결함)는 기준선 문서를 고치지 않고 해당 TC 재수행만 잡는다.
 */
public final class ArtifactMapper {
    public static final String VERSION = "rule-v1";
    private final ArtifactIndex index;

    public ArtifactMapper(ArtifactIndex index) {
        this.index = index;
    }

    public ObjectNode map(JsonNode trace, JsonNode scope) {
        String decision = Json.text(scope, "decision");
        Set<String> screens = new TreeSet<>();
        Set<String> programs = new TreeSet<>();
        for (JsonNode im : trace.path("impacts")) {
            if (im.path("newItem").asBoolean(false)) {
                continue;
            }
            String kind = Json.text(im, "kind");
            String target = Json.text(im, "target");
            if ("SCREEN".equals(kind)) {
                screens.add(target);
            } else if ("SOURCE".equals(kind)) {
                String pid = index.pathToProgram.get(target);
                if (pid != null) {
                    programs.add(pid);
                }
            } else if ("SQL".equals(kind)) {
                String mapperFile = "src/main/resources/mapper/" + target.substring(0, target.indexOf('.')) + ".xml";
                String pid = index.pathToProgram.get(mapperFile);
                if (pid != null) {
                    programs.add(pid);
                }
            }
        }
        Set<String> reqs = new TreeSet<>();
        Set<String> designScreens = new TreeSet<>();
        Set<String> tcs = new TreeSet<>();
        Set<String> screenTcs = new TreeSet<>();
        boolean defect = "IN_SCOPE".equals(decision);
        Set<String> scopeReqs = new LinkedHashSet<>(Json.strings(scope, "requirementIds"));
        if (!defect) {
            reqs.addAll(scopeReqs);
            if (reqs.isEmpty()) {
                // 신규(NEW): 기준선 근거가 없으므로 영향 화면의 대표 요구사항을 수정 대상으로
                for (String sid : screens) {
                    ArtifactIndex.Screen sc = index.screens.get(sid);
                    if (sc != null && !sc.requirementId().isBlank()) {
                        reqs.add(sc.requirementId());
                    }
                }
            }
            designScreens.addAll(screens);
            for (String r : reqs) {
                index.tcsOfRequirement(r).forEach(t -> tcs.add(t.id()));
            }
            // 영향 화면의 다른 TC 는 아래 회귀 테스트로 분류
            for (String sid : screens) {
                index.tcsOfScreen(sid).stream().filter(t -> !tcs.contains(t.id())).forEach(t -> screenTcs.add(t.id()));
            }
        } else {
            for (String r : scopeReqs) {
                index.tcsOfRequirement(r).forEach(t -> tcs.add(t.id()));
            }
        }
        Set<String> regression = new TreeSet<>(screenTcs);
        for (ArtifactIndex.RtmRow row : index.rtm.values()) {
            if (row.programs().stream().anyMatch(programs::contains)) {
                row.tcs().stream().filter(t -> !tcs.contains(t)).forEach(regression::add);
            }
        }
        ObjectNode out = Json.obj();
        out.put("rule", VERSION);
        out.set("requirements", Json.valueToTree(reqs));
        out.set("screens", Json.valueToTree(designScreens));
        out.set("tcs", Json.valueToTree(tcs));
        out.set("regressionTcs", Json.valueToTree(regression));
        out.set("programs", Json.valueToTree(programs));
        return out;
    }
}
