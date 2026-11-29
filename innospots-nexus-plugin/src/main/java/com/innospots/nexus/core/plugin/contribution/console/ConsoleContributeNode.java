package com.innospots.nexus.core.plugin.contribution.console;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.innospots.nexus.base.exception.NexusException;
import com.innospots.nexus.base.i18n.I18nObject;
import com.innospots.nexus.core.plugin.status.PluginStatusCode;

/**
 * console@2 递归贡献节点（MODULE 或 MENU，由 {@link #moduleKey()} 与 {@link #children()} 推导）。
 *
 * <p>MODULE 可以是仅承载子节点的分组，也可以直接携带 {@link #entryPageKey()} 成为可访问叶子。
 * MODULE 还可通过 {@link #matchedUrls()} 声明请求 URL 归属，供 BFF 做 URL 级授权判断。
 * MENU 仅用于显式声明多页面模块下的菜单项；页面访问分组由请求侧 {@code grantGroup}
 * 与 MODULE {@link #viewGroups()} 对齐。</p>
 */
public record ConsoleContributeNode(
        String moduleKey,
        I18nObject displayName,
        I18nObject description,
        int orderIndex,
        String entryPageKey,
        String icon,
        List<ConsolePermissionGroupDeclaration> viewGroups,
        List<ConsolePermissionGroupDeclaration> operationGroups,
        List<String> matchedUrls,
        List<ConsoleContributeNode> children
) {

    /** MODULE {@code viewGroups} / {@code operationGroups} 须包含的分组键。 */
    public static final String DEFAULT_VIEW_GROUP = "view";

    /** 未声明 operationGroups 时的缺省操作分组键。 */
    public static final String DEFAULT_OPERATE_GROUP = "operate";

    private static final Pattern KEY_PATTERN = Pattern.compile("[a-z][a-z0-9]*(?:-[a-z0-9]+)*");
    private static final Pattern GROUP_PATTERN = Pattern.compile("[a-z][a-z0-9]*(?:-[a-z0-9]+)*");
    private static final Pattern MATCHED_URL_PATTERN = Pattern.compile("^/[A-Za-z0-9._~\\-/*{}]*$");
    private static final int MAX_MATCHED_URLS = 64;
    private static final int MAX_MATCHED_URL_LENGTH = 256;

    /**
     * 兼容未声明 {@code matchedUrls} 的调用者。
     */
    public ConsoleContributeNode(
            String moduleKey,
            I18nObject displayName,
            I18nObject description,
            int orderIndex,
            String entryPageKey,
            String icon,
            List<ConsolePermissionGroupDeclaration> viewGroups,
            List<ConsolePermissionGroupDeclaration> operationGroups,
            List<ConsoleContributeNode> children
    ) {
        this(moduleKey, displayName, description, orderIndex, entryPageKey, icon,
                viewGroups, operationGroups, List.of(), children);
    }

    public ConsoleContributeNode {
        List<ConsoleContributeNode> normalizedChildren =
                children == null ? List.of() : List.copyOf(children);
        children = normalizedChildren;
        matchedUrls = normalizeMatchedUrls(matchedUrls);
        viewGroups = viewGroups == null ? List.of() : List.copyOf(viewGroups);
        operationGroups = operationGroups == null ? List.of() : List.copyOf(operationGroups);
        displayName = ConsoleI18n.copy(
                displayName, true, "displayName", PluginStatusCode.RESOURCE_CONFLICT);
        description = ConsoleI18n.copy(
                description, false, "description", PluginStatusCode.RESOURCE_CONFLICT);
        boolean moduleNode = hasText(moduleKey);
        boolean menuNode = !hasText(moduleKey) && hasText(entryPageKey);
        if (moduleNode) {
            moduleKey = requireKey(moduleKey, "moduleKey");
            if (hasText(entryPageKey)) {
                entryPageKey = requireKey(entryPageKey, "entryPageKey");
                if (!normalizedChildren.isEmpty()) {
                    invalid("MODULE page node must not set children");
                }
            } else if (normalizedChildren.isEmpty()) {
                invalid("MODULE node requires entryPageKey or children");
            }
            if (viewGroups.isEmpty()) {
                viewGroups = ConsolePermissionDefaults.defaultViewGroups();
            }
            if (operationGroups.isEmpty()) {
                operationGroups = ConsolePermissionDefaults.defaultOperationGroups();
            }
            requireNonEmptyGroups(viewGroups, "viewGroups");
            requireGroup(viewGroups, "viewGroups", DEFAULT_VIEW_GROUP);
            requireNonEmptyGroups(operationGroups, "operationGroups");
            requireGroup(operationGroups, "operationGroups", DEFAULT_OPERATE_GROUP);
        } else if (menuNode) {
            if (moduleKey != null) {
                invalid("MENU node must not set moduleKey");
            }
            if (!matchedUrls.isEmpty()) {
                invalid("MENU node must not set matchedUrls");
            }
            entryPageKey = requireKey(entryPageKey, "entryPageKey");
        } else {
            invalid("illegal node: need MODULE (empty entry + children) or MENU (entry + no children)");
        }
    }

    public boolean isModule() {
        return hasText(moduleKey);
    }

    public boolean isMenu() {
        return !hasText(moduleKey) && hasText(entryPageKey);
    }

    public String menuResourceKey(String ownerModuleKey) {
        return "menu:" + ownerModuleKey + "." + entryPageKey;
    }

    public String moduleResourceKey() {
        return "module:" + moduleKey;
    }

    public static ConsoleContributeNode module(
            String moduleKey,
            int orderIndex,
            I18nObject displayName,
            I18nObject description,
            List<ConsolePermissionGroupDeclaration> viewGroups,
            List<ConsolePermissionGroupDeclaration> operationGroups,
            List<ConsoleContributeNode> children
    ) {
        List<ConsoleContributeNode> sorted = new ArrayList<>(children);
        sorted.sort(Comparator.comparingInt(ConsoleContributeNode::orderIndex));
        return new ConsoleContributeNode(
                moduleKey,
                displayName,
                description,
                orderIndex,
                null,
                null,
                defaultGroups(viewGroups, ConsolePermissionDefaults.defaultViewGroups()),
                defaultGroups(operationGroups, ConsolePermissionDefaults.defaultOperationGroups()),
                List.of(),
                List.copyOf(sorted));
    }

    public static ConsoleContributeNode menu(
            I18nObject displayName,
            I18nObject description,
            int orderIndex,
            String entryPageKey,
            String icon
    ) {
        return new ConsoleContributeNode(
                null,
                displayName,
                description,
                orderIndex,
                entryPageKey,
                icon,
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }

    public static ConsoleContributeNode menu(
            I18nObject displayName,
            int orderIndex,
            String entryPageKey,
            String icon
    ) {
        return menu(displayName, I18nObject.of(Map.of()), orderIndex, entryPageKey, icon);
    }

    public static ConsoleContributeNode singlePageModule(
            String moduleKey,
            int orderIndex,
            I18nObject displayName,
            I18nObject description,
            String entryPageKey,
            String icon
    ) {
        return singlePageModule(
                moduleKey,
                orderIndex,
                displayName,
                description,
                entryPageKey,
                icon,
                null);
    }

    public static ConsoleContributeNode singlePageModule(
            String moduleKey,
            int orderIndex,
            I18nObject displayName,
            I18nObject description,
            String entryPageKey,
            String icon,
            List<ConsolePermissionGroupDeclaration> viewGroups
    ) {
        return new ConsoleContributeNode(
                moduleKey,
                displayName,
                description,
                orderIndex,
                entryPageKey,
                icon,
                defaultGroups(viewGroups, ConsolePermissionDefaults.defaultViewGroups()),
                ConsolePermissionDefaults.defaultOperationGroups(),
                List.of(),
                List.of());
    }

    private static List<ConsolePermissionGroupDeclaration> defaultGroups(
            List<ConsolePermissionGroupDeclaration> groups,
            List<ConsolePermissionGroupDeclaration> defaults
    ) {
        if (groups == null || groups.isEmpty()) {
            return defaults;
        }
        return groups;
    }

    private static List<String> normalizeMatchedUrls(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        if (values.size() > MAX_MATCHED_URLS) {
            invalid("matchedUrls supports at most " + MAX_MATCHED_URLS + " entries");
        }
        List<String> normalized = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                invalid("matchedUrls must not contain blank values");
            }
            String trimmed = value.trim();
            if (trimmed.length() > MAX_MATCHED_URL_LENGTH
                    || !trimmed.startsWith("/")
                    || !MATCHED_URL_PATTERN.matcher(trimmed).matches()) {
                invalid("invalid matchedUrls entry: " + value);
            }
            if (!seen.add(trimmed)) {
                invalid("duplicate matchedUrls entry: " + trimmed);
            }
            normalized.add(trimmed);
        }
        return List.copyOf(normalized);
    }

    static String requireKey(String value, String field) {
        if (value == null || value.length() > 128 || !KEY_PATTERN.matcher(value).matches()) {
            invalid("invalid " + field + ": " + value);
        }
        return value;
    }

    static String requireGroupKey(String value, String field) {
        if (value == null || value.length() > 128 || !GROUP_PATTERN.matcher(value).matches()) {
            invalid("invalid " + field + ": " + value);
        }
        return value;
    }

    private static void requireNonEmptyGroups(
            List<ConsolePermissionGroupDeclaration> groups,
            String field
    ) {
        if (groups.isEmpty()) {
            invalid(field + " must be non-empty");
        }
    }

    private static void requireGroup(
            List<ConsolePermissionGroupDeclaration> groups,
            String field,
            String requiredGroup
    ) {
        if (groups.isEmpty()) {
            invalid(field + " must be non-empty and include group '" + requiredGroup + "'");
        }
        boolean hasRequired = false;
        for (ConsolePermissionGroupDeclaration group : groups) {
            if (requiredGroup.equals(group.group())) {
                hasRequired = true;
                break;
            }
        }
        if (!hasRequired) {
            invalid(field + " must include group '" + requiredGroup + "'");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void invalid(String message) {
        throw NexusException.build(PluginStatusCode.RESOURCE_CONFLICT, message);
    }
}
