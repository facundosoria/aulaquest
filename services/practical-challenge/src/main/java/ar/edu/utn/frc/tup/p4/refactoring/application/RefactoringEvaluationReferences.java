package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Immutable versions used to grade one refactoring attempt.
 *
 * @param templateSha verified template commit
 * @param testsSha hidden-tests commit
 * @param baselineId baseline run identifier
 */
public record RefactoringEvaluationReferences(String templateSha, String testsSha, String baselineId) {
}
