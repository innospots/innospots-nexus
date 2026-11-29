package com.innospots.nexus.ai.mcp.security;

/**
 * MCP tool 准入结果。
 *
 * @param allowed 是否允许
 * @param reason  拒绝原因；允许时为 null
 */
public record McpToolAccessDecision(boolean allowed, String reason) {

    /**
     * 允许访问。
     *
     * @return 允许结果
     */
    public static McpToolAccessDecision allow() {
        return new McpToolAccessDecision(true, null);
    }

    /**
     * 拒绝访问。
     *
     * @param reason 可读原因
     * @return 拒绝结果
     */
    public static McpToolAccessDecision deny(String reason) {
        return new McpToolAccessDecision(false, reason);
    }
}
