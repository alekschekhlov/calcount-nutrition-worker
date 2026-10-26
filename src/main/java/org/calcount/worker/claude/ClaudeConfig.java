package org.calcount.worker.claude;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.StructuredOutputValidationAdvisor;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Wires the Claude {@link ChatClient} with output validation; model and limits are {@code spring.ai.*}. */
@Configuration
class ClaudeConfig {

    /**
     * Claude is instructed with the generated schema; its answer is validated against a copy that lets
     * optional fields be null (see {@link NullableSchema}). A real violation is re-asked automatically
     * (up to 3 more calls); the tokens of the re-asks are part of the cumulative usage.
     * The tool loop is not configured here: Spring AI's default ToolCallingAdvisor runs it.
     *
     * @param builder auto-configured by Spring AI (Anthropic model, tool-calling defaults)
     * @param mapper serialises the relaxed schema for the advisor
     */
    @Bean
    ChatClient chatClient(ChatClient.Builder builder, JsonMapper mapper) {
        var generated = new BeanOutputConverter<>(ParsedMeal.class).getJsonSchemaMap();
        var validation = StructuredOutputValidationAdvisor.builder()
                .outputJsonSchema(mapper.writeValueAsString(NullableSchema.permitNulls(generated)))
                .build();
        return builder.defaultAdvisors(validation).build();
    }
}
