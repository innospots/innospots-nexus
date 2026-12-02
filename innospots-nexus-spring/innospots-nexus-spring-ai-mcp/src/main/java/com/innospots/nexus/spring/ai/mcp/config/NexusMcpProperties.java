package com.innospots.nexus.spring.ai.mcp.config;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nexus MCP Server 的 Spring 配置项。
 *
 * <p>配置只决定“哪些已标注工具被暴露”，不决定“谁有权限调用”；
 * 权限始终由 console 的授权过滤器做权威判定。</p>
 *
 * @see com.innospots.nexus.ai.mcp.config.McpToolSelection
 */
@ConfigurationProperties(prefix = "nexus.ai.mcp")
public class NexusMcpProperties {

    /**
     * 是否启用 MCP Server；关闭时 {@code POST /mcp} 返回 503。
     */
    private boolean enabled = true;

    /**
     * 工具选择配置。
     */
    private Tools tools = new Tools();

    /**
     * 运行限制配置。
     */
    private Limits limits = new Limits();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Tools getTools() {
        return tools;
    }

    public void setTools(Tools tools) {
        this.tools = tools == null ? new Tools() : tools;
    }

    public Limits getLimits() {
        return limits;
    }

    public void setLimits(Limits limits) {
        this.limits = limits == null ? new Limits() : limits;
    }

    /**
     * 工具选择配置。
     *
     * <p>默认关闭 allowlist 以外的工具：{@code enabled=true} 且 {@code include} 为空时
     * 一个工具都不暴露。要暴露全部已标注工具，须置 {@code enabled=false}。</p>
     */
    public static class Tools {

        /**
         * 是否启用 allowlist；为 {@code true} 时只有 {@link #include} 命中的工具暴露。
         */
        private boolean allowlistEnabled = true;

        /**
         * allowlist 命中的工具名。
         */
        private Set<String> include = new LinkedHashSet<>();

        /**
         * 始终排除的工具名。
         */
        private Set<String> exclude = new LinkedHashSet<>();

        /**
         * 允许 {@code publicAccess=true} 的工具名。
         */
        private Set<String> publicTools = new LinkedHashSet<>();

        /**
         * 输出类型无法解析时是否启动失败。
         */
        private boolean strictOutputSchema = false;

        public boolean isAllowlistEnabled() {
            return allowlistEnabled;
        }

        public void setAllowlistEnabled(boolean allowlistEnabled) {
            this.allowlistEnabled = allowlistEnabled;
        }

        public Set<String> getInclude() {
            return include;
        }

        public void setInclude(Set<String> include) {
            this.include = include == null ? new LinkedHashSet<>() : include;
        }

        public Set<String> getExclude() {
            return exclude;
        }

        public void setExclude(Set<String> exclude) {
            this.exclude = exclude == null ? new LinkedHashSet<>() : exclude;
        }

        public Set<String> getPublicTools() {
            return publicTools;
        }

        public void setPublicTools(Set<String> publicTools) {
            this.publicTools = publicTools == null ? new LinkedHashSet<>() : publicTools;
        }

        public boolean isStrictOutputSchema() {
            return strictOutputSchema;
        }

        public void setStrictOutputSchema(boolean strictOutputSchema) {
            this.strictOutputSchema = strictOutputSchema;
        }
    }

    /**
     * 运行限制配置。
     */
    public static class Limits {

        /**
         * 请求体上限（字节）。
         */
        private int requestBytes = 1024 * 1024;

        /**
         * 响应体上限（字节）。
         */
        private int responseBytes = 256 * 1024;

        /**
         * 单工具超时（毫秒）。
         */
        private long toolTimeoutMs = 10_000L;

        /**
         * 全局并发上限。
         */
        private int concurrentCalls = 16;

        /**
         * 每用户每分钟调用上限。
         */
        private int callsPerMinute = 60;

        public int getRequestBytes() {
            return requestBytes;
        }

        public void setRequestBytes(int requestBytes) {
            this.requestBytes = requestBytes;
        }

        public int getResponseBytes() {
            return responseBytes;
        }

        public void setResponseBytes(int responseBytes) {
            this.responseBytes = responseBytes;
        }

        public long getToolTimeoutMs() {
            return toolTimeoutMs;
        }

        public void setToolTimeoutMs(long toolTimeoutMs) {
            this.toolTimeoutMs = toolTimeoutMs;
        }

        public int getConcurrentCalls() {
            return concurrentCalls;
        }

        public void setConcurrentCalls(int concurrentCalls) {
            this.concurrentCalls = concurrentCalls;
        }

        public int getCallsPerMinute() {
            return callsPerMinute;
        }

        public void setCallsPerMinute(int callsPerMinute) {
            this.callsPerMinute = callsPerMinute;
        }
    }
}
