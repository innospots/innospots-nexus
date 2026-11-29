package com.innospots.nexus.ai.mcp.config;

/**
 * 运行限制。
 *
 * @param requestBytes    请求体上限
 * @param responseBytes   响应体上限
 * @param toolTimeoutMs   单工具超时
 * @param concurrentCalls 全局并发
 * @param callsPerMinute  每用户每分钟调用上限
 */
public record McpLimits(
        int requestBytes,
        int responseBytes,
        long toolTimeoutMs,
        int concurrentCalls,
        int callsPerMinute
) {

    /**
     * 默认限制。
     *
     * @return 默认配置
     */
    public static McpLimits defaults() {
        return new McpLimits(1024 * 1024, 256 * 1024, 10_000L, 16, 60);
    }
}
