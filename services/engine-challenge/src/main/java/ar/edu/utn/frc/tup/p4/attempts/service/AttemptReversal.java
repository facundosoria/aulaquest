package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyReversedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotSettledException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.error.ReversalNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates and applies staff-requested reversals of settled attempts. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptReversal {
    /** Structured logger for attempt reversal lifecycle and security audit. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptReversal.class);

    /** Outcomes that already own the single reversal an attempt may have. */
    private static final List<AttemptReversalStatus> BLOCKING_OUTCOMES =
            List.of(AttemptReversalStatus.PENDING, AttemptReversalStatus.APPLIED);

    /** Locked attempt lookup for route-context validation. */
    private final AttemptRepository attempts;
    /** Fresh teaching assignment lookup for staff authorization. */
    private final CourseAccessClient courseAccess;
    /** Original closure lookup feeding the reversal payload. */
    private final OutboxEventRepository outboxEvents;
    /** Reversal request storage. */
    private final AttemptReversalRepository reversals;
    /** Reversal event persistence in the caller's transaction. */
    private final AttemptClosureOutbox closures;
    /** Accounting confirmation proving the closure was actually applied. */
    private final AttemptLiquidationConfirmationRepository confirmations;
    /** Applied grade revisions that number the current result revision. */
    private final AttemptGradeRevisionRepository revisions;

    /** Creates the reversal use case.
     * @param attemptRepository attempt lookup
     * @param outboxRepository closure event lookup
     * @param reversalRepository reversal request storage
     * @param closureOutbox reversal event persistence
     * @param confirmationRepository Accounting confirmation lookup
     * @param revisionRepository applied grade revision lookup
     * @param courseAccessClient teaching assignment lookup
     */
    @Autowired
    public AttemptReversal(
            AttemptRepository attemptRepository,
            OutboxEventRepository outboxRepository,
            AttemptReversalRepository reversalRepository,
            AttemptClosureOutbox closureOutbox,
            AttemptLiquidationConfirmationRepository confirmationRepository,
            AttemptGradeRevisionRepository revisionRepository, CourseAccessClient courseAccessClient) {
        attempts = attemptRepository;
        courseAccess = courseAccessClient;
        outboxEvents = outboxRepository;
        reversals = reversalRepository;
        closures = closureOutbox;
        confirmations = confirmationRepository;
        revisions = revisionRepository;
    }

    /** Requests the reversal of a settled attempt and publishes its event.
     * @param challengeId challenge from the route
     * @param attemptId attempt to reverse
     * @param reason reason written by staff
     * @param performer authenticated staff actor
     * @param organizationId the actor's organization
     * @return the recorded reversal request
     */
    @Transactional
    public AttemptReversalEntity reverse(
            UUID challengeId, UUID attemptId, String reason, ClosurePerformer performer, UUID organizationId) {
        requireReason(reason);
        AttemptEntity attempt = attempts.findByIdAndOrganizationIdForUpdate(attemptId, organizationId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!attempt.belongsTo(organizationId)) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (!attempt.getChallengeId().equals(challengeId)) {
            LOGGER.warn("Attempt {} does not belong to challenge {}: reversal rejected", attemptId, challengeId);
            throw new AttemptNotFoundException(attemptId);
        }
        if (!ClosurePerformer.ROLE_ADMIN.equals(performer.role())
                && !courseAccess.isEditorOf(performer.userId(), attempt.getCourseId(), organizationId)) {
            throw new CourseAccessDeniedException("Staff has no editing assignment in course " + attempt.getCourseId());
        }
        if (attempt.getStatus() != AttemptStatus.COMPLETED && attempt.getStatus() != AttemptStatus.FAILED) {
            throw new AttemptNotSettledException(attemptId, "its status is " + attempt.getStatus());
        }
        OutboxEventEntity closure = outboxEvents
                .findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)
                .orElseThrow(() -> new AttemptNotSettledException(attemptId, "it has no completed closure"));
        // Issue #303 reverses an attempt Accounting already applied: closing it in
        // Motor is not the same as liquidating it, so confirm the exact closure.
        if (!confirmations.existsByClosureEventId(closure.getId())) {
            throw new AttemptNotSettledException(attemptId,
                    "Accounting has not applied its closure yet");
        }
        if (reversals.existsByAttemptIdAndStatusIn(attemptId, BLOCKING_OUTCOMES)) {
            throw new AttemptAlreadyReversedException(attemptId);
        }
        UUID reversalEventId = closures.saveReversal(attempt, closure, reason, performer);
        int resultRevision = Math.toIntExact(
                revisions.countByAttemptIdAndApplicationStatus(attemptId, AttemptGradeRectification.APPLIED)) + 1;
        try {
            return reversals.save(new AttemptReversalEntity(
                    reversalEventId, closure.getId(), attemptId, reason, performer.userId(),
                    performer.role(), Instant.now(), AttemptReversalStatus.PENDING, null, null, null,
                    resultRevision, null, null, null, null));
        } catch (DataIntegrityViolationException concurrent) {
            throw new AttemptAlreadyReversedException(attemptId, concurrent);
        }
    }

    /**
     * Finds the latest reversal recorded for an attempt in the given challenge context.
     *
     * @param challengeId challenge from the route
     * @param attemptId attempt whose reversal is queried
     * @param performer authenticated staff actor
     * @param organizationId the actor's organization
     * @return the newest recorded reversal entity
     * @throws AttemptNotFoundException if the attempt does not exist or does not belong to the challenge
     * @throws ReversalNotFoundException if no reversal was recorded for the attempt
     */
    @Transactional(readOnly = true)
    public AttemptReversalEntity getLatestReversal(UUID challengeId, UUID attemptId, ClosurePerformer performer,
            UUID organizationId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!attempt.belongsTo(organizationId)) {
            throw new AttemptNotFoundException(attemptId);
        }
        if (!attempt.getChallengeId().equals(challengeId)) {
            LOGGER.warn("Attempt {} does not belong to challenge {}: reversal lookup rejected", attemptId, challengeId);
            throw new AttemptNotFoundException(attemptId);
        }
        if (!ClosurePerformer.ROLE_ADMIN.equals(performer.role())
                && !courseAccess.belongsToProfessor(performer.userId(), attempt.getCourseId(), organizationId)) {
            throw new CourseAccessDeniedException("Staff is not assigned to course " + attempt.getCourseId());
        }
        AttemptReversalEntity reversal = reversals.findFirstByAttemptIdOrderByRequestedAtDesc(attemptId)
                .orElseThrow(() -> new ReversalNotFoundException(attemptId));
        LOGGER.debug("Found latest reversal {} with status {} for attempt {}",
                reversal.getEventId(), reversal.getStatus(), attemptId);
        return reversal;
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reversal reason cannot be blank");
        }
        if (reason.length() > AttemptReversalRequest.REASON_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Reversal reason exceeds " + AttemptReversalRequest.REASON_MAX_LENGTH + " characters");
        }
    }
}
