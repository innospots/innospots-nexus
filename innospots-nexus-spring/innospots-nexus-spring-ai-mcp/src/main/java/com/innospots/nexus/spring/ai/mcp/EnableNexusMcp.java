package com.innospots.nexus.spring.ai.mcp;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Import;

import com.innospots.nexus.spring.ai.mcp.config.NexusMcpConfiguration;

/**
 * 显式启用 Nexus MCP Server 的 Spring 装配。
 *
 * <p>暴露 {@code POST /mcp}；工具目录来自容器中已注册的 JAX-RS 资源上的 {@code @McpTool}。
 * 工具实现必须由宿主通过 {@code McpOperationRegistry} 注册，否则 {@code tools/call} 返回
 * {@code Tool is not wired}。</p>
 *
 * <p>必须在 {@code EndpointGrantManager} 完成资源注册之后构建目录；装配在
 * {@code ApplicationReadyEvent} 阶段完成。</p>
 *
 * @see NexusMcpConfiguration
 * @see com.innospots.nexus.spring.ai.mcp.config.NexusMcpProperties
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(NexusMcpConfiguration.class)
public @interface EnableNexusMcp {
}
