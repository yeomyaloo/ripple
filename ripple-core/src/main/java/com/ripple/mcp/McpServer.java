package com.ripple.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * MCP stdio 서버 (채팅 모드). 줄 단위 JSON-RPC 2.0 — initialize, tools/list, tools/call, ping.
 * API 키 없이 Claude 데스크톱/Claude Code 에서 하네스를 그대로 쓴다. 로그는 stderr 로만.
 */
public final class McpServer {
    public static final String DEFAULT_PROTOCOL = "2024-11-05";
    private final RippleTools tools;
    private final String version;

    public McpServer(RippleTools tools, String version) {
        this.tools = tools;
        this.version = version;
    }

    public void run(InputStream in, OutputStream outStream) throws java.io.IOException {
        PrintStream out = new PrintStream(outStream, true, StandardCharsets.UTF_8);
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode resp;
            try {
                resp = handle(Json.parse(line));
            } catch (RuntimeException e) {
                ObjectNode err = Json.obj();
                err.put("jsonrpc", "2.0");
                err.putNull("id");
                ObjectNode eo = err.putObject("error");
                eo.put("code", -32700);
                eo.put("message", e.getMessage());
                resp = err;
            }
            if (resp != null) {
                out.println(Json.compact(resp));
                out.flush();
            }
        }
    }

    /** 요청 하나 처리. 알림(id 없음)은 null. */
    public JsonNode handle(JsonNode req) {
        String method = Json.text(req, "method");
        JsonNode id = req.get("id");
        if (id == null || id.isNull()) {
            return null;
        }
        ObjectNode resp = Json.obj();
        resp.put("jsonrpc", "2.0");
        resp.set("id", id);
        JsonNode params = req.path("params");
        switch (method == null ? "" : method) {
            case "initialize" -> {
                ObjectNode result = resp.putObject("result");
                String pv = Json.text(params, "protocolVersion");
                result.put("protocolVersion", pv == null ? DEFAULT_PROTOCOL : pv);
                result.putObject("capabilities").putObject("tools");
                ObjectNode info = result.putObject("serverInfo");
                info.put("name", "ripple");
                info.put("version", version);
                result.put("instructions", "Ripple CR 영향도 분석 하네스. ripple_list_crs → ripple_start_session → "
                        + "ripple_get_status 의 instruction 대로 단계별 ripple_submit. 근거 없는 내용은 지어내지 마세요.");
            }
            case "ping" -> resp.putObject("result");
            case "tools/list" -> {
                ArrayNode list = Json.arr();
                for (JsonNode d : tools.definitions()) {
                    list.add(d);
                }
                resp.putObject("result").set("tools", list);
            }
            case "tools/call" -> {
                String name = Json.text(params, "name");
                JsonNode args = params.has("arguments") ? params.get("arguments") : Json.obj();
                JsonNode r = tools.call(name, args);
                ObjectNode result = resp.putObject("result");
                ArrayNode content = result.putArray("content");
                ObjectNode text = content.addObject();
                text.put("type", "text");
                text.put("text", Json.pretty(r));
                boolean isError = r.has("error") || (r.has("accepted") && !r.path("accepted").asBoolean());
                result.put("isError", isError);
            }
            default -> {
                ObjectNode e = resp.putObject("error");
                e.put("code", -32601);
                e.put("message", "지원하지 않는 메서드: " + method);
            }
        }
        return resp;
    }
}
