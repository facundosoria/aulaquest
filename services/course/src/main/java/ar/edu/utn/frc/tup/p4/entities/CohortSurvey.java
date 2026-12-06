package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Frozen survey instance bound to an archived course cohort.
 */
@Entity
@Table(name = "cohort_survey")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortSurvey {

    /** Maximum allowed characters for the title. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Associated archived cohort. */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** Original template used as the basis for this survey instance. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "survey_template_id")
    private SurveyTemplate surveyTemplate;

    /** Title frozen from template. */
    @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
    private String title;

    /** Description frozen from template. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Moment when the cohort was formally archived and this survey was activated. */
    @Column(name = "archived_at", nullable = false)
    private LocalDateTime archivedAt;

    /** Moment when the survey was formally closed. Null while open. */
    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    /** Frozen sections for this cohort survey. */
    @OneToMany(mappedBy = "cohortSurvey", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orderIndex ASC")
    @Builder.Default
    private List<CohortSurveySection> sections = new ArrayList<>();

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** User who created this record. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** User who last updated this record. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical deletion flag. */
    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;

    /**
     * Checks whether the survey has been closed.
     *
     * @return true if the survey is closed
     */
    public boolean isClosed() {
        return this.closedAt != null;
    }

    /**
     * Initializes default timestamps and collections before persist.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
        if (this.archivedAt == null) {
            this.archivedAt = LocalDateTime.now();
        }
        if (this.sections == null) {
            this.sections = new ArrayList<>();
        }
    }
}
