package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomePendingReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeOutcomeReconciliationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeOutcomeReconciliationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves the authoritative life outcome of an attempt for its current result revision.
 *
 * <p>Never infers zero from local attempt flags ({@code life_at_stake}, {@code subtract_live},
 * {@code rewards_suppressed}) or from legacy Accounting events that omitted {@code life_delta}
 * or {@code net_life_delta}. Enforces the same ownership, course assignment and academic result
 * visibility rules as {@link AttemptQueryService} and {@link AttemptFeedbackQuery}.
 */
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptLifeOutcomeQuery {
    /** Exactly one row is required per closure or revision. */
    private static final int SINGLE_ROW = 1;

    /** Shared read authorization, version lookup, and visibility masking. */
    private final AttemptReadAccess readAccess;
    /** Active closure outbox lookup. */
    private final OutboxEventRepository outboxEvents;
    /** Accounting initial closure confirmations. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Applied and pending academic grade revisions. */
    private final AttemptGradeRevisionRepository revisions;
    /** Rectified result propagation snapshots and Accounting adjustment answers. */
    private final AttemptResultPropagationRepository propagations;
    /** Staff-requested reversals and their Accounting outcomes. */
    private final AttemptReversalRepository reversals;
    /** Accounting snapshots verified by reconciliation. */
    private final AttemptLifeOutcomeReconciliationRepository reconciliations;

    /**
     * Queries the authoritative life outcome of one attempt.
     *
     * @param attemptId attempt identifier
     * @param callerId authenticated user identifier
     * @param callerOrganization organization of the caller
     * @param isStudent true when the caller has the STUDENT role
     * @param requiresCourseAccess whether the caller requires a teaching assignment on the course
     * @return authoritative life outcome or PENDING
     */
    @Transactional(readOnly = true)
    public AttemptLifeOutcomeResponse query(
            UUID attemptId,
            UUID callerId,
            UUID callerOrganization,
            boolean isStudent,
            boolean requiresCourseAccess) {
        AttemptEntity attempt = readAccess.authorizedAttempt(
                attemptId, callerId, callerOrganization, isStudent, requiresCourseAccess);
        ChallengeVersionEntity version = readAccess.pinnedVersion(attempt);
        if (attempt.getStatus() == AttemptStatus.PENDING_MANUAL) {
            return AttemptLifeOutcomeResponse.pending(attemptId, null,
                    AttemptLifeOutcomePendingReason.AWAITING_MANUAL_CORRECTION);
        }
        if (isStudent && readAccess.shouldMaskResults(attempt, version)) {
            return AttemptLifeOutcomeResponse.pending(attemptId, null,
                    AttemptLifeOutcomePendingReason.RESULTS_HIDDEN);
        }
        if (attempt.getStatus() != AttemptStatus.COMPLETED && attempt.getStatus() != AttemptStatus.FAILED) {
            return AttemptLifeOutcomeResponse.pending(attemptId, null,
                    AttemptLifeOutcomePendingReason.NOT_SETTLED);
        }
        List<AttemptGradeRevisionEntity> revisionHistory =
                revisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId);
        int appliedRevisions = (int) revisionHistory.stream()
                .filter(row -> AttemptGradeRectification.APPLIED.equals(row.getApplicationStatus()))
                .count();
        int currentRevision = appliedRevisions + 1;
        boolean hasPendingGradeRevision = revisionHistory.stream()
                .anyMatch(row -> AttemptGradeRectification.PENDING.equals(row.getApplicationStatus()));
        if (hasPendingGradeRevision) {
            return AttemptLifeOutcomeResponse.pending(attemptId, currentRevision);
        }

        Optional<OutboxEventEntity> activeClosure = activeClosureEvent(attempt);
        if (activeClosure.isEmpty()) {
            return AttemptLifeOutcomeResponse.pending(attemptId, currentRevision);
        }
        UUID closureEventId = activeClosure.get().getId();
        AttemptLifeOutcomeResponse authoritative = resolveAuthoritative(attemptId, closureEventId, currentRevision);
        if (authoritative.status() != AttemptLifeOutcomeStatus.PENDING) {
            return authoritative;
        }
        Optional<AttemptLifeOutcomeResponse> reconciled =
                reconciledOutcome(attemptId, closureEventId, currentRevision);
        if (reconciled.isPresent()) {
            return reconciled.get();
        }
        if (isLegacyClosure(attemptId, closureEventId, currentRevision)) {
            return AttemptLifeOutcomeResponse.unverified(attemptId, currentRevision);
        }
        return authoritative;
    }

    /*
     * A closure is legacy when every stored confirmation predates V109 (no life_delta, no
     * outcome_version and not recorded by a release that understands life data) and nothing is
     * in flight: no pending reversal and, for a rectified result, every later revision already
     * answered by Accounting (adjusted or rejected). Those can never be
     * confirmed, so reporting them as PENDING would hide final academic results forever.
     */
    private boolean isLegacyClosure(UUID attemptId, UUID closureEventId, int currentRevision) {
        List<AttemptLiquidationConfirmationEntity> closureConfirmations =
                confirmations.findByClosureEventIdOrderByReceivedAtDesc(closureEventId);
        if (closureConfirmations.isEmpty()) {
            return false;
        }
        boolean allLegacy = closureConfirmations.stream()
                .allMatch(row -> row.getLifeDelta() == null && row.getOutcomeVersion() == null
                        && !row.isRecordedWithLifeContract());
        boolean pendingReversal = reversals.findByAttemptIdIn(List.of(attemptId)).stream()
                .anyMatch(row -> row.getStatus() == AttemptReversalStatus.PENDING);
        return allLegacy && !pendingReversal && rectificationsAnswered(attemptId, currentRevision);
    }

    private boolean rectificationsAnswered(UUID attemptId, int currentRevision) {
        if (currentRevision == AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION) {
            return true;
        }
        Map<Integer, String> statusByRevision = propagations.findByAttemptIdOrderByResultRevisionAsc(attemptId)
                .stream()
                .filter(row -> row.getResultRevision() != null)
                .collect(Collectors.toMap(
                        AttemptResultPropagationEntity::getResultRevision,
                        AttemptResultPropagationEntity::getStatus,
                        (first, second) -> second));
        for (int revision = AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION + 1;
                revision <= currentRevision; revision++) {
            String status = statusByRevision.get(revision);
            if (!AttemptResultPropagationEntity.ADJUSTED.equals(status)
                    && !AttemptResultPropagationEntity.REJECTED.equals(status)) {
                return false;
            }
        }
        return true;
    }

    private AttemptLifeOutcomeResponse resolveAuthoritative(UUID attemptId, UUID closureEventId, int currentRevision) {
        List<AttemptLiquidationConfirmationEntity> closureConfirmations =
                confirmations.findByClosureEventIdOrderByReceivedAtDesc(closureEventId);
        if (closureConfirmations.isEmpty()) {
            return AttemptLifeOutcomeResponse.pending(attemptId, currentRevision);
        }

        Integer latestVersion = latestRevisionVersion(attemptId, closureEventId, currentRevision,
                closureConfirmations);
        if (latestVersion == null) {
            return AttemptLifeOutcomeResponse.pending(attemptId, currentRevision);
        }

        Optional<AttemptLifeOutcomeResponse> reversalOutcome =
                resolveReversalOutcome(attemptId, closureEventId, currentRevision, latestVersion);
        if (reversalOutcome.isPresent()) {
            return reversalOutcome.get();
        }

        if (currentRevision == AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION) {
            return resolveInitialClosureOutcome(attemptId, closureConfirmations);
        }
        return resolveRectifiedOutcome(attemptId, closureEventId, currentRevision);
    }

    private Optional<OutboxEventEntity> activeClosureEvent(AttemptEntity attempt) {
        String expectedType = attempt.getStatus() == AttemptStatus.COMPLETED
                ? ChallengeEventTypes.CHALLENGE_COMPLETED
                : ChallengeEventTypes.CHALLENGE_ABORTED;
        return outboxEvents.findByAggregateId(attempt.getId()).stream()
                .filter(event -> event.getDeletedAt() == null)
                .filter(event -> expectedType.equals(event.getEventType()))
                .filter(event -> event.getAggregateType() == null
                        || AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(event.getAggregateType()))
                .findFirst();
    }

    private Optional<AttemptLifeOutcomeResponse> resolveReversalOutcome(
            UUID attemptId, UUID closureEventId, int currentRevision, int latestVersion) {
        List<AttemptReversalEntity> recordedReversals = reversals.findByAttemptIdIn(List.of(attemptId));
        if (recordedReversals.stream().anyMatch(row -> row.getStatus() == AttemptReversalStatus.PENDING)) {
            return Optional.of(AttemptLifeOutcomeResponse.pending(attemptId, currentRevision));
        }
        for (AttemptReversalEntity reversal : recordedReversals) {
            if (reversal.getStatus() == AttemptReversalStatus.APPLIED) {
                boolean matchesClosure = Objects.equals(reversal.getClosureEventId(), closureEventId);
                boolean matchesRevision = reversal.getResultRevision() != null
                        && reversal.getResultRevision() == currentRevision;
                if (!matchesClosure || !matchesRevision
                        || reversal.getNetLifeDelta() == null
                        || reversal.getOutcomeVersion() == null
                        || reversal.getOutcomeVersion() <= latestVersion
                        || reversal.getResolvedAt() == null) {
                    return Optional.of(AttemptLifeOutcomeResponse.pending(attemptId, currentRevision));
                }
                return Optional.of(AttemptLifeOutcomeResponse.confirmed(
                        attemptId,
                        reversal.getNetLifeDelta(),
                        reversal.getLifeReason(),
                        currentRevision,
                        reversal.getResolvedAt()));
            }
        }
        return Optional.empty();
    }

    private Integer latestRevisionVersion(UUID attemptId, UUID closureEventId, int currentRevision,
            List<AttemptLiquidationConfirmationEntity> closureConfirmations) {
        if (closureConfirmations.size() != SINGLE_ROW
                || !Integer.valueOf(1).equals(closureConfirmations.getFirst().getOutcomeVersion())
                || closureConfirmations.getFirst().getLifeDelta() == null) {
            return null;
        }
        int latest = AccountingRevisionCorrelation.MIN_OUTCOME_VERSION;
        List<AttemptResultPropagationEntity> rows = propagations.findByAttemptIdOrderByResultRevisionAsc(attemptId);
        for (int revision = AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION + 1;
                revision <= currentRevision; revision++) {
            final int expectedRevision = revision;
            List<AttemptResultPropagationEntity> matches = rows.stream()
                    .filter(row -> Objects.equals(row.getResultRevision(), expectedRevision)).toList();
            if (matches.size() != SINGLE_ROW) {
                return null;
            }
            AttemptResultPropagationEntity row = matches.getFirst();
            if (!AttemptResultPropagationEntity.ADJUSTED.equals(row.getStatus())
                    || !Objects.equals(row.getClosureEventId(), closureEventId)
                    || row.getNetLifeDelta() == null || row.getOutcomeVersion() == null
                    || row.getOutcomeVersion() <= latest) {
                return null;
            }
            latest = row.getOutcomeVersion();
        }
        return latest;
    }

    private static AttemptLifeOutcomeResponse resolveInitialClosureOutcome(
            UUID attemptId, List<AttemptLiquidationConfirmationEntity> closureConfirmations) {
        for (AttemptLiquidationConfirmationEntity confirmation : closureConfirmations) {
            if (Integer.valueOf(1).equals(confirmation.getOutcomeVersion())
                    && confirmation.getLifeDelta() != null && confirmation.getReceivedAt() != null) {
                return AttemptLifeOutcomeResponse.confirmed(
                        attemptId,
                        confirmation.getLifeDelta(),
                        confirmation.getLifeReason(),
                        1,
                        confirmation.getReceivedAt());
            }
        }
        return AttemptLifeOutcomeResponse.pending(attemptId, 1);
    }

    private AttemptLifeOutcomeResponse resolveRectifiedOutcome(
            UUID attemptId, UUID closureEventId, int currentRevision) {
        Map<Integer, AttemptResultPropagationEntity> byRevision =
                propagations.findByAttemptIdOrderByResultRevisionAsc(attemptId).stream()
                        .filter(row -> row.getResultRevision() != null)
                        .collect(Collectors.toMap(
                                AttemptResultPropagationEntity::getResultRevision,
                                Function.identity(),
                                (first, second) -> second));
        for (int revision = AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION + 1;
                revision <= currentRevision; revision++) {
            AttemptResultPropagationEntity row = byRevision.get(revision);
            if (row == null
                    || !AttemptResultPropagationEntity.ADJUSTED.equals(row.getStatus())
                    || !Objects.equals(row.getClosureEventId(), closureEventId)) {
                return AttemptLifeOutcomeResponse.pending(attemptId, currentRevision);
            }
        }
        AttemptResultPropagationEntity currentRow = byRevision.get(currentRevision);
        if (currentRow.getNetLifeDelta() == null || currentRow.getOutcomeVersion() == null
                || currentRow.getResolvedAt() == null) {
            return AttemptLifeOutcomeResponse.pending(attemptId, currentRevision);
        }
        return AttemptLifeOutcomeResponse.confirmed(
                attemptId,
                currentRow.getNetLifeDelta(),
                currentRow.getLifeReason(),
                currentRevision,
                currentRow.getResolvedAt());
    }

    /*
     * Uses a snapshot verified by reconciliation only when the closure's own rows give no outcome.
     * The newest stored version must belong to the current revision and to the active closure, its
     * reversal flag must agree with Motor's applied reversal, and no reversal may be pending.
     */
    private Optional<AttemptLifeOutcomeResponse> reconciledOutcome(
            UUID attemptId, UUID closureEventId, int currentRevision) {
        List<AttemptLifeOutcomeReconciliationEntity> stored =
                reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(attemptId);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        AttemptLifeOutcomeReconciliationEntity latest = stored.getFirst();
        List<AttemptReversalEntity> recorded = reversals.findByAttemptIdIn(List.of(attemptId));
        boolean pendingReversal = recorded.stream().anyMatch(row -> row.getStatus() == AttemptReversalStatus.PENDING);
        boolean appliedReversal = recorded.stream().anyMatch(row -> row.getStatus() == AttemptReversalStatus.APPLIED);
        if (pendingReversal || !Objects.equals(latest.getResultRevision(), currentRevision)
                || !Objects.equals(latest.getClosureEventId(), closureEventId)
                || Boolean.TRUE.equals(latest.getReversed()) != appliedReversal) {
            return Optional.empty();
        }
        return Optional.of(AttemptLifeOutcomeResponse.confirmed(
                attemptId, latest.getNetLifeDelta(), latest.getLifeReason(), currentRevision,
                latest.getReconciledAt()));
    }
}
