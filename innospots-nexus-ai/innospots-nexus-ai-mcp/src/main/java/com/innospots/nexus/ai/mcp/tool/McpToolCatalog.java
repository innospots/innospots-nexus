package com.innospots.nexus.ai.mcp.tool;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
 *
 * <p>按模块加载使用 {@link #byModule()} / {@link #visibleByModule(McpToolAccessContext)}：
 * 分组键取自 {@code @EndpointModule#value()}，不是 MCP 协议概念；{@code tools/list}
 * 的 {@code modules} 参数为此提供的可选扩展，标准客户端忽略它仍得到完整列表。</p>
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
        this.bindings = Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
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
        return visibleTo(context, McpToolModuleSelector.ALL);
    }

    /**
     * 当前调用者可见、且属于所选模块的 tool。
     *
     * <p>先做准入过滤，再按模块筛选；模块键取自 {@code @EndpointModule#value()}。
     * 选择器为 {@link McpToolModuleSelector#ALL} 时等价于 {@link #visibleTo(McpToolAccessContext)}。</p>
     *
     * @param context  调用者上下文
     * @param selector 模块选择器；为 {@code null} 时不筛选
     * @return 不可变列表
     */
    public List<McpToolBinding> visibleTo(McpToolAccessContext context, McpToolModuleSelector selector) {
        McpToolModuleSelector effective = selector == null ? McpToolModuleSelector.ALL : selector;
        return bindings.values().stream()
                .filter(effective::matches)
                .filter(binding -> authorizer.authorize(binding, context).allowed())
                .toList();
    }

    /**
     * 全量 tool 按模块分组。
     *
     * <p>模块键来自 {@code @EndpointModule#value()}；键有序，同模块内按 tool 名排序。
     * 不做准入过滤，仅供宿主装配、运维与调试读取。</p>
     *
     * @return 模块键到该模块 tool 的不可变映射
     */
    public Map<String, List<McpToolBinding>> byModule() {
        return groupByModule(bindings.values());
    }

    /**
     * 当前调用者可见的 tool 按模块分组。
     *
     * @param context 调用者上下文
     * @return 模块键到该模块可见 tool 的不可变映射
     */
    public Map<String, List<McpToolBinding>> visibleByModule(McpToolAccessContext context) {
        return visibleByModule(context, McpToolModuleSelector.ALL);
    }

    /**
     * 当前调用者可见、且属于所选模块的 tool 按模块分组。
     *
     * @param context  调用者上下文
     * @param selector 模块选择器；为 {@code null} 时不筛选
     * @return 模块键到该模块可见 tool 的不可变映射
     */
    public Map<String, List<McpToolBinding>> visibleByModule(
            McpToolAccessContext context,
            McpToolModuleSelector selector
    ) {
        return groupByModule(visibleTo(context, selector));
    }

    private static Map<String, List<McpToolBinding>> groupByModule(Collection<McpToolBinding> source) {
        Map<String, List<McpToolBinding>> grouped = new TreeMap<>();
        for (McpToolBinding binding : source) {
            grouped.computeIfAbsent(moduleKeyOf(binding), key -> new ArrayList<>()).add(binding);
        }
        Map<String, List<McpToolBinding>> result = new LinkedHashMap<>();
        for (Map.Entry<String, List<McpToolBinding>> entry : grouped.entrySet()) {
            result.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * 读取绑定的模块键；缺失时归入空串分组，保证不丢 tool。
     */
    private static String moduleKeyOf(McpToolBinding binding) {
        String moduleKey = binding.grant().moduleKey();
        return moduleKey == null || moduleKey.isBlank() ? "" : moduleKey;
    }
}
