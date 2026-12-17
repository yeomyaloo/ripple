package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 작업 일정(기간) — 역할별 공수 ÷ 투입 인원으로 단계 기간을 잡고, 운영 반영은 점검 시간·변경관리위원회·변경 동결 규칙에 맞춰
 * 날짜를 정한다. 공수 최소·최대 두 경우로 완료 예정일 범위를 내고 희망 완료일과 비교한다.
 * 규칙: rules/schedule-rules.yaml + 운영 환경 목록의 maintenance. 영업일(월~금)만 세고 공휴일은 반영하지 않는다(가정).
 */
public final class SchedulePlanner {
    private final Map<String, Object> rules;
    private final Map<String, Object> maintenance;

    /** 이 프로젝트의 운영 반영 절차(승인 회의·점검 시간)가 등록되지 않아 기본값으로 계산하는가 */
    private final boolean procedureAssumed;
    /** 투입 인원·단계 기간이 기본 가정인가 (schedule-rules.yaml 의 assumed) */
    private final boolean teamAssumed;
    static final String CHECK = "[확인 필요]";

    public SchedulePlanner(Map<String, Object> rules, Map<String, Object> maintenance) {
        this.rules = rules;
        this.maintenance = maintenance;
        this.procedureAssumed = Yaml.map(maintenance, "cab").isEmpty() || Yaml.map(maintenance, "regularWindow").isEmpty();
        this.teamAssumed = Boolean.parseBoolean(String.valueOf(rules.get("assumed")));
    }

    private record Step(String name, LocalDate from, LocalDate to, String note) {
    }

    private record Plan(List<Step> steps, List<LocalDate> windows, LocalDate release, LocalDate done, boolean freezeMoved) {
    }

