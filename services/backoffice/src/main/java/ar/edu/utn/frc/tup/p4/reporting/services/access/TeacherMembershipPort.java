package ar.edu.utn.frc.tup.p4.reporting.services.access;

/**
 * Port to T02 for checking a professor's course membership.
 */
public interface TeacherMembershipPort {

    /**
     * Returns whether a professor teaches a course; failures deny access.
     *
     * @param courseId course identifier
     * @param teacherId professor identifier
     * @param organizationId organization identifier
     * @return true only when T02 confirms the membership
     */
    boolean isMember(String courseId, String teacherId, String organizationId);

    /** Returns whether the caller actively manages the course as GESTOR.
     * @param courseId course identifier
     * @param userId caller identifier
     * @param organizationId trusted organization identifier
     * @return true only when T02 confirms an active GESTOR assignment
     */
    default boolean isManager(String courseId, String userId, String organizationId) {
        return false;
    }
}
