package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.time.Duration;
import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.Test;

class FailureFlowTest extends WorkerTestBase {

    /** Three deliveries: the first and two retries (worker.retry.max-retries = 2 in the test profile). */
    private static final int DELIVERIES = 3;

    @Test
    void whenClaudeStaysDownTheMessageIsRetriedThenParkedAndTheUserIsTold() {
        Stubs.anthropicStatus(wiremock, 529);
        UUID id = UUID.randomUUID();
        String request = Stubs.textRequest(id, "plátano 150 g");

        var result = process(id, request);

        var error = result.json().get("error");
        assertThat(result.json().get("status").asString()).isEqualTo("failed");
        assertThat(error.get("code").asString()).isEqualTo("llm_unavailable");
        assertThat(error.get("retryable").asBoolean()).isTrue();
        assertThat(anthropicCalls()).hasSize(DELIVERIES);

        // The dead letter is the original record, byte for byte, with our error as headers.
        var dead = probe.await(Topics.MEALS_REQUESTS_DLQ, id, WAIT);
        assertThat(dead.raw()).isEqualTo(request);
        assertThat(dead.key()).isEqualTo("42");
        assertThat(dead.headers()).containsEntry("error_code", "llm_unavailable")
                .containsEntry("error_retryable", "true").containsKey("kafka_dlt-exception-fqcn")
                .containsKey("kafka_dlt-original-topic");
        assertThat(entriesCalls()).isEmpty();
    }

    @Test
    void aRequestTheApiRefusesIsNotRetried() {
        Stubs.anthropicStatus(wiremock, 401);
        UUID id = UUID.randomUUID();

        var result = process(id, Stubs.textRequest(id, "plátano 150 g"));

        assertThat(result.json().get("error").get("code").asString()).isEqualTo("internal");
        assertThat(result.json().get("error").get("retryable").asBoolean()).isFalse();
        assertThat(anthropicCalls()).as("a bad key gets the same answer every time").hasSize(1);
        var dead = probe.await(Topics.MEALS_REQUESTS_DLQ, id, WAIT);
        assertThat(dead.headers()).containsEntry("error_code", "internal").containsEntry("error_retryable", "false");
    }

    @Test
    void aToolOutageFailsTheMessageInsteadOfBeingShownToTheModel() {
        Stubs.anthropicAlways(wiremock, Stubs.claudeToolUse("toolu_1", "searchFood", "{\"query\":\"banana\"}", 100, 20));
        wiremock.stubFor(get(urlPathEqualTo("/foods/search")).willReturn(aResponse().withStatus(503)));
        UUID id = UUID.randomUUID();

        var result = process(id, Stubs.textRequest(id, "plátano 150 g"));

        assertThat(result.json().get("error").get("code").asString()).isEqualTo("food_service_unavailable");
        assertThat(result.json().get("error").get("retryable").asBoolean()).isTrue();
        // Claude never learned that the search failed, so it could not invent an estimate instead.
        assertThat(anthropicCalls()).hasSize(DELIVERIES)
                .allSatisfy(call -> assertThat(call.getBodyAsString()).doesNotContain("tool_result"));
        assertThat(entriesCalls()).isEmpty();
        assertThat(probe.await(Topics.MEALS_REQUESTS_DLQ, id, WAIT).headers())
                .containsEntry("error_code", "food_service_unavailable");
    }

    @Test
    void aFlakyWriteIsRetriedWithTheSameKeyAndSucceeds() {
        Stubs.anthropicToolThenAnswer(wiremock,
                Stubs.claudeToolUse("toolu_1", "searchFood", "{\"query\":\"banana\"}", 100, 20),
                Stubs.claudeText(Stubs.ONE_BANANA_ANSWER, 160, 40));
        Stubs.foodSearch(wiremock, Stubs.BANANA);
        wiremock.stubFor(post(urlPathEqualTo("/entries")).inScenario("flaky").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("recovered"));
        wiremock.stubFor(post(urlPathEqualTo("/entries")).inScenario("flaky").whenScenarioStateIs("recovered")
                .willReturn(okJson(Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9812}]", 1, 133.5))));
        UUID id = UUID.randomUUID();

        var result = process(id, Stubs.textRequest(id, "plátano 150 g"));

        assertThat(result.json().get("status").asString()).isEqualTo("saved");
        assertThat(entriesCalls()).hasSize(2).allSatisfy(call ->
                assertThat(call.getHeader("Idempotency-Key")).isEqualTo(id.toString()));
        // Claude was called again on the redelivery: those tokens were really spent, so both are counted.
        assertThat(anthropicCalls()).hasSize(4);
        assertThat(usageCalls()).hasSize(2);
        assertThat(probe.none(Topics.MEALS_REQUESTS_DLQ, id, Duration.ofSeconds(2))).isTrue();
    }

    @Test
    void aMessageThatIsNotARequestGoesStraightToTheDeadLetters() {
        String marker = "poison-" + UUID.randomUUID();
        probe.send(Topics.MEALS_REQUESTS, "42", "this is not json " + marker);

        var dead = probe.awaitText(Topics.MEALS_REQUESTS_DLQ, marker, WAIT);

        assertThat(dead.raw()).isEqualTo("this is not json " + marker);
        assertThat(dead.headers()).containsEntry("error_code", "internal").containsEntry("error_retryable", "false");
        assertThat(anthropicCalls()).isEmpty();
    }

    @Test
    void aKindThatIsNotSupportedYetGetsAnAnswerNotARetry() {
        UUID id = UUID.randomUUID();

        var result = process(id, Stubs.request(id, "recipe", "mis siryniki: requesón 400 g", null, null));

        assertThat(result.json().get("status").asString()).isEqualTo("failed");
        assertThat(result.json().get("error").get("code").asString()).isEqualTo("internal");
        assertThat(result.json().get("error").get("detail").asString()).contains("recipe");
        assertThat(probe.none(Topics.MEALS_REQUESTS_DLQ, id, Duration.ofSeconds(2))).isTrue();
        assertThat(anthropicCalls()).isEmpty();
    }
}