    public ObjectNode plan(JsonNode cr, JsonNode intent, JsonNode risk, JsonNode effort, JsonNode infra) {
        ObjectNode out = Json.obj();
        LocalDate start = date(Json.text(cr, "requestDate"));
        if (start == null) {
            out.put("status", "NONE");
            out.put("note", "요청일이 없어 일정을 계산하지 않았습니다 [확인 필요]");
            return out;
        }
        start = bizOnOrAfter(start);
        boolean isInfra = infra != null && infra.path("isInfra").asBoolean(false);
        String sev = Json.text(intent, "severity");
        boolean emergency = isInfra && sev != null && Yaml.strings(Yaml.map(rules, "release"), "emergency").contains(sev)
                && Json.strings(intent, "changeTypes").contains("SECURITY_PATCH");
        int prodServers = isInfra ? infra.path("prodServers").asInt() : 0;
        boolean prodWork = !isInfra || prodServers > 0 || infra.path("network").toString().contains("\"PRD\"");
        int perWindow = (int) Yaml.num(maintenance, "serversPerWindow", 4);
        int windows = !prodWork ? 0 : Math.max(1, (int) Math.ceil(prodServers / (double) perWindow));

        int newServers = isInfra ? infra.path("prodNewServers").asInt() : 0;
        Plan pMin = scenario(start, effort, risk, true, emergency, windows, isInfra, newServers);
        Plan pMax = scenario(start, effort, risk, false, emergency, windows, isInfra, newServers);
        out.put("start", start.toString());
        out.put("emergency", emergency);
        boolean procedureUsed = procedureAssumed && windows > 0;
        out.put("mode", (emergency ? "긴급 변경 (보안 " + sev + ") — 위원회 대기 없이 평일 야간 작업" : "정기 변경 — 위원회 승인 후 정기 점검 시간")
                + (procedureUsed ? " (기본 가정 " + CHECK + ")" : ""));
        ArrayNode steps = out.putArray("steps");
        for (int i = 0; i < pMax.steps().size(); i++) {
            Step a = pMin.steps().get(i);
            Step b = pMax.steps().get(i);
            ObjectNode o = steps.addObject();
            o.put("name", b.name());
            o.put("fromMin", a.from().toString());
            o.put("toMin", a.to().toString());
            o.put("fromMax", b.from().toString());
            o.put("toMax", b.to().toString());
            o.put("note", b.note());
        }
        ArrayNode w = out.putArray("windows");
        pMin.windows().forEach(d -> w.add(d.toString()));
        ArrayNode wm = out.putArray("windowsMax");
        pMax.windows().forEach(d -> wm.add(d.toString()));
        out.put("windowLabel", emergency ? windowText(maintenance, "emergencyWindow") : windowText(maintenance, "regularWindow"));
        out.put("releaseMin", pMin.release().toString());
        out.put("releaseMax", pMax.release().toString());
        out.put("completionMin", pMin.done().toString());
        out.put("completionMax", pMax.done().toString());
        out.put("calendarDaysMin", ChronoUnit.DAYS.between(start, pMin.done()) + 1);
        out.put("calendarDaysMax", ChronoUnit.DAYS.between(start, pMax.done()) + 1);
        boolean frozen = pMin.freezeMoved() || pMax.freezeMoved();
        out.put("freezeMoved", frozen);
        if (frozen) {
            out.put("freezeNote", "운영 반영일이 변경 동결 기간(" + freezeText() + ")에 걸려 동결 이후로 미룸");
        }
        LocalDate desired = date(Json.text(cr, "desiredDate"));
        String status;
        String note;
        String range = "운영 반영 " + pMin.release() + (pMin.release().equals(pMax.release()) ? "" : " ~ " + pMax.release());
        if (desired == null) {
            status = "NONE";
            note = "희망 완료일 없음 — " + range;
        } else if (!pMax.release().isAfter(desired)) {
            status = "OK";
            note = "희망 완료일(" + desired + ") 안에 반영 — " + range;
        } else if (!pMin.release().isAfter(desired)) {
            status = "TIGHT";
            note = "빠듯함 — 공수가 많으면 희망 완료일(" + desired + ")을 " + ChronoUnit.DAYS.between(desired, pMax.release()) + "일 넘김 ("
                    + range + ")" + (frozen ? " · 변경 동결에 걸리면 동결 이후로 밀림" : "");
        } else {
            status = "LATE";
            note = "희망 완료일(" + desired + ")보다 최소 " + ChronoUnit.DAYS.between(desired, pMin.release()) + "일 늦음 — " + range
                    + (emergency ? "" : (frozen ? " · 변경 동결" : "") + " (긴급 변경·범위 분할·희망일 조정 협의 필요)");
        }
        if (desired != null) {
            out.put("desiredDate", desired.toString());
        }
        List<String> assumed = new ArrayList<>();
        if (procedureUsed) {
            assumed.add("운영 반영 절차");
        }
        if (teamAssumed) {
            assumed.add("투입 인원");
        }
        if (!assumed.isEmpty()) {
            note += " · " + String.join("·", assumed) + (assumed.get(assumed.size() - 1).endsWith("절차") ? "는" : "은") + " 기본 가정 " + CHECK;
            ArrayNode a = out.putArray("assumed");
            assumed.forEach(a::add);
        }
        out.put("status", status);
        out.put("note", note);
        ArrayNode basis = out.putArray("basis");
        if (procedureUsed) {
            basis.add(CHECK + " 이 프로젝트의 운영 반영 절차(승인 회의 요일·사전 공지 기간·점검 시간)가 등록되어 있지 않아 기본 가정으로 계산했습니다 — 반영일·완료일은 참고용입니다."
                    + " 운영 환경 목록(project.yaml 의 infra → inventory.yaml 의 maintenance)에 실제 절차를 적으면 그대로 계산합니다");
        }
        basis.add("시작 = 요청일(" + start + "), 영업일(월~금)만 계산 · 공휴일 미반영(가정)");
        basis.add("단계 기간 = 역할 공수 ÷ 투입 인원 " + Yaml.map(rules, "team") + " (올림)"
                + (teamAssumed ? " — 투입 인원은 기본 가정 " + CHECK + " (ripple-spec/rules/schedule-rules.yaml 의 team 을 이 프로젝트 인원으로 고치고 assumed 를 false 로)" : ""));
        basis.add(emergency ? "운영 반영 = 긴급 승인 후 평일 야간 " + windowText(maintenance, "emergencyWindow")
                : "운영 반영 = " + (procedureUsed ? "승인 회의(" : "변경관리위원회(") + label(dow(Yaml.str(Yaml.map(maintenance, "cab"), "day"), DayOfWeek.THURSDAY)) + "요일) 승인 → 사전 공지 "
                + (int) Yaml.num(maintenance, "noticeDays", 3) + "영업일 → 정기 점검 시간 " + windowText(maintenance, "regularWindow")
                + (procedureUsed ? (Yaml.map(maintenance, "regularWindow").isEmpty() ? "일요일" : "") + " — 기본 가정 " + CHECK : ""));
        if (windows > 1) {
            basis.add("운영 서버 " + prodServers + "대 ÷ 점검 1회당 " + perWindow + "대 → 점검 " + windows + "회");
        }
        return out;
    }

