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
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Individual anonymous answer belonging to a survey submission envelope.
 */
@Entity
@Table(name = "cohort_survey_answer")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortSurveyAnswer {

    /** Maximum allowed characters for the selected option. */
    public static final int MAX_OPTION_LENGTH = 100;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Submission envelope owning this answer. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "submission_id", nullable = false)
    private CohortSurveySubmission submission;

    /** Question being answered. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "question_id", nullable = false)
    private CohortSurveyQuestion question;

    /** Target professor evaluated, if the question belongs to a PER_PROFESSOR section. Null otherwise. */
    @Column(name = "target_professor_id")
    private UUID targetProfessorId;

    /** Standard option selected (e.g., EXCELENTE, MUY_BUENO, BUENO, REGULAR, MALO, NO_CONTESTA). */
    @Column(name = "selected_option", length = MAX_OPTION_LENGTH)
    private String selectedOption;

    /** Numeric score, if the question is an NPS (1-10) or numeric scale. */
    @Column(name = "numeric_value")
    private Integer numericValue;

    /** Free text response, if the question is open-ended. */
    @Column(name = "text_value", columnDefinition = "TEXT")
    private String textValue;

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
            this.createdDatetime = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS);
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
    }
}
