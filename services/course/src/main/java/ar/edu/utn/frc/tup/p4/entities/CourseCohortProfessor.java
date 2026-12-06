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
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing the assignment of a professor
 * to a course cohort with a specific role.
 */
@Entity
@Table(name = "course_cohort_professor")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CourseCohortProfessor {

    /** Maximum allowed characters for the role column. */
    public static final int MAX_ROLE_LENGTH = 20;

    /** Maximum allowed characters for the institutional email. */
    public static final int MAX_INSTITUTIONAL_EMAIL_LENGTH = 150;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Assigned cohort. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** External identifier of the professor. */
    @Column(name = "professor_id", nullable = false)
    private UUID professorId;

    /** Role assigned to the professor in this cohort. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = MAX_ROLE_LENGTH)
    private CohortProfessorRole role;

    /** Institutional email reported by users service or assignment. */
    @Column(name = "institutional_email", length = MAX_INSTITUTIONAL_EMAIL_LENGTH)
    private String institutionalEmail;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this assignment. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this assignment. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Whether the assignment is active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates an active professor assignment for a cohort.
     *
     * @param cohort assigned cohort
     * @param assignedProfessorId external professor identifier
     * @param professorRole assigned role
     */
    public CourseCohortProfessor(CourseCohort cohort, UUID assignedProfessorId,
                                 CohortProfessorRole professorRole) {
        this(cohort, assignedProfessorId, professorRole, null);
    }

    /**
     * Creates an active professor assignment for a cohort with institutional email.
     *
     * @param cohort assigned cohort
     * @param assignedProfessorId external professor identifier
     * @param professorRole assigned role
     * @param email institutional email of the professor
     */
    public CourseCohortProfessor(CourseCohort cohort, UUID assignedProfessorId,
                                 CohortProfessorRole professorRole, String email) {
        this.courseCohort = cohort;
        this.professorId = assignedProfessorId;
        this.role = professorRole;
        this.institutionalEmail = email;
        this.active = true;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
    }

    /**
     * JPA lifecycle callback executed before entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
    }
}
