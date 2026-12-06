package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Who has to see a notice about a whole cohort, sent as {@code user_ids} on
 * the cohort events. A single {@code user_id} names one person, and these
 * events are one fact for every consumer, so the recipients travel as a list
 * instead of the event being published once per person. The user who made
 * the change is left out: they do not need a notice about their own action.
 */
@Component
public class CohortNoticeRecipients {

    /** Active staff of the cohort. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Students enrolled in the cohort. */
    private final EnrollmentRepository enrollmentRepository;

    /**
     * Creates the resolver.
     * @param professors cohort staff persistence
     * @param enrollments enrollment persistence
     */
    public CohortNoticeRecipients(CourseCohortProfessorRepository professors,
                                  EnrollmentRepository enrollments) {
        this.professorRepository = professors;
        this.enrollmentRepository = enrollments;
    }

    /**
     * Recipients of an activation: the active staff, whatever their role. No
     * student can be enrolled yet, since enrolling needs an ACTIVE cohort.
     * @param cohortId Course Cohort identifier
     * @param actorId user who made the change, left out; may be null
     * @return distinct recipient identifiers
     */
    public List<UUID> staff(UUID cohortId, UUID actorId) {
        return without(actorId, staffOf(cohortId));
    }

    /**
     * Recipients of an archive: the active staff and every student with a
     * VALIDATED enrollment.
     * @param cohortId Course Cohort identifier
     * @param actorId user who made the change, left out; may be null
     * @return distinct recipient identifiers
     */
    public List<UUID> staffAndStudents(UUID cohortId, UUID actorId) {
        Set<UUID> recipients = staffOf(cohortId);
        recipients.addAll(enrollmentRepository.findValidatedStudentIds(cohortId));
        return without(actorId, recipients);
    }

    private Set<UUID> staffOf(UUID cohortId) {
        Set<UUID> staff = new LinkedHashSet<>();
        for (CourseCohortProfessor professor : professorRepository.findByCourseCohortIdAndActiveTrue(cohortId)) {
            staff.add(professor.getProfessorId());
        }
        return staff;
    }

    private static List<UUID> without(UUID actorId, Set<UUID> recipients) {
        recipients.remove(actorId);
        recipients.remove(null);
        return List.copyOf(recipients);
    }
}
