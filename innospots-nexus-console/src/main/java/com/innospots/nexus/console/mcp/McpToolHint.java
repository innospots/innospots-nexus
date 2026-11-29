package com.innospots.nexus.console.mcp;

/**
 * MCP tool 的粗粒度行为提示。
 *
 * <p>用于生成 MCP {@code annotations}；更细的幂等性由 HTTP 动词与
 * {@code EndpointGrantAction} 推导。</p>
 */
public enum McpToolHint {

    /**
     * 由 {@code EndpointGrantAction} 推导：READ/EXPORT 视为只读，
     * DELETE/REVOKE 视为破坏性，其余为中性。
     */
    AUTO,

    /**
     * 只读，不改变服务端状态。
     */
    READ_ONLY,

    /**
     * 破坏性操作，可能删除或不可逆修改数据。
     */
    DESTRUCTIVE,

    /**
     * 中性写操作。
     */
    NEUTRAL
}
