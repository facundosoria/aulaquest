package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JPA tests of the generic outbox writer (S3): the row is really persisted
 * inside the caller transaction, and writing outside a transaction fails.
 */
@DataJpaTest
@Import({DomainEventOutboxImpl.class, DomainEventOutboxTransactionTest.JsonConfig.class})
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("JPA tests for DomainEventOutboxImpl transactions")
class DomainEventOutboxTransactionTest {

    /** Writer under test, proxied by Spring transactions. */
    private final DomainEventOutbox domainEventOutbox;

    /** Real outbox repository over H2. */
    private final OutboxMessageRepository outboxMessageRepository;

    /** Mapper used to read back the stored envelope. */
    private final ObjectMapper objectMapper;

    /**
     * Receives the beans of the test slice by constructor.
     * @param domainEventOutbox writer under test
     * @param outboxMessageRepository real repository
     * @param objectMapper JSON mapper
     */
    DomainEventOutboxTransactionTest(DomainEventOutbox domainEventOutbox,
                                     OutboxMessageRepository outboxMessageRepository,
                                     ObjectMapper objectMapper) {
        this.domainEventOutbox = domainEventOutbox;
        this.outboxMessageRepository = outboxMessageRepository;
        this.objectMapper = objectMapper;
    }

    @Test
    @DisplayName("Inside a transaction the event is persisted with a readable envelope")
    void append_insideTransaction_persistsPendingRowWithEnvelope() throws Exception {
        // GIVEN
        OutboxEventRequestDto event = OutboxEventRequestDto.builder()
                .aggregateType("StudentRisk")
                .aggregateId("model-1")
                .partitionKey("cohort-2w2")
                .eventType("STUDENT_AT_HIGH_RISK")
                .payload(Map.of("riskLevel", "HIGH"))
                .build();

        // WHEN
        domainEventOutbox.append(event);

        // THEN
        List<OutboxMessage> rows = outboxMessageRepository.findAll();
        assertEquals(1, rows.size());
        OutboxMessage row = rows.get(0);
        assertEquals(OutboxStatus.PENDING, row.getStatus());
        assertEquals("cohort-2w2", row.getParamKey());
        JsonNode envelope = objectMapper.readTree(row.getPayload());
        assertEquals("STUDENT_AT_HIGH_RISK", envelope.get("event_type").asText());
        assertEquals("tema-12-backoffice-service", envelope.get("producer").asText());
        assertEquals("HIGH", envelope.get("payload").get("riskLevel").asText());
        assertTrue(envelope.has("event_id"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("Without a transaction the write fails, so no event is lost silently")
    void append_withoutTransaction_throwsIllegalTransactionStateException() {
        // GIVEN
        OutboxEventRequestDto event = OutboxEventRequestDto.builder()
                .aggregateType("StudentRisk")
                .aggregateId("model-2")
                .partitionKey("cohort-2w2")
                .eventType("STUDENT_AT_HIGH_RISK")
                .payload(Map.of("riskLevel", "HIGH"))
                .build();

        // WHEN / THEN
        assertThrows(IllegalTransactionStateException.class, () -> domainEventOutbox.append(event));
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
