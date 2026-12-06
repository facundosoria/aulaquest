package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * Trusted context used to list the tutor material of a learner.
 *
 * @param attemptId the attempt whose persisted organization selects the tenant
 * @param challengeId the practical challenge identifier
 * @param courseCohortId the course cohort whose material is listed
 * @param learnerId the learner the service call is delegated for
 * @param courseSectionId optional section (unit or sub-unit) that narrows the material, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record TutorMaterialsQuery(String attemptId, String challengeId, String courseCohortId,
                                  String learnerId, String courseSectionId) {
}
