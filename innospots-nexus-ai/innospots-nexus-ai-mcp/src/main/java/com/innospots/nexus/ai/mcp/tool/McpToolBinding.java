package com.innospots.nexus.ai.mcp.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.innospots.nexus.console.mcp.McpToolHint;
import com.innospots.nexus.core.endpoint.grant.support.ResolvedEndpointGrant;

/**
 * 单个 MCP tool 的运行时绑定。
 *
 * <p>{@code pathTemplate} 与 {@code httpMethod} 只用于构造进程内分发请求，不是网络地址；
 * 真正的调用目标是 {@code resourceClass} + {@code resourceMethod}。</p>
 *
 * @param name           tool 名
 * @param title          展示名
 * @param description    给模型的能力说明
 * @param httpMethod     HTTP 动词
 * @param pathTemplate   合并后的 JAX-RS 路径模板
 * @param resourceClass  资源实现类名
 * @param resourceMethod 资源方法名
 * @param grant          授权/审计元数据
 * @param inputSchema    JSON Schema 2020-12 输入定义
 * @param outputSchema   可选输出定义；为 null 时不返回 structuredContent
 * @param hint           行为提示
 * @param publicAccess   是否允许匿名 endpoint
 */
public record McpToolBinding(
        String name,
        String title,
        String description,
        String httpMethod,
        String pathTemplate,
        String resourceClass,
        String resourceMethod,
        ResolvedEndpointGrant grant,
        JsonNode inputSchema,
        JsonNode outputSchema,
        McpToolHint hint,
        boolean publicAccess
) {
}
