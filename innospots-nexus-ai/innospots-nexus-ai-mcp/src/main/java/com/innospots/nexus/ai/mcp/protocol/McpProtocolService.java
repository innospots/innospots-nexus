package com.innospots.nexus.ai.mcp.protocol;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.invoke.McpOperationContext;
import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.ai.mcp.schema.McpInputValidator;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.ai.mcp.tool.McpToolBinding;
import com.innospots.nexus.ai.mcp.tool.McpToolCatalog;
import com.innospots.nexus.ai.mcp.tool.McpToolModuleSelector;
import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.base.exception.NexusException;
import com.innospots.nexus.console.mcp.McpToolHint;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * MCP JSON-RPC 处理：initialize、tools/list、tools/call 与通知。
 *
 * <p>只处理协议与结果映射；业务调用通过 {@link McpOperationRegistry} 在进程内完成。</p>
 */
public final class McpProtocolService {

    private static final Logger LOG = LoggerFactory.getLogger(McpProtocolService.class);
    private static final String SERVER_NAME = "nexus-mcp";
    private static final String SERVER_VERSION = "0.1.0-SNAPSHOT";

    /** `tools/list` 的模块筛选参数名（本 Server 扩展，非 MCP 规范）。 */
    static final String MODULES_PARAM = "modules";

    private final McpServerConfig config;
    private final McpToolCatalog catalog;
    private final McpToolAuthorizer authorizer;
    private final McpOperationRegistry operations;
    private final McpInputValidator inputValidator;
    private final ObjectMapper objectMapper;

