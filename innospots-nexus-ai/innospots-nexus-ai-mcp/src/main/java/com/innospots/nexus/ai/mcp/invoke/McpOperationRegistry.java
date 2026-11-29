package com.innospots.nexus.ai.mcp.invoke;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * 工具名到进程内实现的注册表。
 *
 * <p>宿主或业务模块按 tool 名注册实现；实现内部负责调用 service、授权与审计。
 * 这是 MCP 与业务之间唯一的进程内边界。</p>
 */
public final class McpOperationRegistry {

    private final Map<String, BiFunction<McpOperationContext, Map<String, Object>, Object>> handlers =
            new ConcurrentHashMap<>();

    /**
     * 注册工具实现。
     *
     * @param toolName 工具名
     * @param handler  实现；(context, arguments) → 结果，通常为 {@code R<?>}
     * @return this
     */
    public McpOperationRegistry register(
            String toolName,
            BiFunction<McpOperationContext, Map<String, Object>, Object> handler
    ) {
        if (toolName == null || toolName.isBlank() || handler == null) {
            throw new IllegalArgumentException("toolName and handler are required");
        }
        if (handlers.putIfAbsent(toolName, handler) != null) {
            throw new IllegalStateException("Duplicate MCP operation handler: " + toolName);
        }
        return this;
    }

    /**
     * 查找实现。
     *
     * @param toolName 工具名
     * @return 实现；未注册时为空
     */
    public Optional<BiFunction<McpOperationContext, Map<String, Object>, Object>> find(String toolName) {
        return Optional.ofNullable(handlers.get(toolName));
    }
}
