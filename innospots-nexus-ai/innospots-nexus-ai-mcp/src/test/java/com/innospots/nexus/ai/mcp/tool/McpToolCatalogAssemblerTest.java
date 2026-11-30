package com.innospots.nexus.ai.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.ai.mcp.config.McpLimits;
import com.innospots.nexus.ai.mcp.config.McpProtocolConfig;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.config.McpToolSelection;
import com.innospots.nexus.ai.mcp.schema.McpAnnotationSchemaBuilder;
import com.innospots.nexus.ai.mcp.security.McpToolAccessContext;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.ai.mcp.support.McpFixtureEndpoint;
import com.innospots.nexus.console.permission.authorization.AuthorizationDecision;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubject;
import com.innospots.nexus.console.permission.authorization.ConsoleResourcePermissionAuthorizer;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;
import org.junit.jupiter.api.Test;

class McpToolCatalogAssemblerTest {

    @Test
    void assemblesOnlyAnnotatedTools() {
        McpToolCatalog catalog = assemble(new McpToolSelection(
                true, Set.of("fixture_greeting"), Set.of(), Set.of(), false));

        assertThat(catalog.find("fixture_greeting")).isPresent();
        assertThat(catalog.find("fixture_plain")).isEmpty();
        assertThat(catalog.all()).hasSize(1);
    }

    @Test
    void allowlistCanBeDisabled() {
        McpToolCatalog catalog = assemble(new McpToolSelection(
                false, Set.of(), Set.of(), Set.of(), false));

        assertThat(catalog.find("fixture_greeting")).isPresent();
        assertThat(catalog.find("fixture_plain")).isEmpty();
    }

    @Test
    void allowlistFiltersUnlistedTools() {
        McpToolCatalog catalog = assemble(new McpToolSelection(
                true, Set.of("other_tool"), Set.of(), Set.of(), false));

        assertThat(catalog.all()).isEmpty();
    }

    @Test
    void visibleToolsAreFilteredByAuthorizer() {
        ConsoleResourcePermissionAuthorizer delegate = mock(ConsoleResourcePermissionAuthorizer.class);
        when(delegate.authorizeEndpoint(any(), any(), any())).thenReturn(AuthorizationDecision.allow(null));
        McpToolAuthorizer authorizer = new McpToolAuthorizer(delegate);
        McpToolCatalog catalog = assembler(authorizer, new McpToolSelection(
                false, Set.of(), Set.of(), Set.of(), false)).assemble();

        var context = new McpToolAccessContext(
                "workspace-1",
                new AuthorizationSubject("user-1", Set.of(), Set.of(), false),
                false);

        assertThat(catalog.visibleTo(context)).hasSize(1);
    }

    @Test
    void groupsToolsByEndpointModule() {
        McpToolCatalog catalog = assemble(new McpToolSelection(
                false, Set.of(), Set.of(), Set.of(), false));

        assertThat(catalog.byModule()).containsOnlyKeys("fixture");
        assertThat(catalog.byModule().get("fixture"))
                .extracting(McpToolBinding::name)
                .containsExactly("fixture_greeting");
    }

    @Test
    void moduleSelectorFiltersByEndpointModuleKey() {
        McpToolCatalog catalog = assemble(new McpToolSelection(
                false, Set.of(), Set.of(), Set.of(), false));
        var context = new McpToolAccessContext(
                "workspace-1",
                new AuthorizationSubject("user-1", Set.of(), Set.of(), false),
                false);

        assertThat(catalog.visibleTo(context, McpToolModuleSelector.of(Set.of("fixture"))))
                .extracting(McpToolBinding::name)
                .containsExactly("fixture_greeting");
        assertThat(catalog.visibleTo(context, McpToolModuleSelector.of(Set.of("TEST")))).isEmpty();
        assertThat(catalog.visibleTo(context, McpToolModuleSelector.of(Set.of("nope")))).isEmpty();
        assertThat(catalog.visibleTo(context, McpToolModuleSelector.ALL)).hasSize(1);
    }

    @Test
    void moduleSelectorIgnoresCaseAndBlankValues() {
        assertThat(McpToolModuleSelector.of(Set.of(" FIXTURE ", " ")).modules())
                .containsExactly("fixture");
        assertThat(McpToolModuleSelector.of(Set.of()).isAll()).isTrue();
        assertThat(McpToolModuleSelector.of(null).isAll()).isTrue();
    }

    @Test
    void groupsVisibleToolsByEndpointModule() {
        ConsoleResourcePermissionAuthorizer delegate = mock(ConsoleResourcePermissionAuthorizer.class);
        when(delegate.authorizeEndpoint(any(), any(), any())).thenReturn(AuthorizationDecision.deny("no grant"));
        McpToolAuthorizer authorizer = new McpToolAuthorizer(delegate);
        McpToolCatalog catalog = assembler(authorizer, new McpToolSelection(
                false, Set.of(), Set.of(), Set.of(), false)).assemble();

        var context = new McpToolAccessContext(
                "workspace-1",
                new AuthorizationSubject("user-1", Set.of(), Set.of(), false),
                false);

        assertThat(catalog.byModule()).containsOnlyKeys("fixture");
        assertThat(catalog.visibleByModule(context)).isEmpty();
        assertThat(catalog.visibleByModule(context, McpToolModuleSelector.of(Set.of("fixture")))).isEmpty();
    }

    private McpToolCatalog assemble(McpToolSelection selection) {
        ConsoleResourcePermissionAuthorizer delegate = mock(ConsoleResourcePermissionAuthorizer.class);
        when(delegate.authorizeEndpoint(any(), any(), any())).thenReturn(AuthorizationDecision.allow(null));
        return assembler(new McpToolAuthorizer(delegate), selection).assemble();
    }

    private McpToolCatalogAssembler assembler(McpToolAuthorizer authorizer, McpToolSelection selection) {
        EndpointGrantManager manager = new EndpointGrantManager();
        manager.registerResource(McpFixtureEndpoint.class);
        McpServerConfig config = new McpServerConfig(
                true, McpProtocolConfig.defaults(), selection, McpLimits.defaults());
        return new McpToolCatalogAssembler(
                manager,
                config,
                new McpAnnotationSchemaBuilder(new ObjectMapper()),
                authorizer);
    }
}