    /**
     * 创建协议服务。
     *
     * @param config        MCP 配置
     * @param catalog       工具目录
     * @param authorizer    准入判定
     * @param operations    进程内实现
     * @param inputValidator 入参校验
     * @param objectMapper  Jackson mapper
     */
    public McpProtocolService(
            McpServerConfig config,
            McpToolCatalog catalog,
            McpToolAuthorizer authorizer,
            McpOperationRegistry operations,
            McpInputValidator inputValidator,
            ObjectMapper objectMapper
    ) {
        this.config = config;
        this.catalog = catalog;
        this.authorizer = authorizer;
        this.operations = operations;
        this.inputValidator = inputValidator;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理 JSON-RPC 请求。
     *
     * @param request JSON-RPC 请求
     * @param context 调用上下文
     * @return 响应；通知返回 null
     */
    public JsonNode handle(JsonNode request, McpCallContext context) {
        if (request == null || !request.isObject()) {
            return error(null, -32600, "Invalid JSON-RPC request");
        }
        String method = request.path("method").asText("");
        JsonNode id = request.get("id");
        if (method.isBlank()) {
            return error(id, -32600, "Missing JSON-RPC method");
        }
        return switch (method) {
            case "initialize" -> result(id, initialize());
            case "ping" -> result(id, objectMapper.createObjectNode());
            case "tools/list" -> result(id, toolsList(request, context));
            case "tools/call" -> {
                String toolName = request.path("params").path("name").asText("");
                if (catalog.find(toolName).isEmpty()) {
                    yield error(id, -32602, "Unknown tool: " + toolName);
                }
                yield result(id, toolsCall(request, context));
            }
            default -> {
                if (!request.has("id")) {
                    yield null;
                }
                yield error(id, -32601, "Method not found: " + method);
            }
        };
    }

    /**
     * 构造 JSON-RPC 错误响应。
     *
     * @param id      请求 ID；可为 null
     * @param code    错误码
     * @param message 错误消息
     * @return 错误响应
     */
    public ObjectNode errorResponse(JsonNode id, int code, String message) {
        return error(id, code, message);
    }

    private ObjectNode initialize() {
        ObjectNode result = objectMapper.createObjectNode();
        result.put("protocolVersion", config.protocol().baseline());
        ObjectNode capabilities = result.putObject("capabilities");
        capabilities.putObject("tools");
        ObjectNode serverInfo = result.putObject("serverInfo");
        serverInfo.put("name", SERVER_NAME);
        serverInfo.put("version", SERVER_VERSION);
        result.put("instructions", "Nexus platform tools. Only call tools you are authorized to use.");
        return result;
    }

    private ObjectNode toolsList(JsonNode request, McpCallContext context) {
        McpToolModuleSelector selector = moduleSelector(request.path("params"));
        List<McpToolBinding> tools = catalog.visibleTo(context.accessContext(), selector);
        if (LOG.isDebugEnabled()) {
            LOG.debug("tools/list: selector={}, catalogSize={}, visible={}, context={}",
                    selector, catalog.all().size(), tools.size(), context.accessContext());
        }
        ObjectNode result = objectMapper.createObjectNode();
        ArrayNode array = result.putArray("tools");
        for (McpToolBinding binding : tools) {
            ObjectNode tool = array.addObject();
            tool.put("name", binding.name());
            if (!binding.title().isBlank()) {
                tool.put("title", binding.title());
            }
            tool.put("description", binding.description());
            tool.set("inputSchema", binding.inputSchema());
            if (binding.outputSchema() != null) {
                tool.set("outputSchema", binding.outputSchema());
            }
            ObjectNode annotations = tool.putObject("annotations");
            annotations.put("readOnlyHint", readOnly(binding));
            annotations.put("destructiveHint", destructive(binding));
            annotations.put("idempotentHint", idempotent(binding));
        }
        return result;
    }

    /**
     * 解析 `tools/list` 的模块筛选参数。
     *
     * <p>接受 {@code params.modules} 数组；为兼容单值调用也接受字符串。
     * 缺省或空数组表示不筛选。模块键匹配 {@code @EndpointModule#value()}，忽略大小写。</p>
     */
    private McpToolModuleSelector moduleSelector(JsonNode params) {
        JsonNode modulesNode = params.path(MODULES_PARAM);
        if (modulesNode.isMissingNode() || modulesNode.isNull()) {
            return McpToolModuleSelector.ALL;
        }
        if (modulesNode.isTextual()) {
            return McpToolModuleSelector.of(List.of(modulesNode.asText()));
        }
        if (!modulesNode.isArray()) {
            return McpToolModuleSelector.ALL;
        }
        List<String> modules = new ArrayList<>();
        for (JsonNode node : modulesNode) {
            if (node.isTextual() && !node.asText().isBlank()) {
                modules.add(node.asText());
            }
        }
        return McpToolModuleSelector.of(modules);
    }

    private ObjectNode toolsCall(JsonNode request, McpCallContext context) {
        JsonNode params = request.path("params");
        String toolName = params.path("name").asText("");
        JsonNode arguments = params.get("arguments");
        if (arguments == null || arguments.isNull()) {
            arguments = objectMapper.createObjectNode();
        }
        if (toolName.isBlank()) {
            return toolError("Missing tool name");
        }
        McpToolBinding binding = catalog.find(toolName).orElse(null);
        if (binding == null) {
            return toolError("Unknown tool: " + toolName);
        }
        var decision = authorizer.authorize(binding, context.accessContext());
        if (!decision.allowed()) {
            return toolError("Forbidden: " + decision.reason());
        }
        List<String> errors = inputValidator.validate(binding.inputSchema(), arguments);
        if (!errors.isEmpty()) {
            return toolError(String.join("; ", errors));
        }
        var handler = operations.find(toolName).orElse(null);
        if (handler == null) {
            return toolError("Tool is not wired: " + toolName);
        }

        Object entity;
        try {
            McpOperationContext operationContext = new McpOperationContext(
                    toolName, context.authorization(), context.requestId(), context.accessContext());
            entity = handler.apply(operationContext, toArguments(arguments));
        } catch (NexusException ex) {
            entity = R.from(ex);
        } catch (RuntimeException ex) {
            LOG.warn("MCP tool [{}] execution failed", toolName, ex);
            return toolError("Tool execution failed: " + ex.getMessage());
        }
        return success(binding, entity);
    }

    private ObjectNode success(McpToolBinding binding, Object entity) {
        Object payload = entity;
        boolean isError = false;
        if (entity instanceof R<?> response) {
            if (response.success()) {
                payload = response.data();
            } else {
                isError = true;
                Map<String, Object> error = new java.util.LinkedHashMap<>();
                error.put("code", response.code());
                error.put("message", response.message());
                payload = error;
            }
        }
        String text = text(payload, isError);
        ObjectNode result = objectMapper.createObjectNode();
        ArrayNode content = result.putArray("content");
        ObjectNode textBlock = content.addObject();
        textBlock.put("type", "text");
        textBlock.put("text", text);
        result.put("isError", isError);
        if (!isError && binding.outputSchema() != null && payload != null) {
            result.set("structuredContent", objectMapper.valueToTree(payload));
        }
        return result;
    }

    private ObjectNode toolError(String message) {
        ObjectNode result = objectMapper.createObjectNode();
        ArrayNode content = result.putArray("content");
        ObjectNode text = content.addObject();
        text.put("type", "text");
        text.put("text", truncate(message));
        result.put("isError", true);
        return result;
    }

    private String text(Object payload, boolean isError) {
        if (payload == null) {
            return isError ? "Tool execution failed" : "ok";
        }
        try {
            return truncate(objectMapper.writeValueAsString(payload));
        } catch (Exception ex) {
            return truncate(String.valueOf(payload));
        }
    }

    private String truncate(String value) {
        int max = config.limits().responseBytes();
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "...[truncated]";
    }

    private Map<String, Object> toArguments(JsonNode arguments) {
        return objectMapper.convertValue(arguments, new TypeReference<Map<String, Object>>() {
        });
    }

    private ObjectNode result(JsonNode id, ObjectNode result) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("jsonrpc", "2.0");
        if (id != null && !id.isNull()) {
            root.set("id", id);
        }
        root.set("result", result);
        return root;
    }

    private ObjectNode error(JsonNode id, int code, String message) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("jsonrpc", "2.0");
        if (id != null && !id.isNull()) {
            root.set("id", id);
        }
        ObjectNode error = root.putObject("error");
        error.put("code", code);
        error.put("message", message);
        return root;
    }

    private static boolean readOnly(McpToolBinding binding) {
        McpToolHint hint = binding.hint();
        if (hint == McpToolHint.READ_ONLY) {
            return true;
        }
        if (hint == McpToolHint.DESTRUCTIVE || hint == McpToolHint.NEUTRAL) {
            return false;
        }
        return binding.grant().action() == EndpointGrantAction.READ
                || binding.grant().action() == EndpointGrantAction.EXPORT;
    }

    private static boolean destructive(McpToolBinding binding) {
        McpToolHint hint = binding.hint();
        if (hint == McpToolHint.DESTRUCTIVE) {
            return true;
        }
        if (hint == McpToolHint.READ_ONLY || hint == McpToolHint.NEUTRAL) {
            return false;
        }
        return binding.grant().action() == EndpointGrantAction.DELETE
                || binding.grant().action() == EndpointGrantAction.REVOKE;
    }

    private static boolean idempotent(McpToolBinding binding) {
        return switch (binding.httpMethod().toUpperCase()) {
            case "GET", "PUT", "DELETE" -> true;
            default -> false;
        };
    }
}
