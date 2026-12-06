package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeResultRectifiedPayload;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/**
 * Freezes and enqueues each applied grade revision in the application transaction.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptResultPropagationRecorder {
    /** Transactional event writer. */
    private final AttemptClosureOutbox publications;
    /** Published result snapshots. */
    private final AttemptResultPropagationRepository propagations;
    /** Applied revisions that number the Motor result. */
    private final AttemptGradeRevisionRepository revisions;
    /** Original closure event. */
    private final OutboxEventRepository outbox;
    /** Boot mapper, the same one that writes outbox payloads. */
    private final ObjectMapper mapper;
    /** Clock for recorded timestamps. */
    private final Clock clock;

    /**
     * Stores the snapshot of a revision already marked applied, in the caller's transaction.
     *
     * @param attempt attempt after the revision was applied
     * @param revision applied revision with its previous and proposed values
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AttemptEntity attempt, AttemptGradeRevisionEntity revision) {
        // The first result is revision one, so the applied rows, this one included, plus one.
        int resultRevision = Math.toIntExact(revisions.countByAttemptIdAndApplicationStatus(
                attempt.getId(), AttemptGradeRectification.APPLIED)) + 1;
        UUID closureEventId = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attempt.getId(), "EXPIRED".equals(attempt.getClosureReason())
                        ? ChallengeEventTypes.CHALLENGE_ABORTED : ChallengeEventTypes.CHALLENGE_COMPLETED)
                .map(OutboxEventEntity::getId).orElse(null);
        Instant appliedAt = Instant.now(clock);
        ChallengeResultRectifiedPayload payload = new ChallengeResultRectifiedPayload(attempt.getStudentId(),
                attempt.getCourseId(), attempt.getId(), attempt.getChallengeId(), revision.getSource(), closureEventId,
                resultRevision, resultRevision - 1, revision.getSource(), revision.getSourceRevision(),
                revision.getQuality(), wire(revision.getProposedVerdict()), wire(revision.getPreviousVerdict()),
                whole(revision.getProposedScore()), whole(revision.getPreviousScore()), revision.getProposedCoins(),
                revision.getProposedExperience(), revision.getPreviousCoins(), revision.getPreviousExperience(),
                revision.getSourceAuditId(), revision.getReason(), revision.getPerformedByUserId(),
                revision.getRectifiedAt(), appliedAt, attempt.getRequiredMinimumsMet(),
                waiverApplies(attempt, revision) ? Boolean.TRUE : null);
        UUID eventId = UUID.randomUUID();
        publications.saveRectifiedResult(attempt.getId(), attempt.getStudentId(),
                new Event<>(eventId, ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED, appliedAt,
                        attempt.getOrganizationId(), payload));
        propagations.save(AttemptResultPropagationEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attempt.getId())
                .gradeRevisionId(revision.getId())
                .resultRevision(resultRevision)
                .closureEventId(closureEventId)
                .eventType(ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED)
                .payload(mapper.writeValueAsString(payload))
                .eventId(eventId)
                .releasedAt(appliedAt)
                .status(AttemptResultPropagationEntity.RELEASED)
                .createdAt(appliedAt)
                .build());
    }

    // Same rounding as ChallengeClosureResult.score; Roadmap reads an integer.
    private static Integer whole(BigDecimal score) {
        return score == null ? null : score.setScale(0, RoundingMode.HALF_UP).intValue();
    }

    // The waiver travels only when it lifted a failed minimum; otherwise it changed nothing.
    private static boolean waiverApplies(AttemptEntity attempt, AttemptGradeRevisionEntity revision) {
        return revision.isMinimumsWaived() && Boolean.FALSE.equals(attempt.getRequiredMinimumsMet());
    }

    private static String wire(AcademicResultStatus verdict) {
        if (verdict == null) {
            return null;
        }
        return verdict == AcademicResultStatus.PASSED
                ? AttemptClosureEventAssembler.STATUS_APPROVED : AttemptClosureEventAssembler.STATUS_DISAPPROVE;
    }
}
