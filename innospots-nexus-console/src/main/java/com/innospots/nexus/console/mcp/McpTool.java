package com.innospots.nexus.console.mcp;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 将单条 Jakarta REST 方法标记为 MCP tool 候选。
 *
 * <p>标注意味着“可以作为 tool 暴露”，不代表一定启用；实际暴露由
 * {@code nexus.ai.mcp.tools.allowlist.enabled/include} 配置决定。未标注该注解的方法不会被 MCP 暴露。</p>
 *
 * <p>工具名必须稳定；建议使用 {@code <domain>_<resource>_<action>}，例如
 * {@code permission_grant_role_get}。</p>
 *
 * @see McpToolHint
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface McpTool {

    /**
     * MCP tool 名；同一 MCP Server 内必须唯一。
     */
    String name();

    /**
     * 展示名；为空时回退 {@code @Operation.summary}。
     */
    String title() default "";

    /**
     * 给模型看的能力说明；为空时回退 {@code @Operation.summary}。
     */
    String description() default "";

    /**
     * 行为提示；{@link McpToolHint#AUTO} 时由 {@code EndpointGrantAction} 推导。
     */
    McpToolHint hint() default McpToolHint.AUTO;

    /**
     * 是否允许匿名 endpoint 成为 tool；默认 false，且仍需配置显式放行。
     */
    boolean publicAccess() default false;

    /**
     * 不暴露给模型的参数名，例如内部过滤字段。
     */
    String[] hiddenParameters() default {};

    /**
     * 手动声明输出类型；用于泛型在运行时不可解析的场景。
     *
     * <p>为空（{@link Void}）时尝试从方法返回类型解析；解析失败必须提供
     * {@link #outputSchema()} 或该属性，否则启动期记录 warn 并拒绝生成 outputSchema。</p>
     */
    Class<?> outputType() default Void.class;

    /**
     * 手动提供 JSON Schema（2020-12）形式的输出定义；非空时优先于 {@link #outputType()}。
     */
    String outputSchema() default "";
}
