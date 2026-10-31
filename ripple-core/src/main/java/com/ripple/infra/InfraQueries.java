package com.ripple.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.graph.GraphQueries;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 인프라 영향 후보 — INTENT(인프라 구성요소·환경·변경유형·키워드)로 운영 환경 구성 목록에서 뽑는다.
 * 필수 후보: 바꿀 구성요소, 그 구성요소가 설치된 대상 환경의 서버, 앱 쪽 버전 지정 위치(앱 결합 구성요소).
 * 참고 후보: 키워드가 맞는 방화벽 정책, 증설 역할의 운영 서버를 설정에서 참조하는 구성요소.
 */
public final class InfraQueries {
    public static final Set<String> INFRA_TYPES = Set.of("SECURITY_PATCH", "INFRA_UPGRADE", "INFRA_CONFIG", "NETWORK_POLICY",
            "INFRA_CAPACITY");

    private final InfraIndex infra;

    public InfraQueries(InfraIndex infra) {
        this.infra = infra;
    }

    public static boolean isInfra(JsonNode intent) {
        if (intent == null) {
            return false;
        }
        for (String t : Json.strings(intent, "changeTypes")) {
            if (INFRA_TYPES.contains(t)) {
                return true;
            }
        }
        return intent.path("infraComponents").size() > 0;
    }

    /** 대상 구성요소 — INTENT 에 적힌 ID, 없으면 키워드·외부 연계 낱말로 별칭 매칭(설정 변경·패치·업그레이드만). */
    public Set<String> targetComponents(JsonNode intent) {
        Set<String> out = new LinkedHashSet<>();
        for (String id : Json.strings(intent, "infraComponents")) {
            if (infra.components.containsKey(id)) {
                out.add(id);
            }
        }
        List<String> types = Json.strings(intent, "changeTypes");
        boolean componentWork = types.contains("SECURITY_PATCH") || types.contains("INFRA_UPGRADE") || types.contains("INFRA_CONFIG");
        if (out.isEmpty() && componentWork) {
            infra.componentsMatching(String.join(" ", Json.strings(intent, "keywords"))).forEach(c -> out.add(c.id()));
        }
        return out;
    }

    public List<GraphQueries.Candidate> candidates(JsonNode intent) {
        Map<String, GraphQueries.Candidate> out = new LinkedHashMap<>();
        if (!infra.present() || !isInfra(intent)) {
            return new ArrayList<>();
        }
        List<String> envs = Json.strings(intent, "environments");
        List<String> types = Json.strings(intent, "changeTypes");
        for (String cid : targetComponents(intent)) {
            InfraIndex.Component c = infra.components.get(cid);
            add(out, "components:" + cid, true, "바꿀 구성요소 " + c.name() + " " + c.version() + " (지원 종료 " + c.eos() + ")",
                    infra.evidence("COMPONENT", cid));
            for (InfraIndex.Server s : infra.serversWith(cid, envs)) {
                add(out, "servers:" + s.id(), true, cid + " 설치 서버 (" + s.env() + " " + s.role() + ", "
                        + (s.redundant() ? "이중화" : s.hasReplica() ? "대기 서버 있음" : "단독") + ")", infra.evidence("SERVER", s.id()));
            }
            if (c.appCoupled() && c.appFile() != null) {
                String file = c.appFile().substring(0, c.appFile().lastIndexOf(':'));
                add(out, "sources:" + file, true, "앱 쪽 버전 지정 (" + cid + " — 재빌드 필요)", c.appFile());
            }
        }
        String words = (String.join(" ", Json.strings(intent, "keywords")) + " " + String.join(" ", Json.strings(intent, "externalSystems")))
                .toLowerCase(Locale.ROOT);
        if (types.contains("NETWORK_POLICY") || types.contains("INFRA_CAPACITY")) {
            for (InfraIndex.NetRule r : infra.network.values()) {
                if ((envs.isEmpty() || envs.contains(r.env())) && hits(words, r.purpose() + " " + r.to() + " " + r.from())) {
                    add(out, "network:" + r.id(), false, "방화벽 정책 일치 (" + r.purpose() + ")", infra.evidence("NETWORK", r.id()));
                }
            }
        }
        if (types.contains("INFRA_CAPACITY")) {
            for (InfraIndex.Server s : infra.servers.values()) {
                if (!"PRD".equals(s.env()) || s.role() == null || !hits(words, s.role())) {
                    continue;
                }
                for (InfraIndex.NetRule r : infra.network.values()) {
                    if ("PRD".equals(r.env()) && (r.from().equals(s.id()) || r.to().equals(s.id())
                            || (s.group() != null && (r.from().equals(s.group()) || r.to().equals(s.group()))))) {
                        add(out, "network:" + r.id(), false, "증설 역할(" + s.role() + ")이 출발·도착인 정책 — 새 서버 주소 추가 확인",
                                infra.evidence("NETWORK", r.id()));
                    }
                }
                for (String[] ref : configRefs(s.host())) {
                    add(out, "components:" + ref[0], false, "설정이 " + s.host() + " 를 참조 — 새 서버 등록 확인", ref[1]);
                    for (InfraIndex.Server holder : infra.serversWith(ref[0], List.of("PRD"))) {
                        add(out, "servers:" + holder.id(), false, ref[0] + " 설정 반영 서버", infra.evidence("SERVER", holder.id()));
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    private static boolean hits(String words, String hay) {
        String h = hay == null ? "" : hay.toLowerCase(Locale.ROOT);
        for (String w : words.split("[\\s,()]+")) {
            if (w.length() >= 2 && h.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** 설정 파일에서 호스트 이름을 참조하는 줄 → [구성요소 ID, "경로:줄"]. */
    private List<String[]> configRefs(String host) {
        List<String[]> out = new ArrayList<>();
        if (host == null) {
            return out;
        }
        for (InfraIndex.Component c : infra.components.values()) {
            if (c.config() == null) {
                continue;
            }
            Path f = infra.root.resolve(c.config());
            if (!Files.isRegularFile(f)) {
                continue;
            }
            List<String> lines = Files2.lines(f);
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(host)) {
                    out.add(new String[] {c.id(), c.config() + ":" + (i + 1)});
                    break;
                }
            }
        }
        return out;
    }

    private static void add(Map<String, GraphQueries.Candidate> out, String key, boolean enforced, String reason, String evidence) {
        GraphQueries.Candidate c = out.computeIfAbsent(key, GraphQueries.Candidate::new);
        c.enforced |= enforced;
        if (!c.reasons.contains(reason)) {
            c.reasons.add(reason);
        }
        if (c.evidence == null) {
            c.evidence = evidence;
        }
    }

    /** 설정 파일 목록 (도구 안내용). */
    public List<String> configFiles() {
        List<String> out = new ArrayList<>();
        if (infra.root == null) {
            return out;
        }
        try (Stream<Path> s = Files.walk(infra.root)) {
            s.filter(Files::isRegularFile).map(p -> Files2.slash(infra.root.relativize(p))).sorted().forEach(out::add);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return out;
    }
}
