package com.innospots.nexus.ai.mcp.invoke;

import com.innospots.nexus.ai.mcp.security.McpToolAccessContext;

/**
 * 一次 MCP tool 调用的上下文。
 *
 * @param toolName      tool 名
 * @param authorization 原始 Authorization 头
 * @param requestId     请求 ID
 * @param accessContext 调用者准入上下文
 */
public record McpOperationContext(
        String toolName,
        String authorization,
        String requestId,
        McpToolAccessContext accessContext
) {
}
