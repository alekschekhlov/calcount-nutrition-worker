package org.calcount.worker;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

class ShutdownConfigTest extends WorkerTestBase {

    @Autowired
    KafkaListenerEndpointRegistry registry;

    @Test
    void theListenerGetsTimeToFinishItsCurrentRecordOnShutdown() {
        assertThat(registry.getListenerContainers()).isNotEmpty();
        for (MessageListenerContainer container : registry.getListenerContainers()) {
            assertThat(container.getContainerProperties().getShutdownTimeout()).isEqualTo(45_000L);
            assertThat(container.getContainerProperties().getAckMode())
                    .isEqualTo(org.springframework.kafka.listener.ContainerProperties.AckMode.RECORD);
        }
    }
}