    private Plan scenario(LocalDate start, JsonNode effort, JsonNode risk, boolean min, boolean emergency, int windows, boolean isInfra,
                          int newServers) {
        Map<String, Object> team = Yaml.map(rules, "team");
        Map<String, Object> st = Yaml.map(rules, "steps");
        List<Step> steps = new ArrayList<>();
        double[] planDays = Yaml.range(Yaml.map(st, "plan"), "days");
        LocalDate cur = start;
        Step plan = span(Yaml.str(Yaml.map(st, "plan"), "name"), cur, (int) (min ? planDays[0] : planDays[1]), "영향 분석·작업 계획·되돌리기 계획");
        steps.add(plan);
        cur = nextBiz(plan.to());
        if (newServers > 0 && !Yaml.map(st, "provisioning").isEmpty()) {
            double[] pd = Yaml.range(Yaml.map(st, "provisioning"), "days");
            Step p = span(Yaml.str(Yaml.map(st, "provisioning"), "name"), cur, (int) (min ? pd[0] : pd[1]), "신규 서버 " + newServers
                    + "대 — 가상머신·OS 구독 발주 (고객사)");
            steps.add(p);
            cur = nextBiz(p.to());
        }
        boolean parallel = emergency && Boolean.parseBoolean(String.valueOf(st.get("emergencyParallel")));
        LocalDate prepStart = cur;
        LocalDate prepEnd = null;
        double dev = roleMd(effort, "DEV", min);
        double qa = roleMd(effort, "QA", min);
        double inf = roleMd(effort, "INFRA", min);
        JsonNode off = effort.path("offHours");
        double prdInfra = off.isMissingNode() ? 0 : off.path(min ? "min" : "max").asDouble();
        double infNonPrd = Math.max(0, inf - prdInfra);
        if (dev > 0) {
            Step s = span(isInfra ? "앱 수정·재빌드" : "개발", parallel ? prepStart : cur, days(dev, team, "DEV"), "개발 " + fmt(dev) + " MD ÷ "
                    + n(team, "DEV") + "명" + (parallel ? " (긴급 — 겹쳐 진행)" : ""));
            steps.add(s);
            prepEnd = later(prepEnd, s.to());
            cur = parallel ? cur : nextBiz(s.to());
        }
        if (infNonPrd > 0) {
            Step s = span("개발·검증 환경 적용", parallel ? prepStart : cur, days(infNonPrd, team, "INFRA"), "인프라 " + fmt(infNonPrd)
                    + " MD (운영 작업분 제외) ÷ " + n(team, "INFRA") + "명" + (parallel ? " (긴급 — 겹쳐 진행)" : ""));
            steps.add(s);
            prepEnd = later(prepEnd, s.to());
            cur = parallel ? cur : nextBiz(s.to());
        }
        if (qa > 0) {
            Step s = span("시험", parallel ? prepStart : cur, days(qa, team, "QA"), "테스트 " + fmt(qa) + " MD ÷ " + n(team, "QA") + "명"
                    + (parallel ? " (긴급 — 겹쳐 진행)" : ""));
            steps.add(s);
            prepEnd = later(prepEnd, s.to());
            cur = parallel ? cur : nextBiz(s.to());
        }
        if (parallel && prepEnd != null) {
            cur = nextBiz(prepEnd);
        }
        List<LocalDate> wins = new ArrayList<>();
        boolean moved = false;
        LocalDate last = prepEnd != null ? prepEnd : steps.get(steps.size() - 1).to();
        if (windows > 0) {
            LocalDate approved;
            LocalDate first;
            if (emergency) {
                approved = cur;
                steps.add(new Step("긴급 변경 승인", approved, approved, "변경관리위원회 긴급 승인"));
                first = addBiz(approved, (int) Yaml.num(maintenance, "emergencyNoticeDays", 1));
            } else {
                DayOfWeek cab = dow(Yaml.str(Yaml.map(maintenance, "cab"), "day"), DayOfWeek.THURSDAY);
                approved = onOrAfter(cur, cab);
                steps.add(new Step(procedureAssumed ? "변경 승인" : "변경관리위원회 승인", approved, approved,
                        procedureAssumed ? "승인 회의 " + label(cab) + "요일로 가정 " + CHECK : "정기 위원회 (" + label(cab) + "요일)"));
                LocalDate notice = addBiz(approved, (int) Yaml.num(maintenance, "noticeDays", 3));
                DayOfWeek win = dow(Yaml.str(Yaml.map(maintenance, "regularWindow"), "day"), DayOfWeek.SUNDAY);
                first = onOrAfter(notice, win);
                LocalDate[] fz = freezeContaining(first);
                if (fz != null) {
                    first = onOrAfter(fz[1].plusDays(1), win);
                    moved = true;
                }
            }
            for (int i = 0; i < windows; i++) {
                wins.add(emergency ? addBiz(first, i) : first.plusWeeks(i));
            }
            LocalDate lastWin = wins.get(wins.size() - 1);
            steps.add(new Step("운영 반영", wins.get(0), lastWin, (emergency ? "평일 야간 " + windowText(maintenance, "emergencyWindow")
                    : "정기 점검 " + windowText(maintenance, "regularWindow")
                    + (procedureAssumed && !emergency ? (Yaml.map(maintenance, "regularWindow").isEmpty() ? "일요일로 가정 " : "가정 ") + CHECK : ""))
                    + (windows > 1 ? " × " + windows + "회" : "")
                    + (moved ? " · 변경 동결로 연기" : "")));
            last = lastWin;
        }
        int stab = (int) Yaml.num(Yaml.map(Yaml.map(st, "stabilize"), "days"), risk == null ? "LOW" : risk.path("level").asText("LOW"), 1);
        Step s = span(Yaml.str(Yaml.map(st, "stabilize"), "name"), nextBiz(last), stab, "위험도 " + (risk == null ? "-" : risk.path("level").asText())
                + " → " + stab + "영업일");
        steps.add(s);
        return new Plan(steps, wins, last, s.to(), moved);
    }

