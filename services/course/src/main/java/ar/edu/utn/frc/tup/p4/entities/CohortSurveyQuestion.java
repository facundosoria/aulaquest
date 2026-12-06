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
 * Question frozen within a cohort survey section.
 */
@Entity
@Table(name = "cohort_survey_question")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortSurveyQuestion {

    /** Maximum allowed characters for question type. */
    public static final int MAX_TYPE_LENGTH = 50;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Section owning this question. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cohort_survey_section_id", nullable = false)
    private CohortSurveySection section;

    /** Question statement or prompt text. */
    @Column(name = "question_text", nullable = false, columnDefinition = "TEXT")
    private String questionText;

    /** Scale or input format of the question. */
    @Enumerated(EnumType.STRING)
    @Column(name = "question_type", nullable = false, length = MAX_TYPE_LENGTH)
    private SurveyQuestionType questionType;

    /** Whether the question requires a response (or an explicit N/C option). */
    @Column(name = "is_required", nullable = false)
    @Builder.Default
    private boolean required = true;

    /** Order index within the section. */
    @Column(name = "order_index", nullable = false)
    private int orderIndex;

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
    }
}
