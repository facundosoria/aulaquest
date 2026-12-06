package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU66 sobre H2, sin broker: el procesador del sobre de vencimiento hace lo mismo que la
 * entrega, es idempotente y descarta lo que no es para nosotros.
 */
@SpringBootTest
class AttemptExpiredHandlerIntegrationTest {

    @Autowired
    private AttemptExpiredHandler handler;

    @Autowired
    private AttemptService attempts;

    @Autowired
    private EvaluationService evaluations;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private EvaluationRepository evaluationRepository;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private ProcessedEventRepository processedRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private org.springframework.context.ApplicationContext context;

    private UUID challengeId;
    private UUID attemptId;
    private Long itemId;

    @BeforeEach
    void anOpenAttempt() {
        final String teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        itemId = saved.getId();
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
        composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(saved.getLatestVersion().getId(), 1, new BigDecimal("100.00")))));
        attempts.start(new StartAttemptRequest(attemptId, challengeId, "7", null, 72));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)",
                attemptId.toString(), challengeId.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challengeId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
    }

    @Test
    @DisplayName("CA2: vencer un intento abierto lo congela, lo corrige (sin respuestas, 0) y escribe los dos eventos")
    void expiringAnOpenAttemptClosesItLikeASubmission() {
        assertTrue(handler.handle(envelope(UUID.randomUUID(), "ATTEMPT_EXPIRED", 1, attemptId.toString())));

        assertEquals(0, BigDecimal.ZERO.compareTo(evaluationRepository.findByDeliveryId(attemptId).orElseThrow().getGrade()));
        assertEquals(List.of("ATTEMPT_FINALIZED", "CHALLENGE_CORRECTED"), eventTypes());
    }

    @Test
    @DisplayName("CA3: si ya estaba entregado, o el eventId se repite, no cambia nada")
    void alreadySubmittedOrRepeatedEventsChangeNothing() {
        evaluations.submit("7", attemptId);
        final UUID eventId = UUID.randomUUID();

        assertFalse(handler.handle(envelope(eventId, "ATTEMPT_EXPIRED", 1, attemptId.toString())));
        assertFalse(handler.handle(envelope(eventId, "ATTEMPT_EXPIRED", 1, attemptId.toString())));
        assertEquals(2, eventTypes().size());
    }

    @Test
    @DisplayName("Motor bug 3: un ATTEMPT_EXPIRED de un contenido practico se descarta sin tocar datos")
    void expiringAPracticalAttemptIsIgnored() {
        final UUID eventId = UUID.randomUUID();

        assertFalse(handler.handle(envelopeWithContentType(eventId, "PRACTICAL")));

        assertTrue(eventTypes().isEmpty());
        assertTrue(evaluationRepository.findByDeliveryId(attemptId).isEmpty());
        assertFalse(processedRepository.existsById(new ProcessedEventEntity.Key(TestOrganizations.PRIMARY, eventId)));
    }

    @Test
    @DisplayName("Motor bug 3: un ATTEMPT_EXPIRED con contentType THEORETICAL se procesa")
    void expiringATheoreticalAttemptIsProcessed() {
        assertTrue(handler.handle(envelopeWithContentType(UUID.randomUUID(), "THEORETICAL")));
    }

    @Test
    @DisplayName("CA4: tipo ajeno, version desconocida, intento desconocido o sobre roto no tocan datos; un id ilegible va a la DLT")
    void unknownOrBrokenMessagesAreDiscarded() {
        assertFalse(handler.handle(envelope(UUID.randomUUID(), "CHALLENGE_CORRECTED", 1, attemptId.toString())));
        assertFalse(handler.handle(envelope(UUID.randomUUID(), "ATTEMPT_EXPIRED", 2, attemptId.toString())));
        assertFalse(handler.handle(envelope(UUID.randomUUID(), "ATTEMPT_EXPIRED", 1, UUID.randomUUID().toString())));
        final String unreadable = envelope(UUID.randomUUID(), "ATTEMPT_EXPIRED", 1, "no-es-un-uuid");
        assertThrows(InvalidEventException.class, () -> handler.handle(unreadable));
        assertFalse(handler.handle("esto no es json"));
        assertFalse(handler.handle("[]"));
        assertFalse(handler.handle(null));

        assertTrue(evaluationRepository.findByDeliveryId(attemptId).isEmpty());
        assertTrue(eventTypes().isEmpty());
    }

    @Test
    @DisplayName("CA1: el listener de Kafka no existe salvo que se encienda: sin broker no se intenta conectar")
    void theListenerIsOffByDefault() {
        assertTrue(context.getBeansOfType(PlatformEventListener.class).isEmpty());
    }

    private List<String> eventTypes() {
        return outbox.findAll().stream().filter(event -> attemptId.toString().equals(event.getKafkaKey()))
                .sorted(Comparator.comparing(OutboxEventEntity::getCreatedAt))
                .map(OutboxEventEntity::getEventType).toList();
    }

    private String envelopeWithContentType(final UUID eventId, final String contentType) {
        return """
                {"event_id": "%s", "event_type": "ATTEMPT_EXPIRED", "event_version": 1, "timestamp": "2026-09-26T15:00:00Z",
                 "organization_id": "%s",
                 "producer": "tema-03-challenges-service", "payload": {"id_attempt": "%s", "content_type": "%s"}}
                """.formatted(eventId, TestOrganizations.PRIMARY_HEADER, attemptId, contentType);
    }

    private static String envelope(final UUID eventId, final String type, final int version, final String attempt) {
        return """
                {"event_id": "%s", "event_type": "%s", "event_version": %d, "timestamp": "2026-09-26T15:00:00Z",
                 "organization_id": "%s",
                 "producer": "tema-03-challenges-service", "payload": {"id_attempt": "%s"}}
                """.formatted(eventId, type, version, TestOrganizations.PRIMARY_HEADER, attempt);
    }
}
