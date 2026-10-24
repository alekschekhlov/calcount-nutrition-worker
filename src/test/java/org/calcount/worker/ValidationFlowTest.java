package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ValidationFlowTest extends WorkerTestBase {

    private static final String UNKNOWN_FOOD_ID = """
            {"items":[{"rawText":"banana","displayName":"Plátano","canonicalName":"banana","grams":100,
              "assumedGrams":true,"foodId":999}]}""";
    private static final String COFFEE_ESTIMATE = """
            {"items":[{"rawText":"coffee","displayName":"Café","canonicalName":"coffee","grams":200,
              "assumedGrams":true,"estimate":{"kcal":29,"protein":1.5,"fat":1.5,"carbs":2.3}}]}""";

    @Test
    void aRejectedAnswerGetsOneCorrectiveCallWithTheReasons() {
        wiremock.stubFor(post(urlPathEqualTo("/v1/messages")).atPriority(2)
                .willReturn(okJson(Stubs.claudeText(UNKNOWN_FOOD_ID, 100, 20))));
        wiremock.stubFor(post(urlPathEqualTo("/v1/messages")).atPriority(1)
                .withRequestBody(containing("previous answer was rejected"))
                .willReturn(okJson(Stubs.claudeText(COFFEE_ESTIMATE, 150, 30))));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9813}]", 1, 58));

        var json = processText(UUID.randomUUID(), "un café").json();

        assertThat(json.get("status").asString()).isEqualTo("saved");
        assertThat(anthropicCalls()).hasSize(2);
        String correction = anthropicCalls().get(1).getBodyAsString();
        assertThat(correction).contains("item 1").contains("foodId 999 was not returned by any tool");
        // Both calls really cost tokens, so both are counted (each with its own idempotency key).
        assertThat(usageCalls()).hasSize(2);
        assertThat(usageCalls().stream().map(c -> c.getHeader("Idempotency-Key")).distinct()).hasSize(2);
    }

    @Test
    void anAnswerThatStaysInvalidFailsWithoutSavingAnything() {
        Stubs.anthropicAlways(wiremock, Stubs.claudeText(UNKNOWN_FOOD_ID, 100, 20));

        var json = processText(UUID.randomUUID(), "un plátano").json();

        assertThat(json.get("status").asString()).isEqualTo("failed");
        assertThat(json.get("error").get("code").asString()).isEqualTo("validation_failed");
        assertThat(json.get("error").get("retryable").asBoolean()).isFalse();
        assertThat(json.get("items").isNull()).isTrue();
        assertThat(anthropicCalls()).hasSize(2);
        assertThat(entriesCalls()).isEmpty();
        assertThat(usageCalls()).hasSize(2);
    }

    @Test
    void anImplausibleEstimateIsRejectedAndTheRestIsSaved() {
        String answer = """
                {"items":[
                  {"rawText":"coffee","displayName":"Café","canonicalName":"coffee","grams":200,"assumedGrams":true,
                   "estimate":{"kcal":29,"protein":1.5,"fat":1.5,"carbs":2.3}},
                  {"rawText":"magic","displayName":"Magia","canonicalName":"magic","grams":100,"assumedGrams":true,
                   "estimate":{"kcal":100,"protein":10,"fat":10,"carbs":10}}]}""";
        Stubs.anthropicAlways(wiremock, Stubs.claudeText(answer, 100, 20));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9814}]", 1, 58));

        var json = processText(UUID.randomUUID(), "un café y magia").json();

        assertThat(json.get("status").asString()).isEqualTo("partial");
        assertThat(json.get("items").get(0).get("status").asString()).isEqualTo("saved");
        assertThat(json.get("items").get(1).get("status").asString()).isEqualTo("not_found");
        assertThat(json.get("items").get(1).get("not_found_reason").asString()).isEqualTo("estimate_rejected");
        assertThat(anthropicCalls()).as("the implausible estimate got its one corrective call").hasSize(2);
        assertThat(entriesCalls()).hasSize(1);
    }

    @Test
    void anEmptyAnswerMeansThereWasNoFood() {
        Stubs.anthropicAlways(wiremock, Stubs.claudeText("{\"items\":[]}", 50, 5));

        var json = processText(UUID.randomUUID(), "hola, ¿qué tal?").json();

        assertThat(json.get("status").asString()).isEqualTo("failed");
        assertThat(json.get("error").get("code").asString()).isEqualTo("no_food_found");
        assertThat(anthropicCalls()).as("nothing to correct, no second call").hasSize(1);
        assertThat(entriesCalls()).isEmpty();
    }

    @Test
    void anAnswerThatNeverFitsTheSchemaIsReAskedThenFailed() {
        Stubs.anthropicAlways(wiremock, Stubs.claudeText("{\"items\":\"nope\"}", 50, 5));

        var json = processText(UUID.randomUUID(), "un plátano").json();

        assertThat(json.get("error").get("code").asString()).isEqualTo("validation_failed");
        // Each ask is re-asked by the schema validation first (1 call + 3 re-asks), and the worker asks twice.
        assertThat(anthropicCalls()).hasSize(8);
        assertThat(entriesCalls()).isEmpty();
    }
}
