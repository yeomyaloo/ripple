package com.ripple.engine;

import java.util.ArrayList;
import java.util.List;

/** 제출 결과 — 거부면 errors 를 에이전트에게 그대로 돌려준다. */
public class SubmitResult {
    public String sessionId;
    public boolean accepted;
    public List<String> errors = new ArrayList<>();
    public List<String> warnings = new ArrayList<>();
    public String phase;
    public String nextPhase;
    public boolean completed;
    public String instruction;
    public String reportPath;

    static SubmitResult reject(Session s, List<String> errors) {
        SubmitResult r = new SubmitResult();
        r.sessionId = s.id;
        r.accepted = false;
        r.errors.addAll(errors);
        r.phase = s.phase;
        r.nextPhase = s.phase;
        return r;
    }
}
