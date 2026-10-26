package org.calcount.worker.kafka;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.config.ContainerCustomizer;

/** Container-level listener settings that application.yml cannot express. */
@Configuration
class KafkaListenerConfig {

    /** Milliseconds the container waits for the in-flight record on shutdown. Kubernetes waits 60 s (terminationGracePeriodSeconds); one record can take up to the 30 s Claude timeout. */
    static final long SHUTDOWN_TIMEOUT_MS = 45_000;

    /**
     * Boot only picks up a customizer typed with Object, Object (a String, String bean is silently ignored).
     * On shutdown the listener finishes the record it is working on before the consumer closes. Spring
     * Kafka waits only 10 s by default, less than a record that is mid Claude call may need.
     * The Object, Object generics are not a style choice: see above.
     *
     * @return a customizer applied to every listener container
     */
    @Bean
    ContainerCustomizer<Object, Object, ConcurrentMessageListenerContainer<Object, Object>> shutdownTimeout() {
        return container -> container.getContainerProperties().setShutdownTimeout(SHUTDOWN_TIMEOUT_MS);
    }
}
