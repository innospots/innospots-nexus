package com.innospots.nexus.ai.mcp.config;

/**
 * MCP Server 配置。
 *
 * @param enabled  是否启用
 * @param protocol 协议配置
 * @param tools    工具选择
 * @param limits   运行限制
 */
public record McpServerConfig(
        boolean enabled,
        McpProtocolConfig protocol,
        McpToolSelection tools,
        McpLimits limits
) {

    /**
     * 默认配置：启用、`2025-11-25`、allowlist 开启。
     *
     * @return 默认配置
     */
    public static McpServerConfig defaults() {
        return new McpServerConfig(
                true,
                McpProtocolConfig.defaults(),
                McpToolSelection.defaults(),
                McpLimits.defaults());
    }
}
