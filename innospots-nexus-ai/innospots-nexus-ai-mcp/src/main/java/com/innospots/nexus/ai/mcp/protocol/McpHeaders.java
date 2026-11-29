package com.innospots.nexus.ai.mcp.protocol;

/**
 * MCP HTTP 头常量。
 */
public final class McpHeaders {

    /** 协议版本头。 */
    public static final String PROTOCOL_VERSION = "MCP-Protocol-Version";

    /** JSON-RPC 方法名镜像头。 */
    public static final String METHOD = "Mcp-Method";

    /** tool 名 / 资源 URI 镜像头。 */
    public static final String NAME = "Mcp-Name";

    /** 旧版 Streamable HTTP 会话头；仅兼容模式读取。 */
    public static final String SESSION_ID = "Mcp-Session-Id";

    private McpHeaders() {
    }
}
