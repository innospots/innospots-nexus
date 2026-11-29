package com.innospots.nexus.ai.mcp.tool;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.innospots.nexus.ai.mcp.security.McpToolAccessContext;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;

/**
 * 不可变 MCP tool 目录。
 *
 * <p>启动期构建，配置重载时整体替换；{@link #all()} 返回按名称排序的稳定顺序。</p>
 */
public final class McpToolCatalog {

    private final Map<String, McpToolBinding> bindings;
    private final McpToolAuthorizer authorizer;

    /**
     * 构建目录。
     *
     * @param bindings   工具绑定
     * @param authorizer 准入判定
     */
    public McpToolCatalog(Collection<McpToolBinding> bindings, McpToolAuthorizer authorizer) {
        Map<String, McpToolBinding> sorted = new TreeMap<>();
        for (McpToolBinding binding : bindings) {
            if (sorted.put(binding.name(), binding) != null) {
                throw new IllegalStateException("Duplicate MCP tool name: " + binding.name());
            }
        }
        this.bindings = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
        this.authorizer = authorizer;
    }

    /**
     * 按名称查找 tool。
     *
     * @param toolName tool 名
     * @return 绑定；不存在时为空
     */
    public Optional<McpToolBinding> find(String toolName) {
        if (toolName == null || toolName.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(bindings.get(toolName));
    }

    /**
     * 全部 tool，按名称稳定排序。
     *
     * @return 不可变列表
     */
    public List<McpToolBinding> all() {
        return List.copyOf(bindings.values());
    }

    /**
     * 当前调用者可见的 tool。
     *
     * @param context 调用者上下文
     * @return 不可变列表
     */
    public List<McpToolBinding> visibleTo(McpToolAccessContext context) {
        return bindings.values().stream()
                .filter(binding -> authorizer.authorize(binding, context).allowed())
                .toList();
    }
}
