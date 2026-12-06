package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing the enrollment of a student in a Course Cohort.
 */
@Entity
@Table(name = "enrollment")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Enrollment {

    /** Maximum allowed characters for the status column. */
    public static final int MAX_STATUS_LENGTH = 30;

    /** Maximum allowed characters for the enrollment type column. */
    public static final int MAX_ENROLLMENT_TYPE_LENGTH = 50;

    /** Maximum allowed characters for the final academic status column. */
    public static final int MAX_FINAL_ACADEMIC_STATUS_LENGTH = 50;

    /** Maximum allowed characters for the decision reason column. */
    public static final int MAX_DECISION_REASON_LENGTH = 500;

    /** Maximum allowed characters for the student number column. */
    public static final int MAX_STUDENT_NUMBER_LENGTH = 30;

    /** Maximum allowed characters for the institutional email, same as the roster. */
    public static final int MAX_INSTITUTIONAL_EMAIL_LENGTH = 150;

    /**
     * Standard enrollment type code for a student validated via roster.
     */
    public static final String TYPE_ROSTER_MATCH = "ROSTER_MATCH";

    /**
     * Standard enrollment type code for an enrollment via invitation code
     * pending approval.
     */
    public static final String TYPE_INVITATION_CODE = "INVITATION_CODE";

    /**
     * Standard enrollment type code for manual teacher enrollment.
     */
    public static final String TYPE_MANUAL_TEACHER = "MANUAL_TEACHER";

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Course Cohort the student enrolled in. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** External identifier of the enrolled student. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Way in which the student joined the cohort.
     * Dynamic code from system_parameter.
     */
    @Column(name = "enrollment_type", nullable = false, length = MAX_ENROLLMENT_TYPE_LENGTH)
    private String enrollmentType;

    /** Moment the student requested the enrollment. */
    @Column(name = "enrolled_datetime", nullable = false)
    private LocalDateTime enrolledDatetime;

    /** Validation status of the enrollment. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = MAX_STATUS_LENGTH)
    private EnrollmentStatus status;

    /**
     * Academic outcome, only set once the cohort ends.
     * Dynamic code from system_parameter.
     */
    @Column(name = "final_academic_status", length = MAX_FINAL_ACADEMIC_STATUS_LENGTH)
    private String finalAcademicStatus;

    /**
     * Reason registered by the professor when resolving the request.
     */
    @Column(name = "decision_reason", length = MAX_DECISION_REASON_LENGTH)
    private String decisionReason;

    /**
     * Student number declared when enrolling. Lets a professor identify the
     * student on a pending request without knowing their internal UUID.
     * Null on enrollments created before this column existed.
     */
    @Column(name = "student_number", length = MAX_STUDENT_NUMBER_LENGTH)
    private String studentNumber;

    /**
     * Institutional email the users service reported when the student
     * registered. Null when the enrollment came from HTTP, which carries no
     * email, or was created before this column existed.
     */
    @Column(name = "institutional_email", length = MAX_INSTITUTIONAL_EMAIL_LENGTH)
    private String institutionalEmail;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this enrollment. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this enrollment. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Whether the enrollment is active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** Verifies all enrollment writes against the owning cohort. */
    @PreUpdate
    public void validateOrganization() {
        if (courseCohort != null && courseCohort.getOrganizationId() != null) {
            OrganizationScope.requireVisible(courseCohort.getOrganizationId());
        }
    }

    /**
     * Creates an active enrollment request for a student in a cohort.
     * @param cohort Course Cohort the student joins
     * @param student external student identifier
     * @param type way in which the student joined
     * @param enrollmentStatus initial validation status
     * @param userId authenticated user performing the request
     */
    public Enrollment(CourseCohort cohort, UUID student, String type,
                      EnrollmentStatus enrollmentStatus, UUID userId) {
        this.courseCohort = cohort;
        this.studentId = student;
        this.enrollmentType = type;
        this.status = enrollmentStatus;
        this.active = true;
        this.enrolledDatetime = LocalDateTime.now();
        this.createdDatetime = this.enrolledDatetime;
        this.lastUpdatedDatetime = this.enrolledDatetime;
        this.createdUser = userId;
        this.lastUpdatedUser = userId;
    }

    /**
     * Creates an automatically validated enrollment for a student
     * verified in the roster.
     * @param cohort Course Cohort
     * @param studentId external student identifier
     * @param studentNumber student number declared when enrolling
     * @return validated Enrollment instance
     */
    public static Enrollment createFromRoster(CourseCohort cohort, UUID studentId, String studentNumber) {
        Enrollment enrollment =
                new Enrollment(cohort, studentId, TYPE_ROSTER_MATCH, EnrollmentStatus.VALIDATED, studentId);
        enrollment.studentNumber = studentNumber;
        return enrollment;
    }

    /**
     * The legajo another service reported, as an enrollment can keep it.
     * @param reported legajo as received, may be null
     * @return the trimmed legajo, or null when it is blank or longer than the column
     */
    public static String acceptedStudentNumber(String reported) {
        if (reported == null || reported.isBlank()) {
            return null;
        }
        String trimmed = reported.trim();
        return trimmed.length() > MAX_STUDENT_NUMBER_LENGTH ? null : trimmed;
    }

    /**
     * Creates a pending exception enrollment for a student outside the roster.
     * @param cohort Course Cohort
     * @param studentId external student identifier
     * @param studentNumber student number declared when enrolling
     * @return pending Enrollment instance
     */
    public static Enrollment createPendingException(CourseCohort cohort, UUID studentId, String studentNumber) {
        Enrollment enrollment =
                new Enrollment(cohort, studentId, TYPE_INVITATION_CODE, EnrollmentStatus.PENDING, studentId);
        enrollment.studentNumber = studentNumber;
        return enrollment;
    }

    /**
     * JPA lifecycle callback executed before entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        validateOrganization();
        if (this.enrolledDatetime == null) {
            this.enrolledDatetime = LocalDateTime.now();
        }
        if (this.createdDatetime == null) {
            this.createdDatetime = this.enrolledDatetime;
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
        if (this.status == null) {
            this.status = EnrollmentStatus.PENDING;
        }
    }

    /**
     * Validates this enrollment by professor exception, keeping the trace of
     * who granted it, when, and why (RF-USR-05h). The type becomes
     * MANUAL_TEACHER because that is how the student now joins: it is what
     * STUDENT_ENROLLED announces to the users service.
     * @param reason mandatory justification written by the professor
     * @param professorId professor granting the exception
     */
    public void approveByException(String reason, UUID professorId) {
        this.enrollmentType = TYPE_MANUAL_TEACHER;
        resolve(EnrollmentStatus.VALIDATED, reason, professorId);
    }

    /**
     * Rejects this pending enrollment request, keeping the trace of who
     * rejected it, when, and why (RF-USR-05g).
     * @param reason mandatory justification written by the professor
     * @param professorId professor rejecting the request
     */
    public void reject(String reason, UUID professorId) {
        resolve(EnrollmentStatus.REJECTED, reason, professorId);
    }

    /**
     * Records the academic outcome of the student, keeping who set it and
     * when. Can be called again to correct it while the cohort is active.
     * @param academicStatus code from system_parameter FINAL_ACADEMIC_STATUS
     * @param userId user setting the outcome
     */
    public void recordFinalAcademicStatus(String academicStatus, UUID userId) {
        this.finalAcademicStatus = academicStatus;
        this.lastUpdatedUser = userId;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    private void resolve(EnrollmentStatus newStatus, String reason, UUID professorId) {
        this.status = newStatus;
        this.decisionReason = reason;
        this.lastUpdatedUser = professorId;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Marks this enrollment as inactive (soft delete).
     */
    public void deactivate() {
        this.active = false;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Withdraws this enrollment (US-10): it stays as an inactive row so the
     * history is kept, and the acting user is recorded as the last updater.
     * @param userId user performing the withdrawal
     */
    public void withdraw(UUID userId) {
        deactivate();
        this.lastUpdatedUser = userId;
    }
}
