package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.OutboxPublisherService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * US-02 T5a: integration test of the Outbox to Kafka publication cycle.
 * Runs against a real PostgreSQL and a real Kafka broker so the whole
 * cycle is exercised end to end: pending row, publication with the
 * parameter key as Message Key (CA4), and transition to PUBLISHED.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
public class OutboxPublisherIntegrationTest {

    /** Destination topic of the administration domain events. */
    private static final String TOPIC = "administration.events";

    /** Rows published per cycle, small enough to exercise batching. */
    private static final String BATCH_SIZE = "2";

    /** Maximum wait while polling the broker, in milliseconds. */
    private static final long POLL_TIMEOUT_MS = 20000L;

    /** Scheduler delay long enough to keep it idle during the test. */
    private static final String SCHEDULER_IDLE_MS = "3600000";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Real Kafka broker, same image as the project compose. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"));

    @Autowired
    private OutboxPublisherService outboxPublisherService;

    @Autowired
    private OutboxMessageRepository outboxMessageRepository;

    /**
     * Points the context at the containers and enables the real schema.
     *
     * @param registry the registry of dynamic test properties.
     */
    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        // Hibernate builds the schema from the entity because Flyway does not
        // run: Boot 4 keeps its autoconfiguration in the spring-boot-flyway
        // module, which is missing from the pom (infra gap, US-02 T1a). The
        // publication cycle under test does not depend on the migration, so
        // this keeps T5a independent from that fix.
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.jpa.properties.jakarta.persistence.create-database-schemas",
                () -> "true");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.producer.key-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.producer.value-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.producer.acks", () -> "all");
        registry.add("outbox.publisher.topic", () -> TOPIC);
        registry.add("outbox.publisher.batch-size", () -> BATCH_SIZE);
        registry.add("outbox.publisher.send-timeout-ms", () -> "10000");
        registry.add("outbox.publisher.initial-delay-ms", () -> SCHEDULER_IDLE_MS);
        registry.add("outbox.publisher.fixed-delay-ms", () -> SCHEDULER_IDLE_MS);
    }

    @BeforeEach
    void cleanOutbox() {
        outboxMessageRepository.deleteAll();
    }

    /**
     * Una fila pendiente se publica y queda marcada como publicada.
     */
    @Test
    @DisplayName("Una fila PENDING se publica y pasa a PUBLISHED")
    public void publishPendingMessages_conFilaPendiente_publicaYMarcaPublicada() {
        // GIVEN
        String paramKey = uniqueKey();
        String payload = envelope("evt-1", paramKey, 1);
        OutboxMessage pending = outboxMessageRepository.save(
                outboxRow(paramKey, payload, OutboxStatus.PENDING, OffsetDateTime.now()));

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ConsumerRecord<String, String>> published = consumeByKey(paramKey, 1);
        assertEquals(1, published.size(), "Debio publicarse exactamente un evento");
        assertEquals(paramKey, published.get(0).key(), "La Message Key debe ser el param_key");
        assertEquals(payload, published.get(0).value(), "El payload debe viajar intacto");

        OutboxMessage stored = outboxMessageRepository.findById(pending.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, stored.getStatus());
        assertNotNull(stored.getPublishedAt(), "Debio registrarse el instante de publicacion");
    }

    /**
     * US-02 CA4: el orden por parametro se preserva en una particion.
     */
    @Test
    @DisplayName("Eventos del mismo parametro comparten particion y conservan el orden")
    public void publishPendingMessages_conVariosEventosDelMismoParametro_preservaOrdenYParticion() {
        // GIVEN
        String paramKey = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now();
        outboxMessageRepository.save(outboxRow(paramKey, envelope("evt-v1", paramKey, 1),
                OutboxStatus.PENDING, now.minusSeconds(2)));
        outboxMessageRepository.save(outboxRow(paramKey, envelope("evt-v2", paramKey, 2),
                OutboxStatus.PENDING, now.minusSeconds(1)));

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ConsumerRecord<String, String>> published = consumeByKey(paramKey, 2);
        assertEquals(2, published.size(), "Debieron publicarse los dos eventos");
        assertEquals(published.get(0).partition(), published.get(1).partition(),
                "La misma clave debe caer siempre en la misma particion (CA4)");
        assertTrue(published.get(0).value().contains("evt-v1"),
                "La version mas antigua debe publicarse primero");
        assertTrue(published.get(1).value().contains("evt-v2"),
                "La version mas nueva debe publicarse despues");
        assertTrue(published.get(0).offset() < published.get(1).offset(),
                "El orden de offsets debe respetar el orden de versiones");
    }

    /**
     * Una fila ya publicada no se vuelve a enviar al broker.
     */
    @Test
    @DisplayName("Una fila PUBLISHED no se republica")
    public void publishPendingMessages_conFilaYaPublicada_noLaRepublica() {
        // GIVEN
        String paramKey = uniqueKey();
        OutboxMessage alreadyPublished =
                outboxRow(paramKey, envelope("evt-old", paramKey, 1),
                        OutboxStatus.PUBLISHED, OffsetDateTime.now());
        alreadyPublished.setPublishedAt(OffsetDateTime.now());
        outboxMessageRepository.save(alreadyPublished);

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ConsumerRecord<String, String>> published = consumeByKey(paramKey, 1);
        assertTrue(published.isEmpty(), "Una fila ya publicada no debe reenviarse");
    }

    /**
     * El lote acota cuantas filas salen por ciclo, de la mas antigua a
     * la mas nueva; el resto queda pendiente para el ciclo siguiente.
     */
    @Test
    @DisplayName("Respeta el tamanio de lote y publica de la mas antigua a la mas nueva")
    public void publishPendingMessages_conMasFilasQueElLote_respetaElLoteYElOrden() {
        // GIVEN
        String paramKey = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now();
        outboxMessageRepository.save(outboxRow(paramKey, envelope("evt-a", paramKey, 1),
                OutboxStatus.PENDING, now.minusSeconds(3)));
        outboxMessageRepository.save(outboxRow(paramKey, envelope("evt-b", paramKey, 2),
                OutboxStatus.PENDING, now.minusSeconds(2)));
        outboxMessageRepository.save(outboxRow(paramKey, envelope("evt-c", paramKey, 3),
                OutboxStatus.PENDING, now.minusSeconds(1)));

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ConsumerRecord<String, String>> firstCycle = consumeByKey(paramKey, 2);
        assertEquals(2, firstCycle.size(), "El primer ciclo debe publicar solo el lote");
        assertTrue(firstCycle.get(0).value().contains("evt-a"), "Debe salir primero la mas antigua");
        assertTrue(firstCycle.get(1).value().contains("evt-b"), "Luego la siguiente mas antigua");
        assertEquals(1,
                outboxMessageRepository.findByStatusOrderByCreatedAtAsc(
                        OutboxStatus.PENDING, PageRequest.of(0, 10)).size(),
                "La fila sobrante debe seguir pendiente, sin perderse");

        // WHEN el siguiente ciclo corre
        outboxPublisherService.publishPendingMessages();

        // THEN
        List<ConsumerRecord<String, String>> everything = consumeByKey(paramKey, 3);
        assertEquals(3, everything.size(), "El ciclo siguiente debe publicar la fila restante");
        assertTrue(everything.get(2).value().contains("evt-c"), "La ultima en salir es la mas nueva");
    }

    private String uniqueKey() {
        return "PAR-" + UUID.randomUUID();
    }

    private String envelope(String eventId, String paramKey, int eventVersion) {
        return "{\"event_id\":\"" + eventId
                + "\",\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\""
                + ",\"event_version\":" + eventVersion
                + ",\"timestamp\":\"2026-09-21T14:30:00Z\""
                + ",\"producer\":\"tema-12-backoffice-service\""
                + ",\"payload\":{\"param_key\":\"" + paramKey + "\"}}";
    }

    private OutboxMessage outboxRow(String paramKey, String payload,
                                    OutboxStatus status, OffsetDateTime createdAt) {
        OutboxMessage row = new OutboxMessage();
        row.setAggregateType("GlobalParameter");
        row.setAggregateId(paramKey);
        row.setParamKey(paramKey);
        row.setEventType("GLOBAL_CONFIGURATION_CHANGED");
        row.setPayload(payload);
        row.setStatus(status);
        row.setCreatedAt(createdAt);
        return row;
    }

    private List<ConsumerRecord<String, String>> consumeByKey(String key, int expected) {
        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.currentTimeMillis() + POLL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline && collected.size() < expected) {
                ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : polled) {
                    if (key.equals(record.key())) {
                        collected.add(record);
                    }
                }
            }
        }
        return collected;
    }

    private KafkaConsumer<String, String> newConsumer() {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "t5a-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(properties);
    }
}
