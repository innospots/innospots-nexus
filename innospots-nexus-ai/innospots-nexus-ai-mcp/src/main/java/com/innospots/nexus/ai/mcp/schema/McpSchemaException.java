package com.innospots.nexus.ai.mcp.schema;

/**
 * MCP schema 生成失败。
 */
public class McpSchemaException extends RuntimeException {

    /**
     * 创建异常。
     *
     * @param message 说明
     */
    public McpSchemaException(String message) {
        super(message);
    }

    /**
     * 创建异常。
     *
     * @param message 说明
     * @param cause   原因
     */
    public McpSchemaException(String message, Throwable cause) {
        super(message, cause);
    }
}
