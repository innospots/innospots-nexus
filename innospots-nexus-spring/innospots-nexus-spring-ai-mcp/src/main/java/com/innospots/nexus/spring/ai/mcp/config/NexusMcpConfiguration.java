package com.innospots.nexus.spring.ai.mcp.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.innospots.nexus.ai.mcp.McpServer;
import com.innospots.nexus.ai.mcp.config.McpLimits;
import com.innospots.nexus.ai.mcp.config.McpProtocolConfig;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.config.McpToolSelection;
import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.base.json.Jsons;
import com.innospots.nexus.console.permission.authorization.AuthorizationSubjectResolver;
import com.innospots.nexus.console.permission.authorization.ConsoleResourcePermissionAuthorizer;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;
import com.innospots.nexus.spring.ai.mcp.endpoint.NexusMcpResource;

/**
 * Nexus MCP Server 的 Spring 装配。
 *
 * <p>工具目录依赖 {@link EndpointGrantManager} 已完成资源注册。console 的 grant 注册发生在
 * {@code ContextRefreshedEvent}，晚于 Spring 预实例化，因此目录不能在此阶段构建；
 * 由 {@link NexusMcpServerHolder} 在首次访问时构建，并在启动完成后预热。</p>
 *
 * <p>工具实现由宿主注册到 {@link McpOperationRegistry}；未注册的工具在
 * {@code tools/call} 返回 {@code Tool is not wired}。</p>
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(McpServer.class)
@EnableConfigurationProperties(NexusMcpProperties.class)
public class NexusMcpConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(NexusMcpConfiguration.class);

    private final ObjectProvider<NexusMcpServerHolder> holderProvider;

    /**
     * 创建装配。
     *
     * @param holderProvider 延迟解析的 server 持有者
     */
    public NexusMcpConfiguration(ObjectProvider<NexusMcpServerHolder> holderProvider) {
        this.holderProvider = holderProvider;
    }

    /**
     * 供宿主注册工具实现的注册表。
     *
     * @return 空的实现注册表
     */
    @Bean
    @ConditionalOnMissingBean
    McpOperationRegistry mcpOperationRegistry() {
        return new McpOperationRegistry();
    }

    /**
     * 转换为框架无关的 MCP 配置。
     *
     * @param properties Spring 配置项
     * @return MCP 配置
     */
    @Bean
    @ConditionalOnMissingBean
    McpServerConfig mcpServerConfig(NexusMcpProperties properties) {
        NexusMcpProperties.Tools tools = properties.getTools();
        NexusMcpProperties.Limits limits = properties.getLimits();
        return new McpServerConfig(
                properties.isEnabled(),
                McpProtocolConfig.defaults(),
                new McpToolSelection(
                        tools.isAllowlistEnabled(),
                        tools.getInclude(),
                        tools.getExclude(),
                        tools.getPublicTools(),
                        tools.isStrictOutputSchema()),
                new McpLimits(
                        limits.getRequestBytes(),
                        limits.getResponseBytes(),
                        limits.getToolTimeoutMs(),
                        limits.getConcurrentCalls(),
                        limits.getCallsPerMinute()));
    }

    /**
     * 工具准入判定，复用 console 的资源授权。
     *
     * @param authorizer console 资源授权判定
     * @return 准入判定
     */
    @Bean
    @ConditionalOnMissingBean
    McpToolAuthorizer mcpToolAuthorizer(ConsoleResourcePermissionAuthorizer authorizer) {
        return new McpToolAuthorizer(authorizer);
    }

    /**
     * 延迟构建的 MCP Server 持有者。
     *
     * @param endpointGrantManager endpoint 目录
     * @param config               MCP 配置
     * @param authorizer           工具准入
     * @param operations           工具实现注册表
     * @param subjectResolver      鉴权主体解析
     * @return 持有者
     */
    @Bean
    @ConditionalOnMissingBean
    NexusMcpServerHolder nexusMcpServerHolder(
            EndpointGrantManager endpointGrantManager,
            McpServerConfig config,
            McpToolAuthorizer authorizer,
            McpOperationRegistry operations,
            AuthorizationSubjectResolver subjectResolver) {
        return new NexusMcpServerHolder(
                endpointGrantManager, config, authorizer, operations, Jsons.mapper(), subjectResolver);
    }

    /**
     * MCP HTTP 端点（惰性委托），由 Jersey 注册为根资源。
     *
     * @param holder 延迟构建的 server 持有者
     * @return 端点实例
     */
    @Bean
    @ConditionalOnMissingBean
    NexusMcpResource nexusMcpResource(NexusMcpServerHolder holder) {
        return new NexusMcpResource(holder);
    }

    /**
     * 启动完成后预热目录，使 schema 错误尽早暴露并记录规模。
     *
     * @param event 启动完成事件
     */
    @EventListener(ApplicationReadyEvent.class)
    void warmUpCatalog(ApplicationReadyEvent event) {
        McpServer server = holderProvider.getObject().get();
        LOG.info("MCP tool catalog ready: {} tool(s)", server.catalog().all().size());
    }
}
