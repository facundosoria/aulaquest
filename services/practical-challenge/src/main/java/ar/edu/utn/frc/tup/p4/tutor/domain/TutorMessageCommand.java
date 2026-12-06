package ar.edu.utn.frc.tup.p4.tutor.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

import java.util.List;

/**
 * Message and context sent through the tutor provider port, never a public DTO.
 *
 * @param attemptId the attempt associated with the conversation
 * @param challengeId the practical challenge identifier
 * @param courseCohortId the course cohort context
 * @param learnerId the student that owns the attempt
 * @param modality the modality configured for the current challenge
 * @param riskLevel the risk derived from the challenge modality
 * @param content the trimmed student question
 * @param conversationId the established conversation, or null on first turn
 * @param expectedSolution optional private reference, used only in transit
 * @param acceptLanguage preferred language header forwarded to the tutor, or null
 * @param courseSectionId course section (unit or sub-unit) of the attempt, or null to search the whole course
 * @param documentIds material the learner selected for this message, or null for the whole scope
 * @param assistance AI policy of the attempt forwarded to the tutor ({@code SOCRATIC_TUTOR}, ...), or null
 * @param hintStep step of the hint ladder (1 idea to 4 skeleton) the tutor may reach, or null for step 1
 * @param challengeContext statement, language and sanitized code for this turn only, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record TutorMessageCommand(String attemptId, String challengeId, String courseCohortId,
                                  String learnerId, ChallengeType modality, TutorRiskLevel riskLevel, String content,
                                  String conversationId, String expectedSolution, String acceptLanguage,
                                  String courseSectionId, List<String> documentIds, String assistance,
                                  Integer hintStep, TutorChallengeContext challengeContext) {

    /**
     * Constructor without the exercise context.
     * @param attemptId the attempt associated with the conversation
     * @param challengeId the practical challenge identifier
     * @param courseCohortId the course cohort context
     * @param learnerId the student that owns the attempt
     * @param modality the modality configured for the current challenge
     * @param riskLevel the risk derived from the challenge modality
     * @param content the trimmed student question
     * @param conversationId the established conversation, or null on first turn
     * @param expectedSolution optional private reference, used only in transit
     * @param acceptLanguage preferred language header forwarded to the tutor, or null
     * @param courseSectionId course section of the attempt, or null
     * @param documentIds material selected for this message, or null
     * @param assistance AI policy of the attempt, or null
     * @param hintStep step of the hint ladder, or null
     */
    public TutorMessageCommand(String attemptId, String challengeId, String courseCohortId,
                               String learnerId, ChallengeType modality, TutorRiskLevel riskLevel, String content,
                               String conversationId, String expectedSolution, String acceptLanguage,
                               String courseSectionId, List<String> documentIds, String assistance,
                               Integer hintStep) {
        this(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel, content, conversationId,
                expectedSolution, acceptLanguage, courseSectionId, documentIds, assistance, hintStep, null);
    }

    /**
     * Backward-compatible constructor without the assistance level and the hint step.
     * @param attemptId the attempt associated with the conversation
     * @param challengeId the practical challenge identifier
     * @param courseCohortId the course cohort context
     * @param learnerId the student that owns the attempt
     * @param modality the modality configured for the current challenge
     * @param riskLevel the risk derived from the challenge modality
     * @param content the trimmed student question
     * @param conversationId the established conversation, or null on first turn
     * @param expectedSolution optional private reference, used only in transit
     * @param acceptLanguage preferred language header forwarded to the tutor, or null
     * @param courseSectionId course section of the attempt, or null
     * @param documentIds material selected for this message, or null
     */
    public TutorMessageCommand(String attemptId, String challengeId, String courseCohortId,
                               String learnerId, ChallengeType modality, TutorRiskLevel riskLevel, String content,
                               String conversationId, String expectedSolution, String acceptLanguage,
                               String courseSectionId, List<String> documentIds) {
        this(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel, content, conversationId,
                expectedSolution, acceptLanguage, courseSectionId, documentIds, null, null, null);
    }

    /**
     * Backward-compatible constructor without the course section and the material selection.
     * @param attemptId the attempt associated with the conversation
     * @param challengeId the practical challenge identifier
     * @param courseCohortId the course cohort context
     * @param learnerId the student that owns the attempt
     * @param modality the modality configured for the current challenge
     * @param riskLevel the risk derived from the challenge modality
     * @param content the trimmed student question
     * @param conversationId the established conversation, or null on first turn
     * @param expectedSolution optional private reference, used only in transit
     * @param acceptLanguage preferred language header forwarded to the tutor, or null
     */
    public TutorMessageCommand(String attemptId, String challengeId, String courseCohortId,
                               String learnerId, ChallengeType modality, TutorRiskLevel riskLevel, String content,
                               String conversationId, String expectedSolution, String acceptLanguage) {
        this(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel,
                content, conversationId, expectedSolution, acceptLanguage, null, null);
    }

    /**
     * Returns a copy of this command scoped to a course section.
     * @param section course section uuid of the attempt, or null for the whole course
     * @return the scoped command
     */
    public TutorMessageCommand withCourseSectionId(String section) {
        return new TutorMessageCommand(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel,
                content, conversationId, expectedSolution, acceptLanguage, section, documentIds, assistance, hintStep,
                challengeContext);
    }

    /**
     * Copy of this command that carries the material selected for the message.
     * @param selection validated document ids, or null for the whole scope
     * @return the command with the selection
     */
    public TutorMessageCommand withDocumentIds(List<String> selection) {
        return new TutorMessageCommand(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel,
                content, conversationId, expectedSolution, acceptLanguage, courseSectionId, selection, assistance,
                hintStep, challengeContext);
    }

    /**
     * Copy of this command that carries the AI policy and the hint step the tutor must apply.
     * @param policy AI policy of the attempt, forwarded as {@code assistance}
     * @param step hint step 1..4
     * @return the command with the policy and the step
     */
    public TutorMessageCommand withAssistance(String policy, int step) {
        return new TutorMessageCommand(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel,
                content, conversationId, expectedSolution, acceptLanguage, courseSectionId, documentIds, policy,
                Integer.valueOf(step), challengeContext);
    }

    /**
     * Copy of this command that carries the exercise context of the turn.
     * @param context statement, language and sanitized code, or null
     * @return the command with the context
     */
    public TutorMessageCommand withChallengeContext(TutorChallengeContext context) {
        return new TutorMessageCommand(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel,
                content, conversationId, expectedSolution, acceptLanguage, courseSectionId, documentIds, assistance,
                hintStep, context);
    }

    /**
     * Backward-compatible constructor without the language header.
     * @param attemptId the attempt associated with the conversation
     * @param challengeId the practical challenge identifier
     * @param courseCohortId the course cohort context
     * @param learnerId the student that owns the attempt
     * @param modality the modality configured for the current challenge
     * @param riskLevel the risk derived from the challenge modality
     * @param content the trimmed student question
     * @param conversationId the established conversation, or null on first turn
     * @param expectedSolution optional private reference, used only in transit
     */
    public TutorMessageCommand(String attemptId, String challengeId, String courseCohortId,
                               String learnerId, ChallengeType modality, TutorRiskLevel riskLevel, String content,
                               String conversationId, String expectedSolution) {
        this(attemptId, challengeId, courseCohortId, learnerId, modality, riskLevel,
                content, conversationId, expectedSolution, null);
    }

    /**
     * Backward-compatible constructor without modality, risk, reference solution or language.
     * @param attemptId the attempt associated with the conversation
     * @param challengeId the practical challenge identifier
     * @param courseCohortId the course cohort context
     * @param learnerId the student that owns the attempt
     * @param content the trimmed student question
     * @param conversationId the established conversation, or null on first turn
     */
    public TutorMessageCommand(String attemptId, String challengeId, String courseCohortId,
                               String learnerId, String content, String conversationId) {
        this(attemptId, challengeId, courseCohortId, learnerId, null, null,
                content, conversationId, null, null);
    }

    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "TutorMessageCommand[attemptId=" + attemptId + ", expectedSolution=[REDACTED]]";
    }
}
