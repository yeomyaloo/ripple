package com.ripple.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 분석 세션 상태 — work/sessions/{id}.json 으로 저장된다. */
public class Session {
    public String id;
    public String crId;
    public String mode;
    public String specHash;
    public String createdAt;
    public String completedAt;
    public long startedMillis;
    public long durationMillis;
    public String phase;
    public List<String> completedPhases = new ArrayList<>();
    public JsonNode cr;
    public JsonNode intent;
    public JsonNode trace;
    public JsonNode scope;
    public JsonNode improve;
    public JsonNode candidates;
    public JsonNode evidenceLevels;
    public JsonNode artifacts;
    public JsonNode risk;
    public JsonNode effort;
    /** 인프라 영향 정리 (InfraAnalyzer) — 분류(앱·인프라·보안), 서버별 작업 방식·서비스 중단, 앱 결합, 외부 비용. */
    public JsonNode infra;
    /** 작업 일정 (SchedulePlanner) — 단계별 날짜, 운영 반영일, 완료 예정일 범위, 희망일 대비. */
    public JsonNode schedule;
    /** 현장 문서 연결 (ContextLinker) — 연계·배치, 과거 장애, 취약점 공지 대조, 적용 절차·표준. */
    public JsonNode context;
    public JsonNode coherence;
    public JsonNode accuracy;
    public String reportPath;
    public String journalPath;
    public int submissions;
    public Map<String, Integer> rejections = new LinkedHashMap<>();
    public List<String> rejectionLog = new ArrayList<>();
    /** 단계별로 AI 에게 실제로 준 지시문 (PromptComposer 가 조립, 마지막 판). */
    public Map<String, String> prompts = new LinkedHashMap<>();
    /** 담당자 검토·승인 (분석 완료 후). 사람이 바꾼 판정·단가·확인 답변·승인 상태 + 이력. */
    public JsonNode review;

    @JsonIgnore
    public boolean isComplete() {
        return "DONE".equals(phase);
    }

    @JsonIgnore
    public int totalRejections() {
        return rejections.values().stream().mapToInt(Integer::intValue).sum();
    }
}
