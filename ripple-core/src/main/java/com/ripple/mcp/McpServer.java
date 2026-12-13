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
 * MCP stdio 서버 (채팅 모드). 줄 단위 JSON-RPC 2.0 — initialize, tools/list, tools/call, prompts/list, prompts/get, ping.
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

    /**
     * 준비 안 된 폴더에서 뜬 서버 — 분석 도구 대신 '무엇이 없고 어떻게 준비하는지' 알려 주는 도구 하나만 내준다.
     * 다른 프로젝트를 몰래 분석하지 않는다.
     */
    public static void runSetupHelp(java.nio.file.Path root, String version, InputStream in, OutputStream outStream) throws java.io.IOException {
        String help = setupHelp(root);
        PrintStream out = new PrintStream(outStream, true, StandardCharsets.UTF_8);
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode req;
            try {
                req = Json.parse(line);
            } catch (RuntimeException e) {
                continue;
            }
            JsonNode id = req.get("id");
            if (id == null || id.isNull()) {
                continue;
            }
            ObjectNode resp = Json.obj();
            resp.put("jsonrpc", "2.0");
            resp.set("id", id);
            String method = Json.text(req, "method");
            switch (method == null ? "" : method) {
                case "initialize" -> {
                    ObjectNode result = resp.putObject("result");
                    String pv = Json.text(req.path("params"), "protocolVersion");
                    result.put("protocolVersion", pv == null ? DEFAULT_PROTOCOL : pv);
                    result.putObject("capabilities").putObject("tools");
                    ObjectNode info = result.putObject("serverInfo");
                    info.put("name", "ripple");
                    info.put("version", version);
                    result.put("instructions", "Ripple(리플)은 이 폴더에서 아직 쓸 수 없습니다. 사용자가 변경요청 분석이나 산출물을 요청하면 ripple_setup_help 를 불러 이유와 준비 방법을 그대로 전하세요.");
                }
                case "tools/list" -> {
                    ObjectNode t = resp.putObject("result").putArray("tools").addObject();
                    t.put("name", "ripple_setup_help");
                    t.put("description", "이 폴더에서 리플을 쓸 수 없는 이유와 준비 방법을 돌려준다.");
                    ObjectNode schema = t.putObject("inputSchema");
                    schema.put("type", "object");
                    schema.putObject("properties");
                }
                case "tools/call" -> {
                    ObjectNode result = resp.putObject("result");
                    result.putArray("content").addObject().put("type", "text").put("text", help);
                    result.put("isError", !"ripple_setup_help".equals(Json.text(req.path("params"), "name")));
                }
                case "ping" -> resp.putObject("result");
                case "prompts/list" -> resp.putObject("result").putArray("prompts");
                default -> {
                    ObjectNode eo = resp.putObject("error");
                    eo.put("code", -32601);
                    eo.put("message", "지원하지 않는 메서드: " + method);
                }
            }
            out.println(Json.compact(resp));
            out.flush();
        }
    }

    static String setupHelp(java.nio.file.Path root) {
        return String.join("\n",
                "이 폴더는 리플 프로젝트가 아닙니다: " + root,
                "리플은 프로젝트마다 분석 설정(ripple-spec 폴더)·기준 산출물·소스 경로가 준비되어 있어야 합니다. 이 폴더와 그 위 폴더에서 ripple-spec 을 찾지 못했습니다.",
                "",
                "쓰는 방법",
                "1. 준비된 프로젝트 폴더에서 AI 도구를 여세요. 리플이 그 폴더를 자동으로 찾습니다.",
                "2. 다른 폴더에서 열어야 하면 환경변수 RIPPLE_ROOT 에 준비된 프로젝트 폴더 경로를 넣고 AI 도구를 다시 시작하세요.",
                "3. 아직 준비된 프로젝트가 없으면 만드세요: `java -jar <ripple.jar> init <프로젝트 폴더> --name <이름> --source <소스 폴더>` — 설정을 놓고 소스 위치를 찾아 적습니다. 사용자에게 폴더·이름·소스 경로를 물어 확인한 뒤 실행하세요. 대시보드의 '새 프로젝트 만들기' 로도 됩니다.",
                "",
                "준비되기 전에는 분석을 하지 않습니다. 분석 결과를 지어내지 마세요.");
    }

    static final String PROMPT_NAME = "analyze_change";

    /** Claude 에게 주는 서버 안내 — 사용자가 리플을 몰라도 변경 요청을 말하면 리플을 쓰게. */
    static final String INSTRUCTIONS = String.join("\n",
            "Ripple(리플)은 변경요청(CR) 영향도 분석 하네스입니다.",
            "- 사용자가 기능·화면·코드값·정책값을 바꾸고 싶다고 말하거나 '어디가 바뀌는지', '영향 범위', '공수', '유상인지' 를 물으면 리플을 쓰세요.",
            "- CR 번호(CR-001 형식)가 있으면 ripple_start_session(crId), 없으면 사용자 문장 그대로 ripple_start_session(request) — 하네스가 요청서 초안을 만듭니다.",
            "- 분석을 시작할 때 ripple_open_dashboard 를 한 번 불러 화면 주소를 사용자에게 알려 주세요. 진행이 화면에 실시간으로 보입니다. 사용자가 '화면 켜 줘'라고 해도 이 도구를 부릅니다.",
            "- 이후 각 응답의 instruction 대로 단계별 ripple_submit. instruction 에는 이번 CR 에 맞춘 후보·요구사항 원문·과거 사례가 이미 들어 있습니다.",
            "- 거부되면 사유를 읽고 고쳐 다시 제출. 근거 없는 내용은 지어내지 말고 [확인 필요] 로 남기세요.",
            "- 끝나면 ripple_get_report 로 분석서를 받아 사용자에게 요약해 주세요.");

    /** 시작 문구 — MCP 프롬프트 메뉴와 대시보드 '복사' 버튼이 같은 문장을 쓴다. */
    public static String startPrompt(String request) {
        String r = request == null ? "" : request.strip();
        boolean isId = r.matches("CR-\\d{3}");
        return "리플(ripple MCP)로 아래 변경 요청의 영향도를 분석해 줘.\n\n"
                + (isId ? "CR 번호: " + r + " → ripple_start_session(crId=\"" + r + "\")"
                        : "요청: " + r + "\n→ ripple_start_session(request=위 문장 그대로)")
                + "\n\n각 단계 instruction 을 따라 ripple_submit 으로 제출하고, 거부되면 사유대로 고쳐 다시 내. "
                + "끝나면 ripple_get_report 로 분석서를 받아 영향 범위·계약 범위·위험도·참고 소요·확인 필요 사항을 요약해 줘.";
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
                ObjectNode caps = result.putObject("capabilities");
                caps.putObject("tools");
                caps.putObject("prompts");
                ObjectNode info = result.putObject("serverInfo");
                info.put("name", "ripple");
                info.put("version", version);
                result.put("instructions", INSTRUCTIONS);
            }
            case "prompts/list" -> {
                ArrayNode list = resp.putObject("result").putArray("prompts");
                ObjectNode pr = list.addObject();
                pr.put("name", PROMPT_NAME);
                pr.put("title", "리플: 변경 영향 분석");
                pr.put("description", "바꾸고 싶은 내용을 한두 문장으로 적으면 영향 범위·계약 범위·위험도·소요 근거를 분석합니다. CR 번호·양식 몰라도 됩니다.");
                ArrayNode a = pr.putArray("arguments");
                ObjectNode arg = a.addObject();
                arg.put("name", "request");
                arg.put("description", "무엇을 어떻게 바꾸고 싶은지 (예: 골드 위에 VIP 등급을 하나 더 만들고 싶어요) 또는 CR 번호(CR-001)");
                arg.put("required", true);
            }
            case "prompts/get" -> {
                if (!PROMPT_NAME.equals(Json.text(params, "name"))) {
                    ObjectNode e = resp.putObject("error");
                    e.put("code", -32602);
                    e.put("message", "없는 프롬프트: " + Json.text(params, "name"));
                    break;
                }
                String request = Json.text(params.path("arguments"), "request");
                ObjectNode result = resp.putObject("result");
                result.put("description", "리플 변경 영향 분석");
                ObjectNode msg = result.putArray("messages").addObject();
                msg.put("role", "user");
                ObjectNode c = msg.putObject("content");
                c.put("type", "text");
                c.put("text", startPrompt(request));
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
