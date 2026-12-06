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
 * Section grouping questions within an academic evaluation survey template.
 */
@Entity
@Table(name = "survey_template_section")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SurveyTemplateSection {

    /** Maximum allowed characters for the title. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Maximum allowed characters for section type. */
    public static final int MAX_TYPE_LENGTH = 50;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Survey template owning this section. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id", nullable = false)
    private SurveyTemplate surveyTemplate;

    /** Title of the section (e.g., "1. SOBRE LA ASIGNATURA"). */
    @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
    private String title;

    /** Optional section description or guidance instructions. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Section categorization and evaluation target. */
    @Enumerated(EnumType.STRING)
    @Column(name = "section_type", nullable = false, length = MAX_TYPE_LENGTH)
    private SurveySectionType sectionType;

    /** Order index within the survey template. */
    @Column(name = "order_index", nullable = false)
    private int orderIndex;

    /** Questions belonging to this section. */
    @OneToMany(mappedBy = "section", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orderIndex ASC")
    @Builder.Default
    private List<SurveyTemplateQuestion> questions = new ArrayList<>();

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
        if (this.questions == null) {
            this.questions = new ArrayList<>();
        }
    }
}
