package com.innospots.nexus.ai.mcp.schema;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.MatrixParam;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.mcp.McpTool;

/**
 * 从 Java 类型与 MicroProfile OpenAPI 注解生成 MCP JSON Schema。
 *
 * <p>不读取构建期 OpenAPI YAML。输入无法解析时抛出 {@link McpSchemaException}；
 * 输出无法解析时记录 warn 并返回 null，要求作者通过 {@link McpTool#outputType()}
 * 或 {@link McpTool#outputSchema()} 补充。</p>
 */
public final class McpAnnotationSchemaBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(McpAnnotationSchemaBuilder.class);
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final ObjectMapper objectMapper;
    private final boolean strictOutputSchema;

    /**
     * 使用默认 {@link ObjectMapper}。
     */
    public McpAnnotationSchemaBuilder() {
        this(new ObjectMapper(), false);
    }

    /**
     * 使用指定 {@link ObjectMapper}。
     *
     * @param objectMapper Jackson mapper
     */
    public McpAnnotationSchemaBuilder(ObjectMapper objectMapper) {
        this(objectMapper, false);
    }

    /**
     * 使用指定 {@link ObjectMapper} 与严格模式。
     *
     * @param objectMapper       Jackson mapper
     * @param strictOutputSchema 输出类型无法解析时是否失败
     */
    public McpAnnotationSchemaBuilder(ObjectMapper objectMapper, boolean strictOutputSchema) {
        this.objectMapper = objectMapper;
        this.strictOutputSchema = strictOutputSchema;
    }

    /**
     * 生成输入 schema。
     *
     * @param method 资源方法
     * @param tool   MCP 注解
     * @return JSON Schema 2020-12 object
     */
    public ObjectNode inputSchema(Method method, McpTool tool) {
        ObjectNode root = objectSchema();
        ObjectNode properties = root.putObject("properties");
        ArrayNode required = root.putArray("required");
        Set<String> hidden = Set.of(tool.hiddenParameters());
        Set<Class<?>> visiting = new LinkedHashSet<>();
        boolean bodySeen = false;

        for (Parameter parameter : method.getParameters()) {
            if (isContext(parameter)) {
                continue;
            }
            String pathName = pathName(parameter);
            if (pathName != null) {
                addParameter(properties, required, pathName, parameter, hidden, visiting, true);
                continue;
            }
            String queryName = queryName(parameter);
            if (queryName != null) {
                addParameter(properties, required, queryName, parameter, hidden, visiting, isRequired(parameter));
                continue;
            }
            if (headerName(parameter) != null || cookieName(parameter) != null
                    || matrixName(parameter) != null || formName(parameter) != null) {
                continue;
            }
            if (parameter.isAnnotationPresent(BeanParam.class)) {
                throw new McpSchemaException("@BeanParam is not supported for MCP tool schema: " + parameter);
            }
            if (bodySeen) {
                throw new McpSchemaException("Multiple body parameters are not supported: " + method);
            }
            bodySeen = true;
            ObjectNode body = typeSchema(parameter.getParameterizedType(), visiting);
            mergeBody(properties, required, body, hidden);
        }

        if (required.isEmpty()) {
            root.remove("required");
        }
        return root;
    }

    /**
     * 生成输出 schema。
     *
     * @param method 资源方法
     * @param tool   MCP 注解
     * @return JSON Schema；无法解析时为 null
     */
    public ObjectNode outputSchema(Method method, McpTool tool) {
        if (tool.outputSchema() != null && !tool.outputSchema().isBlank()) {
            try {
                JsonNode parsed = objectMapper.readTree(tool.outputSchema());
                if (!(parsed instanceof ObjectNode object)) {
                    throw new McpSchemaException("@McpTool.outputSchema must be a JSON object: " + tool.name());
                }
                return object;
            } catch (McpSchemaException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new McpSchemaException("Invalid @McpTool.outputSchema for " + tool.name(), ex);
            }
        }
        Type type = tool.outputType() == Void.class ? method.getGenericReturnType() : tool.outputType();
        Type unwrapped = unwrapResult(type);
        if (unwrapped == null) {
            String message = "MCP tool [" + tool.name() + "] output type unresolved; "
                    + "declare @McpTool.outputType or outputSchema "
                    + "(resource=" + method.getDeclaringClass().getName() + "#" + method.getName() + ")";
            if (strictOutputSchema) {
                throw new McpSchemaException(message);
            }
            LOG.warn(message);
            return null;
        }
        try {
            ObjectNode schema = typeSchema(unwrapped, new LinkedHashSet<>());
            if (!"object".equals(schema.path("type").asText())) {
                String message = "MCP tool [" + tool.name() + "] output type is not an object; "
                        + "structuredContent will be omitted. Declare @McpTool.outputType or outputSchema "
                        + "(resource=" + method.getDeclaringClass().getName() + "#" + method.getName() + ")";
                if (strictOutputSchema) {
                    throw new McpSchemaException(message);
                }
                LOG.warn(message);
                return null;
            }
            return schema;
        } catch (McpSchemaException ex) {
            if (strictOutputSchema) {
                throw ex;
            }
            LOG.warn("MCP tool [{}] output schema unresolved: {} (resource={}#{})",
                    tool.name(), ex.getMessage(), method.getDeclaringClass().getName(), method.getName());
            return null;
        }
    }

    private void addParameter(
            ObjectNode properties,
            ArrayNode required,
            String name,
            Parameter parameter,
            Set<String> hidden,
            Set<Class<?>> visiting,
            boolean isRequired
    ) {
        if (hidden.contains(name)) {
            return;
        }
        ObjectNode property = typeSchema(parameter.getParameterizedType(), visiting);
        applyAnnotations(property, parameter);
        properties.set(name, property);
        if (isRequired) {
            required.add(name);
        }
    }

    private void mergeBody(ObjectNode properties, ArrayNode required, ObjectNode body, Set<String> hidden) {
        ObjectNode filtered = body.deepCopy();
        if (!hidden.isEmpty()) {
            JsonNode hiddenProperties = filtered.get("properties");
            if (hiddenProperties instanceof ObjectNode object) {
                for (String name : hidden) {
                    object.remove(name);
                }
            }
            JsonNode hiddenRequired = filtered.get("required");
            if (hiddenRequired instanceof ArrayNode array) {
                ArrayNode kept = NODES.arrayNode();
                for (JsonNode node : array) {
                    if (!hidden.contains(node.asText())) {
                        kept.add(node);
                    }
                }
                if (kept.isEmpty()) {
                    filtered.remove("required");
                } else {
                    filtered.set("required", kept);
                }
            }
        }
        JsonNode bodyProperties = filtered.get("properties");
        if (bodyProperties == null || !"object".equals(filtered.path("type").asText())) {
            properties.set("body", filtered);
            required.add("body");
            return;
        }
        var fields = bodyProperties.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            if (properties.has(entry.getKey())) {
                properties.set("body", filtered);
                required.add("body");
                return;
            }
            properties.set(entry.getKey(), entry.getValue());
        }
        filtered.path("required").forEach(node -> required.add(node.asText()));
    }

    private ObjectNode typeSchema(Type type, Set<Class<?>> visiting) {
        if (type instanceof Class<?> clazz) {
            return classSchema(clazz, visiting);
        }
        if (type instanceof ParameterizedType parameterized) {
            return parameterizedSchema(parameterized, visiting);
        }
        if (type instanceof GenericArrayType arrayType) {
            ObjectNode node = arraySchema();
            ((ObjectNode) node.get("items")).removeAll();
            node.set("items", typeSchema(arrayType.getGenericComponentType(), visiting));
            return node;
        }
        if (type instanceof WildcardType || type instanceof TypeVariable<?>) {
            throw new McpSchemaException("Unresolved generic type: " + type.getTypeName());
        }
        throw new McpSchemaException("Unsupported type: " + type);
    }

    private ObjectNode parameterizedSchema(ParameterizedType type, Set<Class<?>> visiting) {
        Type raw = type.getRawType();
        Type[] args = type.getActualTypeArguments();
        if (raw == Optional.class && args.length == 1) {
            return typeSchema(args[0], visiting);
        }
        if (raw instanceof Class<?> clazz && Collection.class.isAssignableFrom(clazz)) {
            ObjectNode node = arraySchema();
            node.set("items", args.length == 1 ? typeSchema(args[0], visiting) : objectSchema());
            return node;
        }
        if (raw instanceof Class<?> clazz && Map.class.isAssignableFrom(clazz)) {
            ObjectNode node = NODES.objectNode();
            node.put("type", "object");
            node.set("additionalProperties", args.length == 2 ? typeSchema(args[1], visiting) : NODES.booleanNode(true));
            return node;
        }
        if (raw == R.class && args.length == 1) {
            Type unwrapped = unwrapResult(type);
            if (unwrapped == null) {
                throw new McpSchemaException("Unresolved R<T> type: " + type.getTypeName());
            }
            return typeSchema(unwrapped, visiting);
        }
        if (raw instanceof Class<?> clazz) {
            return classSchema(clazz, visiting);
        }
        throw new McpSchemaException("Unsupported parameterized type: " + type.getTypeName());
    }

    private ObjectNode classSchema(Class<?> type, Set<Class<?>> visiting) {
        if (type == void.class || type == Void.class) {
            throw new McpSchemaException("Void is not a valid schema type");
        }
        if (type == String.class || type == CharSequence.class || type == char.class || type == Character.class) {
            return simple("string");
        }
        if (type == boolean.class || type == Boolean.class) {
            return simple("boolean");
        }
        if (type == byte.class || type == short.class || type == int.class || type == long.class
                || type == Byte.class || type == Short.class || type == Integer.class || type == Long.class
                || type == BigInteger.class) {
            return simple("integer");
        }
        if (type == float.class || type == double.class || type == Float.class || type == Double.class
                || type == BigDecimal.class) {
            return simple("number");
        }
        if (type == UUID.class || type == URI.class || type == URL.class
                || type == LocalDate.class || type == LocalDateTime.class
                || type == OffsetDateTime.class || type == ZonedDateTime.class || type == Instant.class) {
            return simple("string");
        }
        if (type.isEnum()) {
            ObjectNode node = simple("string");
            ArrayNode values = node.putArray("enum");
            for (Object constant : type.getEnumConstants()) {
                values.add(String.valueOf(constant));
            }
            return node;
        }
        if (type.isArray()) {
            ObjectNode node = arraySchema();
            node.set("items", typeSchema(type.getComponentType(), visiting));
            return node;
        }
        if (Collection.class.isAssignableFrom(type)) {
            return arraySchema();
        }
        if (Map.class.isAssignableFrom(type)) {
            ObjectNode node = NODES.objectNode();
            node.put("type", "object");
            node.put("additionalProperties", true);
            return node;
        }
        if (type == Object.class) {
            throw new McpSchemaException("Object type is not resolvable; declare a concrete DTO");
        }
        return objectSchema(type, visiting);
    }

    private ObjectNode objectSchema(Class<?> type, Set<Class<?>> visiting) {
        if (!visiting.add(type)) {
            throw new McpSchemaException("Cyclic type detected: " + type.getName());
        }
        try {
            ObjectNode node = objectSchema();
            ObjectNode properties = node.putObject("properties");
            ArrayNode required = node.putArray("required");
            for (Property property : properties(type)) {
                if (property.ignore()) {
                    continue;
                }
                ObjectNode propertySchema = typeSchema(property.type(), visiting);
                applyAnnotations(propertySchema, property.element());
                properties.set(property.name(), propertySchema);
                if (property.required()) {
                    required.add(property.name());
                }
            }
            if (required.isEmpty()) {
                node.remove("required");
            }
            return node;
        } finally {
            visiting.remove(type);
        }
    }

    private static List<Property> properties(Class<?> type) {
        Map<String, Property> properties = new LinkedHashMap<>();
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                Method accessor = component.getAccessor();
                String name = propertyName(component, accessor);
                properties.put(name, new Property(
                        name,
                        component.getGenericType(),
                        accessor,
                        component.isAnnotationPresent(JsonIgnore.class)
                                || accessor.isAnnotationPresent(JsonIgnore.class),
                        isRequired(component) || isRequired(accessor)));
            }
            return List.copyOf(properties.values());
        }
        for (Method method : type.getMethods()) {
            if (method.isSynthetic() || method.getParameterCount() != 0 || method.getReturnType() == void.class) {
                continue;
            }
            String derived = getterName(method);
            if (derived == null) {
                continue;
            }
            String name = propertyName(method, derived);
            properties.putIfAbsent(name, new Property(
                    name,
                    method.getGenericReturnType(),
                    method,
                    method.isAnnotationPresent(JsonIgnore.class),
                    isRequired(method)));
        }
        if (properties.isEmpty()) {
            for (var field : type.getFields()) {
                if (field.isSynthetic() || java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                String name = propertyName(field, field.getName());
                properties.put(name, new Property(
                        name,
                        field.getGenericType(),
                        field,
                        field.isAnnotationPresent(JsonIgnore.class),
                        isRequired(field)));
            }
        }
        return List.copyOf(properties.values());
    }

    private static String getterName(Method method) {
        String name = method.getName();
        if (name.equals("getClass")) {
            return null;
        }
        if (name.startsWith("get") && name.length() > 3) {
            return decapitalize(name.substring(3));
        }
        if (name.startsWith("is") && name.length() > 2
                && (method.getReturnType() == boolean.class || method.getReturnType() == Boolean.class)) {
            return decapitalize(name.substring(2));
        }
        return null;
    }

    private static String decapitalize(String value) {
        if (value.isEmpty()) {
            return value;
        }
        return Character.toLowerCase(value.charAt(0)) + value.substring(1);
    }

    private static String propertyName(RecordComponent component, Method accessor) {
        String name = jsonOrSchemaName(component);
        if (name != null) {
            return name;
        }
        name = jsonOrSchemaName(accessor);
        if (name != null) {
            return name;
        }
        return component.getName();
    }

    private static String jsonOrSchemaName(AnnotatedElement element) {
        JsonProperty json = element.getAnnotation(JsonProperty.class);
        if (json != null && !json.value().isBlank() && !json.value().equals(JsonProperty.USE_DEFAULT_NAME)) {
            return json.value();
        }
        Schema schema = element.getAnnotation(Schema.class);
        if (schema != null && !schema.name().isBlank()) {
            return schema.name();
        }
        return null;
    }

    private static String propertyName(Method method, String derived) {
        JsonProperty json = method.getAnnotation(JsonProperty.class);
        if (json != null && !json.value().isBlank() && !json.value().equals(JsonProperty.USE_DEFAULT_NAME)) {
            return json.value();
        }
        Schema schema = method.getAnnotation(Schema.class);
        if (schema != null && !schema.name().isBlank()) {
            return schema.name();
        }
        return derived;
    }

    private static String propertyName(java.lang.reflect.Field field, String derived) {
        JsonProperty json = field.getAnnotation(JsonProperty.class);
        if (json != null && !json.value().isBlank() && !json.value().equals(JsonProperty.USE_DEFAULT_NAME)) {
            return json.value();
        }
        Schema schema = field.getAnnotation(Schema.class);
        if (schema != null && !schema.name().isBlank()) {
            return schema.name();
        }
        return derived;
    }

    private static boolean isRequired(AnnotatedElement element) {
        Schema schema = element.getAnnotation(Schema.class);
        if (schema != null && schema.required()) {
            return true;
        }
        org.eclipse.microprofile.openapi.annotations.parameters.Parameter parameter =
                element.getAnnotation(org.eclipse.microprofile.openapi.annotations.parameters.Parameter.class);
        if (parameter != null && parameter.required()) {
            return true;
        }
        JsonProperty json = element.getAnnotation(JsonProperty.class);
        return json != null && json.required();
    }

    private static void applyAnnotations(ObjectNode node, AnnotatedElement element) {
        Schema schema = element.getAnnotation(Schema.class);
        if (schema != null) {
            if (!schema.description().isBlank()) {
                node.put("description", schema.description());
            }
            if (schema.enumeration().length > 0) {
                ArrayNode values = node.putArray("enum");
                for (String value : schema.enumeration()) {
                    values.add(value);
                }
            }
            if (!schema.example().isBlank()) {
                node.put("example", schema.example());
            }
        }
        org.eclipse.microprofile.openapi.annotations.parameters.Parameter parameter =
                element.getAnnotation(org.eclipse.microprofile.openapi.annotations.parameters.Parameter.class);
        if (parameter != null && !parameter.description().isBlank()) {
            node.put("description", parameter.description());
        }    }

    private static Type unwrapResult(Type type) {
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() == R.class) {
            Type[] args = parameterized.getActualTypeArguments();
            if (args.length != 1) {
                return null;
            }
            Type value = args[0];
            if (value == Void.class || value == Object.class || value instanceof TypeVariable<?>) {
                return null;
            }
            return value;
        }
        if (type == Void.class || type == void.class || type == Object.class || type instanceof TypeVariable<?>) {
            return null;
        }
        return type;
    }

    private static boolean isContext(Parameter parameter) {
        if (parameter.isAnnotationPresent(Context.class)) {
            return true;
        }
        Class<?> type = parameter.getType();
        return type == UriInfo.class || type == HttpHeaders.class || type == Request.class
                || type == SecurityContext.class
                || type.getName().startsWith("jakarta.servlet.");
    }

    private static String pathName(Parameter parameter) {
        PathParam annotation = parameter.getAnnotation(PathParam.class);
        return annotation == null ? null : annotation.value();
    }

    private static String queryName(Parameter parameter) {
        QueryParam annotation = parameter.getAnnotation(QueryParam.class);
        return annotation == null ? null : annotation.value();
    }

    private static String headerName(Parameter parameter) {
        HeaderParam annotation = parameter.getAnnotation(HeaderParam.class);
        return annotation == null ? null : annotation.value();
    }

    private static String cookieName(Parameter parameter) {
        CookieParam annotation = parameter.getAnnotation(CookieParam.class);
        return annotation == null ? null : annotation.value();
    }

    private static String matrixName(Parameter parameter) {
        MatrixParam annotation = parameter.getAnnotation(MatrixParam.class);
        return annotation == null ? null : annotation.value();
    }

    private static String formName(Parameter parameter) {
        FormParam annotation = parameter.getAnnotation(FormParam.class);
        return annotation == null ? null : annotation.value();
    }

    private static ObjectNode simple(String type) {
        ObjectNode node = NODES.objectNode();
        node.put("type", type);
        return node;
    }

    private static ObjectNode objectSchema() {
        ObjectNode node = NODES.objectNode();
        node.put("type", "object");
        node.put("additionalProperties", false);
        return node;
    }

    private static ObjectNode arraySchema() {
        ObjectNode node = NODES.objectNode();
        node.put("type", "array");
        node.set("items", objectSchema());
        return node;
    }

    private record Property(
            String name,
            Type type,
            AnnotatedElement element,
            boolean ignore,
            boolean required
    ) {
    }
}
