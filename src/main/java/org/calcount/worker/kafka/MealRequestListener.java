package org.calcount.worker.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.calcount.messages.MealRequest;
import org.calcount.messages.MealResult;
import org.calcount.messages.Topics;
import org.calcount.worker.meal.MealProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads meals.requests.v1, processes, publishes the result. The offset is committed only when this
 * method returns (ack-mode RECORD), that is after the result is published: a crash in between replays
 * the message, and the idempotent writes make the replay harmless.
 */
@Component
class MealRequestListener {

    private static final Logger log = LoggerFactory.getLogger(MealRequestListener.class);

    private final MealProcessor processor;
    private final ResultPublisher publisher;
    private final JsonMapper mapper;

    MealRequestListener(MealProcessor processor, ResultPublisher publisher, JsonMapper mapper) {
        this.processor = processor;
        this.publisher = publisher;
        this.mapper = mapper;
    }

    /**
     * Processes one record: puts request_id and user_id into the logging context for its duration,
     * runs {@link MealProcessor#process} and publishes the result. Any exception goes to the error handler
     * ({@link KafkaErrorConfig}) and the offset is not committed.
     *
     * @throws UnparseableMessageException the record is not a usable request (not retried)
     */
    @KafkaListener(topics = Topics.MEALS_REQUESTS, groupId = "nutrition-worker")
    void onRequest(ConsumerRecord<String, String> record) {
        MealRequest request = parse(record);
        MDC.put("request_id", String.valueOf(request.requestId()));
        MDC.put("user_id", String.valueOf(request.user().id()));
        try {
            MealResult result = processor.process(request);
            publisher.publish(request.user().id(), result);
            log.info("Processed {} request: {}", request.kind().wire(), result.status().wire());
        } finally {
            MDC.clear();
        }
    }

    /**
     * Parses and checks the fields everything below relies on. Static so the error handler can reuse it to
     * address the failed result.
     *
     * @param json the record value
     * @throws UnparseableMessageException invalid JSON, or requestId, user, client or kind is missing
     */
    static MealRequest parse(JsonMapper mapper, String json) {
        try {
            MealRequest request = mapper.readValue(json, MealRequest.class);
            if (request.requestId() == null || request.user() == null || request.client() == null
                    || request.kind() == null) {
                throw new UnparseableMessageException("The message misses requestId, user, client or kind", null);
            }
            return request;
        } catch (JacksonException e) {
            throw new UnparseableMessageException("The message is not valid JSON for meals.requests.v1", e);
        }
    }

    private MealRequest parse(ConsumerRecord<String, String> record) {
        return parse(mapper, record.value());
    }
}
