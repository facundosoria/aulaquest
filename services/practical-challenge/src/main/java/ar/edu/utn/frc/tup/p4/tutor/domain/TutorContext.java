package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * Safe challenge context selected by Practical Challenges for the tutor.
 * It intentionally excludes private tests and reference solutions.
 *
 * @param practicalChallengeId the practical challenge identifier
 * @param statement the student-visible challenge statement
 * @param currentCode the optional code currently visible in the editor
 */
public record TutorContext(String practicalChallengeId, String statement, String currentCode) {
}
