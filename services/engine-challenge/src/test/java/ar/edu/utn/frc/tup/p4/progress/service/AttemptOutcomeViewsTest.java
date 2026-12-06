package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests for {@link AttemptOutcomeViews} verifying Accounting outcome aggregation,
 * newest-event resolution, null date handling, JSON parsing for invalid fields, and edge cases.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AttemptOutcomeViews Unit Tests")
class AttemptOutcomeViewsTest {

    @Mock
    private AttemptLiquidationRejectionRepository rejectionRepository;

    @Mock
    private AttemptLiquidationConfirmationRepository confirmationRepository;

    @Mock
    private AttemptReversalRepository reversalRepository;

    @Mock
    private AttemptGradeRevisionRepository revisionRepository;

    private ObjectMapper objectMapper;
    private AttemptOutcomeViews views;

    private UUID attemptId1;
    private UUID attemptId2;
    private UUID eventId;
    private UUID closureEventId;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        views = new AttemptOutcomeViews(
                rejectionRepository, confirmationRepository, reversalRepository, revisionRepository, objectMapper);
        attemptId1 = UUID.randomUUID();
        attemptId2 = UUID.randomUUID();
        eventId = UUID.randomUUID();
        closureEventId = UUID.randomUUID();
    }

    @Test
    @DisplayName("rejectionViews: returns empty map when attemptIds is empty")
    void rejectionViewsReturnsEmptyMapWhenListIsEmpty() {
        Map<UUID, AttemptLiquidationRejectionResponse> result = views.rejectionViews(List.of());

        assertThat(result).isEmpty();
        verifyNoInteractions(rejectionRepository);
    }

    @Test
    @DisplayName("rejectionViews: maps valid rejection with parsed array invalidFields")
    void rejectionViewsMapsValidRejectionWithArrayFields() {
        Instant receivedAt = Instant.now();
        AttemptLiquidationRejectionEntity entity = new AttemptLiquidationRejectionEntity(
                eventId, closureEventId, attemptId1, "INVALID_PAYLOAD", "[\"fieldA\", \"fieldB\"]", receivedAt);

        when(rejectionRepository.findByAttemptIdIn(List.of(attemptId1))).thenReturn(List.of(entity));

        Map<UUID, AttemptLiquidationRejectionResponse> result = views.rejectionViews(List.of(attemptId1));

        assertThat(result).hasSize(1);
        AttemptLiquidationRejectionResponse response = result.get(attemptId1);
        assertThat(response).isNotNull();
        assertThat(response.eventId()).isEqualTo(eventId);
        assertThat(response.closureEventId()).isEqualTo(closureEventId);
        assertThat(response.reason()).isEqualTo("INVALID_PAYLOAD");
        assertThat(response.invalidFields()).containsExactly("fieldA", "fieldB");
        assertThat(response.receivedAt()).isEqualTo(receivedAt);
    }

    @Test
    @DisplayName("rejectionViews: resolves newest rejection when multiple exist for the same attempt")
    void rejectionViewsResolvesNewestRejection() {
        Instant older = Instant.now().minusSeconds(60);
        Instant newer = Instant.now();
        AttemptLiquidationRejectionEntity oldEntity = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "OLD_REASON", null, older);
        AttemptLiquidationRejectionEntity newEntity = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "NEW_REASON", null, newer);

        when(rejectionRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(oldEntity, newEntity));

        Map<UUID, AttemptLiquidationRejectionResponse> result = views.rejectionViews(List.of(attemptId1));

        assertThat(result).hasSize(1);
        assertThat(result.get(attemptId1).reason()).isEqualTo("NEW_REASON");
    }

    @Test
    @DisplayName("rejectionViews: newest handles null timestamps gracefully")
    void rejectionViewsNewestHandlesNullTimestamps() {
        AttemptLiquidationRejectionEntity nullCurrent = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "CURRENT_NULL", null, null);
        AttemptLiquidationRejectionEntity withDate = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "CANDIDATE_DATE", null, Instant.now());

        when(rejectionRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(nullCurrent, withDate));

        Map<UUID, AttemptLiquidationRejectionResponse> result1 = views.rejectionViews(List.of(attemptId1));
        assertThat(result1.get(attemptId1).reason()).isEqualTo("CANDIDATE_DATE");

        // Opposite order: candidate has null timestamp
        when(rejectionRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(withDate, nullCurrent));

        Map<UUID, AttemptLiquidationRejectionResponse> result2 = views.rejectionViews(List.of(attemptId1));
        assertThat(result2.get(attemptId1).reason()).isEqualTo("CANDIDATE_DATE");
    }

    @Test
    @DisplayName("rejectionViews: handles invalidFields with null, blank, non-array and corrupt JSON")
    void rejectionViewsHandlesMalformedInvalidFields() {
        Instant now = Instant.now();
        AttemptLiquidationRejectionEntity blankEntity = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "REASON_BLANK", "   ", now);
        AttemptLiquidationRejectionEntity nonArrayEntity = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId2, "REASON_OBJECT", "{\"key\":\"val\"}", now);
        UUID attemptId3 = UUID.randomUUID();
        AttemptLiquidationRejectionEntity corruptEntity = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), closureEventId, attemptId3, "REASON_CORRUPT", "{malformed-json[", now);

        when(rejectionRepository.findByAttemptIdIn(List.of(attemptId1, attemptId2, attemptId3)))
                .thenReturn(List.of(blankEntity, nonArrayEntity, corruptEntity));

        Map<UUID, AttemptLiquidationRejectionResponse> result = views.rejectionViews(
                List.of(attemptId1, attemptId2, attemptId3));

        assertThat(result.get(attemptId1).invalidFields()).isNull();
        assertThat(result.get(attemptId2).invalidFields()).isNull();
        assertThat(result.get(attemptId3).invalidFields()).isNull();
    }

    @Test
    @DisplayName("confirmationViews: returns empty map when attemptIds is empty")
    void confirmationViewsReturnsEmptyMapWhenListIsEmpty() {
        Map<UUID, AttemptLiquidationConfirmationResponse> result = views.confirmationViews(List.of());

        assertThat(result).isEmpty();
        verifyNoInteractions(confirmationRepository);
    }

    @Test
    @DisplayName("confirmationViews: maps confirmation correctly and picks newest")
    void confirmationViewsResolvesNewestConfirmation() {
        Instant older = Instant.now().minusSeconds(100);
        Instant newer = Instant.now();
        UUID olderEvent = UUID.randomUUID();
        UUID newerEvent = UUID.randomUUID();

        AttemptLiquidationConfirmationEntity oldEntity = new AttemptLiquidationConfirmationEntity(
                olderEvent, closureEventId, attemptId1, older);
        AttemptLiquidationConfirmationEntity newEntity = new AttemptLiquidationConfirmationEntity(
                newerEvent, closureEventId, attemptId1, newer);

        when(confirmationRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(oldEntity, newEntity));

        Map<UUID, AttemptLiquidationConfirmationResponse> result = views.confirmationViews(List.of(attemptId1));

        assertThat(result).hasSize(1);
        assertThat(result.get(attemptId1).eventId()).isEqualTo(newerEvent);
        assertThat(result.get(attemptId1).receivedAt()).isEqualTo(newer);
    }

    @Test
    @DisplayName("confirmationViews: handles null timestamps in newestConfirmation")
    void confirmationViewsHandlesNullTimestamps() {
        AttemptLiquidationConfirmationEntity nullCurrent = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), closureEventId, attemptId1, null);
        AttemptLiquidationConfirmationEntity withDate = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), closureEventId, attemptId1, Instant.now());

        when(confirmationRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(nullCurrent, withDate));

        Map<UUID, AttemptLiquidationConfirmationResponse> result = views.confirmationViews(List.of(attemptId1));
        assertThat(result.get(attemptId1).eventId()).isEqualTo(withDate.getEventId());

        when(confirmationRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(withDate, nullCurrent));

        Map<UUID, AttemptLiquidationConfirmationResponse> result2 = views.confirmationViews(List.of(attemptId1));
        assertThat(result2.get(attemptId1).eventId()).isEqualTo(withDate.getEventId());
    }

    @Test
    @DisplayName("reversalViews: returns empty map when attemptIds is empty")
    void reversalViewsReturnsEmptyMapWhenListIsEmpty() {
        Map<UUID, AttemptReversalDetailResponse> result = views.reversalViews(List.of());

        assertThat(result).isEmpty();
        verifyNoInteractions(reversalRepository);
    }

    @Test
    @DisplayName("reversalViews: maps reversal correctly and picks newest by requestedAt")
    void reversalViewsResolvesNewestReversal() {
        Instant older = Instant.now().minusSeconds(200);
        Instant newer = Instant.now();
        UUID profId = UUID.randomUUID();

        AttemptReversalEntity oldEntity = new AttemptReversalEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "Old correction", profId, "PROFESSOR",
                older, AttemptReversalStatus.REJECTED, "NOT_ALLOWED", UUID.randomUUID(), older.plusSeconds(5),
                null, null, null, null, null);
        AttemptReversalEntity newEntity = new AttemptReversalEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "New correction", profId, "PROFESSOR",
                newer, AttemptReversalStatus.APPLIED, null, UUID.randomUUID(), newer.plusSeconds(5),
                null, null, null, null, null);

        when(reversalRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(oldEntity, newEntity));

        Map<UUID, AttemptReversalDetailResponse> result = views.reversalViews(List.of(attemptId1));

        assertThat(result).hasSize(1);
        AttemptReversalDetailResponse response = result.get(attemptId1);
        assertThat(response.reason()).isEqualTo("New correction");
        assertThat(response.status()).isEqualTo(AttemptReversalStatus.APPLIED);
        assertThat(response.requestedBy()).isEqualTo(profId);
    }

    @Test
    @DisplayName("reversalViews: handles null requestedAt falling back to Instant.EPOCH")
    void reversalViewsHandlesNullRequestedAt() {
        UUID profId = UUID.randomUUID();
        AttemptReversalEntity nullRequested = new AttemptReversalEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "Null date reason", profId, "PROFESSOR",
                null, AttemptReversalStatus.PENDING, null, null, null, null, null, null, null, null);
        AttemptReversalEntity withDate = new AttemptReversalEntity(
                UUID.randomUUID(), closureEventId, attemptId1, "With date reason", profId, "PROFESSOR",
                Instant.now(), AttemptReversalStatus.APPLIED, null, null, null, null, null, null, null, null);

        when(reversalRepository.findByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(nullRequested, withDate));

        Map<UUID, AttemptReversalDetailResponse> result = views.reversalViews(List.of(attemptId1));
        assertThat(result.get(attemptId1).reason()).isEqualTo("With date reason");
    }

    @Test
    @DisplayName("rectificationViews: summarizes the last applied revision and counts the first grade")
    void rectificationViewsSummarizeTheAppliedTail() {
        Instant rectifiedAt = Instant.parse("2026-10-20T10:00:00Z");
        when(revisionRepository.findWithCriteriaByAttemptIdIn(List.of(attemptId1, attemptId2))).thenReturn(List.of(
                revision(attemptId1, 2, "70.00", rectifiedAt.minusSeconds(60), "APPLIED", List.of()),
                revision(attemptId1, 3, "85.50", rectifiedAt, "APPLIED", List.of())));

        Map<UUID, AttemptRectificationSummaryResponse> result =
                views.rectificationViews(List.of(attemptId1, attemptId2));

        assertThat(result).containsOnlyKeys(attemptId1);
        assertThat(result.get(attemptId1)).isEqualTo(new AttemptRectificationSummaryResponse(
                3, "THEORETICAL", 3, new BigDecimal("85.50"), rectifiedAt));
        assertThat(views.rectificationViews(List.of())).isEmpty();
    }

    @Test
    @DisplayName("rectificationViews: handles unapplied pending/conflict and applied criteria in batch")
    void rectificationViewsHandleUnappliedAndCriteriaInBatch() {
        Instant rectifiedAt = Instant.parse("2026-10-20T10:00:00Z");
        UUID attemptId3 = UUID.randomUUID();
        AttemptGradeRevisionCriterionEntity criterionRow = AttemptGradeRevisionCriterionEntity.builder()
                .criterionId("c1")
                .kind("CRITERION")
                .label("Tests")
                .weight(new BigDecimal("100"))
                .effectiveWeight(new BigDecimal("100"))
                .score(new BigDecimal("85.50"))
                .contribution(new BigDecimal("85.50"))
                .notApplicable(false)
                .build();
        when(revisionRepository.findWithCriteriaByAttemptIdIn(List.of(attemptId1, attemptId2, attemptId3)))
                .thenReturn(List.of(
                        revision(attemptId1, 2, "85.50", rectifiedAt, "APPLIED", List.of(criterionRow)),
                        revision(attemptId1, 3, "90.00", rectifiedAt.plusSeconds(30), "PENDING", List.of()),
                        revision(attemptId2, 2, "60.00", rectifiedAt, "CONFLICT", List.of())));

        Map<UUID, AttemptRectificationSummaryResponse> result =
                views.rectificationViews(List.of(attemptId1, attemptId2, attemptId3));

        assertThat(result).containsOnlyKeys(attemptId1, attemptId2);
        AttemptRectificationSummaryResponse summary1 = result.get(attemptId1);
        assertThat(summary1.resultRevision()).isEqualTo(2);
        assertThat(summary1.sourceRevision()).isEqualTo(2);
        assertThat(summary1.status()).isEqualTo("PENDING");
        assertThat(summary1.criteria()).hasSize(1);
        assertThat(summary1.criteria().getFirst().criterionId()).isEqualTo("c1");

        AttemptRectificationSummaryResponse summary2 = result.get(attemptId2);
        assertThat(summary2.resultRevision()).isEqualTo(1);
        assertThat(summary2.sourceRevision()).isEqualTo(1);
        assertThat(summary2.sourceQuality()).isNull();
        assertThat(summary2.rectifiedAt()).isNull();
        assertThat(summary2.status()).isEqualTo("CONFLICT");
        assertThat(summary2.criteria()).isEmpty();
        assertThat(summary2.requiredMinimumsMet()).isNull();
    }

    @Test
    @DisplayName("rectificationViews: folds effective requiredMinimumsMet across applied revisions in batch")
    void rectificationViewsFoldRequiredMinimumsMetAcrossAppliedRevisions() {
        Instant rectifiedAt = Instant.parse("2026-10-20T10:00:00Z");
        AttemptGradeRevisionCriterionEntity metRow = AttemptGradeRevisionCriterionEntity.builder()
                .criterionId("c1")
                .kind("CRITERION")
                .label("Tests")
                .weight(new BigDecimal("100"))
                .effectiveWeight(new BigDecimal("100"))
                .score(new BigDecimal("85.00"))
                .contribution(new BigDecimal("85.00"))
                .minimum(new BigDecimal("70.00"))
                .notApplicable(false)
                .build();
        AttemptGradeRevisionCriterionEntity failedPendingRow = AttemptGradeRevisionCriterionEntity.builder()
                .criterionId("c1")
                .kind("CRITERION")
                .label("Tests")
                .weight(new BigDecimal("100"))
                .effectiveWeight(new BigDecimal("100"))
                .score(new BigDecimal("40.00"))
                .contribution(new BigDecimal("40.00"))
                .minimum(new BigDecimal("70.00"))
                .notApplicable(false)
                .build();
        when(revisionRepository.findWithCriteriaByAttemptIdIn(List.of(attemptId1)))
                .thenReturn(List.of(
                        revision(attemptId1, 2, "85.00", rectifiedAt, "APPLIED", List.of(metRow)),
                        revision(attemptId1, 3, "88.00", rectifiedAt.plusSeconds(30), "APPLIED", List.of()),
                        revision(attemptId1, 4, "40.00", rectifiedAt.plusSeconds(60), "PENDING",
                                List.of(failedPendingRow))));

        Map<UUID, AttemptRectificationSummaryResponse> result = views.rectificationViews(List.of(attemptId1));

        AttemptRectificationSummaryResponse summary = result.get(attemptId1);
        assertThat(summary.sourceRevision()).isEqualTo(3);
        assertThat(summary.criteria()).isEmpty();
        assertThat(summary.requiredMinimumsMet()).isTrue();
        assertThat(summary.status()).isEqualTo("PENDING");
    }

    private AttemptGradeRevisionEntity revision(UUID attemptId, int sourceRevision, String quality,
            Instant rectifiedAt, String status, List<AttemptGradeRevisionCriterionEntity> criteria) {
        return AttemptGradeRevisionEntity.builder().attemptId(attemptId).source("THEORETICAL")
                .sourceRevision(sourceRevision).quality(new BigDecimal(quality)).rectifiedAt(rectifiedAt)
                .applicationStatus(status).criteria(criteria).build();
    }
}
