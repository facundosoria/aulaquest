package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;

/**
 * Authoritative source of the course's master AI permission.
 *
 * <p>The answer comes from the owner of that permission, never from a client-supplied
 * boolean, rubric presence or an inferred challenge property. Implementations must run
 * outside a database transaction and must not invent an answer when the source is
 * unavailable: absence of a bean, a timeout or an unknown response is {@link
 * AiPermission#UNAVAILABLE}, which never grants AI.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseAiPermissionProvider {

    /**
     * Resolves the current master permission of a course cohort.
     * @param courseCohortId retained course context of the attempt
     * @return authoritative permission, or UNAVAILABLE when it cannot be established
     */
    AiPermission resolve(String courseCohortId);
}
