package com.innospots.nexus.ai.mcp.endpoint;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.protocol.McpCallContext;
import com.innospots.nexus.ai.mcp.protocol.McpHeaders;
import com.innospots.nexus.ai.mcp.protocol.McpProtocolService;
import com.innospots.nexus.ai.mcp.protocol.McpProtocolVersion;
import com.innospots.nexus.ai.mcp.security.McpToolAccessContext;
import com.innospots.nexus.base.exception.NexusException;
import com.innospots.nexus.base.status.NexusStatusCode;
import com.innospots.nexus.base.thread.SessionContext;
import com.innospots.nexus.base.thread.TLC;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubject;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubjectResolver;
import com.innospots.nexus.console.scope.domain.session.ConsoleSessionContext;
import com.innospots.nexus.console.scope.domain.session.ConsoleSessionScope;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;
import com.innospots.nexus.core.openapi.NexusAuthenticatedApi;

/**
 * MCP HTTP 端点：`POST /mcp`。
 *
 * <p>只承担协议入口、认证上下文与 JSON 编解码；工具目录、准入与调用在
 * {@link McpProtocolService} 中完成。GET/DELETE 按规范返回 405。</p>
 */
@Path("/mcp")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "MCP", description = "Model Context Protocol")
@NexusAuthenticatedApi
public class McpEndpoint {

    private final McpProtocolService protocolService;
    private final McpServerConfig config;
    private final AuthorizationSubjectResolver subjectResolver;
    private final ObjectMapper objectMapper;

    /**
     * 创建端点。
     *
     * @param protocolService 协议服务
     * @param config          MCP 配置
     * @param subjectResolver 鉴权主体解析
     * @param objectMapper    Jackson mapper
     */
    public McpEndpoint(
            McpProtocolService protocolService,
            McpServerConfig config,
            AuthorizationSubjectResolver subjectResolver,
            ObjectMapper objectMapper
    ) {
        this.protocolService = protocolService;
        this.config = config;
        this.subjectResolver = subjectResolver;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理 JSON-RPC 消息。
     *
     * @param authorization  Authorization 头
     * @param protocolVersion 协议版本头；可为空
     * @param body           JSON-RPC 请求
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
        if (!config.enabled()) {
            return json(503, protocolService.errorResponse(null, -32603, "MCP server is disabled"));
        }
        if (protocolVersion != null && !protocolVersion.isBlank()
                && !McpProtocolVersion.SUPPORTED.contains(protocolVersion)) {
            return json(400, protocolService.errorResponse(null, -32022,
                    "Unsupported protocol version: " + protocolVersion));
        }

        byte[] bytes;
        try {
            bytes = body == null ? new byte[0] : body.readNBytes(config.limits().requestBytes() + 1);
        } catch (IOException ex) {
            return json(protocolService.errorResponse(null, -32700, "Cannot read request body"));
        }
        if (bytes.length > config.limits().requestBytes()) {
            return json(413, protocolService.errorResponse(null, -32600, "Request body is too large"));
        }

        JsonNode request;
        try {
            request = objectMapper.readTree(bytes);
        } catch (Exception ex) {
            return json(protocolService.errorResponse(null, -32700, "Parse error"));
        }

        if (!request.has("id") && request.path("method").asText("").startsWith("notifications/")) {
            return Response.accepted().build();
        }

        McpCallContext context = callContext(authorization);
        JsonNode response = protocolService.handle(request, context);
        if (response == null) {
            return Response.accepted().build();
        }
        return json(response);
    }

    /**
     * 规范要求 Streamable HTTP 不支持 GET 流时返回 405。
     *
     * @return 405
     */
    @GET
    public Response get() {
        return Response.status(Response.Status.METHOD_NOT_ALLOWED).build();
    }

    /**
     * 未启用会话时 DELETE 返回 405。
     *
     * @return 405
     */
    @DELETE
    public Response delete() {
        return Response.status(Response.Status.METHOD_NOT_ALLOWED).build();
    }

    private McpCallContext callContext(String authorization) {
        AuthorizationSubject subject = subjectResolver.resolve()
                .orElseThrow(() -> NexusException.build(NexusStatusCode.AUTHENTICATION_FAILED));
        boolean platform = ConsoleSessionContext.scope() == ConsoleSessionScope.PLATFORM;
        String workspaceId = platform ? SessionContext.workspaceId() : SessionContext.requireWorkspaceId();
        String requestId = TLC.getString(TLC.TRACE_ID);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString().replace("-", "");
        }
        return new McpCallContext(
                authorization,
                requestId,
                new McpToolAccessContext(workspaceId, subject, platform));
    }

    private static Response json(JsonNode body) {
        return json(200, body);
    }

    private static Response json(int status, JsonNode body) {
        return Response.status(status).entity(body).type(MediaType.APPLICATION_JSON_TYPE).build();
    }
}
