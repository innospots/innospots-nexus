package com.innospots.nexus.ai.mcp.schema;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 最小 JSON Schema 校验器，用于 {@code tools/call} 的入参校验。
 *
 * <p>只覆盖 MCP schema 生成器会产出的结构：object、array、string、integer、
 * number、boolean、enum、required 与 additionalProperties。</p>
 */
public final class McpInputValidator {

    /**
     * 校验参数。
     *
     * @param schema    输入 schema
     * @param arguments 调用参数
     * @return 错误列表；空表示通过
     */
    public List<String> validate(JsonNode schema, JsonNode arguments) {
        List<String> errors = new ArrayList<>();
        if (arguments == null || !arguments.isObject()) {
            errors.add("arguments must be a JSON object");
            return errors;
        }
        if (schema != null) {
            validate(schema, arguments, "arguments", errors);
        }
        return errors;
    }

    private void validate(JsonNode schema, JsonNode value, String path, List<String> errors) {
        String type = schema.path("type").asText("");
        switch (type) {
            case "object" -> validateObject(schema, value, path, errors);
            case "array" -> validateArray(schema, value, path, errors);
            case "string" -> requireType(value.isTextual(), path, "string", errors);
            case "integer" -> requireType(value.isIntegralNumber(), path, "integer", errors);
            case "number" -> requireType(value.isNumber(), path, "number", errors);
            case "boolean" -> requireType(value.isBoolean(), path, "boolean", errors);
            default -> {
                // no type constraint
            }
        }
        JsonNode allowed = schema.get("enum");
        if (allowed != null && allowed.isArray() && value.isTextual()) {
            boolean matched = false;
            for (JsonNode item : allowed) {
                if (item.asText().equals(value.asText())) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                errors.add(path + " must be one of " + allowed);
            }
        }
    }

    private void validateObject(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!value.isObject()) {
            errors.add(path + " must be an object");
            return;
        }
        JsonNode required = schema.get("required");
        if (required != null && required.isArray()) {
            for (JsonNode name : required) {
                if (!value.has(name.asText())) {
                    errors.add(path + "." + name.asText() + " is required");
                }
            }
        }
        JsonNode properties = schema.get("properties");
        if (properties != null && properties.isObject()) {
            var fields = properties.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                JsonNode propertyValue = value.get(entry.getKey());
                if (propertyValue != null) {
                    validate(entry.getValue(), propertyValue, path + "." + entry.getKey(), errors);
                }
            }
        }
        if (schema.path("additionalProperties").isBoolean() && !schema.path("additionalProperties").asBoolean()) {
            if (properties == null || !properties.isObject()) {
                if (value.size() > 0) {
                    errors.add(path + " does not allow additional properties");
                }
            } else {
                var names = value.fieldNames();
                while (names.hasNext()) {
                    String name = names.next();
                    if (!properties.has(name)) {
                        errors.add(path + "." + name + " is not allowed");
                    }
                }
            }
        }
    }

    private void validateArray(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!value.isArray()) {
            errors.add(path + " must be an array");
            return;
        }
        JsonNode items = schema.get("items");
        if (items != null) {
            for (int i = 0; i < value.size(); i++) {
                validate(items, value.get(i), path + "[" + i + "]", errors);
            }
        }
    }

    private static void requireType(boolean matched, String path, String expected, List<String> errors) {
        if (!matched) {
            errors.add(path + " must be a " + expected);
        }
    }
}
