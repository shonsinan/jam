package io.jam.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runtime validation for the JSON Schema constructs used by tool contracts: object properties,
 * required/default/enum/type, additionalProperties=false, arrays, oneOf and allOf. It is deliberately
 * a small, dependency-free subset rather than a claim of full JSON Schema 2020-12 support.
 */
public final class ToolArgumentValidator {

    private final ObjectMapper mapper = new ObjectMapper();

    public JsonNode parseSchema(String json) {
        try {
            JsonNode schema = mapper.readTree(json == null || json.isBlank() ? "{}" : json);
            if (schema == null || !schema.isObject()) {
                throw new IllegalArgumentException("Tool parameter schema must be a JSON object");
            }
            ObjectNode object = (ObjectNode) schema;
            if (!object.has("type")) {
                object.put("type", "object");
            }
            if (!"object".equals(object.path("type").asText())) {
                throw new IllegalArgumentException("Tool parameter schema root type must be object");
            }
            prepareObjectSchema(object);
            return object;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid tool parameter schema: " + e.getMessage(), e);
        }
    }

    public Validation validate(JsonNode schema, Map<String, Object> arguments) {
        Object input = arguments == null ? Map.of() : arguments;
        NodeValidation checked = check(schema, input, "$");
        if (checked.error() != null) {
            return new Validation(Map.of(), checked.error());
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> normalized = (Map<String, Object>) checked.value();
        return new Validation(normalized, null);
    }

    private void prepareObjectSchema(ObjectNode schema) {
        if (!schema.has("additionalProperties")) {
            schema.put("additionalProperties", false);
        }
        Set<String> required = requiredAnywhere(schema);
        JsonNode properties = schema.path("properties");
        if (properties.isObject()) {
            properties.fields().forEachRemaining(entry -> {
                String name = entry.getKey();
                JsonNode child = entry.getValue();
                if (!required.contains(name) && !ToolInvoker.IDEMPOTENCY_KEY.equals(name)
                        && !child.has("default")) {
                    throw new IllegalArgumentException("Optional tool parameter '" + name
                            + "' must declare a default (or be required, including inside oneOf)");
                }
                if (child instanceof ObjectNode childObject) {
                    prepareNodeSchema(childObject);
                }
            });
        }
        prepareBranches(schema, "oneOf");
        prepareBranches(schema, "allOf");
        if (schema.path("items") instanceof ObjectNode items) {
            prepareNodeSchema(items);
        }
    }

    private void prepareNodeSchema(ObjectNode schema) {
        if ("object".equals(schema.path("type").asText()) || schema.has("properties")) {
            prepareObjectSchema(schema);
        } else {
            prepareBranches(schema, "oneOf");
            prepareBranches(schema, "allOf");
            if (schema.path("items") instanceof ObjectNode items) {
                prepareNodeSchema(items);
            }
        }
    }

    private void prepareBranches(ObjectNode schema, String keyword) {
        if (schema.path(keyword).isArray()) {
            for (JsonNode branch : schema.path(keyword)) {
                if (branch instanceof ObjectNode branchObject) {
                    prepareNodeSchema(branchObject);
                }
            }
        }
    }

    private Set<String> requiredAnywhere(JsonNode schema) {
        Set<String> names = new LinkedHashSet<>();
        addRequired(schema, names);
        for (String keyword : List.of("oneOf", "allOf")) {
            for (JsonNode branch : schema.path(keyword)) {
                addRequired(branch, names);
            }
        }
        return names;
    }

    private void addRequired(JsonNode schema, Set<String> target) {
        if (schema.path("required").isArray()) {
            schema.path("required").forEach(name -> target.add(name.asText()));
        }
    }

    private NodeValidation check(JsonNode schema, Object value, String path) {
        NodeValidation type = checkType(schema.path("type"), value, path);
        if (type != null) {
            return type;
        }
        Object current = value;
        if (value instanceof Map<?, ?> && (schema.path("properties").isObject()
                || schema.path("required").isArray() || schema.has("additionalProperties"))) {
            NodeValidation object = checkObject(schema, value, path);
            if (object.error() != null) {
                return object;
            }
            current = object.value();
        }
        if (value instanceof Collection<?> collection && schema.path("items").isObject()) {
            List<Object> items = new ArrayList<>();
            int index = 0;
            for (Object item : collection) {
                NodeValidation checked = check(schema.path("items"), item, path + "[" + index++ + "]");
                if (checked.error() != null) {
                    return checked;
                }
                items.add(checked.value());
            }
            current = items;
        }
        if (schema.path("enum").isArray()) {
            boolean matched = false;
            for (JsonNode allowed : schema.path("enum")) {
                if (enumMatches(allowed, current)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return failure(path, "取值不在 enum 允许范围内",
                        "将 " + path + " 改为以下值之一后重试: " + schema.path("enum"),
                        "allowed=" + schema.path("enum") + ", actual=" + current);
            }
        }
        if (schema.path("allOf").isArray()) {
            for (JsonNode branch : schema.path("allOf")) {
                NodeValidation checked = check(branch, current, path);
                if (checked.error() != null) {
                    return checked;
                }
                current = checked.value();
            }
        }
        if (schema.path("oneOf").isArray()) {
            int matches = 0;
            Object matchedValue = current;
            for (JsonNode branch : schema.path("oneOf")) {
                NodeValidation checked = check(branch, current, path);
                if (checked.error() == null) {
                    matches++;
                    matchedValue = checked.value();
                }
            }
            if (matches != 1) {
                return failure(path, "oneOf 互斥约束匹配了 " + matches + " 个分支",
                        "互斥参数组必须且只能提供一个分支：保留目标分支字段，移除其他互斥字段后重试",
                        "matchedBranches=" + matches + ", oneOf=" + schema.path("oneOf"));
            }
            current = matchedValue;
        }
        return new NodeValidation(current, null);
    }

    private NodeValidation checkObject(JsonNode schema, Object value, String path) {
        Map<String, Object> input = new LinkedHashMap<>();
        ((Map<?, ?>) value).forEach((key, item) -> input.put(String.valueOf(key), item));
        Set<String> required = new LinkedHashSet<>();
        addRequired(schema, required);
        for (String name : required) {
            if (!input.containsKey(name)) {
                return failure(path + "." + name, "缺少必填参数",
                        "补充参数 " + path + "." + name + "，并按 Schema 声明的类型提供值后重试",
                        "missingRequired=" + name);
            }
        }
        JsonNode properties = schema.path("properties");
        properties.fields().forEachRemaining(entry -> {
            if (!input.containsKey(entry.getKey()) && entry.getValue().has("default")) {
                input.put(entry.getKey(), mapper.convertValue(entry.getValue().get("default"), Object.class));
            }
        });
        if (!schema.path("additionalProperties").asBoolean(true)) {
            java.util.TreeSet<String> names = new java.util.TreeSet<>(input.keySet());
            for (String name : names) {
                if (!properties.has(name)) {
                    return failure(path + "." + name, "存在 Schema 未声明的额外参数",
                            "移除额外参数 " + path + "." + name + " 后重试",
                            "additionalProperty=" + name);
                }
            }
        }
        java.util.Iterator<Map.Entry<String, JsonNode>> fields = properties.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> property = fields.next();
            String name = property.getKey();
            if (input.containsKey(name)) {
                NodeValidation checked = check(property.getValue(), input.get(name), path + "." + name);
                if (checked.error() != null) {
                    return checked;
                }
                input.put(name, checked.value());
            }
        }
        return new NodeValidation(input, null);
    }

    private NodeValidation checkType(JsonNode typeNode, Object value, String path) {
        if (!typeNode.isTextual()) {
            return null;
        }
        String expected = typeNode.asText();
        if (matchesType(expected, value)) {
            return null;
        }
        String example = switch (expected) {
            case "integer" -> "3";
            case "number" -> "3.5";
            case "string" -> "\"text\"";
            case "boolean" -> "true";
            case "object" -> "{}";
            case "array" -> "[]";
            default -> "null";
        };
        return failure(path, "类型错误，期望 " + expected + "，实际为 " + actualType(value),
                "将 " + path + " 改为 " + expected + " 类型（例如 " + example + "）后重试；不要只修改字段名",
                "expected=" + expected + ", actual=" + actualType(value));
    }

    private boolean matchesType(String expected, Object value) {
        return switch (expected) {
            case "string" -> value instanceof String;
            case "integer" -> value instanceof Number && isInteger((Number) value);
            case "number" -> value instanceof Number;
            case "boolean" -> value instanceof Boolean;
            case "object" -> value instanceof Map<?, ?>;
            case "array" -> value instanceof Collection<?>;
            case "null" -> value == null;
            default -> true;
        };
    }

    private boolean isInteger(Number value) {
        try {
            return new BigDecimal(value.toString()).stripTrailingZeros().scale() <= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean enumMatches(JsonNode allowed, Object value) {
        if (allowed.isNumber() && value instanceof Number number) {
            return allowed.decimalValue().compareTo(new BigDecimal(number.toString())) == 0;
        }
        return mapper.valueToTree(value).equals(allowed);
    }

    private String actualType(Object value) {
        if (value == null) return "null";
        if (value instanceof Number number && isInteger(number)) return "integer";
        if (value instanceof Number) return "number";
        if (value instanceof String) return "string";
        if (value instanceof Boolean) return "boolean";
        if (value instanceof Map<?, ?>) return "object";
        if (value instanceof Collection<?>) return "array";
        return value.getClass().getSimpleName();
    }

    private NodeValidation failure(String path, String error, String suggestion, String detail) {
        return new NodeValidation(null, ToolResult.error(
                "参数校验失败: " + path + " " + error,
                suggestion,
                "path=" + path + "; " + detail));
    }

    public record Validation(Map<String, Object> arguments, ToolResult error) {
        public boolean success() {
            return error == null;
        }
    }

    private record NodeValidation(Object value, ToolResult error) {
    }
}
