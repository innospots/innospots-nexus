package com.innospots.nexus.ai.mcp.endpoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.ai.mcp.McpServer;
import com.innospots.nexus.ai.mcp.config.McpLimits;
import com.innospots.nexus.ai.mcp.config.McpProtocolConfig;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.config.McpToolSelection;
import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.ai.mcp.support.McpFixtureEndpoint;
import com.innospots.nexus.base.domain.enums.BasicStatus;
import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.base.domain.workspace.WorkspaceSnapshot;
import com.innospots.nexus.base.thread.SessionContext;
import com.innospots.nexus.console.permission.authorization.AuthorizationDecision;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubject;
import com.innospots.nexus.console.permission.authorization.ConsoleResourcePermissionAuthorizer;
import com.innospots.nexus.console.scope.domain.session.ConsoleSessionContext;
import com.innospots.nexus.console.scope.domain.session.ConsoleSessionScope;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class McpEndpointTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private McpEndpoint endpoint;

    @BeforeEach
    void setUp() {
        SessionContext.bindWorkspace(new WorkspaceSnapshot(
                "tenant-1", "workspace-1", "ws", "Workspace", BasicStatus.ENABLED));
        ConsoleSessionContext.bindScope(ConsoleSessionScope.WORKSPACE);

        ConsoleResourcePermissionAuthorizer delegate = mock(ConsoleResourcePermissionAuthorizer.class);
        when(delegate.authorizeEndpoint(any(), any(), any())).thenReturn(AuthorizationDecision.allow(null));
        McpToolAuthorizer authorizer = new McpToolAuthorizer(delegate);

        EndpointGrantManager manager = new EndpointGrantManager();
        manager.registerResource(McpFixtureEndpoint.class);
        McpOperationRegistry registry = new McpOperationRegistry().register(
                "fixture_greeting",
                (context, arguments) -> R.ok(new McpFixtureEndpoint.Greeting("hello " + arguments.get("name"))));

        McpServer server = McpServer.create(manager, config(), authorizer, registry, objectMapper);
        endpoint = server.endpoint(() -> Optional.of(
                new AuthorizationSubject("user-1", Set.of(), Set.of(), false)));
    }

    @AfterEach
    void tearDown() {
        SessionContext.clearWorkspace();
        ConsoleSessionContext.bindScope(null);
    }

    @Test
    void initializeReturnsJsonRpcResult() throws Exception {
        Response response = endpoint.handle("Bearer token", "2025-11-25", body("""
                {"jsonrpc":"2.0","id":1,"method":"initialize",
                 "params":{"protocolVersion":"2025-11-25","capabilities":{}}}
                """));

        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode json = (JsonNode) response.getEntity();
        assertThat(json.path("result").path("protocolVersion").asText()).isEqualTo("2025-11-25");
    }

    @Test
    void initializedNotificationReturnsAccepted() {
        Response response = endpoint.handle("Bearer token", "2025-11-25", body("""
                {"jsonrpc":"2.0","method":"notifications/initialized"}
                """));

        assertThat(response.getStatus()).isEqualTo(202);
    }

    @Test
    void getAndDeleteReturnMethodNotAllowed() {
        assertThat(endpoint.get().getStatus()).isEqualTo(405);
        assertThat(endpoint.delete().getStatus()).isEqualTo(405);
    }

    @Test
    void rejectsUnsupportedProtocolVersion() throws Exception {
        Response response = endpoint.handle("Bearer token", "2026-07-28", body("""
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}
                """));

        JsonNode json = (JsonNode) response.getEntity();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(json.path("error").path("code").asInt()).isEqualTo(-32022);
    }

    @Test
    void rejectsOversizedBody() {
        String oversized = "x".repeat(1024 * 1024 + 1);
        Response response = endpoint.handle("Bearer token", "2025-11-25", body(oversized));

        JsonNode json = (JsonNode) response.getEntity();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(json.path("error").path("code").asInt()).isEqualTo(-32600);
    }

    private McpServerConfig config() {
        return new McpServerConfig(
                true,
                McpProtocolConfig.defaults(),
                new McpToolSelection(false, Set.of(), Set.of(), Set.of(), false),
                McpLimits.defaults());
    }

    private ByteArrayInputStream body(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }
}
