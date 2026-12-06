package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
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
 * Reusable evaluation survey template configured by administrators.
 */
@Entity
@Table(name = "survey_template")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SurveyTemplate {

    /** Maximum allowed characters for the title. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Display title of the template. */
    @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
    private String title;

    /** Optional description or instructions. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Whether this template is the system-wide active default for newly archived cohorts. */
    @Column(name = "is_system_default", nullable = false)
    private boolean systemDefault;

    /** Sections configured for this template. */
    @OneToMany(mappedBy = "surveyTemplate", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orderIndex ASC")
    @Builder.Default
    private List<SurveyTemplateSection> sections = new ArrayList<>();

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
        if (this.sections == null) {
            this.sections = new ArrayList<>();
        }
    }
}
