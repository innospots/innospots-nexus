package com.innospots.nexus.sample.platform;

/**
 * 示例运营平台扩展的模块键、领域键与插件标识常量。
 *
 * <p>{@link #MODULE_KEY} 与 {@link #DOMAIN_KEY} 用于 {@code @EndpointModule}，同时决定
 * MCP 工具目录的模块分组与 {@code tools/list} 的 {@code params.modules} 筛选键。</p>
 *
 * @author Smars
 * @date 2026/12/01
 */
public final class SamplePlatformConstant {

    /**
     * 示例扩展的模块键（MCP {@code params.modules} 筛选键）。
     */
    public static final String MODULE_KEY = "sample";

    /**
     * 示例扩展的领域键，与 {@code plugin-declaration.yaml} 的 {@code domainKey} 对齐。
     */
    public static final String DOMAIN_KEY = "sample";

    /**
     * 示例扩展的插件标识。
     */
    public static final String PLUGIN_ID = "com.innospots.nexus.sample.platform.console";

    /**
     * 管理台公告路径前缀。
     */
    public static final String CONSOLE_ANNOUNCEMENTS_PATH = "/platform/console/sample/announcements";

    /**
     * 对外公告路径前缀。
     */
    public static final String INBOUND_ANNOUNCEMENTS_PATH = "/platform/api/sample/announcements";

    private SamplePlatformConstant() {
    }
}
