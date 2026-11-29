package com.innospots.nexus.ai.mcp.security;

import com.innospots.nexus.console.permission.authorization.AuthorizationSubject;

/**
 * MCP tool 准入上下文。
 *
 * @param workspaceId   当前 workspace；platform scope 下可为 null
 * @param subject       当前登录主体
 * @param platformScope 是否平台作用域
 */
public record McpToolAccessContext(
        String workspaceId,
        AuthorizationSubject subject,
        boolean platformScope
) {
}
