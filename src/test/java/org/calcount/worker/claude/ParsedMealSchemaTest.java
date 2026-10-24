package org.calcount.worker.claude;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.converter.BeanOutputConverter;
import tools.jackson.databind.json.JsonMapper;

class ParsedMealSchemaTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    private static Map<String, Object> itemProperties(Map<String, Object> schema) {
        var items = (Map<String, Object>) ((Map<String, Object>) schema.get("properties")).get("items");
        return (Map<String, Object>) ((Map<String, Object>) items.get("items")).get("properties");
    }

    @SuppressWarnings("unchecked")
    private static List<String> itemRequired(Map<String, Object> schema) {
        var items = (Map<String, Object>) ((Map<String, Object>) schema.get("properties")).get("items");
        return (List<String>) ((Map<String, Object>) items.get("items")).get("required");
    }

    @Test
    void theGeneratedSchemaDoesNotRequireTheOptionalFields() {
        var schema = new BeanOutputConverter<>(ParsedMeal.class).getJsonSchemaMap();

        assertThat(itemRequired(schema)).containsExactlyInAnyOrder("assumedGrams", "canonicalName", "displayName",
                "rawText");
    }

    @Test
    void theValidationSchemaAcceptsNullForTheOptionalFieldsOnly() {
        var schema = NullableSchema.permitNulls(new BeanOutputConverter<>(ParsedMeal.class).getJsonSchemaMap());
        var properties = itemProperties(schema);

        assertThat(types(properties, "foodId")).containsExactly("integer", "null");
        assertThat(types(properties, "grams")).containsExactly("number", "null");
        assertThat(types(properties, "pieces")).containsExactly("number", "null");
        assertThat(types(properties, "estimate")).containsExactly("object", "null");
        assertThat(types(properties, "unresolvedReason")).containsExactly("string", "null");
        // Required fields stay strict.
        assertThat(properties.get("rawText")).isEqualTo(Map.of("type", "string"));
        assertThat(properties.get("assumedGrams")).isEqualTo(Map.of("type", "boolean"));
    }

    @Test
    void theOriginalSchemaIsNotChanged() {
        var original = new BeanOutputConverter<>(ParsedMeal.class).getJsonSchemaMap();
        var before = MAPPER.writeValueAsString(original);

        NullableSchema.permitNulls(original);

        assertThat(MAPPER.writeValueAsString(original)).isEqualTo(before);
    }

    @SuppressWarnings("unchecked")
    private static List<String> types(Map<String, Object> properties, String name) {
        var type = ((Map<String, Object>) properties.get(name)).get("type");
        return type instanceof List<?> list ? (List<String>) list : List.of((String) type);
    }
}
