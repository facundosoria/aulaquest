package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records Accounting liquidation rejections without touching academic state.
 *
 * <p>A {@code TECHNICAL_FAILURE} rejection means Accounting rolled the closure back after its own
 * retries, so the same closure event is published again, under the same {@code event_id}, up to
 * {@link AccountingTechnicalFailure#MAX_RESENDS} times. Every other reason is only recorded.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AccountingRejectionRecorder {
    /** Rejection audit trail for persisted and discarded Accounting events. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingRejectionRecorder.class);
    /** Longest Accounting reason code accepted by the rejection table. */
    private static final int MAX_REASON_LENGTH = 64;

    /** Durable rejection storage keyed by the Accounting event identity. */
    private final AttemptLiquidationRejectionRepository rejections;
    /** Motor closure events referenced by Accounting rejections. */
    private final OutboxEventRepository outboxEvents;
    /** Closed attempts whose settlement Accounting rejected. */
    private final AttemptRepository attempts;
    /** Accounting confirmations, which make a resend unnecessary. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Decides when a resent closure is published again. */
    private final Clock clock;

    /** Creates the rejection use case.
     * @param rejectionRepository durable rejection storage
     * @param outboxRepository Motor closure event lookup
     * @param attemptRepository closed attempt lookup
     * @param confirmationRepository Accounting closure confirmations
     * @param timeSource clock that schedules a resend
     */
    public AccountingRejectionRecorder(
            AttemptLiquidationRejectionRepository rejectionRepository,
            OutboxEventRepository outboxRepository,
            AttemptRepository attemptRepository,
            AttemptLiquidationConfirmationRepository confirmationRepository,
            Clock timeSource) {
        rejections = rejectionRepository;
        outboxEvents = outboxRepository;
        attempts = attemptRepository;
        confirmations = confirmationRepository;
        clock = timeSource;
    }

    /** Persists one rejection after correlating it with a Motor closure event.
     * @param eventId Accounting event identity, deduplicates redeliveries
     * @param correlationId Motor outbox event rejected by Accounting
     * @param attemptId Motor attempt named by the rejection payload
     * @param studentId student named by the rejection payload
     * @param courseId course named by the rejection payload
     * @param reason Accounting rejection reason code
     * @param invalidFields serialized invalid-fields array, null when absent
     */
    @Transactional
    public void record(UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, String reason, String invalidFields) {
        requireValidAnswer(eventId, correlationId, attemptId, reason);
        if (rejections.existsById(eventId)) {
            LOGGER.info("ACCOUNTING_REJECTION_DUPLICATE_IGNORED eventId={}", eventId);
            return;
        }
        boolean technicalFailure = AccountingTechnicalFailure.isTechnicalFailure(reason);
        // A resend changes the closure row: read it under the lock a confirmation takes.
        OutboxEventEntity closure = (technicalFailure
                ? outboxEvents.findByIdForUpdate(correlationId)
                : outboxEvents.findById(correlationId))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown closure reference: " + correlationId));
        if (!ChallengeEventTypes.CHALLENGE_COMPLETED.equals(closure.getEventType())
                && !ChallengeEventTypes.CHALLENGE_ABORTED.equals(closure.getEventType())) {
            throw new IllegalArgumentException(
                    "Not a closure event: " + closure.getEventType());
        }
        if (!Objects.equals(closure.getAggregateId(), attemptId)) {
            throw new IllegalArgumentException("Rejection attempt does not match the closure event");
        }
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown attempt: " + attemptId));
        if (!Objects.equals(attempt.getStudentId(), studentId)
                || !Objects.equals(attempt.getCourseId(), courseId)) {
            throw new IllegalArgumentException("Rejection student or course does not match the attempt");
        }
        int inserted = rejections.insertIfAbsent(new AttemptLiquidationRejectionEntity(
                eventId, correlationId, attemptId, reason, invalidFields, Instant.now()));
        LOGGER.info("ACCOUNTING_REJECTION_RECORDED eventId={} closureEventId={} attemptId={} reason={}",
                eventId, correlationId, attemptId, reason);
        if (inserted > 0 && technicalFailure) {
            resendClosure(closure, attemptId);
        }
    }

    private static void requireValidAnswer(UUID eventId, UUID correlationId, UUID attemptId, String reason) {
        if (eventId == null || correlationId == null || attemptId == null) {
            throw new IllegalArgumentException("Rejection identities cannot be null");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Rejection reason cannot be blank");
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("Rejection reason exceeds 64 characters");
        }
    }

    // Accounting wrote nothing for the closure, so the same event can be applied again.
    // The caller holds the closure lock, so a concurrent confirmation is always seen.
    private void resendClosure(OutboxEventEntity closure, UUID attemptId) {
        UUID closureEventId = closure.getId();
        if (confirmations.existsByClosureEventId(closureEventId)) {
            LOGGER.info("ACCOUNTING_CLOSURE_RESEND_SKIPPED closureEventId={} attemptId={} reason=already-confirmed",
                    closureEventId, attemptId);
            return;
        }
        int resend = (int) rejections.countByClosureEventIdAndReason(
                closureEventId, AccountingTechnicalFailure.REASON);
        if (!AccountingTechnicalFailure.allows(resend)) {
            LOGGER.error("ACCOUNTING_CLOSURE_RESENDS_EXHAUSTED closureEventId={} attemptId={} technicalFailures={}",
                    closureEventId, attemptId, resend);
            return;
        }
        OutboxEventStatus previous = closure.getStatus();
        if (!isResendable(closure)) {
            // A pending row is delivered again anyway; a deleted one is never claimed.
            LOGGER.info("ACCOUNTING_CLOSURE_RESEND_SKIPPED closureEventId={} attemptId={} status={}",
                    closureEventId, attemptId, previous);
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime publishAt = now.plusSeconds(AccountingTechnicalFailure.delaySeconds(resend));
        closure.setStatus(OutboxEventStatus.PENDING);
        closure.setPublishAt(publishAt);
        closure.setUpdatedAt(now);
        outboxEvents.save(closure);
        LOGGER.warn("ACCOUNTING_CLOSURE_RESEND_SCHEDULED closureEventId={} attemptId={} resend={} publishAt={} "
                + "previousStatus={}", closureEventId, attemptId, resend, publishAt, previous);
    }

    // Accounting already read the closure, so a PUBLISHING claim may never send it again: the
    // publisher can be about to acknowledge that send. Taking the row over to PENDING makes the
    // publisher lose ownership of its claim, so its acknowledgment is dropped instead of
    // overwriting the scheduled resend with PUBLISHED.
    private static boolean isResendable(OutboxEventEntity closure) {
        OutboxEventStatus status = closure.getStatus();
        return closure.getDeletedAt() == null
                && (status == OutboxEventStatus.PUBLISHED || status == OutboxEventStatus.PUBLISHING);
    }
}
