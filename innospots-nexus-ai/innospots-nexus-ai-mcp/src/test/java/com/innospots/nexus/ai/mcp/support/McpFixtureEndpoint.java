package com.innospots.nexus.ai.mcp.support;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.mcp.McpTool;
import com.innospots.nexus.console.mcp.McpToolHint;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;
import com.innospots.nexus.core.endpoint.grant.EndpointModule;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;

/**
 * 测试用只读 endpoint。
 */
@EndpointModule(value = "fixture", domain = "test")
@Path("/test/mcp")
public class McpFixtureEndpoint {

    @GET
    @Path("/greeting")
    @EndpointGrant(action = EndpointGrantAction.READ, name = "fixture.greeting")
    @McpTool(
            name = "fixture_greeting",
            title = "Fixture greeting",
            description = "Returns a greeting for the given name.",
            hint = McpToolHint.READ_ONLY)
    public R<Greeting> greeting(
            @QueryParam("name")
            @Parameter(required = true, description = "Display name")
            @Schema(description = "Display name") String name
    ) {
        return R.ok(new Greeting("hello " + name));
    }

    @GET
    @Path("/plain")
    @EndpointGrant(action = EndpointGrantAction.READ, name = "fixture.plain")
    public R<String> plain() {
        return R.ok("plain");
    }

    /**
     * 测试用返回类型。
     *
     * @param message 问候文本
     */
    public record Greeting(@Schema(description = "Greeting text") String message) {
    }
}
