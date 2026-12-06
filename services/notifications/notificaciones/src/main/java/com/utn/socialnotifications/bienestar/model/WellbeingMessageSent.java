package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Memory of a profile message already shown, used to rotate variants and to cap frequency.
 */
@Entity
@Table(name = "wellbeing_messages_sent")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingMessageSent {

    /** Length of the template key column. */
    private static final int TEMPLATE_KEY_LENGTH = 60;

    /** Sequence-backed row identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    /** Student identifier. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Template key that was shown. */
    @Column(name = "template_key", nullable = false, updatable = false, length = TEMPLATE_KEY_LENGTH)
    private String templateKey;

    /** Variant that was shown. */
    @Column(name = "variant", nullable = false, updatable = false)
    private Integer variant;

    /** Moment it was shown. */
    @Column(name = "shown_at", nullable = false, updatable = false)
    private Instant shownAt;

    /**
     * Required by JPA.
     */
    protected WellbeingMessageSent() {
        // Required by JPA.
    }

    /**
     * Records a shown message.
     *
     * @param sentStudentId student identifier.
     * @param sentCourseId course identifier.
     * @param sentTemplateKey template key shown.
     * @param sentVariant variant shown.
     * @param seenAt moment it was shown.
     */
    public WellbeingMessageSent(final UUID sentStudentId, final UUID sentCourseId,
                                final String sentTemplateKey, final Integer sentVariant,
                                final Instant seenAt) {
        this.studentId = Objects.requireNonNull(sentStudentId, "sentStudentId must not be null");
        this.courseId = Objects.requireNonNull(sentCourseId, "sentCourseId must not be null");
        this.templateKey = Objects.requireNonNull(sentTemplateKey, "sentTemplateKey must not be null");
        this.variant = Objects.requireNonNull(sentVariant, "sentVariant must not be null");
        this.shownAt = Objects.requireNonNull(seenAt, "seenAt must not be null");
    }

    /**
     * Gets the row identifier.
     *
     * @return identifier.
     */
    public Long getId() {
        return id;
    }

    /**
     * Gets the student identifier.
     *
     * @return student identifier.
     */
    public UUID getStudentId() {
        return studentId;
    }

    /**
     * Gets the course identifier.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the template key shown.
     *
     * @return template key.
     */
    public String getTemplateKey() {
        return templateKey;
    }

    /**
     * Gets the variant shown.
     *
     * @return variant.
     */
    public Integer getVariant() {
        return variant;
    }

    /**
     * Gets the moment it was shown.
     *
     * @return shown instant.
     */
    public Instant getShownAt() {
        return shownAt;
    }
}
