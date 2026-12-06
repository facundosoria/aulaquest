package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Republishes current memberships so downstream projections can be rebuilt.
 */
@Service
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
public class CourseMembershipReplayService {

    /** Cohorts repository. */
    private final CourseCohortRepository cohorts;
    /** Cohort professors repository. */
    private final CourseCohortProfessorRepository professors;
    /** Enrollments repository. */
    private final EnrollmentRepository enrollments;
    /** Creates durable replay intents without holding one transaction for the whole replay. */
    private final OutboxEventPublisher outbox;

    /**
     * Creates the replay service.
     * @param cohortRepository course cohorts repository
     * @param professorRepository cohort professors repository
     * @param enrollmentRepository student enrollments repository
     * @param outboxPublisher durable publisher of replayed events
     */
    public CourseMembershipReplayService(CourseCohortRepository cohortRepository,
                                         CourseCohortProfessorRepository professorRepository,
                                         EnrollmentRepository enrollmentRepository,
                                         OutboxEventPublisher outboxPublisher) {
        this.cohorts = cohortRepository;
        this.professors = professorRepository;
        this.enrollments = enrollmentRepository;
        this.outbox = outboxPublisher;
    }

    /**
     * Emits one assignment/enrollment snapshot per current membership.
     * @return counts of emitted snapshots
     */
    public ReplayResult replayActiveMemberships() {
        int professorCount = 0;
        int studentCount = 0;
        UUID organizationId = OrganizationScope.current();
        var activeCohorts = organizationId == null
                ? cohorts.findAllByActiveTrueAndStatus(CohortStatus.ACTIVE)
                : cohorts.findAllByActiveTrueAndStatusAndCourseBaseOrganizationId(CohortStatus.ACTIVE, organizationId);
        for (CourseCohort cohort : activeCohorts) {
            professorCount += replayProfessors(cohort);
            studentCount += replayStudents(cohort);
        }
        return new ReplayResult(professorCount, studentCount);
    }

    private int replayProfessors(CourseCohort cohort) {
        int count = 0;
        UUID baseId = cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null;
        for (CourseCohortProfessor professor : professors.findByCourseCohortIdAndActiveTrue(cohort.getId())) {
            Instant assignedAt = professor.getCreatedDatetime() == null ? Instant.now()
                    : professor.getCreatedDatetime().toInstant(ZoneOffset.UTC);
            String roleName = professor.getRole() != null ? professor.getRole().name() : null;
            ProfessorAssigned payload = new ProfessorAssigned(
                    cohort.getId(),
                    baseId,
                    professor.getProfessorId(),
                    roleName,
                    professor.getCreatedUser(),
                    assignedAt);
            outbox.publish(CourseEventMessageKeys.forCohort(cohort.getId()), new EventEnvelope<>(UUID.randomUUID(),
                    CourseEventTypes.PROFESSOR_ASSIGNED, CourseEventTypes.PROFESSOR_ASSIGNED_VERSION, Instant.now(),
                    CourseEventTypes.EVENT_PRODUCER, payload));
            count++;
        }
        return count;
    }

    private int replayStudents(CourseCohort cohort) {
        int count = 0;
        for (Enrollment enrollment : enrollments.findByCourseCohortIdAndStatusAndActiveTrue(
                cohort.getId(), EnrollmentStatus.VALIDATED)) {
            Instant enrolledAt = enrollment.getEnrolledDatetime() == null ? Instant.now()
                    : enrollment.getEnrolledDatetime().toInstant(ZoneOffset.UTC);
            StudentEnrolled payload = new StudentEnrolled(
                    enrollment.getId(),
                    cohort.getId(),
                    enrollment.getStudentId(),
                    enrollment.getEnrollmentType(),
                    enrolledAt);
            outbox.publish(CourseEventMessageKeys.forEnrollment(enrollment.getId()), new EventEnvelope<>(UUID.randomUUID(),
                    CourseEventTypes.STUDENT_ENROLLED, CourseEventTypes.STUDENT_ENROLLED_VERSION, Instant.now(),
                    CourseEventTypes.EVENT_PRODUCER, payload));
            count++;
        }
        return count;
    }

    /**
     * Counts emitted snapshots.
     * @param professors count of published professor assignments
     * @param students count of published student enrollments
     */
    public record ReplayResult(int professors, int students) { }
}
