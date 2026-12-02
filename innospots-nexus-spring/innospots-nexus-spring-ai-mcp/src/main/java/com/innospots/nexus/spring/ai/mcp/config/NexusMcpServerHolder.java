package com.innospots.nexus.spring.ai.mcp.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.ai.mcp.McpServer;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.endpoint.McpEndpoint;
import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubjectResolver;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;

/**
 * 延迟构建 {@link McpServer} 的持有者。
 *
 * <p>MCP 工具目录依赖 {@link EndpointGrantManager} 已完成资源注册，而 console 的
 * grant 注册发生在 {@code ContextRefreshedEvent}，晚于 Spring 预实例化阶段。
 * 若在 Bean 构造期直接组装，目录会是空的。</p>
 *
 * <p>因此目录在首次访问时构建，并在 {@code ApplicationReadyEvent} 阶段预热以尽早暴露
 * schema 错误。构建完成后为不可变快照，endpoint 元数据变更需重启。</p>
 */
public final class NexusMcpServerHolder {

    private final EndpointGrantManager endpointGrantManager;
    private final McpServerConfig config;
    private final McpToolAuthorizer authorizer;
    private final McpOperationRegistry operations;
    private final ObjectMapper objectMapper;
    private final AuthorizationSubjectResolver subjectResolver;

    private volatile McpServer server;
    private volatile McpEndpoint endpoint;

    public NexusMcpServerHolder(
            EndpointGrantManager endpointGrantManager,
            McpServerConfig config,
            McpToolAuthorizer authorizer,
            McpOperationRegistry operations,
            ObjectMapper objectMapper,
            AuthorizationSubjectResolver subjectResolver
    ) {
        this.endpointGrantManager = endpointGrantManager;
        this.config = config;
        this.authorizer = authorizer;
        this.operations = operations;
        this.objectMapper = objectMapper;
        this.subjectResolver = subjectResolver;
    }

    /**
     * 获取 MCP Server；首次调用时构建目录。
     *
     * @return 已组装的 server
     */
    public McpServer get() {
        McpServer current = server;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (server == null) {
                server = McpServer.create(
                        endpointGrantManager, config, authorizer, operations, objectMapper);
            }
            return server;
        }
    }

    /**
     * 获取 MCP 端点；首次调用时构建目录。
     *
     * @return 端点实例
     */
    public McpEndpoint endpoint() {
        McpEndpoint current = endpoint;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (endpoint == null) {
                endpoint = get().endpoint(subjectResolver);
            }
            return endpoint;
        }
    }

    /**
     * 目录是否已构建。
     *
     * @return 已构建时为 {@code true}
     */
    public boolean isReady() {
        return server != null;
    }
}
