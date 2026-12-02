package com.innospots.nexus.sample.spring.platform.mcp;

import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.sample.spring.platform.SamplePlatformConsoleServer;
import com.innospots.nexus.sample.spring.platform.support.PlatformEndpointHttpClient;
import com.innospots.nexus.sample.spring.platform.support.PlatformIntegrationTestSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@code POST /mcp} 端点的协议可用性。
 *
 * <p>覆盖 MCP 规范要求的单端点行为：{@code initialize} 协商、{@code tools/list} 返回
 * schema、{@code GET}/{@code DELETE} 返回 405，以及未知方法的 JSON-RPC 错误。</p>
 *
 * <p>鉴权由 console 的 dev-session 兜底提供：console-web 配置允许在测试环境用
 * 固定用户身份通过认证，因此这里不额外构造 token。</p>
 */
@SpringBootTest(
        classes = SamplePlatformConsoleServer.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:nexus-sample-mcp-http-it"
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.config.import=" + PlatformIntegrationTestSupport.SPRING_CONFIG_IMPORT,
        "nexus.ai.mcp.tools.allowlist-enabled=false"
})
class SampleMcpEndpointIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 让 dev-session 用户成为平台管理员，使 MCP 外层准入放行示例工具。
     *
     * <p>非管理员需要真实 grant；测试关注协议行为，因此用管理员身份跳过资源授权。</p>
     */
    @BeforeEach
    void grantAdministrator() {
        PlatformIntegrationTestSupport.ensurePlatformAdministratorRoleAndBindUser(
                jdbcTemplate, PlatformIntegrationTestSupport.DEV_PLATFORM_USER_ID);
    }

    @Test
    void initializeNegotiatesBaselineProtocol() throws Exception {
        JsonNode response = rpc("""
                {"jsonrpc":"2.0","id":1,"method":"initialize",
                 "params":{"protocolVersion":"2025-11-25","capabilities":{}}}
                """);

        assertThat(response.path("result").path("protocolVersion").asText())
                .isEqualTo("2025-11-25");
        assertThat(response.path("result").path("capabilities").has("tools")).isTrue();
        assertThat(response.path("result").path("serverInfo").path("name").asText())
                .isEqualTo("nexus-mcp");
    }

    @Test
    void toolsListReturnsSampleToolsWithSchema() throws Exception {
        JsonNode response = rpc("""
                {"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}
                """);

        JsonNode tools = response.path("result").path("tools");
        assertThat(tools.isArray()).isTrue();

        JsonNode publish = findTool(tools, "sample_announcement_publish");
        assertThat(publish.path("inputSchema").path("type").asText()).isEqualTo("object");
        assertThat(publish.path("inputSchema").path("properties").has("title")).isTrue();
        assertThat(publish.path("inputSchema").path("properties").has("body")).isTrue();

        JsonNode list = findTool(tools, "sample_announcement_list");
        assertThat(list.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
    }

    @Test
    void toolsListFiltersByModuleParameter() throws Exception {
        JsonNode response = rpc("""
                {"jsonrpc":"2.0","id":3,"method":"tools/list","params":{"modules":["sample"]}}
                """);

        JsonNode tools = response.path("result").path("tools");
        assertThat(tools).hasSize(2);

        JsonNode unmatched = rpc("""
                {"jsonrpc":"2.0","id":4,"method":"tools/list","params":{"modules":["nope"]}}
                """);
        assertThat(unmatched.path("result").path("tools")).isEmpty();
    }

    @Test
    void unknownMethodReturnsJsonRpcError() throws Exception {
        JsonNode response = rpc("""
                {"jsonrpc":"2.0","id":5,"method":"tools/unknown","params":{}}
                """);

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32601);
    }

    @Test
    void getAndDeleteReturnMethodNotAllowed() throws Exception {
        PlatformEndpointHttpClient client = new PlatformEndpointHttpClient(port);

        HttpResponse<String> get = client.get("/mcp");
        assertThat(get.statusCode()).isEqualTo(405);

        HttpResponse<String> delete = client.delete("/mcp");
        assertThat(delete.statusCode()).isEqualTo(405);
    }

    private JsonNode rpc(String body) throws Exception {
        PlatformEndpointHttpClient client = new PlatformEndpointHttpClient(port);
        HttpResponse<String> response = client.exchange(
                "POST",
                "/mcp",
                Map.of(
                        "Content-Type", "application/json",
                        "MCP-Protocol-Version", "2025-11-25"),
                body);
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private static JsonNode findTool(JsonNode tools, String name) {
        for (JsonNode tool : tools) {
            if (name.equals(tool.path("name").asText())) {
                return tool;
            }
        }
        throw new AssertionError("tool not found: " + name + " in " + tools);
    }
}
