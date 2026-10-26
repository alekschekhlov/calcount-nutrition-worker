package org.calcount.worker;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Properties under {@code worker.*}.
 *
 * @param labelPhotoEnabled when a barcode is found nowhere, ask the user for a photo of the nutrition table
 *        (status needs_label_photo); otherwise answer failed / no_food_found. Default false: off until the
 *        label photo flow exists in food-service and here
 * @param retry how the Kafka listener retries a message whose processing failed with a retryable error
 */
@ConfigurationProperties("worker")
public record WorkerProperties(
        @DefaultValue("false") boolean labelPhotoEnabled,
        @DefaultValue Retry retry) {

    /**
     * Exponential backoff of the Kafka error handler ({@code worker.retry.*}). After the last retry the
     * record goes to the DLQ and the user gets a failed result.
     *
     * @param initialInterval wait before the first retry (default 1s)
     * @param multiplier factor applied to the wait after each retry (default 2.0)
     * @param maxInterval upper bound of a single wait (default 60s)
     * @param maxRetries retries after the first attempt, so a message is tried maxRetries + 1 times (default 4)
     */
    public record Retry(
            @DefaultValue("1s") Duration initialInterval,
            @DefaultValue("2.0") double multiplier,
            @DefaultValue("60s") Duration maxInterval,
            @DefaultValue("4") int maxRetries) {}
}
