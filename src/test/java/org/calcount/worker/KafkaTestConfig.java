package org.calcount.worker;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;

@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestConfig {

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        // A slow CI machine needs longer than the 60 s default to start a broker.
        return new KafkaContainer("apache/kafka:3.7.0").withStartupTimeout(java.time.Duration.ofMinutes(3));
    }
}
