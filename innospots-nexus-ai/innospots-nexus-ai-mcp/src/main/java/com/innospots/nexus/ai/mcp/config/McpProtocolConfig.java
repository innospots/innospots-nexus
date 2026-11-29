package com.innospots.nexus.ai.mcp.config;

import com.innospots.nexus.ai.mcp.protocol.McpProtocolVersion;

/**
 * MCP 协议配置。
 *
 * @param baseline      基线版本
 * @param modernEnabled 是否启用 `2026-07-28` 模式
 */
public record McpProtocolConfig(String baseline, boolean modernEnabled) {

    /**
     * 默认：`2025-11-25`，不启用现代模式。
     *
     * @return 默认配置
     */
    public static McpProtocolConfig defaults() {
        return new McpProtocolConfig(McpProtocolVersion.BASELINE, false);
    }
}
