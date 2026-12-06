package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.support.KafkaUtils;

import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionFailureRecovererTest {

    private static final String GROUP = "tema-12-backoffice-group";
    private static final String TOPIC = "challenges.events";
    private static final String ENVELOPE = "{\"event_id\":\"7f1c0d2e-1111-4222-8333-944455556666\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"producer\":\"tema-03-desafios\",\"payload\":{}}";

    @Mock
    private IngestionSourceCatalog catalog;

    @Mock
    private IngestionRecorder recorder;

    @Mock
    private KafkaOrganizationResolver organizationResolver;

    private IngestionFailureRecoverer recoverer;

    @BeforeEach
    void setUp() {
        recoverer = new IngestionFailureRecoverer(catalog, recorder,
                new ObjectMapper().registerModule(new JavaTimeModule()), organizationResolver, GROUP);
        KafkaUtils.setConsumerGroupId(GROUP);
    }

    @AfterEach
    void clearGroup() {
        KafkaUtils.clearConsumerGroupId();
    }

    private static ListenerExecutionFailedException wrapped(Exception cause) {
        return new ListenerExecutionFailedException("Listener failed", cause);
    }

    @Test
    @DisplayName("A record whose retries ran out is recorded as PROCESSING_ERROR with its deliveries and root cause")
    void accept_reportingRecord_recordsProcessingError() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 1, 42L, "user-9", ENVELOPE);
        when(catalog.sourceOf(TOPIC, "tema-03-desafios")).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        Exception failure = wrapped(new DataAccessResourceFailureException("connection refused"));
        recoverer.failedDelivery(record, failure, 9);
        recoverer.failedDelivery(record, failure, 10);

        // WHEN
        recoverer.accept(record, failure);

        // THEN
        ArgumentCaptor<IngestionFailureReport> report = ArgumentCaptor.forClass(IngestionFailureReport.class);
        verify(recorder).recordFailure(report.capture());
        assertEquals("T03", report.getValue().sourceTeam());
        assertEquals("challenges-results-consumer", report.getValue().consumer());
        assertEquals(1, report.getValue().partition());
        assertEquals(42L, report.getValue().offset());
        assertEquals("user-9", report.getValue().recordKey());
        assertEquals("7f1c0d2e-1111-4222-8333-944455556666", report.getValue().eventId());
        assertEquals("CHALLENGE_COMPLETED", report.getValue().eventType());
        assertEquals(IngestionFailureReason.PROCESSING_ERROR, report.getValue().reason());
        assertEquals("DataAccessResourceFailureException", report.getValue().detail());
        assertFalse(report.getValue().deadLettered());
        assertEquals(10, report.getValue().attempts());
    }

    @Test
    @DisplayName("A record given up on its first delivery counts one attempt and keeps no envelope fields it lacks")
    void accept_unreadableValueWithoutRetries_recordsOneAttempt() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>("courses.events", 0, 3L, null, "not json");
        when(catalog.sourceOf("courses.events", null)).thenReturn(Optional.of(
                new IngestionSource("T02", "courses.events", "courses-lifecycle-consumer", null)));

        // WHEN
        recoverer.accept(record, new IllegalStateException());

        // THEN
        ArgumentCaptor<IngestionFailureReport> report = ArgumentCaptor.forClass(IngestionFailureReport.class);
        verify(recorder).recordFailure(report.capture());
        assertEquals(1, report.getValue().attempts());
        assertNull(report.getValue().eventId());
        assertNull(report.getValue().recordKey());
        assertEquals("IllegalStateException", report.getValue().detail());
    }

    @Test
    @DisplayName("A record of another consumer group is only logged")
    void accept_otherGroup_isNotRecorded() {
        // GIVEN
        KafkaUtils.setConsumerGroupId("tema-12-backoffice-catalog-group");
        ConsumerRecord<String, String> record = new ConsumerRecord<>("courses.events", 0, 1L, "T02", ENVELOPE);

        // WHEN
        recoverer.accept(record, new IllegalStateException("boom"));

        // THEN
        verifyNoInteractions(catalog, recorder);
    }

    @Test
    @DisplayName("A record of a topic no reporting consumer reads is only logged")
    void accept_unknownTopic_isNotRecorded() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>("administration.events", 0, 1L, "PAR-01", "{}");
        when(catalog.sourceOf("administration.events", null)).thenReturn(Optional.empty());

        // WHEN
        recoverer.accept(record, new IllegalStateException("boom"));

        // THEN
        verifyNoInteractions(recorder);
    }

    @Test
    @DisplayName("If the failure cannot be recorded the record is still skipped: nothing is thrown")
    void accept_recorderFails_doesNotThrow() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, null, ENVELOPE);
        when(catalog.sourceOf(any(), any())).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        doThrow(new DataAccessResourceFailureException("down")).when(recorder).recordFailure(any());

        // WHEN / THEN
        assertDoesNotThrow(() -> recoverer.accept(record, new IllegalStateException("boom")));
    }

    @Test
    @DisplayName("The failure keeps the organization its consumer would resolve for the record")
    void accept_recordOfAnOrganization_keepsItsOrganization() {
        // GIVEN
        UUID organizationId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, null, ENVELOPE);
        when(catalog.sourceOf(any(), any())).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        when(organizationResolver.resolve(any(), any())).thenReturn(organizationId);

        // WHEN
        recoverer.accept(record, new IllegalStateException("boom"));

        // THEN
        ArgumentCaptor<IngestionFailureReport> report = ArgumentCaptor.forClass(IngestionFailureReport.class);
        verify(recorder).recordFailure(report.capture());
        assertEquals(organizationId, report.getValue().organizationId());
    }

    @Test
    @DisplayName("A record whose organization cannot be trusted is kept without organization")
    void accept_untrustedOrganization_keepsNoOrganization() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, null, ENVELOPE);
        when(catalog.sourceOf(any(), any())).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        when(organizationResolver.resolve(any(), any())).thenThrow(new IllegalArgumentException("Event has no organization"));

        // WHEN
        recoverer.accept(record, new IllegalStateException("boom"));

        // THEN
        ArgumentCaptor<IngestionFailureReport> report = ArgumentCaptor.forClass(IngestionFailureReport.class);
        verify(recorder).recordFailure(report.capture());
        assertNull(report.getValue().organizationId());
    }

    @Test
    @DisplayName("A SQL failure keeps its SQLState, never the values the driver quotes in its message")
    void accept_sqlFailure_keepsOnlyClassAndSqlState() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 1L, null, ENVELOPE);
        when(catalog.sourceOf(any(), any())).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        SQLException sql = new SQLException("Key (student_id)=(alumno@example.com) already exists", "23505");

        // WHEN
        recoverer.accept(record, wrapped(new IllegalStateException("could not insert", sql)));

        // THEN
        ArgumentCaptor<IngestionFailureReport> report = ArgumentCaptor.forClass(IngestionFailureReport.class);
        verify(recorder).recordFailure(report.capture());
        assertEquals("SQLException (SQLState 23505)", report.getValue().detail());
        assertTrue(report.getValue().detail().indexOf("alumno@example.com") < 0);
    }

    @Test
    @DisplayName("A record of a source filtered by type (T07, T05) is flagged so it is not copied to the shared DLT")
    void isTypeFiltered_llmAndPracticeRecords_isTrue() {
        // GIVEN
        ConsumerRecord<String, String> llm = new ConsumerRecord<>("llm.events", 0, 1L, "k", "{}");
        ConsumerRecord<String, String> practice = new ConsumerRecord<>(TOPIC, 0, 2L, "k", ENVELOPE);
        when(catalog.sourceOf("llm.events", null)).thenReturn(Optional.of(
                new IngestionSource("T07", "llm.events", "llm-score-consumer", null)));
        when(catalog.sourceOf(TOPIC, "tema-03-desafios")).thenReturn(Optional.of(
                new IngestionSource("T05", TOPIC, "practice-consumer", null)));

        // WHEN / THEN
        assertTrue(recoverer.isTypeFiltered(llm));
        assertTrue(recoverer.isTypeFiltered(practice));
    }

    @Test
    @DisplayName("A record of a source that keeps every type, or of an unknown topic, is not flagged")
    void isTypeFiltered_unfilteredSourceOrUnknownTopic_isFalse() {
        // GIVEN
        ConsumerRecord<String, String> challenges = new ConsumerRecord<>(TOPIC, 0, 3L, "k", ENVELOPE);
        ConsumerRecord<String, String> other = new ConsumerRecord<>("parameters.events", 0, 4L, "k", "not json");
        when(catalog.sourceOf(TOPIC, "tema-03-desafios")).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        when(catalog.sourceOf("parameters.events", null)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertFalse(recoverer.isTypeFiltered(challenges));
        assertFalse(recoverer.isTypeFiltered(other));
    }

    @Test
    @DisplayName("A record the error handler already sent to the DLT is recorded as dead-lettered")
    void recordDeadLettered_reportingRecord_marksTheRowAsDeadLettered() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 5L, "user-9", ENVELOPE);
        when(catalog.sourceOf(TOPIC, "tema-03-desafios")).thenReturn(Optional.of(
                new IngestionSource("T03", TOPIC, "challenges-results-consumer", null)));
        Exception failure = wrapped(new DataAccessResourceFailureException("connection refused"));
        recoverer.failedDelivery(record, failure, 4);

        // WHEN
        recoverer.recordDeadLettered(record, failure);

        // THEN
        ArgumentCaptor<IngestionFailureReport> report = ArgumentCaptor.forClass(IngestionFailureReport.class);
        verify(recorder).recordFailure(report.capture());
        assertTrue(report.getValue().deadLettered());
        assertEquals(4, report.getValue().attempts());
        assertEquals(IngestionFailureReason.PROCESSING_ERROR, report.getValue().reason());
    }
}
