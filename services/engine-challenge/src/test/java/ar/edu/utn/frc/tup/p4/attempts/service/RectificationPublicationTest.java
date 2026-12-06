package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.util.List;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.attempts.model.AccountingAdjustmentAmounts;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Isolated unit test suite for {@link RectificationPublication}.
 * Covers correlated terminal adjustments, rejections and identity checks.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class RectificationPublicationTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-26T16:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private AttemptResultPropagationRepository propagations;

    private AttemptLiquidationConfirmationRepository confirmations;

    private OutboxEventRepository outboxEvents;

    private AttemptClosureOutbox outbox;

    private RectificationPublication publication;

    @BeforeEach
    void setUp() {
        propagations = mock(AttemptResultPropagationRepository.class);

        AttemptRepository attempts = mock(AttemptRepository.class);
        when(attempts.findById(any())).thenReturn(
                Optional.of(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).build()));

        confirmations = mock(AttemptLiquidationConfirmationRepository.class);
        outboxEvents = mock(OutboxEventRepository.class);
        outbox = mock(AttemptClosureOutbox.class);
        publication = new RectificationPublication(
                propagations, FIXED_CLOCK, attempts, confirmations, outboxEvents, outbox, new ObjectMapper());
    }

    @Test
    @DisplayName("recordAdjusted updates status to ADJUSTED on correlation match")
    void recordAdjustedUpdatesEntityOnMatch() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID outcomeEventId = UUID.randomUUID();

        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId)
                .attemptId(attemptId)
                .resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED)
                .build();

        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));

        publication.recordAdjusted(outcomeEventId, correlationId, attemptId, null, null, 2,
                new AccountingAdjustmentAmounts(new BigDecimal("5.00"), new BigDecimal("30.00"), 1));

        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.ADJUSTED);
        assertThat(row.getOutcomeEventId()).isEqualTo(outcomeEventId);
        assertThat(row.getCoinsDelta()).isEqualByComparingTo("5.00");
        assertThat(row.getCoinsTotal()).isEqualByComparingTo("30.00");
        assertThat(row.getLifeDelta()).isEqualTo(1);
        assertThat(row.getResolvedAt()).isEqualTo(FIXED_INSTANT);
        verify(propagations).save(row);
    }

    @Test
    @DisplayName("recordAdjusted throws IllegalArgumentException on missing correlation")
    void recordAdjustedThrowsOnMissingCorrelation() {
        UUID correlationId = UUID.randomUUID();
        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> publication.recordAdjusted(
                UUID.randomUUID(), correlationId, UUID.randomUUID(), null, null, 1,
                new AccountingAdjustmentAmounts(BigDecimal.ZERO, BigDecimal.ZERO, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown rectification publication");
    }

    @Test
    @DisplayName("recordAdjusted throws on attempt or revision mismatch")
    void recordAdjustedThrowsOnAttemptMismatch() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();

        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId)
                .attemptId(attemptId)
                .resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED)
                .build();

        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));

        assertThatThrownBy(() -> publication.recordAdjusted(
                UUID.randomUUID(), correlationId, UUID.randomUUID(), null, null, 2,
                new AccountingAdjustmentAmounts(BigDecimal.ZERO, BigDecimal.ZERO, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("ATTEMPT_NOT_SETTLED without a closure reference cannot be verified and stays terminal")
    void notSettledWithoutClosureReferenceIsTerminal() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID outcomeEventId = UUID.randomUUID();

        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId)
                .attemptId(attemptId)
                .resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED)
                .build();

        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));

        publication.recordRejected(outcomeEventId, correlationId, attemptId, null, null, 2,
                RectificationPublication.ATTEMPT_NOT_SETTLED);

        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.REJECTED);
        assertThat(row.getOutcomeEventId()).isEqualTo(outcomeEventId);
        assertThat(row.getOutcomeReason()).isEqualTo(RectificationPublication.ATTEMPT_NOT_SETTLED);
        verify(propagations).save(row);
    }

    @Test
    @DisplayName("ATTEMPT_NOT_SETTLED keeps the adjustment pending until its closure is confirmed")
    void notSettledWaitsForTheClosureConfirmation() {
        UUID correlationId = UUID.randomUUID();
        UUID closureEventId = UUID.randomUUID();
        AttemptResultPropagationEntity row = releasedRow(correlationId, closureEventId);
        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));

        publication.recordRejected(UUID.randomUUID(), correlationId, row.getAttemptId(), null, null, 2,
                RectificationPublication.ATTEMPT_NOT_SETTLED);

        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.AWAITING_SETTLEMENT);
        assertThat(row.getEventId()).isEqualTo(correlationId);
        verify(outboxEvents).findByIdForUpdate(closureEventId);
        verify(outbox, never()).saveRectifiedResult(any(), any(), any(), any());
    }

    @Test
    @DisplayName("ATTEMPT_NOT_SETTLED overtaken by the confirmation is published again under a new event_id")
    void notSettledAfterTheConfirmationIsRepublishedRightAway() {
        UUID correlationId = UUID.randomUUID();
        UUID closureEventId = UUID.randomUUID();
        AttemptResultPropagationEntity row = releasedRow(correlationId, closureEventId);
        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));
        when(confirmations.existsByClosureEventIdAndReceivedAtAfter(closureEventId, row.getReleasedAt()))
                .thenReturn(true);

        publication.recordRejected(UUID.randomUUID(), correlationId, row.getAttemptId(), null, null, 2,
                RectificationPublication.ATTEMPT_NOT_SETTLED);

        ArgumentCaptor<Event<?>> event = ArgumentCaptor.forClass(Event.class);
        verify(outbox).saveRectifiedResult(any(), any(), event.capture(), isNull());
        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(row.getEventId()).isEqualTo(event.getValue().eventId()).isNotEqualTo(correlationId);
        assertThat(row.getReleasedAt()).isEqualTo(FIXED_INSTANT);
    }

    @Test
    @DisplayName("A closure confirmation publishes every adjustment waiting for it")
    void confirmationPublishesTheAwaitingAdjustments() {
        UUID closureEventId = UUID.randomUUID();
        UUID oldEventId = UUID.randomUUID();
        AttemptResultPropagationEntity row = releasedRow(oldEventId, closureEventId);
        row.setStatus(AttemptResultPropagationEntity.AWAITING_SETTLEMENT);
        when(propagations.findByClosureEventIdAndStatusOrderByResultRevisionAsc(
                closureEventId, AttemptResultPropagationEntity.AWAITING_SETTLEMENT)).thenReturn(List.of(row));

        assertThat(publication.publishAwaitingSettlement(closureEventId)).isEqualTo(1);

        verify(outbox).saveRectifiedResult(any(), any(), any(), isNull());
        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(row.getEventId()).isNotEqualTo(oldEventId);
    }

    @Test
    @DisplayName("A redelivered ATTEMPT_NOT_SETTLED is ignored once its answer was recorded")
    void redeliveredNotSettledIsIgnored() {
        UUID outcomeEventId = UUID.randomUUID();
        when(propagations.existsByOutcomeEventId(outcomeEventId)).thenReturn(true);

        publication.recordRejected(outcomeEventId, UUID.randomUUID(), UUID.randomUUID(), null, null, 2,
                RectificationPublication.ATTEMPT_NOT_SETTLED);

        verify(propagations, never()).findByEventIdForUpdate(any());
        verify(outbox, never()).saveRectifiedResult(any(), any(), any(), any());
    }

    private static AttemptResultPropagationEntity releasedRow(UUID eventId, UUID closureEventId) {
        return AttemptResultPropagationEntity.builder()
                .eventId(eventId)
                .attemptId(UUID.randomUUID())
                .closureEventId(closureEventId)
                .resultRevision(2)
                .eventType("CHALLENGE_RESULT_RECTIFIED")
                .payload("{\"id_user\":\"" + UUID.randomUUID() + "\"}")
                .releasedAt(FIXED_INSTANT.minusSeconds(60))
                .status(AttemptResultPropagationEntity.RELEASED)
                .build();
    }

    @Test
    @DisplayName("recordRejected marks REJECTED on other terminal reasons")
    void recordRejectedMarksRejectedOnOtherReasons() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID outcomeEventId = UUID.randomUUID();

        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId)
                .attemptId(attemptId)
                .resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED)
                .build();

        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));

        publication.recordRejected(outcomeEventId, correlationId, attemptId, null, null, 2, "ACCOUNT_CLOSED");

        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.REJECTED);
        assertThat(row.getOutcomeReason()).isEqualTo("ACCOUNT_CLOSED");
        verify(propagations).save(row);
    }
    @Test
    void lateRejectionCannotOverwriteAnAppliedAdjustment() {
        UUID attemptId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID accepted = UUID.randomUUID();
        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId).attemptId(attemptId).resultRevision(2)
                .status(AttemptResultPropagationEntity.ADJUSTED).outcomeEventId(accepted).build();
        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));
        assertThatThrownBy(() -> publication.recordRejected(UUID.randomUUID(), correlationId, attemptId,
                null, null, 2, "ATTEMPT_NOT_SETTLED")).isInstanceOf(IllegalArgumentException.class);
        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.ADJUSTED);
        assertThat(row.getOutcomeEventId()).isEqualTo(accepted);
        assertThatThrownBy(() -> publication.recordRejected(accepted, correlationId, attemptId,
                null, null, 2, "ATTEMPT_NOT_SETTLED")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publication.recordAdjusted(accepted, correlationId, attemptId,
                null, null, 2,
                new AccountingAdjustmentAmounts(BigDecimal.ONE, BigDecimal.ONE, null))).isInstanceOf(IllegalArgumentException.class);
        verify(propagations, never()).save(any());
    }

    @Test
    void adjustmentChecksStudentAndCourseAgainstTheAttempt() {
        UUID attemptId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId).attemptId(attemptId).resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED).build();
        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));
        assertThatThrownBy(() -> publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId,
                UUID.randomUUID(), null, 2,
                new AccountingAdjustmentAmounts(BigDecimal.ZERO, BigDecimal.ZERO, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("student or course");
        assertThatThrownBy(() -> publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId,
                null, UUID.randomUUID(), 2,
                new AccountingAdjustmentAmounts(BigDecimal.ZERO, BigDecimal.ZERO, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("student or course");
        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        verify(propagations, never()).save(any());
    }


    @Test
    @DisplayName("recordAdjusted persists net_life_delta and life_reason and rejects contradictory net_life_delta")
    void recordAdjustedPersistsNetLifeDeltaAndRejectsContradiction() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID outcomeEventId = UUID.randomUUID();

        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId)
                .attemptId(attemptId)
                .resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED)
                .build();

        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));

        publication.recordAdjusted(outcomeEventId, correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.00"), new BigDecimal("30.00"), 1, 0, "RECTIFIED_NO_LOSS"));

        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.ADJUSTED);
        assertThat(row.getLifeDelta()).isEqualTo(1);
        assertThat(row.getNetLifeDelta()).isZero();
        assertThat(row.getLifeReason()).isEqualTo("RECTIFIED_NO_LOSS");

        publication.recordAdjusted(outcomeEventId, correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.0"), new BigDecimal("30.0"), 1, 0, "RECTIFIED_NO_LOSS"));
        assertThatThrownBy(() -> publication.recordAdjusted(
                outcomeEventId, correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.00"), new BigDecimal("30.00"), 1, -1, "RECTIFIED_NO_LOSS")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("identity reused");

        assertThatThrownBy(() -> publication.recordAdjusted(
                UUID.randomUUID(), correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.00"), new BigDecimal("30.00"), 0, -1, "CONTRADICTORY")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Contradictory net_life_delta");
    }

    @Test
    @DisplayName("a later coherent LIQUIDATION_ADJUSTED keeps the original outcome; a stale version fails")
    void laterCoherentAdjustmentIsToleratedAndAStaleOneFails() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID originalOutcome = UUID.randomUUID();
        AttemptResultPropagationEntity row = AttemptResultPropagationEntity.builder()
                .eventId(correlationId).attemptId(attemptId).resultRevision(2)
                .status(AttemptResultPropagationEntity.RELEASED).build();
        when(propagations.findByEventIdForUpdate(correlationId)).thenReturn(Optional.of(row));
        publication.recordAdjusted(originalOutcome, correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.00"), new BigDecimal("30.00"), 1, 0, "RECTIFIED_NO_LOSS", 2));

        publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.00"), new BigDecimal("30.00"), 1, 0, "RECTIFIED_NO_LOSS", 3));

        assertThat(row.getOutcomeEventId()).isEqualTo(originalOutcome);
        assertThat(row.getOutcomeVersion()).isEqualTo(2);
        assertThatThrownBy(() -> publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        new BigDecimal("5.00"), new BigDecimal("30.00"), 1, 0, "RECTIFIED_NO_LOSS", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Stale outcome_version");
    }

    @Test
    @DisplayName("recordAdjusted rejects a non-positive outcome_version and a blank or oversized life_reason")
    void recordAdjustedRejectsInvalidOutcomeBounds() {
        UUID correlationId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();

        assertThatThrownBy(() -> publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(BigDecimal.ONE, BigDecimal.TEN, 0, 0, "OK", 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Adjustment outcome_version must be positive");
        assertThatThrownBy(() -> publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(BigDecimal.ONE, BigDecimal.TEN, 0, 0, "  ", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Adjustment life_reason cannot be blank");
        assertThatThrownBy(() -> publication.recordAdjusted(UUID.randomUUID(), correlationId, attemptId, null, null, 2,
                new RectificationPublication.AdjustedOutcome(
                        BigDecimal.ONE, BigDecimal.TEN, 0, 0, "x".repeat(65), 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Adjustment life_reason exceeds 64 characters");
        verify(propagations, never()).save(any());
    }
}
