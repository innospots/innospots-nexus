package com.innospots.nexus.ai.mcp.tool;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.innospots.nexus.ai.mcp.config.McpServerConfig;
import com.innospots.nexus.ai.mcp.schema.McpAnnotationSchemaBuilder;
import com.innospots.nexus.ai.mcp.security.McpToolAuthorizer;
import com.innospots.nexus.console.mcp.McpTool;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantDescriptor;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantManager;
import com.innospots.nexus.core.endpoint.grant.support.ResolvedEndpointGrant;

/**
 * 从 endpoint 元数据与 {@code @McpTool} 注解组装工具目录。
 */
public final class McpToolCatalogAssembler {

    private static final Logger LOG = LoggerFactory.getLogger(McpToolCatalogAssembler.class);

    private final EndpointGrantManager endpointGrantManager;
    private final McpServerConfig config;
    private final McpAnnotationSchemaBuilder schemaBuilder;
    private final McpToolAuthorizer authorizer;

    /**
     * 创建组装器。
     *
     * @param endpointGrantManager endpoint 目录
     * @param config               MCP 配置
     * @param schemaBuilder        schema 生成器
     * @param authorizer           准入判定
     */
    public McpToolCatalogAssembler(
            EndpointGrantManager endpointGrantManager,
            McpServerConfig config,
            McpAnnotationSchemaBuilder schemaBuilder,
            McpToolAuthorizer authorizer
    ) {
        this.endpointGrantManager = endpointGrantManager;
        this.config = config;
        this.schemaBuilder = schemaBuilder;
        this.authorizer = authorizer;
    }

    /**
     * 构建不可变工具目录。
     *
     * @return 工具目录
     */
    public McpToolCatalog assemble() {
        Map<String, McpToolBinding> bindings = new LinkedHashMap<>();
        for (var moduleCatalog : endpointGrantManager.allModuleCatalogs().values()) {
            for (EndpointGrantDescriptor descriptor : distinct(moduleCatalog.readOnly(), moduleCatalog.operable())) {
                assembleOne(descriptor).ifPresent(binding -> {
                    if (bindings.putIfAbsent(binding.name(), binding) != null) {
                        throw new IllegalStateException("Duplicate MCP tool name: " + binding.name());
                    }
                });
            }
        }
        return new McpToolCatalog(bindings.values(), authorizer);
    }

    private Optional<McpToolBinding> assembleOne(EndpointGrantDescriptor descriptor) {
        Method method = endpointGrantManager.resolveMethod(descriptor).orElse(null);
        if (method == null) {
            LOG.warn("Cannot resolve endpoint method for MCP tool candidate: {}#{}",
                    descriptor.resourceClass(), descriptor.resourceMethod());
            return Optional.empty();
        }
        Class<?> resourceClass = loadClass(descriptor.resourceClass());
        ResolvedTool resolved = resolveTool(method, resourceClass);
        if (resolved == null) {
            return Optional.empty();
        }
        McpTool tool = resolved.tool();
        Method schemaMethod = resolved.method();
        if (!config.tools().allows(tool.name())) {
            return Optional.empty();
        }
        if ((descriptor.ignoreAuth() || descriptor.ignorePermission()) && !tool.publicAccess()) {
            return Optional.empty();
        }
        if (tool.publicAccess() && !config.tools().publicTools().contains(tool.name())) {
            return Optional.empty();
        }

        var inputSchema = schemaBuilder.inputSchema(schemaMethod, tool);
        var outputSchema = schemaBuilder.outputSchema(schemaMethod, tool);
        ResolvedEndpointGrant grant = toGrant(descriptor);
        String title = firstNonBlank(tool.title(), summary(schemaMethod), tool.name());
        String description = firstNonBlank(tool.description(), summary(schemaMethod), tool.name());

        return Optional.of(new McpToolBinding(
                tool.name(),
                title,
                description,
                descriptor.httpMethod(),
                descriptor.path(),
                descriptor.resourceClass(),
                descriptor.resourceMethod(),
                grant,
                inputSchema,
                outputSchema,
                tool.hint(),
                tool.publicAccess()));
    }

    private static java.util.List<EndpointGrantDescriptor> distinct(
            java.util.List<EndpointGrantDescriptor> readOnly,
            java.util.List<EndpointGrantDescriptor> operable
    ) {
        Map<String, EndpointGrantDescriptor> distinct = new LinkedHashMap<>();
        for (EndpointGrantDescriptor descriptor : readOnly) {
            distinct.put(key(descriptor), descriptor);
        }
        for (EndpointGrantDescriptor descriptor : operable) {
            distinct.putIfAbsent(key(descriptor), descriptor);
        }
        return java.util.List.copyOf(distinct.values());
    }

    private static String key(EndpointGrantDescriptor descriptor) {
        return descriptor.resourceClass() + "#" + descriptor.resourceMethod();
    }

    private static Class<?> loadClass(String className) {
        try {
            return Class.forName(className, false, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("Cannot load endpoint class: " + className, ex);
        }
    }

    private static ResolvedTool resolveTool(Method method, Class<?> resourceClass) {
        McpTool direct = method.getAnnotation(McpTool.class);
        if (direct != null) {
            return new ResolvedTool(direct, method);
        }
        for (Class<?> iface : resourceClass.getInterfaces()) {
            try {
                Method declared = iface.getMethod(method.getName(), method.getParameterTypes());
                McpTool onInterface = declared.getAnnotation(McpTool.class);
                if (onInterface != null) {
                    return new ResolvedTool(onInterface, declared);
                }
            } catch (NoSuchMethodException ignored) {
                // continue
            }
        }
        return null;
    }

    private record ResolvedTool(McpTool tool, Method method) {
    }

    private static String summary(Method method) {
        org.eclipse.microprofile.openapi.annotations.Operation operation =
                method.getAnnotation(org.eclipse.microprofile.openapi.annotations.Operation.class);
        return operation == null ? "" : operation.summary();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static ResolvedEndpointGrant toGrant(EndpointGrantDescriptor descriptor) {
        return new ResolvedEndpointGrant(
                descriptor.moduleKey(),
                descriptor.domainKey(),
                descriptor.grantGroup(),
                descriptor.action(),
                descriptor.name(),
                null,
                descriptor.recordArgs(),
                descriptor.auditLog(),
                descriptor.ignorePermission(),
                descriptor.ignoreAuth());
    }
}
