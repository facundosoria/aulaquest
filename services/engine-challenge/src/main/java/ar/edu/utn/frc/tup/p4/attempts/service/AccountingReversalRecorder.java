package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records Accounting reversal outcomes against the reversal events that requested them. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AccountingReversalRecorder {
    /** Audit log for reversal outcome transitions. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingReversalRecorder.class);
    /** Maximum length accepted for the Accounting rejection or life reason. */
    private static final int REJECTION_LENGTH = 64;

    /** Recorded reversal requests. */
    private final AttemptReversalRepository reversals;
    /** Motor events that requested a reversal. */
    private final OutboxEventRepository outboxEvents;
    /** Attempts referenced by Accounting reversal outcomes. */
    private final AttemptRepository attempts;
    /** Clock for recorded resolution timestamps. */
    private final Clock clock;

    /** Records a validated LIQUIDATION_REVERSED outcome without explicit life delta attributes.
     * @param eventId Accounting event ID
     * @param reversalEventId correlated CHALLENGE_ATTEMPT_REVERSED event ID
     * @param attemptId reversed attempt ID
     * @param studentId student ID from Accounting
     * @param courseId course ID from Accounting
     */
    @Transactional
    public void recordApplied(UUID eventId, UUID reversalEventId, UUID attemptId, UUID studentId, UUID courseId) {
        record(eventId, reversalEventId, attemptId, studentId, courseId,
                AttemptReversalStatus.APPLIED, ReversalOutcomeDetails.NONE);
    }

    /** Records a validated LIQUIDATION_REVERSED outcome with its confirmed life delta and revision.
     * @param eventId Accounting event ID
     * @param reversalEventId correlated CHALLENGE_ATTEMPT_REVERSED event ID
     * @param attemptId reversed attempt ID
     * @param studentId student ID from Accounting
     * @param courseId course ID from Accounting
     * @param details reversal life outcome details confirmed by Accounting
     */
    @Transactional
    public void recordApplied(
            UUID eventId,
            UUID reversalEventId,
            UUID attemptId,
            UUID studentId,
            UUID courseId,
            ReversalOutcomeDetails details) {
        record(eventId, reversalEventId, attemptId, studentId, courseId,
                AttemptReversalStatus.APPLIED, details == null ? ReversalOutcomeDetails.NONE : details);
    }

    /** Records a validated LIQUIDATION_REVERSAL_REJECTED outcome.
     * @param eventId Accounting event ID
     * @param reversalEventId correlated CHALLENGE_ATTEMPT_REVERSED event ID
     * @param attemptId attempt whose reversal was declined
     * @param studentId student ID from Accounting
     * @param courseId course ID from Accounting
     * @param reason non-blank rejection reason
     */
    @Transactional
    public void recordRejected(
            UUID eventId, UUID reversalEventId, UUID attemptId, UUID studentId, UUID courseId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reversal rejection reason cannot be blank");
        }
        if (reason.length() > REJECTION_LENGTH) {
            throw new IllegalArgumentException("Reversal rejection reason exceeds 64 characters");
        }
        record(eventId, reversalEventId, attemptId, studentId, courseId,
                AttemptReversalStatus.REJECTED, ReversalOutcomeDetails.rejected(reason));
    }

    private void record(
            UUID eventId,
            UUID reversalEventId,
            UUID attemptId,
            UUID studentId,
            UUID courseId,
            AttemptReversalStatus status,
            ReversalOutcomeDetails details) {
        validateOutcomeDetails(details);
        if (eventId == null || reversalEventId == null || attemptId == null) {
            throw new IllegalArgumentException("Reversal identities cannot be null");
        }
        AttemptReversalEntity reversal = loadAndValidateContext(reversalEventId, attemptId, studentId, courseId);
        if (eventId.equals(reversal.getResponseEventId())) {
            return;
        }
        if (reversal.getStatus() != AttemptReversalStatus.PENDING) {
            handleResolvedReversal(reversal, reversalEventId, status, details);
            return;
        }
        applyPendingReversal(reversal, eventId, reversalEventId, attemptId, status, details);
    }

    private AttemptReversalEntity loadAndValidateContext(
            UUID reversalEventId, UUID attemptId, UUID studentId, UUID courseId) {
        OutboxEventEntity event = outboxEvents.findById(reversalEventId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown reversal reference: " + reversalEventId));
        if (!ChallengeEventTypes.CHALLENGE_REVERSED.equals(event.getEventType())) {
            throw new IllegalArgumentException("Not a reversal event: " + event.getEventType());
        }
        if (!Objects.equals(event.getAggregateId(), attemptId)) {
            throw new IllegalArgumentException("Reversal attempt does not match the reversal event");
        }
        AttemptReversalEntity reversal = reversals.findByIdForUpdate(reversalEventId)
                .orElseThrow(() -> new IllegalArgumentException("No reversal request for: " + reversalEventId));
        if (!Objects.equals(reversal.getAttemptId(), attemptId)) {
            throw new IllegalArgumentException("Reversal attempt does not match the recorded request");
        }
        AttemptEntity attempt = attempts.findById(reversal.getAttemptId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown attempt: " + attemptId));
        if (!Objects.equals(studentId, attempt.getStudentId()) || !Objects.equals(courseId, attempt.getCourseId())) {
            throw new IllegalArgumentException("Reversal student or course does not match the attempt");
        }
        return reversal;
    }

    private void handleResolvedReversal(
            AttemptReversalEntity reversal,
            UUID reversalEventId,
            AttemptReversalStatus status,
            ReversalOutcomeDetails details) {
        if (reversal.getStatus() != status) {
            LOGGER.info("ACCOUNTING_REVERSAL_OUTCOME_IGNORED reversalEventId={} resolvedStatus={} lateStatus={}",
                    reversalEventId, reversal.getStatus(), status);
            return;
        }
        if (status != AttemptReversalStatus.APPLIED) {
            return;
        }
        validateRevisionAndVersion(reversal, reversalEventId, details);
        if (reversal.getNetLifeDelta() != null && details.netLifeDelta() != null
                && !Objects.equals(reversal.getNetLifeDelta(), details.netLifeDelta())) {
            throw new IllegalArgumentException(
                    "Contradictory net_life_delta for reversal reference: " + reversalEventId);
        }
        // Preserve the event that originally resolved this request. A different
        // event cannot retroactively add authoritative fields to that identity.
    }

    private void applyPendingReversal(
            AttemptReversalEntity reversal,
            UUID eventId,
            UUID reversalEventId,
            UUID attemptId,
            AttemptReversalStatus status,
            ReversalOutcomeDetails details) {
        validateRevisionAndVersion(reversal, reversalEventId, details);
        reversal.setStatus(status);
        reversal.setRejectionReason(details.reason());
        reversal.setResponseEventId(eventId);
        reversal.setResolvedAt(Instant.now(clock));
        if (status == AttemptReversalStatus.APPLIED) {
            applyLifeOutcomeFields(reversal, details);
        }
        reversals.save(reversal);
        LOGGER.info("ACCOUNTING_REVERSAL_OUTCOME_RECORDED eventId={} reversalEventId={} attemptId={} status={}",
                eventId, reversalEventId, attemptId, status);
    }

    private static void validateRevisionAndVersion(
            AttemptReversalEntity reversal, UUID reversalEventId, ReversalOutcomeDetails details) {
        if (reversal.getOutcomeVersion() != null && details.outcomeVersion() != null
                && details.outcomeVersion() < reversal.getOutcomeVersion()) {
            throw new IllegalArgumentException(
                    "Stale outcome_version for reversal reference: " + reversalEventId);
        }
        if (reversal.getResultRevision() != null && details.resultRevision() != null
                && !AccountingRevisionCorrelation.matches(reversal.getResultRevision(), details.resultRevision())) {
            throw new IllegalArgumentException(
                    "Reversal result_revision does not match attempt revision for " + reversalEventId);
        }
    }

    private static void applyLifeOutcomeFields(
            AttemptReversalEntity reversal, ReversalOutcomeDetails details) {
        // Legacy reversal requests have no locally recorded academic revision;
        // Accounting's revision alone cannot reconstruct that correlation.
        reversal.setLifeDelta(details.lifeDelta());
        reversal.setNetLifeDelta(details.netLifeDelta());
        reversal.setLifeReason(details.lifeReason());
        if (details.outcomeVersion() != null) {
            reversal.setOutcomeVersion(details.outcomeVersion());
        }
    }

    private static void validateOutcomeDetails(ReversalOutcomeDetails details) {
        if (details.resultRevision() != null
                && details.resultRevision() < AccountingRevisionCorrelation.ACCOUNTING_INITIAL_REVISION) {
            throw new IllegalArgumentException("Reversal result_revision cannot be negative");
        }
        if (details.outcomeVersion() != null
                && details.outcomeVersion() < AccountingRevisionCorrelation.MIN_OUTCOME_VERSION) {
            throw new IllegalArgumentException("Reversal outcome_version must be positive");
        }
        String lifeReason = details.lifeReason();
        if (lifeReason == null) {
            return;
        }
        if (lifeReason.isBlank()) {
            throw new IllegalArgumentException("Reversal life_reason cannot be blank");
        }
        if (lifeReason.length() > REJECTION_LENGTH) {
            throw new IllegalArgumentException("Reversal life_reason exceeds 64 characters");
        }
    }

    /** Life outcome details reported by Accounting for a reversal event.
     * @param reason rejection reason when rejected, or null when applied
     * @param resultRevision result revision reported by Accounting, or null
     * @param lifeDelta incremental life delta moved by the reversal, or null
     * @param netLifeDelta authoritative net life delta after the reversal, or null
     * @param lifeReason confirmed life outcome reason after the reversal, or null
     * @param outcomeVersion monotonic Accounting outcome version, or null
     */
    public record ReversalOutcomeDetails(
            String reason,
            Integer resultRevision,
            Integer lifeDelta,
            Integer netLifeDelta,
            String lifeReason,
            Integer outcomeVersion) {

        /** Empty outcome details for legacy reversal events. */
        public static final ReversalOutcomeDetails NONE =
                new ReversalOutcomeDetails(null, null, null, null, null, null);

        /** Creates details for a rejected reversal.
         * @param rejectionReason rejection reason from Accounting
         * @return reversal outcome details
         */
        public static ReversalOutcomeDetails rejected(String rejectionReason) {
            return new ReversalOutcomeDetails(rejectionReason, null, null, null, null, null);
        }

        /** Creates details for an applied reversal with life outcome attributes.
         * @param revision result revision reported by Accounting, or null
         * @param incrementalLifeDelta incremental life delta moved by the reversal, or null
         * @param confirmedNetLifeDelta authoritative net life delta after the reversal, or null
         * @param confirmedLifeReason confirmed life outcome reason, or null
         * @return reversal outcome details
         */
        public static ReversalOutcomeDetails applied(
                Integer revision,
                Integer incrementalLifeDelta,
                Integer confirmedNetLifeDelta,
                String confirmedLifeReason) {
            return new ReversalOutcomeDetails(
                    null, revision, incrementalLifeDelta, confirmedNetLifeDelta, confirmedLifeReason, null);
        }

        /** Creates details for an applied reversal with life outcome attributes and outcome version.
         * @param revision result revision reported by Accounting, or null
         * @param incrementalLifeDelta incremental life delta moved by the reversal, or null
         * @param confirmedNetLifeDelta authoritative net life delta after the reversal, or null
         * @param confirmedLifeReason confirmed life outcome reason, or null
         * @param confirmedOutcomeVersion monotonic Accounting outcome version, or null
         * @return reversal outcome details
         */
        public static ReversalOutcomeDetails applied(
                Integer revision,
                Integer incrementalLifeDelta,
                Integer confirmedNetLifeDelta,
                String confirmedLifeReason,
                Integer confirmedOutcomeVersion) {
            return new ReversalOutcomeDetails(
                    null, revision, incrementalLifeDelta, confirmedNetLifeDelta,
                    confirmedLifeReason, confirmedOutcomeVersion);
        }
    }
}
