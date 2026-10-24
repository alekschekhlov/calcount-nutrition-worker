package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The only request that logs a product found by barcode: the user picked the product and the weight. */
class LogFoodFlowTest extends WorkerTestBase {

    @BeforeEach
    void productStub() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(okJson(Stubs.YOGURT)));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9830}]", 1, 76.3));
    }

    @Test
    void theChosenProductAndWeightAreLogged() {
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.logFoodRequest(id, 77, 125)).json();

        assertThat(json.get("status").asString()).isEqualTo("saved");
        assertThat(json.get("client").get("reply_to_message_id").asString()).isEqualTo("4570");
        var item = json.get("items").get(0);
        assertThat(item.get("food_id").asLong()).isEqualTo(77);
        assertThat(item.get("name").asString()).isEqualTo("Yogur natural");
        assertThat(item.get("grams").asDouble()).isEqualTo(125.0);
        assertThat(item.get("assumed_grams").asBoolean()).as("the user chose the weight").isFalse();
        assertThat(item.get("kcal").asDouble()).isEqualTo(76.3);            // 61 * 125 / 100 = 76.25
        assertThat(item.get("protein").asDouble()).isEqualTo(4.4);
        assertThat(item.get("source").asString()).isEqualTo("off");
        assertThat(item.get("raw_text").asString()).isEqualTo("125 g Yogur natural");
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/foods/77"))
                .withQueryParam("userId", equalTo("42")).withQueryParam("lang", equalTo("es")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/entries"))
                .withHeader("Idempotency-Key", equalTo(id.toString()))
                .withRequestBody(matchingJsonPath("$.items[0].foodId", equalTo("77")))
                .withRequestBody(matchingJsonPath("$.items[0].grams", equalTo("125.0")))
                .withRequestBody(matchingJsonPath("$.items[0].source", equalTo("off"))));
        assertThat(anthropicCalls()).as("no model call").isEmpty();
        assertThat(usageCalls()).isEmpty();
        assertThat(aliasCalls()).isEmpty();
    }

    @Test
    void aTypedWeightIsComputedFromThePerHundredGramValues() {
        UUID id = UUID.randomUUID();

        var item = process(id, Stubs.logFoodRequest(id, 77, "150.5")).json().get("items").get(0);

        assertThat(item.get("grams").asDouble()).isEqualTo(150.5);
        assertThat(item.get("kcal").asDouble()).isEqualTo(91.8);            // 61 * 150.5 / 100 = 91.805
    }

    @Test
    void aDoubleTapIsOneEntryBecauseTheWriteIsKeyed() {
        UUID id = UUID.randomUUID();
        String request = Stubs.logFoodRequest(id, 77, 125);

        probe.send(Topics.MEALS_REQUESTS, "42", request);
        probe.send(Topics.MEALS_REQUESTS, "42", request);

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(40))
                .until(() -> probe.count(Topics.MEALS_RESULTS, id) == 2);
        assertThat(entriesCalls()).hasSize(2).allSatisfy(call ->
                assertThat(call.getHeader("Idempotency-Key")).isEqualTo(id.toString()));
    }

    @Test
    void aProductThatIsGoneIsAnAnswerNotARetry() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(aResponse().withStatus(404)));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.logFoodRequest(id, 77, 125)).json();

        assertThat(json.get("status").asString()).isEqualTo("failed");
        assertThat(json.get("error").get("code").asString()).isEqualTo("no_food_found");
        assertThat(entriesCalls()).isEmpty();
        assertThat(probe.none(Topics.MEALS_REQUESTS_DLQ, id, Duration.ofSeconds(2))).isTrue();
    }

    @Test
    void anImpossibleRequestIsRejectedWithoutTouchingFoodService() {
        for (Object[] bad : new Object[][] {{77, 0}, {77, -5}, {77, 5001}, {77, "null"}, {"null", 125}}) {
            UUID id = UUID.randomUUID();

            var json = process(id, Stubs.logFoodRequest(id, bad[0], bad[1])).json();

            assertThat(json.get("error").get("code").asString()).as(bad[0] + " / " + bad[1])
                    .isEqualTo("validation_failed");
        }
        assertThat(entriesCalls()).isEmpty();
        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/foods/77")));
    }

    @Test
    void aFoodServiceOutageIsRetriedThenParked() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/77")).willReturn(aResponse().withStatus(503)));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.logFoodRequest(id, 77, 125)).json();

        assertThat(json.get("error").get("code").asString()).isEqualTo("food_service_unavailable");
        assertThat(probe.await(Topics.MEALS_REQUESTS_DLQ, id, WAIT).headers())
                .containsEntry("error_code", "food_service_unavailable");
    }
}
