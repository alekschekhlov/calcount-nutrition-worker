package org.calcount.worker.kafka;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.calcount.messages.Headers;
import org.calcount.messages.MealResult;
import org.calcount.messages.Topics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Publishes meals.results.v1 and waits for the broker's acknowledgement (acks=all, idempotent producer). */
@Component
public class ResultPublisher {

    private static final long TIMEOUT_SECONDS = 15;

    private final KafkaTemplate<String, String> template;
    private final JsonMapper mapper;

    ResultPublisher(KafkaTemplate<String, String> template, JsonMapper mapper) {
        this.template = template;
        this.mapper = mapper;
    }

    /**
     * Sends the result with the request_id and schema_version headers and blocks until the broker
     * acknowledges (up to 15 s), because the caller commits the request offset right after.
     * The key is the internal user id, so all messages of one user stay in order.
     *
     * @throws IllegalStateException on timeout, send failure or interruption (retried by the error handler)
     */
    public void publish(long userId, MealResult result) {
        ProducerRecord<String, String> record = new ProducerRecord<>(Topics.MEALS_RESULTS, String.valueOf(userId),
                mapper.writeValueAsString(result));
        record.headers().add(Headers.REQUEST_ID, result.requestId().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        record.headers().add(Headers.SCHEMA_VERSION, String.valueOf(result.schemaVersion())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try {
            template.send(record).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing a result", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not publish the result of " + result.requestId(), e);
        }
    }
}
