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
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Entity representing a content section belonging to a single course cohort.
 * A section is a container of ordered activities. Its visibility to students
 * is stored in the {@code settings} JSON document (never reusing the logical
 * delete flag {@code isActive}).
 */
@Entity
@Table(name = "course_section")
@Getter
@Setter
@NoArgsConstructor
public class CourseSection {

    /** Maximum allowed characters for the title column. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Settings key that holds the typed student visibility of the section. */
    public static final String VISIBLE_SETTING_KEY = "visible";

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort this section belongs to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** Parent section when this row is a subsection; null for a top-level section. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_section_id")
    private CourseSection parentSection;

    /** Section title shown to teachers and students. */
    @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
    private String title;

    /** Optional long description of the section. */
    @Column(name = "description")
    private String description;

    /** Zero-based position of the section within its cohort. */
    @Column(name = "order_index", nullable = false)
    private int orderIndex;

    /** Versioned editorial JSONB settings and the legacy visibility flag. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false)
    private Map<String, Object> settings = new HashMap<>();

    /** Optimistic concurrency token; independent of the JSON schema version. */
    @Version
    @Column(name = "revision", nullable = false)
    private long revision;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this section. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this section. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical delete flag; a section is active until it is dado de baja. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates a new active section placed at the given position. It is hidden
     * until {@link #setVisible(boolean)} makes it visible to students.
     * @param cohort cohort the section belongs to
     * @param sectionTitle section title
     * @param sectionDescription optional description
     * @param position zero-based position within the cohort
     */
    public CourseSection(CourseCohort cohort, String sectionTitle,
                         String sectionDescription, int position) {
        this.courseCohort = cohort;
        this.title = sectionTitle;
        this.description = sectionDescription;
        this.orderIndex = position;
        this.active = true;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
    }

    /**
     * Records the user that created the section as both creator and last
     * editor.
     * @param actor identifier of the creating user
     */
    public void markCreatedBy(UUID actor) {
        this.createdUser = actor;
        this.lastUpdatedUser = actor;
    }

    /**
     * JPA lifecycle callback executed before the entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
        if (this.settings == null) {
            this.settings = new HashMap<>();
        }
    }

    /**
     * Indicates whether the section is visible to students.
     *
     * @return true when the visibility flag stored in settings is true
     */
    public boolean isVisible() {
        Object value = this.settings == null ? null : this.settings.get(VISIBLE_SETTING_KEY);
        return Boolean.TRUE.equals(value);
    }

    /**
     * Sets the typed student visibility flag inside the settings document.
     *
     * @param visible whether the section is visible to students
     */
    public void setVisible(boolean visible) {
        if (this.settings == null) {
            this.settings = new HashMap<>();
        }
        this.settings.put(VISIBLE_SETTING_KEY, visible);
    }

    /**
     * Applies the logical delete (baja) preserving activities and history.
     *
     * @param actor identifier of the user performing the operation
     */
    public void deactivate(UUID actor) {
        this.active = false;
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * Records an update performed by the given actor.
     *
     * @param actor identifier of the user performing the update
     */
    public void touch(UUID actor) {
        this.lastUpdatedUser = actor;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }
}
