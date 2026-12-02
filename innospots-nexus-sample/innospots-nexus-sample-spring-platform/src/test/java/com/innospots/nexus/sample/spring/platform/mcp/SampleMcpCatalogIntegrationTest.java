package com.innospots.nexus.sample.spring.platform.mcp;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.innospots.nexus.ai.mcp.tool.McpToolBinding;
import com.innospots.nexus.ai.mcp.tool.McpToolModuleSelector;
import com.innospots.nexus.sample.platform.SamplePlatformConstant;
import com.innospots.nexus.sample.spring.platform.SamplePlatformConsoleServer;
import com.innospots.nexus.sample.spring.platform.support.PlatformIntegrationTestSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证示例领域扩展的 MCP 工具已进入目录。
 *
 * <p>覆盖三条链路：{@code @McpTool} 被识别、模块键可用于筛选、工具实现已注册。</p>
 */
@SpringBootTest(
        classes = SamplePlatformConsoleServer.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:nexus-sample-mcp-catalog-it"
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.config.import=" + PlatformIntegrationTestSupport.SPRING_CONFIG_IMPORT,
        // 默认 allowlist 开启且 include 为空时不暴露任何工具，示例需显式关闭。
        "nexus.ai.mcp.tools.allowlist-enabled=false"
})
class SampleMcpCatalogIntegrationTest {

    @Autowired
    private com.innospots.nexus.spring.ai.mcp.config.NexusMcpServerHolder mcpServerHolder;

    @Autowired
    private com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry operationRegistry;

    @Test
    void sampleToolsAreExposedWithSchemas() {
        List<McpToolBinding> tools = mcpServerHolder.get().catalog().all().stream()
                .filter(binding -> SamplePlatformConstant.MODULE_KEY
                        .equals(binding.grant().moduleKey()))
                .toList();

        assertThat(tools)
                .extracting(McpToolBinding::name)
                .containsExactlyInAnyOrder(
                        "sample_announcement_list",
                        "sample_announcement_publish");

        for (McpToolBinding tool : tools) {
            assertThat(tool.inputSchema()).isNotNull();
            assertThat(tool.inputSchema().path("type").asText()).isEqualTo("object");
            assertThat(tool.description()).isNotBlank();
        }
    }

    @Test
    void sampleToolsAreGroupedByModuleKey() {
        Map<String, List<McpToolBinding>> byModule = mcpServerHolder.get().catalog().byModule();

        assertThat(byModule).containsKey(SamplePlatformConstant.MODULE_KEY);
        assertThat(byModule.get(SamplePlatformConstant.MODULE_KEY))
                .extracting(McpToolBinding::name)
                .containsExactlyInAnyOrder(
                        "sample_announcement_list",
                        "sample_announcement_publish");
    }

    @Test
    void moduleSelectorFiltersSampleTools() {
        List<McpToolBinding> selected = mcpServerHolder.get().catalog().all().stream()
                .filter(McpToolModuleSelector.of(List.of(SamplePlatformConstant.MODULE_KEY))::matches)
                .toList();

        assertThat(selected)
                .extracting(McpToolBinding::name)
                .containsExactlyInAnyOrder(
                        "sample_announcement_list",
                        "sample_announcement_publish");
    }

    @Test
    void sampleToolImplementationsAreWired() {
        assertThat(operationRegistry.find("sample_announcement_list")).isPresent();
        assertThat(operationRegistry.find("sample_announcement_publish")).isPresent();
    }
}
