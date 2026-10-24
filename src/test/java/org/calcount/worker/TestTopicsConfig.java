package org.calcount.worker;

import org.apache.kafka.clients.admin.NewTopic;
import org.calcount.messages.Topics;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;

/** In production Strimzi creates the topics; the test broker needs them created. */
@TestConfiguration(proxyBeanMethods = false)
public class TestTopicsConfig {

    @Bean
    NewTopic requests() {
        return TopicBuilder.name(Topics.MEALS_REQUESTS).partitions(1).replicas(1).build();
    }

    @Bean
    NewTopic results() {
        return TopicBuilder.name(Topics.MEALS_RESULTS).partitions(1).replicas(1).build();
    }

    @Bean
    NewTopic deadLetters() {
        return TopicBuilder.name(Topics.MEALS_REQUESTS_DLQ).partitions(1).replicas(1).build();
    }
}
