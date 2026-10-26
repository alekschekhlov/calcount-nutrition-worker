package org.calcount.worker.claude;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The generated JSON schema of a record marks every field non-nullable, and a field without
 * {@code @Nullable} required. Models often write {@code null} for an optional field, which then fails
 * validation and costs a full re-ask. This copy lets optional (not required) fields be null; required
 * fields stay strict. The model is still instructed with the original schema.
 */
final class NullableSchema {

    private NullableSchema() {}

    /**
     * Recursive copy of the schema (properties and array items) with {@code "null"} added to the type of
     * every property that is not listed under {@code required}. Other keywords are left as they are.
     *
     * @param schema a generated JSON schema (as from BeanOutputConverter.getJsonSchemaMap); not modified
     * @return the relaxed copy, for validation only
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> permitNulls(Map<String, Object> schema) {
        Map<String, Object> copy = new LinkedHashMap<>(schema);
        Object properties = schema.get("properties");
        if (properties instanceof Map<?, ?> props) {
            Set<String> required = schema.get("required") instanceof List<?> list
                    ? Set.copyOf((List<String>) list) : Set.of();
            Map<String, Object> converted = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : ((Map<String, Object>) props).entrySet()) {
                Map<String, Object> child = permitNulls((Map<String, Object>) entry.getValue());
                if (!required.contains(entry.getKey()) && child.get("type") instanceof String type) {
                    child.put("type", new ArrayList<>(List.of(type, "null")));
                }
                converted.put(entry.getKey(), child);
            }
            copy.put("properties", converted);
        }
        if (schema.get("items") instanceof Map<?, ?> items) {
            copy.put("items", permitNulls((Map<String, Object>) items));
        }
        return copy;
    }
}
