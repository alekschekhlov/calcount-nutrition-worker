package org.calcount.worker;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** The full worker against a real Kafka; WireMock plays Anthropic, food-service and Telegram. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@Import({KafkaTestConfig.class, WireMockConfig.class, TestTopicsConfig.class})
@ActiveProfiles("test")
public @interface IntegrationTest {}
