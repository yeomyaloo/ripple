package com.ripple.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.ingest.DocParser;
import com.ripple.ingest.Ingestor;
import com.ripple.knowledge.KnowledgeDoc;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.List;
import java.util.Map;

/**
 * 대시보드 '지식 문서' 화면용 API — 파일 올리기·읽기 결과·승인·검색해 보기.
 * 지식 검색(RAG)에 들어가는 문서는 사람이 승인한 것뿐 (올리자마자 들어가지 않음).
 */
final class KnowledgeApi {
    private final RippleEngine engine;

    KnowledgeApi(RippleEngine engine) {
        this.engine = engine;
    }

    /** 목록 — 종류별 수, 수집 문서(읽기 상태 포함), 형식 오류. */
    JsonNode list() {
        KnowledgeIndex ix = engine.knowledge();
        ObjectNode o = Json.obj();
        o.put("total", ix.all().size());
        o.put("indexed", ix.indexed().size());
        o.set("byType", Json.valueToTree(ix.countByType()));
        ObjectNode names = o.putObject("typeNames");
        Map<String, Object> types = Yaml.map(engine.spec.knowledgeSchema, "types");
        types.forEach((k, v) -> names.put(k, Yaml.str(Yaml.map(types, k), "name")));
        o.set("ingestTypes", Json.valueToTree(engine.ingestor().ingestibleTypes()));
        o.set("accept", Json.valueToTree(DocParser.ACCEPTED));
        o.put("maxMegabytes", DocParser.MAX_BYTES >> 20);
        ArrayNode docs = o.putArray("docs");
        for (KnowledgeDoc d : ix.all()) {
            ObjectNode x = docs.addObject();
            x.put("id", d.id);
            x.put("type", d.type);
            x.put("status", d.status);
            x.put("title", d.title);
            x.put("path", d.path);
            x.put("updated", String.valueOf(d.meta.getOrDefault("updated", "")));
            x.put("ingested", d.source() != null);
            if (d.source() != null) {
                x.put("source", d.source());
                x.put("format", String.valueOf(d.meta.getOrDefault("format", "")));
                x.put("pages", d.number("pages") == null ? 0 : d.number("pages").intValue());
                Map<String, Object> parse = Yaml.map(d.meta, "parse");
                x.put("parseStatus", Yaml.str(parse, "status"));
                x.put("chars", (int) Yaml.num(parse, "chars", 0));
                x.put("broken", Yaml.num(parse, "broken", 0));
                x.put("removed", (int) Yaml.num(parse, "removed", 0));
                x.set("warnings", Json.valueToTree(Yaml.strings(d.meta, "parseWarnings")));
                x.put("hasOriginal", engine.ingestor().original(d.id) != null);
            }
        }
        o.set("errors", Json.valueToTree(ix.errors()));
        return o;
    }

    /** 문서 하나 — 머리말 + 본문(줄 번호·원본 위치). */
    JsonNode doc(String id) {
        KnowledgeDoc d = engine.knowledge().get(id);
        if (d == null) {
            throw new IllegalArgumentException("지식 문서가 없습니다: " + id);
        }
        ObjectNode o = Json.obj();
        o.put("id", d.id);
        o.put("title", d.title);
        o.put("type", d.type);
        o.put("status", d.status);
        o.put("path", d.path);
        o.put("source", d.source());
        ArrayNode lines = o.putArray("lines");
        int max = Math.min(d.lines.size(), d.bodyStartLine - 1 + 1500);
        for (int i = d.bodyStartLine - 1; i < max; i++) {
            String t = d.lines.get(i);
            if (KnowledgeDoc.isMeta(t) && t.startsWith("<!--")) {
                continue;
            }
            ObjectNode l = lines.addObject();
            l.put("n", i + 1);
            l.put("text", t);
            String src = d.sourceAt(i + 1);
            if (src != null) {
                l.put("source", src);
            }
        }
        o.put("truncated", d.lines.size() > max);
        return o;
    }

    /** 검색해 보기 — 결과마다 근거 줄·원문·원본 위치. 승인한 문서만 나온다. */
    JsonNode search(String q, String type, int k) {
        if (q == null || q.isBlank()) {
            throw new IllegalArgumentException("찾을 말을 넣어 주세요");
        }
        ObjectNode o = Json.obj();
        o.put("query", q);
        ArrayNode arr = o.putArray("results");
        List<KnowledgeIndex.Hit> hits = engine.knowledge().search(q, type == null || type.isBlank() ? null : type, Math.max(1, Math.min(20, k)));
        double top = hits.isEmpty() ? 0 : hits.get(0).score();
        int dropped = 0;
        for (KnowledgeIndex.Hit h : hits) {
            // 화면용: 1위의 25% 미만이거나 숫자 한두 개만 겹친 결과는 '관련 낮음'으로 접는다 (엔진 검색 결과는 그대로)
            boolean weak = h.score() < top * 0.25 || h.matched().stream().allMatch(t -> t.matches("\\d+"));
            if (weak) {
                dropped++;
                continue;
            }
            ObjectNode x = arr.addObject();
            x.put("docId", h.doc().id);
            x.put("type", h.doc().type);
            x.put("title", h.doc().title);
            x.put("score", h.score());
            x.put("evidence", h.evidence());
            x.put("quote", h.quote());
            if (h.source() != null) {
                x.put("source", h.source());
            }
            x.set("matched", Json.valueToTree(h.matched()));
        }
        o.put("hiddenWeak", dropped);
        return o;
    }

    JsonNode ingest(String name, byte[] data, String type, boolean approve, String title) {
        Ingestor.Result r = engine.ingestor().ingest(name, data, new Ingestor.Options(type, approve, title));
        if (r.saved() || r.duplicate()) {
            engine.reloadKnowledge();
        }
        engine.decisions().record(DashboardServer.nowText(), "knowledge", "KNOWLEDGE", "INGEST", name,
                r.status() + (r.docId() == null ? "" : " " + r.docId()), data.length + " bytes");
        return Json.valueToTree(r);
    }

    JsonNode setStatus(String id, String status) {
        engine.ingestor().setStatusById(id, status);
        engine.reloadKnowledge();
        engine.decisions().record(DashboardServer.nowText(), "knowledge", "KNOWLEDGE", "approved".equals(status) ? "APPROVE" : "DRAFT", id, "", "");
        ObjectNode o = Json.obj();
        o.put("id", id);
        o.put("status", status);
        return o;
    }

    JsonNode remove(String id) {
        var dest = engine.ingestor().remove(id);
        engine.reloadKnowledge();
        engine.decisions().record(DashboardServer.nowText(), "knowledge", "KNOWLEDGE", "REMOVE", id, "", String.valueOf(dest.getFileName()));
        ObjectNode o = Json.obj();
        o.put("id", id);
        o.put("removed", true);
        return o;
    }

    static List<String> statuses() {
        return List.of("approved", "draft");
    }
}
