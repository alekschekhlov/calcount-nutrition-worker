package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MealFlowTest extends WorkerTestBase {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private void bananaViaToolLoop() {
        Stubs.anthropicToolThenAnswer(wiremock,
                Stubs.claudeToolUse("toolu_1", "searchFood", "{\"query\":\"banana\"}", 100, 20),
                Stubs.claudeText(Stubs.ONE_BANANA_ANSWER, 160, 40, 30, 5));
        Stubs.foodSearch(wiremock, Stubs.BANANA);
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9812}]", 1, 133.5));
    }

    @Test
    void aTextMealGoesThroughTheToolLoopAndIsSaved() {
        bananaViaToolLoop();
        UUID id = UUID.randomUUID();

        var result = processText(id, "plátano 150 g");

        // The result: keyed by the user, in the request's language, addressed back to the message.
        assertThat(result.key()).isEqualTo("42");
        assertThat(result.headers()).containsEntry("request_id", id.toString()).containsEntry("schema_version", "1");
        var json = result.json();
        assertThat(json.get("status").asString()).isEqualTo("saved");
        assertThat(json.get("language").asString()).isEqualTo("es");
        assertThat(json.get("client").get("chat_id").asString()).isEqualTo("123456789");
        assertThat(json.get("client").get("reply_to_message_id").asString()).isEqualTo("4567");
        var item = json.get("items").get(0);
        assertThat(item.get("entry_id").asLong()).isEqualTo(9812);
        assertThat(item.get("food_id").asLong()).isEqualTo(42);
        assertThat(item.get("name").asString()).isEqualTo("Plátano");
        assertThat(item.get("grams").asDouble()).isEqualTo(150.0);
        assertThat(item.get("kcal").asDouble()).isEqualTo(133.5);      // computed in code: 89 * 150 / 100
        assertThat(item.get("source").asString()).isEqualTo("reference");
        assertThat(json.get("day_totals").get("kcal").asDouble()).isEqualTo(133.5);

        // The write to food-service: idempotent on request_id, nutrients computed by the worker.
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/entries"))
                .withHeader("Idempotency-Key", equalTo(id.toString()))
                .withRequestBody(matchingJsonPath("$.userId", equalTo("42")))
                .withRequestBody(matchingJsonPath("$.items[0].foodId", equalTo("42")))
                .withRequestBody(matchingJsonPath("$.items[0].kcal", equalTo("133.5")))
                .withRequestBody(matchingJsonPath("$.items[0].source", equalTo("reference"))));
        // Matched by full-text search: an alias, so next time it is an exact match.
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/foods/aliases"))
                .withHeader("Idempotency-Key", equalTo(id + ":0"))
                .withRequestBody(equalToJson("{\"alias\":\"banana\",\"foodId\":42,\"userId\":42}")));
        // The tokens of the whole exchange, cumulative over both model calls, cache tokens included.
        wiremock.verify(1, postRequestedFor(urlPathMatching("/users/42/usage"))
                .withRequestBody(matchingJsonPath("$.model", equalTo("claude-haiku-5-5")))
                .withRequestBody(matchingJsonPath("$.inputTokens", equalTo("260")))
                .withRequestBody(matchingJsonPath("$.outputTokens", equalTo("60")))
                .withRequestBody(matchingJsonPath("$.cacheReadTokens", equalTo("30")))
                .withRequestBody(matchingJsonPath("$.cacheWriteTokens", equalTo("5"))));
        assertThat(anthropicCalls()).hasSize(2);
    }

    @Test
    void theModelOnlySeesWhatItShould() {
        bananaViaToolLoop();

        processText(UUID.randomUUID(), "plátano 150 g");

        String firstCall = anthropicCalls().stream()
                .filter(call -> !call.getBodyAsString().contains("tool_result")).findFirst().orElseThrow()
                .getBodyAsString();
        // userId, language and the seen foods travel in ToolContext and never reach the model.
        assertThat(firstCall).doesNotContain("userId").doesNotContain("toolContext").doesNotContain("seenFoods")
                .doesNotContain("123456789");
        // The prompt knows the language and country; the four read-only tools are offered, nothing else.
        assertThat(firstCall).contains("The user writes in es").contains("shops in ES");
        assertThat(firstCall).contains("searchFood", "searchReference", "lookupBarcode", "recentFoods");
        assertThat(firstCall).doesNotContainIgnoringCase("saveEntry");
        // Model and limits from the configuration; prompt caching on the system prompt and tools.
        assertThat(firstCall).contains("\"model\":\"claude-haiku-5-5\"").contains("\"max_tokens\":2048")
                .contains("cache_control");
    }

    @Test
    void anEstimateIsSavedWithoutAFoodAndMarkedAsAnEstimate() {
        Stubs.anthropicAlways(wiremock, Stubs.claudeText("""
                {"items":[{"rawText":"café con leche","displayName":"Café con leche","canonicalName":"coffee with milk",
                  "grams":200,"assumedGrams":true,"estimate":{"kcal":29,"protein":1.5,"fat":1.5,"carbs":2.3}}]}""", 80, 30));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9813}]", 1, 58));
        UUID id = UUID.randomUUID();

        var json = processText(id, "un café con leche").json();

        assertThat(json.get("status").asString()).isEqualTo("saved");
        var item = json.get("items").get(0);
        assertThat(item.get("source").asString()).isEqualTo("llm_estimate");
        assertThat(item.get("food_id").isNull()).isTrue();
        assertThat(item.get("verification").isNull()).isTrue();
        assertThat(item.get("assumed_grams").asBoolean()).isTrue();
        assertThat(item.get("kcal").asDouble()).isEqualTo(58.0);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/entries"))
                .withRequestBody(matchingJsonPath("$.items[0].source", equalTo("llm_estimate")))
                .withRequestBody(matchingJsonPath("$.items[0].kcal", equalTo("58.0"))));
        assertThat(aliasCalls()).as("an estimate has no food to alias").isEmpty();
    }

    @Test
    void anItemClaudeCouldNotResolveMakesTheResultPartial() {
        Stubs.anthropicToolThenAnswer(wiremock,
                Stubs.claudeToolUse("toolu_1", "searchFood", "{\"query\":\"banana\"}", 100, 20),
                Stubs.claudeText("""
                        {"items":[
                          {"rawText":"banana 150 g","displayName":"Plátano","canonicalName":"banana","grams":150,
                           "assumedGrams":false,"foodId":42},
                          {"rawText":"zumo misterioso","displayName":"Zumo misterioso","canonicalName":"mystery juice",
                           "assumedGrams":false,"unresolvedReason":"unknown product"}]}""", 160, 40));
        Stubs.foodSearch(wiremock, Stubs.BANANA);
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9812}]", 1, 133.5));

        var json = processText(UUID.randomUUID(), "plátano 150 g y zumo misterioso").json();

        assertThat(json.get("status").asString()).isEqualTo("partial");
        assertThat(json.get("items")).hasSize(2);
        assertThat(json.get("items").get(0).get("status").asString()).isEqualTo("saved");
        var missing = json.get("items").get(1);
        assertThat(missing.get("status").asString()).isEqualTo("not_found");
        assertThat(missing.get("not_found_reason").asString()).isEqualTo("no_match");
        assertThat(missing.get("item_index").asInt()).isEqualTo(1);
        assertThat(missing.get("kcal").isNull()).isTrue();
        // Only the resolvable item is written.
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/entries"))
                .withRequestBody(matchingJsonPath("$.items.length()", equalTo("1"))));
    }

    @Test
    void aRedeliveredMessageIsHarmlessBecauseEveryWriteIsKeyed() {
        bananaViaToolLoop();
        UUID id = UUID.randomUUID();
        String request = Stubs.textRequest(id, "plátano 150 g");

        probe.send(Topics.MEALS_REQUESTS, "42", request);
        probe.send(Topics.MEALS_REQUESTS, "42", request);

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(40))
                .until(() -> probe.count(Topics.MEALS_RESULTS, id) == 2);
        assertThat(entriesCalls()).hasSize(2).allSatisfy(call ->
                assertThat(call.getHeader("Idempotency-Key")).isEqualTo(id.toString()));
        assertThat(aliasCalls()).allSatisfy(call ->
                assertThat(call.getHeader("Idempotency-Key")).isEqualTo(id + ":0"));
    }

    @Test
    void aBarcodeWrittenTogetherWithAWeightIsLookedUpByClaudeAndUsesThatWeight() {
        Stubs.anthropicToolThenAnswer(wiremock,
                Stubs.claudeToolUse("toolu_1", "lookupBarcode", "{\"barcode\":\"8410000000000\"}", 100, 20),
                Stubs.claudeText("""
                        {"items":[{"rawText":"8410000000000 150 g","displayName":"Yogur natural",
                          "canonicalName":"natural yogurt","grams":150,"assumedGrams":false,"foodId":77}]}""", 160, 40));
        wiremock.stubFor(com.github.tomakehurst.wiremock.client.WireMock
                .get(urlPathEqualTo("/foods/barcode/8410000000000"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.okJson(Stubs.YOGURT)));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9830}]", 1, 91.5));

        var json = processText(UUID.randomUUID(), "8410000000000 150 g").json();

        assertThat(json.get("status").asString()).isEqualTo("saved");
        var item = json.get("items").get(0);
        assertThat(item.get("grams").asDouble()).isEqualTo(150.0);          // the user's weight, not the serving
        assertThat(item.get("assumed_grams").asBoolean()).isFalse();
        assertThat(item.get("kcal").asDouble()).isEqualTo(91.5);            // 61 * 150 / 100
        assertThat(barcodeCalls()).hasSize(1);
        assertThat(aliasCalls()).as("a barcode is already an exact match").isEmpty();
        assertThat(anthropicCalls().get(0).getBodyAsString()).contains("lookupBarcode").contains("8410000000000 150 g");
    }
}
