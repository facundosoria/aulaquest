package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Entity representing a specific execution/instance (cohort) of a course base.
 */
@Entity
@Table(name = "course_cohort")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CourseCohort {

    /** Maximum allowed characters for the invitation code. */
    public static final int MAX_INVITATION_CODE_LENGTH = 50;

    /** Maximum allowed characters for the status column. */
    public static final int MAX_STATUS_LENGTH = 20;

    /** Maximum allowed characters for the calibration status column. */
    public static final int MAX_CALIBRATION_STATUS_LENGTH = 20;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Course base definition this cohort belongs to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_base_id", nullable = false)
    private CourseBase courseBase;

    /** Origin cohort from which this cohort was cloned (optional). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_origin_id")
    private CourseCohort origin;

    /**
     * Survey template assigned to this cohort.
     * Defaults to system default if null.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "survey_template_id")
    private SurveyTemplate surveyTemplate;

    /** Optional invitation code for enrollment. Null while in DRAFT. */
    @Column(name = "invitation_code", length = MAX_INVITATION_CODE_LENGTH)
    private String invitationCode;

    /** Lifecycle status of the cohort. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = MAX_STATUS_LENGTH)
    private CohortStatus status;

    /** Current status of the LLM calibration required for activation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "calibration_status", nullable = false,
            length = MAX_CALIBRATION_STATUS_LENGTH)
    private CalibrationStatus calibrationStatus;

    /** Whether the cohort uses AI features. Starts disabled until calibration. */
    @Column(name = "ai_enabled", nullable = false)
    private boolean aiEnabled;

    /**
     * Whether course authoring is enabled for this cohort. Starts disabled and
     * is an independent preference: AI can stay off while authoring is true.
     */
    @Column(name = "authoring_enabled", nullable = false)
    private boolean authoringEnabled;

    /** Last calibration activation projected from LLM Evaluation. */
    @Column(name = "calibration_activation_id")
    private UUID calibrationActivationId;

    /** Moment of the last calibration event applied, used to discard stale ones. */
    @Column(name = "calibration_event_at")
    private Instant calibrationEventAt;

    /** Last time the active calibration was checked against LLM Evaluation. */
    @Column(name = "calibration_checked_at")
    private Instant calibrationCheckedAt;

    /** Moment the teacher asked for AI while the cohort had no active calibration. */
    @Column(name = "ai_requested_at")
    private Instant aiRequestedAt;

    /** Teacher who asked for AI, kept for auditing. */
    @Column(name = "ai_requested_by")
    private UUID aiRequestedBy;

    /** Scheduled start date. */
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    /** Scheduled end date. */
    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    /** Extensible cohort configuration stored as JSONB. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false)
    @Builder.Default
    private Map<String, Object> settings = new HashMap<>();

    /** Optimistic concurrency revision for the cohort COURSE parameters. */
    @Column(name = "course_parameters_revision", nullable = false)
    private long courseParametersRevision;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this cohort. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this cohort. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Whether the cohort is active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** Professors assigned to this cohort. */
    @OneToMany(mappedBy = "courseCohort", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CourseCohortProfessor> professors;

    /**
     * Creates a new Course Cohort in DRAFT status.
     *
     * @param base Course Base definition
     * @param start scheduled start date
     * @param end scheduled end date
     */
    public CourseCohort(CourseBase base, LocalDate start, LocalDate end) {
        this.courseBase = base;
        this.startDate = start;
        this.endDate = end;
        this.status = CohortStatus.DRAFT;
        this.calibrationStatus = CalibrationStatus.PENDING;
        this.aiEnabled = false;
        this.authoringEnabled = false;
        this.active = true;
        this.professors = new ArrayList<>();
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
    }

    /**
     * JPA lifecycle callback executed before entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        if (courseBase != null && courseBase.getOrganizationId() != null) {
            OrganizationScope.requireVisible(courseBase.getOrganizationId());
        }
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
        if (this.status == null) {
            this.status = CohortStatus.DRAFT;
        }
        if (this.calibrationStatus == null) {
            this.calibrationStatus = CalibrationStatus.PENDING;
        }
        if (this.professors == null) {
            this.professors = new ArrayList<>();
        }
        if (this.settings == null) {
            this.settings = new HashMap<>();
        }
    }

    /** A cohort always inherits its organization's identity from its Course Base.
     * @return owning organization identifier
     */
    public UUID getOrganizationId() {
        return courseBase != null ? courseBase.getOrganizationId() : null;
    }

    /** Prevents cross-organization updates even when a caller holds an entity. */
    @PreUpdate
    public void validateOrganization() {
        UUID orgId = getOrganizationId();
        if (orgId != null) {
            OrganizationScope.requireVisible(orgId);
        }
    }

    /**
     * Assigns a professor with a given role to this cohort.
     *
     * @param professorId external identifier of the professor
     * @param role assigned role
     */
    public void addProfessor(UUID professorId, CohortProfessorRole role) {
        addProfessor(professorId, role, null);
    }

    /**
     * Assigns a professor with a given role and institutional email to this cohort.
     *
     * @param professorId external identifier of the professor
     * @param role assigned role
     * @param email institutional email of the professor
     */
    public void addProfessor(UUID professorId, CohortProfessorRole role, String email) {
        if (this.professors == null) {
            this.professors = new ArrayList<>();
        }
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .courseCohort(this)
                .professorId(professorId)
                .role(role)
                .institutionalEmail(email)
                .active(true)
                .build();
        this.professors.add(assignment);
    }

    /**
     * Marks this Course Cohort as inactive (soft delete).
     */
    public void deactivate() {
        this.active = false;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Marks this Course Cohort as active.
     */
    public void activate() {
        this.active = true;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }
}
