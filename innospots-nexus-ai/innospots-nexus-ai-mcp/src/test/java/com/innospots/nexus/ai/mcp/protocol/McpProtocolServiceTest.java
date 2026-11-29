package com.innospots.nexus.ai.mcp.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.ai.mcp.config.McpLimits;
import com.innospots.nexus.ai.mcp.config.McpProtocolConfig;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.config.McpToolSelection;
import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.ai.mcp.schema.McpAnnotationSchemaBuilder;
import com.innospots.nexus.ai.mcp.schema.McpInputValidator;
import com.innospots.nexus.ai.mcp.security.McpToolAccessContext;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.ai.mcp.support.McpFixtureEndpoint;
import com.innospots.nexus.ai.mcp.tool.McpToolCatalog;
import com.innospots.nexus.ai.mcp.tool.McpToolCatalogAssembler;
import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.permission.authorization.AuthorizationDecision;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubject;
import com.innospots.nexus.console.permission.authorization.ConsoleResourcePermissionAuthorizer;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;
import org.junit.jupiter.api.Test;

class McpProtocolServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void initializeReturnsBaselineProtocolVersion() throws Exception {
        McpProtocolService service = service(AuthorizationDecision.allow(null), registry());

        JsonNode response = service.handle(request("""
                {"jsonrpc":"2.0","id":1,"method":"initialize",
                 "params":{"protocolVersion":"2025-11-25","capabilities":{}}}
                """), context());

        assertThat(response.path("result").path("protocolVersion").asText()).isEqualTo("2025-11-25");
        assertThat(response.path("result").path("capabilities").has("tools")).isTrue();
    }

    @Test
    void toolsListReturnsOnlyVisibleTools() throws Exception {
        McpProtocolService service = service(AuthorizationDecision.allow(null), registry());

        JsonNode response = service.handle(request("""
                {"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}
                """), context());

        JsonNode tools = response.path("result").path("tools");
        assertThat(tools.isArray()).isTrue();
        assertThat(tools).hasSize(1);
        assertThat(tools.get(0).path("name").asText()).isEqualTo("fixture_greeting");
        assertThat(tools.get(0).path("inputSchema").path("properties").has("name")).isTrue();
    }

    @Test
    void toolsCallInvokesRegisteredOperation() throws Exception {
        McpProtocolService service = service(AuthorizationDecision.allow(null), registry());

        JsonNode response = service.handle(request("""
                {"jsonrpc":"2.0","id":3,"method":"tools/call",
                 "params":{"name":"fixture_greeting","arguments":{"name":"Ada"}}}
                """), context());

        JsonNode result = response.path("result");
        assertThat(result.path("isError").asBoolean()).isFalse();
        assertThat(result.path("structuredContent").path("message").asText()).isEqualTo("hello Ada");
    }

    @Test
    void unknownToolReturnsProtocolError() throws Exception {
        McpProtocolService service = service(AuthorizationDecision.allow(null), registry());

        JsonNode response = service.handle(request("""
                {"jsonrpc":"2.0","id":4,"method":"tools/call",
                 "params":{"name":"missing_tool","arguments":{}}}
                """), context());

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32602);
    }

    @Test
    void forbiddenToolReturnsToolError() throws Exception {
        McpProtocolService service = service(AuthorizationDecision.deny("no grant"), registry());

        JsonNode response = service.handle(request("""
                {"jsonrpc":"2.0","id":5,"method":"tools/call",
                 "params":{"name":"fixture_greeting","arguments":{"name":"Ada"}}}
                """), context());

        assertThat(response.path("result").path("isError").asBoolean()).isTrue();
    }

    private McpProtocolService service(AuthorizationDecision decision, McpOperationRegistry registry) {
        ConsoleResourcePermissionAuthorizer delegate = mock(ConsoleResourcePermissionAuthorizer.class);
        when(delegate.authorizeEndpoint(any(), any(), any())).thenReturn(decision);
        McpToolAuthorizer authorizer = new McpToolAuthorizer(delegate);
        McpServerConfig config = config();
        EndpointGrantManager manager = new EndpointGrantManager();
        manager.registerResource(McpFixtureEndpoint.class);
        McpToolCatalog catalog = new McpToolCatalogAssembler(
                manager, config, new McpAnnotationSchemaBuilder(objectMapper), authorizer).assemble();
        return new McpProtocolService(
                config, catalog, authorizer, registry, new McpInputValidator(), objectMapper);
    }

    private McpServerConfig config() {
        return new McpServerConfig(
                true,
                McpProtocolConfig.defaults(),
                new McpToolSelection(false, Set.of(), Set.of(), Set.of(), false),
                McpLimits.defaults());
    }

    private McpOperationRegistry registry() {
        return new McpOperationRegistry().register(
                "fixture_greeting",
                (context, arguments) -> R.ok(new McpFixtureEndpoint.Greeting("hello " + arguments.get("name"))));
    }

    private McpCallContext context() {
        return new McpCallContext(
                "Bearer test",
                "request-1",
                new McpToolAccessContext(
                        "workspace-1",
                        new AuthorizationSubject("user-1", Set.of(), Set.of(), false),
                        false));
    }

    private JsonNode request(String json) throws Exception {
        return objectMapper.readTree(json);
    }
}
