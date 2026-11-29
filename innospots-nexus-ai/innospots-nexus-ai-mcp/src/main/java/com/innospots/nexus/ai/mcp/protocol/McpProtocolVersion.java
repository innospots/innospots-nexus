package com.innospots.nexus.ai.mcp.protocol;

/**
 * MCP 协议版本常量。
 *
 * <p>{@link #BASELINE} 是当前 runtime 客户端可用的最高版本：
 * {@code @earendil-works/pi-mcp@1.6.1} 支持到 {@code 2025-11-25}，尚不支持
 * {@code 2026-07-28} 的无状态规范。现代版本作为后续模式追加，不替换基线。</p>
 */
public final class McpProtocolVersion {

    /** 2025-11-25：当前 pi-mcp 支持的最高版本，initialize + session 模型。 */
    public static final String V2025_11_25 = "2025-11-25";

    /** 2026-07-28：无状态、server/discover、每请求 _meta；后续模式。 */
    public static final String V2026_07_28 = "2026-07-28";

    /** 默认基线版本。 */
    public static final String BASELINE = V2025_11_25;

    /** 当前兼容的协议版本。 */
    public static final java.util.List<String> SUPPORTED = java.util.List.of(
            V2025_11_25, "2025-06-18", "2025-03-26", "2024-11-05");

    private McpProtocolVersion() {
    }
}
