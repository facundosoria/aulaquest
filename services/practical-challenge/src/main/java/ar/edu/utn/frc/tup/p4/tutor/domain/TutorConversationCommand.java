package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * Context needed to open a tutor conversation before the learner writes.
 *
 * @param attemptId the attempt whose persisted organization selects the tenant
 * @param challengeId the practical challenge identifier
 * @param courseCohortId the course cohort context
 * @param learnerId the student that owns the attempt
 * @param title the challenge title shown as the conversation title
 * @param acceptLanguage language of the welcome message: es, en or pt
 * @param courseSectionId course section of the attempt, scopes only the welcome message, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record TutorConversationCommand(String attemptId, String challengeId, String courseCohortId,
                                       String learnerId, String title, String acceptLanguage,
                                       String courseSectionId) {

    /**
     * Backward-compatible constructor without the course section.
     * @param initialAttemptId the attempt whose persisted organization selects the tenant
     * @param initialChallengeId the practical challenge identifier
     * @param initialCohortId the course cohort context
     * @param initialLearnerId the student that owns the attempt
     * @param initialTitle the challenge title shown as the conversation title
     * @param initialLanguage language of the welcome message: es, en or pt
     */
    public TutorConversationCommand(String initialAttemptId, String initialChallengeId, String initialCohortId,
                                    String initialLearnerId, String initialTitle, String initialLanguage) {
        this(initialAttemptId, initialChallengeId, initialCohortId, initialLearnerId, initialTitle,
                initialLanguage, null);
    }
}
