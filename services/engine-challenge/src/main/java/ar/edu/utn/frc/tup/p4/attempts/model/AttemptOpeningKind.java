package ar.edu.utn.frc.tup.p4.attempts.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;

/**
 * Category an opening persists and whether the attempt is an exam.
 *
 * @param category category the attempt is persisted with
 * @param isExam whether the attempt is an exam, so it never stakes a life
 * @param llmFromGate whether the gate reported LLM: a node lives policy, not a request for AI
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptOpeningKind(ChallengeCategory category, boolean isExam, boolean llmFromGate) {

    /** Creates the kind of an opening whose type the gate did not report as LLM.
     * @param categoryValue category the attempt is persisted with
     * @param examValue whether the attempt is an exam
     */
    public AttemptOpeningKind(ChallengeCategory categoryValue, boolean examValue) {
        this(categoryValue, examValue, false);
    }
}
