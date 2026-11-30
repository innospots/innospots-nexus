package com.innospots.nexus.ai.mcp.tool;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import com.innospots.nexus.core.endpoint.grant.support.ResolvedEndpointGrant;

/**
 * 按模块筛选 tool 的选择器。
 *
 * <p>模块键取自 {@code @EndpointModule#value()}，与 console@2 MODULE 的
 * {@code moduleKey} 一致；比较时忽略大小写与首尾空白。空集合表示不筛选。</p>
 *
 * <p>该类型不是 MCP 协议概念：{@code tools/list} 的 {@code modules} 参数是本 Server
 * 的扩展，标准客户端会忽略它并仍然收到完整列表。</p>
 */
public record McpToolModuleSelector(Set<String> modules) {

    /** 不筛选的选择器。 */
    public static final McpToolModuleSelector ALL = new McpToolModuleSelector(Set.of());

    public McpToolModuleSelector {
        modules = normalize(modules);
    }

    /**
     * 根据模块键集合创建选择器。
     *
     * @param modules 模块键；为 {@code null} 或空表示不筛选
     * @return 选择器
     */
    public static McpToolModuleSelector of(Collection<String> modules) {
        return new McpToolModuleSelector(modules == null ? Set.of() : new LinkedHashSet<>(modules));
    }

    /**
     * 是否不筛选。
     *
     * @return 未指定任何模块时为 {@code true}
     */
    public boolean isAll() {
        return modules.isEmpty();
    }

    /**
     * 判断 tool 是否属于所选模块。
     *
     * @param binding tool 绑定
     * @return 未筛选或命中任一模块键时为 {@code true}
     */
    public boolean matches(McpToolBinding binding) {
        if (modules.isEmpty()) {
            return true;
        }
        ResolvedEndpointGrant grant = binding.grant();
        return modules.contains(normalizeKey(grant.moduleKey()));
    }

    private static Set<String> normalize(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Collection<String> kept = new ArrayList<>();
        for (String value : raw) {
            String key = normalizeKey(value);
            if (!key.isEmpty()) {
                kept.add(key);
            }
        }
        return kept.isEmpty() ? Set.of() : Set.copyOf(new LinkedHashSet<>(kept));
    }

    private static String normalizeKey(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
