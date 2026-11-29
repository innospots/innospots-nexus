package com.innospots.nexus.ai.mcp.security;

import com.innospots.nexus.ai.mcp.tool.McpToolBinding;
import com.innospots.nexus.console.permission.authorization.ConsoleResourcePermissionAuthorizer;

/**
 * MCP tool 准入判定。
 *
 * <p>外层只做快速失败与可见性；内层 endpoint 过滤器仍是权威判定。</p>
 */
public final class McpToolAuthorizer {

    private final ConsoleResourcePermissionAuthorizer authorizer;

    /**
     * 创建准入判定。
     *
     * @param authorizer console 资源授权判定
     */
    public McpToolAuthorizer(ConsoleResourcePermissionAuthorizer authorizer) {
        this.authorizer = authorizer;
    }

    /**
     * 判断当前调用者是否可以使用指定 tool。
     *
     * @param binding tool 绑定
     * @param context 调用者上下文
     * @return 准入结果
     */
    public McpToolAccessDecision authorize(McpToolBinding binding, McpToolAccessContext context) {
        if (context == null || context.subject() == null) {
            return McpToolAccessDecision.deny("Authentication is required");
        }
        if (binding.publicAccess()) {
            return McpToolAccessDecision.allow();
        }
        var decision = authorizer.authorizeEndpoint(context.workspaceId(), binding.grant(), context.subject());
        if (decision.allowed()) {
            return McpToolAccessDecision.allow();
        }
        return McpToolAccessDecision.deny(decision.denyReason());
    }
}
