package org.calcount.worker.kafka;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.calcount.messages.DlqHeaders;
import org.calcount.messages.ErrorBlock;
import org.calcount.messages.MealRequest;
import org.calcount.messages.Topics;
import org.calcount.worker.NonRetryableException;
import org.calcount.worker.WorkerProperties;
import org.calcount.worker.meal.ResultBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.databind.json.JsonMapper;

/**
 * Retries with exponential backoff, then parks the record in the DLQ and tells the user. The DLQ
 * record is the original request, written by the standard DeadLetterPublishingRecoverer; our error
 * code and retryable flag travel in headers (messages.md: meals.requests.dlq.v1).
 */
@Configuration
class KafkaErrorConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorConfig.class);

    /**
     * Retryable failures wait out the backoff of {@code worker.retry.*}; a {@link NonRetryableException}
     * skips it. When retries run out (or at once), the recoverer parks the record in the DLQ and publishes
     * a failed result built from the same {@link ErrorCodes} mapping.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template, ResultPublisher publisher,
            ResultBuilder results, JsonMapper mapper, WorkerProperties properties) {
        // Own topic name, one partition: the default <topic>.DLT would need as many partitions as the source.
        var dlq = new DeadLetterPublishingRecoverer(template,
                (record, failure) -> new TopicPartition(Topics.MEALS_REQUESTS_DLQ, 0));
        dlq.setHeadersFunction((record, failure) -> {
            ErrorBlock error = ErrorCodes.from(failure);
            var headers = new RecordHeaders();
            headers.add(DlqHeaders.ERROR_CODE, error.code().wire().getBytes(StandardCharsets.UTF_8));
            headers.add(DlqHeaders.ERROR_RETRYABLE, Boolean.toString(error.retryable()).getBytes(StandardCharsets.UTF_8));
            return headers;
        });

        ConsumerRecordRecoverer recoverer = (record, failure) -> {
            dlq.accept(record, failure);                       // 1. park the original record
            tellTheUser(record, failure, publisher, results, mapper);   // 2. so nobody waits for ever
        };

        var retry = properties.retry();
        var backOff = new ExponentialBackOff(retry.initialInterval().toMillis(), retry.multiplier());
        backOff.setMaxInterval(retry.maxInterval().toMillis());
        backOff.setMaxAttempts(retry.maxRetries());

        var handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(NonRetryableException.class);
        return handler;
    }

    /** Publishes a failed result for the request in the dead record; an unparseable record is only logged. */
    private static void tellTheUser(ConsumerRecord<?, ?> record, Exception failure, ResultPublisher publisher,
            ResultBuilder results, JsonMapper mapper) {
        MealRequest request;
        try {
            request = MealRequestListener.parse(mapper, String.valueOf(record.value()));
        } catch (UnparseableMessageException e) {
            log.error("Cannot answer an unparseable request at {}-{}@{}: it is only in the DLQ",
                    record.topic(), record.partition(), record.offset());
            return;
        }
        ErrorBlock error = ErrorCodes.from(failure);
        publisher.publish(request.user().id(),
                results.failed(request, error.code(), error.retryable(), error.detail()));
    }
}
