/**
 * Nexus MCP Server 运行时。
 *
 * <p>只依赖 {@code console}（及传递的 core/base），不依赖 Servlet、Jersey、Spring、
 * Quarkus 或 portal/platform。业务调用通过 {@code invoke.McpEndpointInvoker} 端口完成，
 * 由宿主适配层实现进程内分发。</p>
 */
package com.innospots.nexus.ai.mcp;
