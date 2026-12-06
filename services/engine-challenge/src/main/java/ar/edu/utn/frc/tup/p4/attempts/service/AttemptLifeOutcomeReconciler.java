package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeLifeOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeOutcomeReconciliationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeOutcomeReconciliationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reconciles an attempt's life outcome with Accounting's read-only snapshot when Motor's own
 * confirmation rows carry no life data (confirmations that predate {@code life_delta} and
 * {@code outcome_version}).
 *
 * <p>The snapshot is stored only when every check passes: identity (attempt, student, course),
 * organization (the read is scoped to the attempt's organization), exact correlation with the
 * Accounting event Motor already recorded, exact result revision, a sufficient outcome version,
 * and no later operation still pending. Accounting exposes no confirmation time, so none is
 * invented: the stored row carries the instant Motor verified it. An {@code UNKNOWN} status or a
 * null net delta is never confirmed; any doubt leaves the attempt {@code PENDING}.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.ExcessiveImports", "PMD.CyclomaticComplexity",
        "PMD.CognitiveComplexity", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects",
        "PMD.TooManyFields", "PMD.ExcessiveParameterList", "PMD.NcssCount"})
@RequiredArgsConstructor
public class AttemptLifeOutcomeReconciler {
    /** Diagnostic logger; logs identifiers only. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptLifeOutcomeReconciler.class);
    /** Exactly one initial confirmation is required per closure. */
    private static final int SINGLE_ROW = 1;
    /** Property with the minimum seconds between remote reads for one attempt; 0 disables the throttle. */
    private static final String MIN_INTERVAL_PROPERTY = "app.accounting.life-outcome-reconciliation.min-interval-seconds";
    /** Upper bound of tracked attempts before expired entries are evicted. */
    private static final int MAX_TRACKED_ATTEMPTS = 10_000;
    /** Property that turns reconciliation on. */
    private static final String ENABLED_PROPERTY = "app.accounting.life-outcome-reconciliation.enabled";
    /** Accounting status of a settled closure. */
    private static final String SETTLED = "SETTLED";
    /** Accounting status of an aborted closure. */
    private static final String ABORTED = "ABORTED";
    /** Accounting status of an applied grade rectification. */
    private static final String ADJUSTED = "ADJUSTED";
    /** Accounting status of a confirmed reversal. */
    private static final String REVERSED = "REVERSED";

    /** Attempt storage. */
    private final AttemptRepository attempts;
    /** Closure event storage, locked to serialize reconciliations of one closure. */
    private final OutboxEventRepository outboxEvents;
    /** Accounting initial closure confirmations. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Applied and pending academic grade revisions. */
    private final AttemptGradeRevisionRepository revisions;
    /** Rectification propagation snapshots. */
    private final AttemptResultPropagationRepository propagations;
    /** Reversal requests and outcomes. */
    private final AttemptReversalRepository reversals;
    /** Verified snapshots. */
    private final AttemptLifeOutcomeReconciliationRepository reconciliations;
    /** Accounting read port; absent when the Gateway adapter is not part of the context. */
    private final ObjectProvider<ChallengeLifeOutcomeClient> client;
    /** Clock used for the verification instant. */
    private final Clock clock;
    /** Source of {@code app.accounting.life-outcome-reconciliation.enabled}. */
    private final Environment environment;
    /** Last remote read per attempt, used by the throttle. */
    private final Map<UUID, Instant> lastAttempt = new ConcurrentHashMap<>();


