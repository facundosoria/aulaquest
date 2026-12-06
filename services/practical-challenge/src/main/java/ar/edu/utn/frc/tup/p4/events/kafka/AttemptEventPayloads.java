package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import java.time.Instant;
import java.util.List;

/** Adds persisted reporting context consistently across both correction transports. */
public final class AttemptEventPayloads {

    private AttemptEventPayloads() {
    }

    /**
     * Copies the freeze fact with its persisted reporting context.
     * @param payload original freeze fact
     * @param attempt persisted attempt and challenge
     * @return enriched fact without modifying the caller's payload
     */
    public static AttemptFinalizedPayload finalized(AttemptFinalizedPayload payload, AttemptEntity attempt) {
        var challenge = ownedChallenge(attempt);
        return new AttemptFinalizedPayload(payload.getAttemptId(), payload.getSubmittedAt(), challenge.getCourseId(),
                cohortId(attempt), attempt.getStudentId(), challenge.getChallengeId(), attempt.getDeadline(),
                isLate(attempt, payload.getSubmittedAt()));
    }

    /**
     * Copies every correction fact while adding the same context on both outboxes.
     * @param payload original correction, including its rubric and minimum facts
     * @param attempt persisted attempt and challenge
     * @return enriched correction
     */
    public static ChallengeCorrectedPayload corrected(ChallengeCorrectedPayload payload, AttemptEntity attempt) {
        var challenge = ownedChallenge(attempt);
        var llmCriteria = payload.criteria() == null
                ? List.<CorrectedCriterion>of()
                : payload.criteria().stream()
                        .filter(criterion -> "NON_DETERMINISTIC".equals(criterion.source()))
                        .toList();
        boolean allLlmCriteriaAreV5 = !llmCriteria.isEmpty()
                && llmCriteria.stream().allMatch(criterion -> criterion.scoringGuidance() != null);
        String feedbackLanguage = payload.feedbackLanguage() != null
                ? payload.feedbackLanguage()
                : FeedbackLanguageResolver.effectiveForGeneration(allLlmCriteriaAreV5, attempt.getFeedbackLanguage());
        return new ChallengeCorrectedPayload(payload.attemptId(), payload.quality(), payload.status(),
                payload.correctionId(), payload.criteria(), payload.requiredMinimumsMet(), challenge.getCourseId(),
                cohortId(attempt), attempt.getStudentId(), challenge.getChallengeId(), feedbackLanguage);
    }

    private static String cohortId(AttemptEntity attempt) {
        return attempt.getCourseCohortId() == null
                ? attempt.getPracticalChallenge().getCourseCohortId() : attempt.getCourseCohortId();
    }

    private static PracticalChallengeEntity ownedChallenge(AttemptEntity attempt) {
        var challenge = attempt.getPracticalChallenge();
        if (attempt.getOrganizationId() == null
                || !attempt.getOrganizationId().equals(challenge.getOrganizationId())) {
            throw new IllegalStateException("Attempt and challenge must have the same organization");
        }
        return challenge;
    }

    private static Boolean isLate(AttemptEntity attempt, Instant submittedAt) {
        if (attempt.getDeadline() == null || submittedAt == null) {
            return null;
        }
        // A deadline freeze records the deadline itself:
        // only a delivery made in a late window is late.
        return submittedAt.isAfter(attempt.getDeadline());
    }
}
