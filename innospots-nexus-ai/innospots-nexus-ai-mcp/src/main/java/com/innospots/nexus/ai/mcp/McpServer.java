package com.innospots.nexus.ai.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.endpoint.McpEndpoint;
import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.ai.mcp.protocol.McpProtocolService;
import com.innospots.nexus.ai.mcp.schema.McpAnnotationSchemaBuilder;
import com.innospots.nexus.ai.mcp.schema.McpInputValidator;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.ai.mcp.tool.McpToolCatalog;
import com.innospots.nexus.ai.mcp.tool.McpToolCatalogAssembler;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubjectResolver;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;

/**
 * MCP Server 组装入口。
 *
 * <p>宿主只需提供 {@link EndpointGrantManager}、配置、授权判定与工具实现注册表，
 * 即可构建目录、协议服务与 JAX-RS 端点。</p>
 */
public final class McpServer {

    private final McpServerConfig config;
    private final McpToolCatalog catalog;
    private final McpProtocolService protocolService;
    private final ObjectMapper objectMapper;

    private McpServer(
            McpServerConfig config,
            McpToolCatalog catalog,
            McpProtocolService protocolService,
            ObjectMapper objectMapper
    ) {
        this.config = config;
        this.catalog = catalog;
        this.protocolService = protocolService;
        this.objectMapper = objectMapper;
    }

    /**
     * 构建 MCP Server。
     *
     * @param endpointGrantManager endpoint 目录
     * @param config               MCP 配置
     * @param authorizer           工具准入
     * @param operations           工具实现
     * @param objectMapper         Jackson mapper
     * @return 已组装的 server
     */
    public static McpServer create(
            EndpointGrantManager endpointGrantManager,
            McpServerConfig config,
            McpToolAuthorizer authorizer,
            McpOperationRegistry operations,
            ObjectMapper objectMapper
    ) {
        McpToolCatalog catalog = new McpToolCatalogAssembler(
                endpointGrantManager,
                config,
                new McpAnnotationSchemaBuilder(objectMapper, config.tools().strictOutputSchema()),
                authorizer).assemble();
        McpProtocolService protocolService = new McpProtocolService(
                config,
                catalog,
                authorizer,
                operations,
                new McpInputValidator(),
                objectMapper);
        return new McpServer(config, catalog, protocolService, objectMapper);
    }

    /**
     * 工具目录。
     *
     * @return 目录
     */
    public McpToolCatalog catalog() {
        return catalog;
    }

    /**
     * 协议服务。
     *
     * @return 协议服务
     */
    public McpProtocolService protocolService() {
        return protocolService;
    }

    /**
     * 创建 JAX-RS 端点实例，由宿主注册为资源 Bean。
     *
     * @param subjectResolver 鉴权主体解析
     * @return 端点
     */
    public McpEndpoint endpoint(AuthorizationSubjectResolver subjectResolver) {
        return new McpEndpoint(protocolService, config, subjectResolver, objectMapper);
    }
}