    /**
     * Tries to store a verified Accounting snapshot for the attempt's current result revision.
     * Reads Accounting only (no side effects there) and is idempotent.
     *
     * @param attemptId attempt to reconcile
     * @return true when a new verified snapshot was stored by this call
     */
    @Transactional
    public boolean reconcile(UUID attemptId) {
        boolean enabled = environment.getProperty(ENABLED_PROPERTY, Boolean.class, false);
        ChallengeLifeOutcomeClient accounting = enabled ? client.getIfAvailable() : null;
        if (accounting == null) {
            return false;
        }
        Optional<AttemptEntity> found = attempts.findById(attemptId);
        if (found.isEmpty() || !closed(found.get())) {
            return false;
        }
        AttemptEntity attempt = found.get();
        Optional<OutboxEventEntity> closure = activeClosure(attempt);
        if (closure.isEmpty()) {
            return false;
        }
        UUID closureEventId = closure.get().getId();
        // Lock-free pre-check: skip the remote read when Motor is not in a reconcilable state.
        if (expectation(attempt, closureEventId).isEmpty() || throttled(attemptId)) {
            return false;
        }
        // The remote read happens before the closure lock so a slow Accounting never blocks
        // LIQUIDATION_APPLIED confirmations of the same closure.
        Optional<AccountingLifeOutcomeResponse> snapshot = accounting.fetchLifeOutcome(
                attempt.getOrganizationId(), attempt.getCourseId(), attempt.getStudentId(), attemptId);
        if (snapshot.isEmpty()) {
            return false;
        }
        // Serialize concurrent reconciliations of the same closure, then re-read state under the lock.
        if (outboxEvents.findByIdForUpdate(closureEventId).isEmpty()) {
            return false;
        }
        Optional<Expectation> expectation = expectation(attempt, closureEventId);
        if (expectation.isEmpty()) {
            return false;
        }
        String problem = verify(attempt, expectation.get(), snapshot.get());
        if (problem != null) {
            LOGGER.warn("ACCOUNTING_LIFE_OUTCOME_REJECTED attemptId={} reason={}", attemptId, problem);
            return false;
        }
        return store(attempt, closureEventId, expectation.get(), snapshot.get());
    }

    /* Limits remote reads per attempt: the GET that triggers reconciliation is polled by clients. */
    private boolean throttled(UUID attemptId) {
        long window = environment.getProperty(MIN_INTERVAL_PROPERTY, Long.class, 0L);
        Instant now = clock.instant();
        if (window <= 0) {
            return false;
        }
        Instant previous = lastAttempt.get(attemptId);
        if (previous != null && previous.plusSeconds(window).isAfter(now)) {
            return true;
        }
        if (lastAttempt.size() >= MAX_TRACKED_ATTEMPTS) {
            lastAttempt.values().removeIf(at -> at.plusSeconds(window).isBefore(now));
        }
        lastAttempt.put(attemptId, now);
        return false;
    }

    private static boolean closed(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.COMPLETED || attempt.getStatus() == AttemptStatus.FAILED;
    }

    private Optional<OutboxEventEntity> activeClosure(AttemptEntity attempt) {
        String expectedType = attempt.getStatus() == AttemptStatus.COMPLETED
                ? ChallengeEventTypes.CHALLENGE_COMPLETED
                : ChallengeEventTypes.CHALLENGE_ABORTED;
        return outboxEvents.findByAggregateId(attempt.getId()).stream()
                .filter(event -> event.getDeletedAt() == null)
                .filter(event -> expectedType.equals(event.getEventType()))
                .findFirst();
    }

