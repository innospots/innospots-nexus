package com.innospots.nexus.ai.mcp.config;

import java.util.Set;

/**
 * 工具选择配置。
 *
 * <p>未标注 {@code @McpTool} 的 endpoint 永不暴露；本配置只决定已标注工具中哪些启用。</p>
 *
 * @param allowlistEnabled 是否启用 allowlist；关闭时暴露全部已标注工具
 * @param include          allowlist 命中的工具名
 * @param exclude          始终排除的工具名
 * @param publicTools      允许 `publicAccess=true` 的工具名
 * @param strictOutputSchema 输出类型无法解析时是否启动失败
 */
public record McpToolSelection(
        boolean allowlistEnabled,
        Set<String> include,
        Set<String> exclude,
        Set<String> publicTools,
        boolean strictOutputSchema
) {

    /**
     * 复制集合并提供默认值。
     */
    public McpToolSelection {
        include = include == null ? Set.of() : Set.copyOf(include);
        exclude = exclude == null ? Set.of() : Set.copyOf(exclude);
        publicTools = publicTools == null ? Set.of() : Set.copyOf(publicTools);
    }

    /**
     * 默认：开启 allowlist，不包含任何工具。
     *
     * @return 默认配置
     */
    public static McpToolSelection defaults() {
        return new McpToolSelection(true, Set.of(), Set.of(), Set.of(), false);
    }

    /**
     * 判断工具是否允许暴露。
     *
     * @param toolName 工具名
     * @return 允许时为 true
     */
    public boolean allows(String toolName) {
        if (toolName == null || toolName.isBlank() || exclude.contains(toolName)) {
            return false;
        }
        return !allowlistEnabled || include.contains(toolName);
    }
}
