package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;
import java.util.UUID;

/**
 * Enrolls the student of a redeemed invitation. Users checked the code against
 * the roster first, so the entry is the proof: the enrollment is VALIDATED by
 * roster match, with the roster legajo or else the one of the account. A second
 * redemption finds the enrollment there and announces a validated one again,
 * which recovers a STUDENT_ENROLLED that never reached the broker.
 */
@Service
public class InvitationRedeemEnroller {

    /** Records redemptions that cannot be turned into an Enrollment. */
    private static final Logger LOG = LoggerFactory.getLogger(InvitationRedeemEnroller.class);

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Enrollment persistence access. */
    private final EnrollmentRepository enrollmentRepository;

    /** Announces a validated enrollment so users can activate the account. */
    private final EnrollmentEventPublisher enrollmentEvents;

    /**
     * Creates the enroller.
     * @param rosters roster persistence access
     * @param enrollments Enrollment persistence access
     * @param events validated enrollment announcer
     */
    public InvitationRedeemEnroller(StudentRosterRepository rosters, EnrollmentRepository enrollments,
                                    EnrollmentEventPublisher events) {
        this.rosterRepository = rosters;
        this.enrollmentRepository = enrollments;
        this.enrollmentEvents = events;
    }

    /**
     * Enrolls the student that redeemed the invitation of a roster entry.
     * @param entry roster entry the invitation belongs to
     * @param studentId student that redeemed it
     * @param accountStudentNumber legajo Users reported for the account, or null
     * @throws IllegalStateException when the cohort is not ACTIVE
     */
    @Transactional
    public void enroll(StudentRoster entry, UUID studentId, String accountStudentNumber) {
        if (studentId == null) {
            throw new IllegalArgumentException("Redeemed invitation requires userId");
        }
        CourseCohort cohort = entry.getCourseCohort();
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new IllegalStateException("Cannot enroll student " + studentId
                    + ": Course Cohort " + cohort.getId() + " is not ACTIVE");
        }
        if (entry.getStudentId() != null && !entry.getStudentId().equals(studentId)) {
            LOG.warn("Roster entry {} already belongs to another student; ignoring redemption of {}",
                    entry.getId(), studentId);
            return;
        }
        String studentNumber = studentNumber(entry, accountStudentNumber);
        Optional<Enrollment> existing = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), studentId)
                .map(found -> completeStudentNumber(found, studentNumber));
        if (existing.isPresent() && existing.get().getStatus() != EnrollmentStatus.VALIDATED) {
            LOG.warn("Student {} already has a {} enrollment in cohort {}; the redemption does not change it",
                    studentId, existing.get().getStatus(), cohort.getId());
            return;
        }
        Enrollment enrollment = existing.orElseGet(() -> create(entry, cohort, studentId, studentNumber));
        enrollmentEvents.studentEnrolled(enrollment);
        claim(entry, studentId);
    }

    // The roster legajo when the professor loaded one, else the one of the account.
    private static String studentNumber(StudentRoster entry, String accountStudentNumber) {
        String rosterNumber = Enrollment.acceptedStudentNumber(entry.getStudentNumber());
        return rosterNumber != null ? rosterNumber : Enrollment.acceptedStudentNumber(accountStudentNumber);
    }

    // An enrollment created without legajo gets it on the next redemption.
    private Enrollment completeStudentNumber(Enrollment enrollment, String studentNumber) {
        if (StringUtils.hasText(enrollment.getStudentNumber()) || studentNumber == null) {
            return enrollment;
        }
        enrollment.setStudentNumber(studentNumber);
        return enrollmentRepository.save(enrollment);
    }

    private Enrollment create(StudentRoster entry, CourseCohort cohort, UUID studentId, String studentNumber) {
        Enrollment enrollment = Enrollment.createFromRoster(cohort, studentId, studentNumber);
        enrollment.setInstitutionalEmail(entry.getInstitutionalEmail());
        return enrollmentRepository.save(enrollment);
    }

    private void claim(StudentRoster entry, UUID studentId) {
        if (entry.getStudentId() == null) {
            entry.claimBy(studentId);
        }
        InvitationTransitions.enrolled(entry);
        rosterRepository.save(entry);
    }
}
