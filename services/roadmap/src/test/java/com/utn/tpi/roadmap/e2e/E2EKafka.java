package com.utn.tpi.roadmap.e2e;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Publicador Kafka del harness E2E. Arma el envelope canónico de 6 campos
 * camelCase ({@code eventId, eventType, eventVersion, timestamp, producer,
 * payload}, con {@code eventVersion=1}) y produce JSON plano
 * ({@code StringSerializer}) en el topic indicado, esperando el ack para que
 * la verificación posterior no corra antes del broker.
 */
final class E2EKafka implements AutoCloseable {

    /** Tope de espera del ack del broker. */
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    /** Productor de JSON plano. */
    private final KafkaProducer<String, String> producer;

    /**
     * @param bootstrap brokers de Kafka ({@code E2E_KAFKA_BOOTSTRAP})
     */
    E2EKafka(String bootstrap) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("bootstrap.servers", bootstrap);
        props.put("key.serializer", StringSerializer.class.getName());
        props.put("value.serializer", StringSerializer.class.getName());
        props.put("acks", "all");
        props.put("client.id", "roadmap-e2e-" + UUID.randomUUID());
        this.producer = new KafkaProducer<>(props);
    }

    /**
     * @param eventType tipo en SCREAMING_SNAKE_CASE
     * @param producer micro emisor (el listener filtra por este valor)
     * @param payload cuerpo específico del evento
     * @return el envelope completo listo para serializar
     */
    static Map<String, Object> envelope(String eventType, String producer, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.randomUUID().toString());
        envelope.put("eventType", eventType);
        envelope.put("eventVersion", 1);
        envelope.put("timestamp", Instant.now().toString());
        envelope.put("producer", producer);
        envelope.put("payload", payload);
        return envelope;
    }

    /**
     * Publica y espera el ack.
     * @param topic topic destino
     * @param key clave del mensaje (userId para orden por alumno)
     * @param envelope envelope ya armado
     */
    void publish(String topic, String key, Map<String, Object> envelope) {
        try {
            producer.send(new ProducerRecord<>(topic, key, E2EJson.stringify(envelope)))
                    .get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Publicación interrumpida en " + topic, exception);
        } catch (Exception exception) {
            throw new IllegalStateException("No se pudo publicar en " + topic + ": " + exception.getMessage(), exception);
        }
    }

    @Override
    public void close() {
        producer.close();
    }
}
