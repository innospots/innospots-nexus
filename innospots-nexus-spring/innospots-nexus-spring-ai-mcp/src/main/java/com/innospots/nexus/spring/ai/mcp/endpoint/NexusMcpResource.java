package com.innospots.nexus.spring.ai.mcp.endpoint;

import java.io.InputStream;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.innospots.nexus.ai.mcp.endpoint.McpEndpoint;
import com.innospots.nexus.ai.mcp.protocol.McpHeaders;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;
import com.innospots.nexus.core.openapi.NexusAuthenticatedApi;
import com.innospots.nexus.spring.ai.mcp.config.NexusMcpServerHolder;

/**
 * MCP HTTP 端点的 Spring 惰性委托。
 *
 * <p>{@link McpEndpoint} 需要已构建的工具目录，而目录依赖 console 在
 * {@code ContextRefreshedEvent} 阶段注册的 endpoint grant；该事件晚于 Jersey
 * 根资源实例化。若直接注册 {@code McpEndpoint} 实例，目录会是空的。</p>
 *
 * <p>本类只承担路由与委托，每次请求通过 {@link NexusMcpServerHolder} 取已构建的
 * {@code McpEndpoint}，因此首次请求时才真正组装目录。协议校验、鉴权上下文与
 * JSON-RPC 处理全部沿用 {@code McpEndpoint}，不在此重复实现。</p>
 */
@Path("/mcp")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "MCP", description = "Model Context Protocol")
@NexusAuthenticatedApi
public class NexusMcpResource {

    private final NexusMcpServerHolder holder;

    /**
     * 创建委托资源。
     *
     * @param holder 延迟构建的 MCP server 持有者
     */
    public NexusMcpResource(NexusMcpServerHolder holder) {
        this.holder = holder;
    }

    /**
     * 处理 JSON-RPC 消息。
     *
     * @param authorization   Authorization 头
     * @param protocolVersion 协议版本头；可为空
     * @param body            JSON-RPC 请求
     * @return JSON-RPC 响应或 202
     */
    @POST
    @EndpointGrant(
            action = EndpointGrantAction.READ,
            name = "mcp.access",
            recordArgs = false,
            auditLog = false,
            ignorePermission = true)
    public Response handle(
            @HeaderParam(HttpHeaders.AUTHORIZATION) String authorization,
            @HeaderParam(McpHeaders.PROTOCOL_VERSION) String protocolVersion,
            InputStream body
    ) {
        return endpoint().handle(authorization, protocolVersion, body);
    }

    /**
     * 规范要求无 GET 流时返回 405。
     *
     * @return 405
     */
    @GET
    public Response get() {
        return endpoint().get();
    }

    /**
     * 未启用会话时 DELETE 返回 405。
     *
     * @return 405
     */
    @DELETE
    public Response delete() {
        return endpoint().delete();
    }

    private McpEndpoint endpoint() {
        return holder.endpoint();
    }
}
