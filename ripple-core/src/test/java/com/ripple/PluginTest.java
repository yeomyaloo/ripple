package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.cli.Main;
import com.ripple.mcp.McpServer;
import com.ripple.util.Json;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** 플러그인 묶음 — 매니페스트가 리플 버전과 맞는가, 준비 안 된 폴더에서 서버가 죽지 않고 안내하는가. */
public class PluginTest {
    private static final Path REPO = Path.of("..").toAbsolutePath().normalize();

    @Test
    public void 플러그인_버전은_리플_버전과_같다() {
        JsonNode plugin = Json.read(REPO.resolve(".claude-plugin/plugin.json"));
        JsonNode market = Json.read(REPO.resolve(".claude-plugin/marketplace.json"));
        assertEquals(Main.VERSION, plugin.path("version").asText());
        assertEquals(Main.VERSION, market.path("plugins").get(0).path("version").asText());
        assertEquals(plugin.path("name").asText(), market.path("plugins").get(0).path("name").asText());
        // MCP 서버는 플러그인 안의 jar 를 가리킨다 — 설치한 사람 PC 의 경로가 박혀 있으면 안 된다
        String args = plugin.path("mcpServers").path("ripple").path("args").toString();
        assertTrue(args.contains("${CLAUDE_PLUGIN_ROOT}/bin/ripple.jar"));
        assertFalse(args.contains("Users"));
        for (String skill : new String[] {"ripple-cr-analysis", "ripple-deliverables"}) {
            assertTrue(skill, Files.exists(REPO.resolve("skills").resolve(skill).resolve("SKILL.md")));
        }
    }

    @Test
    public void 준비_안_된_폴더에서는_분석_도구_대신_준비_안내만_내준다() throws Exception {
        Path empty = Files.createTempDirectory("not-ripple");
        String in = String.join("\n",
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2024-11-05\"}}",
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"ripple_setup_help\",\"arguments\":{}}}",
                "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"ripple_start_session\",\"arguments\":{}}}") + "\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        McpServer.runSetupHelp(empty, "9.9.9", new ByteArrayInputStream(in.getBytes(StandardCharsets.UTF_8)), out);
        String[] lines = out.toString(StandardCharsets.UTF_8).strip().split("\\R");
        assertEquals(4, lines.length);   // 알림에는 답하지 않는다
        assertEquals("9.9.9", Json.parse(lines[0]).path("result").path("serverInfo").path("version").asText());
        JsonNode tools = Json.parse(lines[1]).path("result").path("tools");
        assertEquals(1, tools.size());
        assertEquals("ripple_setup_help", tools.get(0).path("name").asText());
        JsonNode help = Json.parse(lines[2]).path("result");
        assertFalse(help.path("isError").asBoolean());
        String text = help.path("content").get(0).path("text").asText();
        assertTrue(text.contains(empty.toString()) && text.contains("ripple-spec") && text.contains("RIPPLE_ROOT"));
        // 분석 도구를 불러도 분석하지 않는다 — 오류로 같은 안내
        assertTrue(Json.parse(lines[3]).path("result").path("isError").asBoolean());
    }
}
