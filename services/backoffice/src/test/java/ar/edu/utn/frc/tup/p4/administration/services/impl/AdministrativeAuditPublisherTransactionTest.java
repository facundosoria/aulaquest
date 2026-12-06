package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditProperties;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the publisher against the real transactional outbox.
 * The row shares its caller's transaction and uses identity.audit.events.
 */
@Tag("integration")
@DataJpaTest
@Import({DomainEventOutboxImpl.class, AdministrativeAuditPublisherImpl.class, AuditProperties.class,
        AuditSnapshotSanitizer.class,
        AdministrativeAuditPublisherTransactionTest.JsonConfig.class})
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("JPA tests for AdministrativeAuditPublisherImpl")
class AdministrativeAuditPublisherTransactionTest {

    /** Publisher under test, proxied by Spring transactions. */
    private final AdministrativeAuditPublisher publisher;

    /** Real outbox repository over H2. */
    private final OutboxMessageRepository outboxMessageRepository;

    /** Mapper used to read back the stored envelope. */
    private final ObjectMapper objectMapper;

    /** Opens caller transactions for the non-transactional tests. */
    private final TransactionTemplate transactionTemplate;

    AdministrativeAuditPublisherTransactionTest(AdministrativeAuditPublisher publisher,
                                                OutboxMessageRepository outboxMessageRepository,
                                                ObjectMapper objectMapper,
                                                PlatformTransactionManager transactionManager) {
        this.publisher = publisher;
        this.outboxMessageRepository = outboxMessageRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanOutbox() {
        // Guards the count assertions if a regression ever commits a row.
        outboxMessageRepository.deleteAll();
    }

    private static AdministrativeAuditEventDto event(String targetKey) {
        return AdministrativeAuditEventDto.builder()
                .action("LLM_MODEL_ACTIVATED")
                .target("LLM_MODEL")
                .targetKey(targetKey)
                .oldValue(Map.of("status", "APPROVED"))
                .newValue(Map.of("status", "ACTIVE", "apiKey", "sk-ant-should-never-leak"))
                .actorId("usr-admin-1")
                .actorRole("ADMIN")
                .build();
    }

    @Test
    @DisplayName("Inside the caller transaction the row goes to identity.audit.events with the full envelope")
    void publish_insideTransaction_persistsRowOnAuditTopic() throws Exception {
        // WHEN
        publisher.publish(event("model-7"));

        // THEN
        List<OutboxMessage> rows = outboxMessageRepository.findAll();
        assertEquals(1, rows.size());
        OutboxMessage row = rows.get(0);
        assertEquals(OutboxStatus.PENDING, row.getStatus());
        assertEquals("identity.audit.events", row.getTopic());
        assertEquals("usr-admin-1", row.getParamKey());
        assertEquals("LLM_MODEL", row.getAggregateType());
        assertEquals("model-7", row.getAggregateId());
        assertEquals("LLM_MODEL_ACTIVATED", row.getEventType());

        JsonNode envelope = objectMapper.readTree(row.getPayload());
        assertEquals(6, envelope.size());
        assertTrue(envelope.has("event_id"));
        assertTrue(envelope.has("timestamp"));
        assertEquals("LLM_MODEL_ACTIVATED", envelope.get("event_type").asText());
        assertEquals(1, envelope.get("event_version").asInt());
        assertEquals("tema-12-backoffice-service", envelope.get("producer").asText());
        JsonNode payload = envelope.get("payload");
        assertEquals("LLM_MODEL", payload.get("target").asText());
        assertEquals("model-7", payload.get("target_key").asText());
        assertEquals("APPROVED", payload.get("old_value").get("status").asText());
        assertEquals("ACTIVE", payload.get("new_value").get("status").asText());
        assertEquals("ADMIN", payload.get("actor_role").asText());
        assertFalse(payload.has("client_ip"));
    }

    @Test
    @DisplayName("A secret in the snapshot is masked before it reaches the outbox row")
    void publish_withSecretInSnapshot_neverStoresTheSecret() throws Exception {
        // WHEN
        publisher.publish(event("model-9"));

        // THEN
        OutboxMessage row = outboxMessageRepository.findAll().get(0);
        assertFalse(row.getPayload().contains("sk-ant-should-never-leak"));
        JsonNode newValue = objectMapper.readTree(row.getPayload()).get("payload").get("new_value");
        assertEquals(AdministrativeAuditPublisherImpl.MASK, newValue.get("apiKey").asText());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("Without a caller transaction the publish fails, so the audit is never written apart")
    void publish_withoutCallerTransaction_throwsIllegalTransactionStateException() {
        // GIVEN
        AdministrativeAuditEventDto auditEvent = event("model-8");

        // WHEN / THEN
        assertThrows(IllegalTransactionStateException.class, () -> publisher.publish(auditEvent));
        assertEquals(0, outboxMessageRepository.count());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("When the caller transaction rolls back, the audit row is rolled back too")
    void publish_whenCallerRollsBack_leavesNoRow() {
        // WHEN
        transactionTemplate.executeWithoutResult(status -> {
            publisher.publish(event("model-10"));
            status.setRollbackOnly();
        });

        // THEN
        assertEquals(0, outboxMessageRepository.count());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("When the caller transaction commits, the audit row is committed with it")
    void publish_whenCallerCommits_persistsTheRow() {
        // WHEN
        transactionTemplate.executeWithoutResult(status -> publisher.publish(event("model-11")));

        // THEN
        List<OutboxMessage> rows = outboxMessageRepository.findAll();
        assertEquals(1, rows.size());
        assertEquals("model-11", rows.get(0).getAggregateId());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("Inside a read-only caller transaction the publish fails instead of losing the row")
    void publish_insideReadOnlyCallerTransaction_throwsIllegalStateException() {
        // GIVEN
        TransactionTemplate readOnly = new TransactionTemplate(transactionTemplate.getTransactionManager());
        readOnly.setReadOnly(true);
        AdministrativeAuditEventDto auditEvent = event("model-12");

        // WHEN
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> readOnly.executeWithoutResult(status -> publisher.publish(auditEvent)));

        // THEN
        assertEquals("The audit event cannot be written inside a read-only transaction", ex.getMessage());
        assertEquals(0, outboxMessageRepository.count());
    }

    /** Provides the JSON mapper that the JPA test slice does not create. */
    @TestConfiguration
    static class JsonConfig {

        /**
         * Plain Jackson mapper for the test slice.
         * @return the mapper
         */
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
