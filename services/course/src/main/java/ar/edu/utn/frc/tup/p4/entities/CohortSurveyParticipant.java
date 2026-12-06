package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Tracks student participation in a cohort survey to prevent duplicate submissions
 * and enforce the mandatory completion block, without linking to anonymous survey responses.
 */
@Entity
@Table(name = "cohort_survey_participant")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortSurveyParticipant {

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort survey completed by the student. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cohort_survey_id", nullable = false)
    private CohortSurvey cohortSurvey;

    /** Student identifier. Kept separate from responses to guarantee total anonymity. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Timestamp when the survey was completed. */
    @Column(name = "completed_at", nullable = false)
    private LocalDateTime completedAt;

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
     * Initializes default timestamps before persist.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
        if (this.completedAt == null) {
            this.completedAt = LocalDateTime.now();
        }
    }
}
