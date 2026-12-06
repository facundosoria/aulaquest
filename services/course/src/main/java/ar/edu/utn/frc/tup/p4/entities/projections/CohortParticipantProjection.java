package ar.edu.utn.frc.tup.p4.entities.projections;

import java.time.LocalDateTime;

/**
 * Spring Data projection representing a unified participant
 * (student or professor) in a cohort.
 */
public interface CohortParticipantProjection {

    /**
     * Identifier of the enrollment or professor assignment (UUID, byte[] or String).
     * @return enrollment or assignment identifier
     */
    Object getId();

    /**
     * Identifier of the user account (UUID, byte[] or String).
     * @return user identifier
     */
    Object getUserId();

    /**
     * First name of the participant.
     * @return participant first name
     */
    String getFirstName();

    /**
     * Last name of the participant.
     * @return participant last name
     */
    String getLastName();

    /**
     * Institutional email of the participant.
     * @return participant email
     */
    String getEmail();

    /**
     * Specific role within the cohort
     * (STUDENT, PROFESSOR, PROFESSOR_READ_ONLY, GESTOR, ADMIN).
     * @return cohort role name
     */
    String getRole();

    /**
     * Status of enrollment or assignment (e.g. VALIDATED, PENDING, ACTIVE).
     * @return status name
     */
    String getStatus();

    /**
     * Identifier of the assigned cohort group, if any.
     * @return group identifier or null
     */
    Object getGroupId();

    /**
     * Name of the assigned cohort group, if any.
     * @return group name or null
     */
    String getGroupName();

    /**
     * Last connection datetime if available from projection/service.
     * @return last connection timestamp or null
     */
    LocalDateTime getLastConnectionDatetime();

    /**
     * Timestamp of enrollment or assignment.
     * @return enrollment timestamp
     */
    LocalDateTime getEnrolledDatetime();

    /**
     * Student number (legajo) of the enrollment, if any.
     * @return student number or null
     */
    String getStudentNumber();
}
