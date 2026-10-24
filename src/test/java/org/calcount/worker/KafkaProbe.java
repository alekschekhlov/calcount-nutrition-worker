package org.calcount.worker;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Publishes requests and reads results and dead letters, like the gateway and a human would. */
public class KafkaProbe {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    public record Seen(String key, JsonNode json, String raw, Map<String, String> headers) {}

    private final String bootstrapServers;

    public KafkaProbe(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public void send(String topic, String key, String value) {
        try (var producer = new KafkaProducer<String, String>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(topic, key, value)).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Waits for a record on the topic whose body mentions the id (a request_id), reading from the start. */
    public Seen await(String topic, UUID requestId, Duration timeout) {
        return awaitMatching(topic, requestId.toString(), timeout);
    }

    /** Waits for a record whose body contains the text. */
    public Seen awaitText(String topic, String text, Duration timeout) {
        return awaitMatching(topic, text, timeout);
    }

    /** How many records on the topic mention the id (reads the topic from the start). */
    public int count(String topic, UUID requestId) {
        int found = 0;
        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(300))) {
                    if (record.value() != null && record.value().contains(requestId.toString())) {
                        found++;
                    }
                }
            }
        }
        return found;
    }

    /** True if no record mentioning the id appears within the wait. */
    public boolean none(String topic, UUID requestId, Duration wait) {
        try {
            awaitMatching(topic, requestId.toString(), wait);
            return false;
        } catch (AssertionError e) {
            return true;
        }
    }

    private static JsonNode parse(String value) {
        try {
            return MAPPER.readTree(value);
        } catch (RuntimeException e) {
            return null;     // not JSON: the dead letter of a poison message
        }
    }

    private Seen awaitMatching(String topic, String needle, Duration timeout) {
        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(300))) {
                    if (record.value() != null && record.value().contains(needle)) {
                        Map<String, String> headers = new java.util.HashMap<>();
                        for (Header header : record.headers()) {
                            headers.put(header.key(), new String(header.value(), java.nio.charset.StandardCharsets.UTF_8));
                        }
                        return new Seen(record.key(), parse(record.value()), record.value(), headers);
                    }
                }
            }
        }
        throw new AssertionError("No record with " + needle + " on " + topic + " within " + timeout);
    }
}
