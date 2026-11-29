package com.innospots.nexus.ai.mcp.protocol;

import com.innospots.nexus.ai.mcp.security.McpToolAccessContext;

/**
 * 一次 MCP 请求的调用上下文。
 *
 * @param authorization 原始 Authorization 头
 * @param requestId     请求 ID
 * @param accessContext 调用者准入上下文
 */
public record McpCallContext(
        String authorization,
        String requestId,
        McpToolAccessContext accessContext
) {
}
