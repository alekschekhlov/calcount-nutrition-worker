package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.kafka.KafkaContainer;

/** Shared plumbing: publish a request, await the result or the dead letter, look at the outgoing calls. */
@IntegrationTest
abstract class WorkerTestBase {

    static final Duration WAIT = Duration.ofSeconds(40);

    @Autowired
    KafkaContainer kafka;

    @Autowired
    WireMockServer wiremock;

    KafkaProbe probe;

    @BeforeEach
    void resetStubs() {
        wiremock.resetAll();
        probe = new KafkaProbe(kafka.getBootstrapServers());
        Stubs.foodAliasesAndUsage(wiremock);
    }

    KafkaProbe.Seen process(UUID id, String requestJson) {
        probe.send(Topics.MEALS_REQUESTS, "42", requestJson);
        return probe.await(Topics.MEALS_RESULTS, id, WAIT);
    }

    KafkaProbe.Seen processText(UUID id, String text) {
        return process(id, Stubs.textRequest(id, text));
    }

    List<LoggedRequest> anthropicCalls() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/v1/messages")));
    }

    List<LoggedRequest> entriesCalls() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/entries")));
    }

    List<LoggedRequest> usageCalls() {
        return wiremock.findAll(postRequestedFor(urlPathMatching("/users/\\d+/usage")));
    }

    List<LoggedRequest> aliasCalls() {
        return wiremock.findAll(postRequestedFor(urlPathEqualTo("/foods/aliases")));
    }

    List<LoggedRequest> barcodeCalls() {
        return wiremock.findAll(getRequestedFor(urlPathMatching("/foods/barcode/.*")));
    }
}
