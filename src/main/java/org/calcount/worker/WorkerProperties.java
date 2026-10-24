package org.calcount.worker;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * labelPhotoEnabled: when a barcode is found nowhere, ask the user for a photo of the nutrition table
 * (status needs_label_photo). Off until the label photo flow exists in food-service and here.
 * retry: how the Kafka listener retries a message whose processing failed with a retryable error.
 */
@ConfigurationProperties("worker")
public record WorkerProperties(
        @DefaultValue("false") boolean labelPhotoEnabled,
        @DefaultValue Retry retry) {

    public record Retry(
            @DefaultValue("1s") Duration initialInterval,
            @DefaultValue("2.0") double multiplier,
            @DefaultValue("60s") Duration maxInterval,
            @DefaultValue("4") int maxRetries) {}
}
