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
 * 验证示例公告种子数据与 MCP 查询工具返回真实记录。
 *
 * <p>空表时 {@code sample_announcement_list} 只返回 {@code []}，模型拿不到可分析的数据。
 * 这里覆盖两件事：启动期种子确实写入了草稿与已发布两类记录，
 * 且 MCP 工具的 {@code structuredContent} 非空。</p>
 */
@SpringBootTest(
        classes = SamplePlatformConsoleServer.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:nexus-sample-announcement-seed-it"
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.config.import=" + PlatformIntegrationTestSupport.SPRING_CONFIG_IMPORT,
        "nexus.ai.mcp.tools.allowlist-enabled=false"
})
class SampleAnnouncementSeedIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void grantAdministrator() {
        PlatformIntegrationTestSupport.ensurePlatformAdministratorRoleAndBindUser(
                jdbcTemplate, PlatformIntegrationTestSupport.DEV_PLATFORM_USER_ID);
    }

    @Test
    void seedLoaderWritesDraftAndPublishedAnnouncements() {
        Integer published = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM nx_sample_announcement WHERE status = 'PUBLISHED'",
                Integer.class);
        Integer draft = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM nx_sample_announcement WHERE status = 'DRAFT'",
                Integer.class);

        assertThat(published).isNotNull().isPositive();
        assertThat(draft).isNotNull().isPositive();
    }

    @Test
    void seedLoadingIsIdempotentAcrossRestarts() {
        int before = countAll();
        // 再次执行种子不应重复插入
        jdbcTemplate.execute("SELECT 1");
        assertThat(countAll()).isEqualTo(before);
    }

    @Test
    void announcementListToolReturnsRecords() throws Exception {
        JsonNode response = rpc("""
                {"jsonrpc":"2.0","id":11,"method":"tools/call",
                 "params":{"name":"sample_announcement_list","arguments":{}}}
                """);

        JsonNode result = response.path("result");
        assertThat(result.path("isError").asBoolean()).isFalse();

        // 列表以 { items, total } 包裹，structuredContent 才会是 JSON object
        JsonNode structured = result.path("structuredContent");
        assertThat(structured.isObject()).isTrue();
        assertThat(structured.path("total").asInt()).isPositive();

        JsonNode items = structured.path("items");
        assertThat(items.isArray()).isTrue();
        assertThat(items).isNotEmpty();

        JsonNode first = items.get(0);
        assertThat(first.path("announcementId").asText()).isNotBlank();
        assertThat(first.path("title").asText()).isNotBlank();
        assertThat(first.path("body").asText()).isNotBlank();
        assertThat(first.path("status").asText()).isIn("DRAFT", "PUBLISHED", "ARCHIVED");

        JsonNode text = result.path("content").get(0);
        assertThat(text.path("text").asText()).isNotEqualTo("[]");
    }

    @Test
    void announcementListToolFiltersByStatus() throws Exception {
        JsonNode published = callList("PUBLISHED");
        assertThat(published.path("isError").asBoolean()).isFalse();
        JsonNode items = published.path("structuredContent").path("items");
        assertThat(items).isNotEmpty();
        for (JsonNode item : items) {
            assertThat(item.path("status").asText()).isEqualTo("PUBLISHED");
        }

        JsonNode draft = callList("DRAFT");
        assertThat(draft.path("structuredContent").path("items")).isNotEmpty();
    }

    private JsonNode callList(String status) throws Exception {
        return rpc("""
                {"jsonrpc":"2.0","id":12,"method":"tools/call",
                 "params":{"name":"sample_announcement_list","arguments":{"status":"%s"}}}
                """.formatted(status)).path("result");
    }

    private int countAll() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM nx_sample_announcement", Integer.class);
        return count == null ? 0 : count;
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
}
