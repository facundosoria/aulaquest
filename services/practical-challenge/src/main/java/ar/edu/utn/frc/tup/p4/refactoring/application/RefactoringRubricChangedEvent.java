package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Published after the rubric of a refactoring challenge changes, so the
 * baseline can be revalidated with the style checks the correction will use.
 *
 * @param challengeId the challenge whose rubric changed
 */
@SuppressWarnings("PMD.CommentSize")
public record RefactoringRubricChangedEvent(String challengeId) {
}