    /*
     * Builds what Motor itself requires the snapshot to say, or empty when Motor is not in a state
     * that can be reconciled (pending grade revision, pending or inconsistent operations).
     */
    private Optional<Expectation> expectation(AttemptEntity attempt, UUID closureEventId) {
        UUID attemptId = attempt.getId();
        List<AttemptGradeRevisionEntity> history = revisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId);
        if (history.stream().anyMatch(row -> AttemptGradeRectification.PENDING.equals(row.getApplicationStatus()))) {
            return Optional.empty();
        }
        int current = (int) history.stream()
                .filter(row -> AttemptGradeRectification.APPLIED.equals(row.getApplicationStatus()))
                .count() + AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION;
        List<AttemptLiquidationConfirmationEntity> initial =
                confirmations.findByClosureEventIdOrderByReceivedAtDesc(closureEventId);
        if (initial.size() != SINGLE_ROW) {
            return Optional.empty();
        }
        UUID initialEventId = initial.getFirst().getEventId();
        List<AttemptResultPropagationEntity> rows = propagations.findByAttemptIdOrderByResultRevisionAsc(attemptId);
        if (rows.stream().anyMatch(row -> row.getResultRevision() != null && row.getResultRevision() > current)) {
            return Optional.empty();
        }
        List<AttemptReversalEntity> recorded = reversals.findByAttemptIdIn(List.of(attemptId));
        if (recorded.stream().anyMatch(row -> row.getStatus() == AttemptReversalStatus.PENDING)) {
            return Optional.empty();
        }
        Optional<AttemptReversalEntity> applied = recorded.stream()
                .filter(row -> row.getStatus() == AttemptReversalStatus.APPLIED).findFirst();
        UUID expectedCorrelation;
        String expectedStatus;
        if (applied.isPresent()) {
            AttemptReversalEntity reversal = applied.get();
            if (!Objects.equals(reversal.getClosureEventId(), closureEventId)
                    || !Objects.equals(reversal.getResultRevision(), current)
                    || reversal.getResponseEventId() == null) {
                return Optional.empty();
            }
            expectedCorrelation = reversal.getResponseEventId();
            expectedStatus = REVERSED;
        } else if (current == AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION) {
            expectedCorrelation = initialEventId;
            expectedStatus = attempt.getStatus() == AttemptStatus.COMPLETED ? SETTLED : ABORTED;
        } else {
            Optional<AttemptResultPropagationEntity> row = rows.stream()
                    .filter(candidate -> Objects.equals(candidate.getResultRevision(), current)).findFirst();
            if (row.isEmpty() || !AttemptResultPropagationEntity.ADJUSTED.equals(row.get().getStatus())
                    || !Objects.equals(row.get().getClosureEventId(), closureEventId)
                    || row.get().getOutcomeEventId() == null) {
                return Optional.empty();
            }
            expectedCorrelation = row.get().getOutcomeEventId();
            expectedStatus = ADJUSTED;
        }
        return Optional.of(new Expectation(current, expectedStatus, expectedCorrelation, initialEventId,
                versionFloor(attemptId, current, rows, applied.isPresent())));
    }

    /* Lowest outcome version the snapshot may carry: each rectification and reversal raises it. */
    private int versionFloor(UUID attemptId, int current, List<AttemptResultPropagationEntity> rows,
            boolean reversed) {
        int floor = AccountingRevisionCorrelation.MIN_OUTCOME_VERSION;
        if (current > AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION) {
            floor = current;
        }
        for (AttemptResultPropagationEntity row : rows) {
            if (row.getOutcomeVersion() != null && !Objects.equals(row.getResultRevision(), current)) {
                floor = Math.max(floor, row.getOutcomeVersion() + 1);
            }
        }
        if (reversed) {
            floor = Math.max(floor, current + 1);
        }
        for (AttemptLifeOutcomeReconciliationEntity stored
                : reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(attemptId)) {
            if (stored.getResultRevision() < current) {
                floor = Math.max(floor, stored.getOutcomeVersion() + 1);
            }
        }
        return floor;
    }

    /* Returns null when the snapshot is acceptable, otherwise the first failed check. */
    private static String verify(AttemptEntity attempt, Expectation expected, AccountingLifeOutcomeResponse snapshot) {
        String problem = null;
        if (!Objects.equals(snapshot.attemptId(), attempt.getId())
                || !Objects.equals(snapshot.studentId(), attempt.getStudentId())
                || !Objects.equals(snapshot.courseId(), attempt.getCourseId())) {
            problem = "identity mismatch";
        } else if (!expected.status().equals(snapshot.settlementStatus())) {
            problem = "status " + snapshot.settlementStatus() + " does not match " + expected.status();
        } else if (Boolean.TRUE.equals(snapshot.reversed()) != REVERSED.equals(expected.status())) {
            problem = "reversal flag mismatch";
        } else if (snapshot.netLifeDelta() == null) {
            problem = "net life delta unknown";
        } else if (snapshot.outcomeVersion() == null || snapshot.outcomeVersion() < expected.versionFloor()) {
            problem = "outcome version below " + expected.versionFloor();
        } else if (snapshot.resultRevision() == null
                || !AccountingRevisionCorrelation.matches(expected.motorRevision(), snapshot.resultRevision())) {
            problem = "result revision mismatch";
        } else if (!Objects.equals(snapshot.correlationId(), expected.correlationId())) {
            problem = "correlation mismatch";
        } else if (snapshot.initialCorrelationId() != null
                && !Objects.equals(snapshot.initialCorrelationId(), expected.initialCorrelationId())) {
            problem = "initial correlation mismatch";
        } else if (isInitialOutcome(expected) && (!isFirstVersion(snapshot)
                || !Objects.equals(snapshot.initialLifeDelta(), snapshot.netLifeDelta()))) {
            problem = "initial closure snapshot is not the first outcome";
        }
        return problem;
    }

    private static boolean isInitialOutcome(Expectation expected) {
        return !REVERSED.equals(expected.status())
                && expected.motorRevision() == AccountingRevisionCorrelation.MOTOR_INITIAL_REVISION;
    }

    private static boolean isFirstVersion(AccountingLifeOutcomeResponse snapshot) {
        return snapshot.outcomeVersion() == AccountingRevisionCorrelation.MIN_OUTCOME_VERSION;
    }

    private boolean store(AttemptEntity attempt, UUID closureEventId, Expectation expected,
            AccountingLifeOutcomeResponse snapshot) {
        List<AttemptLifeOutcomeReconciliationEntity> stored =
                reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(attempt.getId());
        if (!stored.isEmpty()) {
            AttemptLifeOutcomeReconciliationEntity latest = stored.getFirst();
            int version = snapshot.outcomeVersion();
            if (version < latest.getOutcomeVersion()) {
                LOGGER.warn("ACCOUNTING_LIFE_OUTCOME_STALE attemptId={} version={}", attempt.getId(), version);
                return false;
            }
            if (version == latest.getOutcomeVersion()) {
                if (!sameSnapshot(latest, expected, snapshot)) {
                    LOGGER.warn("ACCOUNTING_LIFE_OUTCOME_CONFLICT attemptId={} version={}",
                            attempt.getId(), version);
                }
                return false;
            }
        }
        reconciliations.save(AttemptLifeOutcomeReconciliationEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attempt.getId())
                .closureEventId(closureEventId)
                .resultRevision(expected.motorRevision())
                .outcomeVersion(snapshot.outcomeVersion())
                .correlationId(snapshot.correlationId())
                .settlementStatus(snapshot.settlementStatus())
                .reversed(REVERSED.equals(expected.status()))
                .netLifeDelta(snapshot.netLifeDelta())
                .lifeReason(snapshot.lifeReason())
                .reconciledAt(clock.instant())
                .build());
        return true;
    }

    private static boolean sameSnapshot(AttemptLifeOutcomeReconciliationEntity latest, Expectation expected,
            AccountingLifeOutcomeResponse snapshot) {
        return Objects.equals(latest.getCorrelationId(), snapshot.correlationId())
                && Objects.equals(latest.getNetLifeDelta(), snapshot.netLifeDelta())
                && Objects.equals(latest.getResultRevision(), expected.motorRevision());
    }

    /**
     * What Motor's own records require of a snapshot for the current revision.
     *
     * @param motorRevision Motor academic revision
     * @param status expected Accounting settlement status
     * @param correlationId Accounting event that must have established the snapshot
     * @param initialCorrelationId Accounting event of the initial closure settlement
     * @param versionFloor lowest acceptable outcome version
     */
    private record Expectation(int motorRevision, String status, UUID correlationId,
            UUID initialCorrelationId, int versionFloor) {
    }
}