    // ------------------------------------------------------------------ 보조

    private static LocalDate later(LocalDate a, LocalDate b) {
        return a == null || b.isAfter(a) ? b : a;
    }

    private static double roleMd(JsonNode effort, String id, boolean min) {
        for (JsonNode r : effort.path("roles")) {
            if (id.equals(r.path("id").asText())) {
                return r.path(min ? "min" : "max").asDouble();
            }
        }
        return 0;
    }

    private static int n(Map<String, Object> team, String role) {
        return Math.max(1, (int) Yaml.num(team, role, 1));
    }

    private static int days(double md, Map<String, Object> team, String role) {
        return Math.max(1, (int) Math.ceil(md / n(team, role) - 1e-9));
    }

    private static Step span(String name, LocalDate from, int bizDays, String note) {
        LocalDate f = bizOnOrAfter(from);
        return new Step(name, f, addBiz(f, Math.max(1, bizDays) - 1), note);
    }

    static LocalDate bizOnOrAfter(LocalDate d) {
        LocalDate x = d;
        while (x.getDayOfWeek() == DayOfWeek.SATURDAY || x.getDayOfWeek() == DayOfWeek.SUNDAY) {
            x = x.plusDays(1);
        }
        return x;
    }

    static LocalDate nextBiz(LocalDate d) {
        return bizOnOrAfter(d.plusDays(1));
    }

    static LocalDate addBiz(LocalDate d, int n) {
        LocalDate x = bizOnOrAfter(d);
        for (int i = 0; i < n; i++) {
            x = nextBiz(x);
        }
        return x;
    }

    private static LocalDate onOrAfter(LocalDate d, DayOfWeek w) {
        LocalDate x = d;
        while (x.getDayOfWeek() != w) {
            x = x.plusDays(1);
        }
        return x;
    }

    private LocalDate[] freezeContaining(LocalDate d) {
        for (Object f : Yaml.list(maintenance, "freeze")) {
            LocalDate a = date(Yaml.str(f, "from"));
            LocalDate b = date(Yaml.str(f, "to"));
            if (a != null && b != null && !d.isBefore(a) && !d.isAfter(b)) {
                return new LocalDate[] {a, b};
            }
        }
        return null;
    }

    private String freezeText() {
        List<String> out = new ArrayList<>();
        for (Object f : Yaml.list(maintenance, "freeze")) {
            out.add(Yaml.str(f, "from") + "~" + Yaml.str(f, "to"));
        }
        return String.join(", ", out);
    }

    private static DayOfWeek dow(String s, DayOfWeek def) {
        if (s == null) {
            return def;
        }
        return switch (s.toUpperCase()) {
            case "MON" -> DayOfWeek.MONDAY;
            case "TUE" -> DayOfWeek.TUESDAY;
            case "WED" -> DayOfWeek.WEDNESDAY;
            case "THU" -> DayOfWeek.THURSDAY;
            case "FRI" -> DayOfWeek.FRIDAY;
            case "SAT" -> DayOfWeek.SATURDAY;
            case "SUN" -> DayOfWeek.SUNDAY;
            default -> def;
        };
    }

    private static String label(DayOfWeek d) {
        return switch (d) {
            case MONDAY -> "월";
            case TUESDAY -> "화";
            case WEDNESDAY -> "수";
            case THURSDAY -> "목";
            case FRIDAY -> "금";
            case SATURDAY -> "토";
            default -> "일";
        };
    }

    private static String windowText(Map<String, Object> m, String key) {
        Map<String, Object> w = Yaml.map(m, key);
        if (w.isEmpty()) {
            return "";
        }
        String day = Yaml.str(w, "day");
        return (day == null ? "" : label(dow(day, DayOfWeek.SUNDAY)) + " ") + Yaml.str(w, "start") + "~" + Yaml.str(w, "end");
    }

    static LocalDate date(String s) {
        try {
            return s == null || s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String fmt(double v) {
        return String.format("%.2f", v);
    }
}
