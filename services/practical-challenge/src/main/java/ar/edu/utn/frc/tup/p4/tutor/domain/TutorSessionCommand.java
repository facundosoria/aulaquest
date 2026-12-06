package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * Parameters required to initialize a conversation session in the tutor.
 *
 * @param attemptId the attempt identifier
 * @param practicalChallengeId the practical challenge identifier
 */
public record TutorSessionCommand(String attemptId, String practicalChallengeId) {
}
