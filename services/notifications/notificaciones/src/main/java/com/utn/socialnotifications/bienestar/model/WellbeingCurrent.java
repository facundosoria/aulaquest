package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Running wellbeing result of a student in a course: the score, the state and the chosen message.
 *
 * <p>It always keeps the latest successful calculation, even after the course is archived: the read
 * API serves it as read-only history instead of recalculating.</p>
 */
@Entity
@Table(name = "wellbeing_current")
@IdClass(WellbeingCurrentId.class)
@SuppressWarnings("PMD.CommentSize")
public class WellbeingCurrent {

    /** Length of the state column. */
    private static final int STATE_LENGTH = 10;

    /** Length of the weakest component column. */
    private static final int WEAKEST_LENGTH = 24;

    /** Length of the message key column. */
    private static final int MESSAGE_KEY_LENGTH = 60;

    /** Length of the resolved message column. */
    private static final int MESSAGE_TEXT_LENGTH = 1000;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Course identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Final score, zero to one hundred. */
    @Column(name = "score", nullable = false)
    private int score;

    /** Resulting state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = STATE_LENGTH)
    private WellbeingState state;

    /** JSON array with the effective note and weight of every component. */
    @Column(name = "components", nullable = false, columnDefinition = "TEXT")
    private String components;

    /** Key of the lowest component; null when the student is balanced. */
    @Column(name = "weakest_component", length = WEAKEST_LENGTH)
    private String weakestComponent;

    /** Template key chosen for the profile message. */
    @Column(name = "message_key", length = MESSAGE_KEY_LENGTH)
    private String messageKey;

    /** Resolved message text shown in the profile. */
    @Column(name = "message_text", length = MESSAGE_TEXT_LENGTH)
    private String messageText;

    /** Configuration version used by the calculation. */
    @Column(name = "config_version", nullable = false)
    private long configVersion;

    /** Template version of the chosen message; null when there is none. */
    @Column(name = "template_version")
    private Integer templateVersion;

    /** Moment of the calculation. */
    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;

    /**
     * Required by JPA.
     */
    protected WellbeingCurrent() {
        // Required by JPA.
    }

    /**
     * Creates the running row from the first successful calculation.
     *
     * @param currentStudentId student identifier.
     * @param currentCourseId course identifier.
     * @param snapshot calculation result.
     */
    public WellbeingCurrent(final UUID currentStudentId, final UUID currentCourseId,
                            final WellbeingSnapshot snapshot) {
        this.studentId = Objects.requireNonNull(currentStudentId, "currentStudentId must not be null");
        this.courseId = Objects.requireNonNull(currentCourseId, "currentCourseId must not be null");
        apply(snapshot);
    }

    /**
     * Replaces the running row with a newer calculation.
     *
     * @param snapshot calculation result.
     */
    public final void apply(final WellbeingSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot must not be null");
        this.score = snapshot.score();
        this.state = snapshot.state();
        this.components = snapshot.components();
        this.weakestComponent = snapshot.weakestComponent();
        this.messageKey = snapshot.messageKey();
        this.messageText = snapshot.messageText();
        this.configVersion = snapshot.configVersion();
        this.templateVersion = snapshot.templateVersion();
        this.calculatedAt = snapshot.calculatedAt();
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
     * Gets the score.
     *
     * @return score, zero to one hundred.
     */
    public int getScore() {
        return score;
    }

    /**
     * Gets the state.
     *
     * @return state.
     */
    public WellbeingState getState() {
        return state;
    }

    /**
     * Gets the component JSON.
     *
     * @return JSON array with the effective note and weight of every component.
     */
    public String getComponents() {
        return components;
    }

    /**
     * Gets the lowest component key.
     *
     * @return component key or null when the student is balanced.
     */
    public String getWeakestComponent() {
        return weakestComponent;
    }

    /**
     * Gets the chosen template key.
     *
     * @return template key or null when no message was chosen.
     */
    public String getMessageKey() {
        return messageKey;
    }

    /**
     * Gets the resolved message text.
     *
     * @return message text or null when no message was chosen.
     */
    public String getMessageText() {
        return messageText;
    }

    /**
     * Gets the configuration version.
     *
     * @return version of the configuration used.
     */
    public long getConfigVersion() {
        return configVersion;
    }

    /**
     * Gets the template version of the message.
     *
     * @return template version or null when no message was chosen.
     */
    public Integer getTemplateVersion() {
        return templateVersion;
    }

    /**
     * Gets the calculation moment.
     *
     * @return calculation instant.
     */
    public Instant getCalculatedAt() {
        return calculatedAt;
    }
}
