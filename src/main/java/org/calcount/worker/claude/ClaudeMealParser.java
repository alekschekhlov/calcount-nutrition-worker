package org.calcount.worker.claude;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.calcount.messages.UserContext;
import org.calcount.worker.food.FoodCandidate;
import org.calcount.worker.food.FoodServiceRejectedException;
import org.calcount.worker.food.FoodServiceUnavailableException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;

/**
 * One call to Claude: system prompt, the user's text (and photo), the read-only tools, and a typed
 * answer. The tool loop runs inside Spring AI's ToolCallingAdvisor; validateSchema() re-asks on
 * malformed JSON. Usage is cumulative over every model call of that exchange.
 */
@Component
public class ClaudeMealParser {

    /** A photo for Claude, as downloaded from the client. */
    public record Photo(byte[] bytes, MimeType mimeType) {}

    /** The answer, the foods Claude was shown (for validation), and what the call cost. */
    public record Result(ParsedMeal meal, Map<Long, FoodCandidate> seenFoods, Usage usage, String model) {}

    private final ChatClient chatClient;
    private final FoodTools tools;
    private final String systemPrompt;
    private final String configuredModel;

    ClaudeMealParser(ChatClient chatClient, FoodTools tools,
            @Value("classpath:prompts/parse-meal.st") Resource systemPrompt,
            @Value("${spring.ai.anthropic.chat.model:unknown}") String configuredModel) throws java.io.IOException {
        this.chatClient = chatClient;
        this.tools = tools;
        this.systemPrompt = systemPrompt.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        this.configuredModel = configuredModel;
    }

    /**
     * @param correction the reasons a previous answer was rejected, or null on the first call
     * @throws ClaudeUnavailableException the API could not answer: retry later
     * @throws ClaudeRejectedException the API refused the request: retrying will not help
     * @throws UnusableAnswerException the answer never fit the schema
     * @throws FoodServiceUnavailableException a tool could not reach food-service: retry later
     */
    public Result parse(UserContext user, String text, Photo photo, String correction) {
        Map<Long, FoodCandidate> seen = new ConcurrentHashMap<>();
        Map<String, Object> toolContext = new HashMap<>();
        toolContext.put(FoodTools.USER_ID, user.id());
        toolContext.put(FoodTools.LANGUAGE, user.language());
        toolContext.put(FoodTools.COUNTRY, user.country());
        toolContext.put(FoodTools.SEEN_FOODS, seen);

        String message = correction == null ? text : text + "\n\nYour previous answer was rejected:\n" + correction
                + "Answer again and fix these problems.";
        try {
            ResponseEntity<ChatResponse, ParsedMeal> answer = chatClient.prompt()
                    .system(s -> s.text(systemPrompt)
                            .param("language", user.language())
                            .param("country", user.country() == null ? "an unknown country" : user.country()))
                    .user(u -> {
                        u.text(message);
                        if (photo != null) {
                            u.media(photo.mimeType(), new ByteArrayResource(photo.bytes()));
                        }
                    })
                    .tools(tools)
                    .toolContext(toolContext)
                    .call()
                    .responseEntity(ParsedMeal.class);
            ParsedMeal meal = answer.entity();
            if (meal == null || meal.items() == null) {
                throw new UnusableAnswerException("Claude's answer had no item list", null);
            }
            ChatResponse response = answer.response();
            String model = response.getMetadata().getModel();
            return new Result(meal, seen, response.getMetadata().getUsage(),
                    model == null || model.isBlank() ? configuredModel : model);
        } catch (RuntimeException e) {
            throw classify(e);
        }
    }

    /** Sorts whatever came out of the call into the failure kinds the listener knows how to handle. */
    static RuntimeException classify(RuntimeException e) {
        if (e instanceof UnusableAnswerException) {
            return e;
        }
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof FoodServiceUnavailableException unavailable) {
                return unavailable;
            }
            if (cause instanceof FoodServiceRejectedException rejected) {
                return rejected;
            }
            if (cause instanceof AnthropicServiceException service) {
                int status = service.statusCode();
                boolean retryable = status == 408 || status == 409 || status == 429 || status >= 500;
                return retryable
                        ? new ClaudeUnavailableException("Anthropic answered " + status, e)
                        : new ClaudeRejectedException("Anthropic rejected the request with " + status, e);
            }
            if (cause instanceof AnthropicIoException) {
                return new ClaudeUnavailableException("Anthropic could not be reached", e);
            }
        }
        // Not an API failure: the answer itself did not parse or validate.
        return new UnusableAnswerException("Claude's answer did not fit the schema: " + e.getClass().getSimpleName(), e);
    }
}
