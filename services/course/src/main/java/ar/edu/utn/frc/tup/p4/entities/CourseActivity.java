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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Evaluable activity belonging to a course section (and, through it, to a
 * cohort). For a QUIZ, the question definition, the answer keys and the
 * student visibility are stored in the {@code settings} JSON document; the
 * logical delete flag {@code isActive} is never reused as visibility.
 */
@Entity
@Table(name = "course_activity")
@Getter
@Setter
@NoArgsConstructor
public class CourseActivity {

    /** Maximum allowed characters for the title column. */
    public static final int MAX_TITLE_LENGTH = 200;

    /** Maximum allowed characters for the description. */
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    /** Maximum allowed characters for the activity type column. */
    public static final int MAX_ACTIVITY_TYPE_LENGTH = 50;

    /** Maximum allowed characters for the completion tracking mode column. */
    public static final int MAX_COMPLETION_MODE_LENGTH = 30;

    /** Settings key that holds the typed student visibility of the activity. */
    public static final String VISIBLE_SETTING_KEY = "visible";

    /** Settings key of the quiz flag that blocks archiving the cohort. */
    public static final String BLOCKING_SETTING_KEY = "blocking";

    /** Settings key that holds the quiz questions, options and answer keys. */
    public static final String QUESTIONS_SETTING_KEY = "questions";

    /** Completion mode of a quiz: it completes automatically on submission. */
    public static final String AUTO_COMPLETION_MODE = "AUTO_REQUIREMENTS";

    /** Version assigned to the first definition of the questions. */
    public static final int INITIAL_CONTENT_VERSION = 1;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Section this activity belongs to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_section_id", nullable = false)
    private CourseSection courseSection;

    /** Activity title shown to teachers and students. */
    @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
    private String title;

    /** Optional description of the activity. */
    @Column(name = "html_description", length = MAX_DESCRIPTION_LENGTH)
    private String description;

    /** Catalog type of the activity. */
    @Enumerated(EnumType.STRING)
    @Column(name = "activity_type", nullable = false, length = MAX_ACTIVITY_TYPE_LENGTH)
    private ActivityType activityType;

    /** How the completion of the activity is tracked. */
    @Column(name = "completion_tracking_mode", nullable = false, length = MAX_COMPLETION_MODE_LENGTH)
    private String completionTrackingMode;

    /** Zero-based position of the activity within its section. */
    @Column(name = "order_index", nullable = false)
    private int orderIndex;

    /** Version of the questions, options and keys; bumps on every change. */
    @Column(name = "content_version", nullable = false)
    private int contentVersion;

    /** Extensible configuration stored as JSONB (visibility and questions). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false)
    private Map<String, Object> settings = new HashMap<>();

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this activity. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this activity. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Logical delete flag; an activity is active until it is dado de baja. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates a new active, hidden QUIZ placed at the given position.
     * @param section section the quiz belongs to
     * @param quizTitle quiz title
     * @param quizDescription optional description
     * @param position zero-based position within the section
     * @param questions questions with their answer keys
     */
    public CourseActivity(CourseSection section, String quizTitle, String quizDescription,
                          int position, List<QuizQuestion> questions) {
        this.courseSection = section;
        this.title = quizTitle;
        this.description = quizDescription;
        this.orderIndex = position;
        this.activityType = ActivityType.QUIZ;
        this.completionTrackingMode = AUTO_COMPLETION_MODE;
        this.contentVersion = INITIAL_CONTENT_VERSION;
        this.active = true;
        this.createdDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = this.createdDatetime;
        this.settings.put(VISIBLE_SETTING_KEY, false);
        this.settings.put(QUESTIONS_SETTING_KEY, serialize(questions));
    }

    /**
     * Records the user that created the activity as both creator and last editor.
     *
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
        if (this.completionTrackingMode == null) {
            this.completionTrackingMode = AUTO_COMPLETION_MODE;
        }
        if (this.contentVersion < INITIAL_CONTENT_VERSION) {
            this.contentVersion = INITIAL_CONTENT_VERSION;
        }
    }

    /**
     * Indicates whether the activity is visible to students.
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
     * @param visible whether the activity is visible to students
     */
    public void setVisible(boolean visible) {
        Map<String, Object> updated = copySettings();
        updated.put(VISIBLE_SETTING_KEY, visible);
        this.settings = updated;
    }

    /**
     * Indicates whether the cohort cannot be archived while a student with a
     * valid enrollment has not submitted this quiz.
     *
     * @return true when the blocking flag stored in settings is true
     */
    public boolean isBlocking() {
        Object value = this.settings == null ? null : this.settings.get(BLOCKING_SETTING_KEY);
        return Boolean.TRUE.equals(value);
    }

    /**
     * Sets the blocking flag inside the settings document.
     *
     * @param blocking whether missing submissions block archiving the cohort
     */
    public void setBlocking(boolean blocking) {
        Map<String, Object> updated = copySettings();
        updated.put(BLOCKING_SETTING_KEY, blocking);
        this.settings = updated;
    }

    /**
     * Indicates whether students can see the activity: the activity and its
     * section must be both active and visible.
     *
     * @return true when the activity is visible to enrolled students
     */
    public boolean isVisibleToStudents() {
        return active && isVisible() && courseSection != null
                && courseSection.isActive() && courseSection.isVisible();
    }

    /**
     * Returns the questions of the quiz, including the answer keys.
     *
     * @return ordered questions, empty when the activity has none
     */
    public List<QuizQuestion> getQuestions() {
        Object raw = this.settings == null ? null : this.settings.get(QUESTIONS_SETTING_KEY);
        List<QuizQuestion> questions = new ArrayList<>();
        if (raw instanceof List<?> rawQuestions) {
            for (Object rawQuestion : rawQuestions) {
                if (rawQuestion instanceof Map<?, ?> questionMap) {
                    questions.add(QuizQuestion.fromSettings(questionMap));
                }
            }
        }
        return questions;
    }

    /**
     * Replaces the questions and bumps the content version, so submissions
     * made against the previous questions are detected as outdated.
     *
     * @param questions new questions with their answer keys
     */
    public void replaceQuestions(List<QuizQuestion> questions) {
        Map<String, Object> updated = copySettings();
        updated.put(QUESTIONS_SETTING_KEY, serialize(questions));
        this.settings = updated;
        this.contentVersion = this.contentVersion + 1;
    }

    /**
     * Returns the number of questions, which is also the total of points.
     *
     * @return number of questions of the quiz
     */
    public int getQuestionCount() {
        return getQuestions().size();
    }

    /**
     * Grades a set of answers with the fixed scoring rule: 1 point for each
     * correct answer and 0 for a wrong or missing one.
     *
     * @param answers chosen option keyed by question identifier
     * @return obtained points
     */
    public int grade(Map<UUID, UUID> answers) {
        int score = 0;
        for (QuizQuestion question : getQuestions()) {
            if (question.isCorrect(answers.get(question.id()))) {
                score++;
            }
        }
        return score;
    }

    /**
     * Applies the logical delete (baja) preserving submissions and grades.
     *
     * @param actor identifier of the user performing the operation
     */
    public void deactivate(UUID actor) {
        this.active = false;
        touch(actor);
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

    private Map<String, Object> copySettings() {
        return this.settings == null ? new HashMap<>() : new HashMap<>(this.settings);
    }

    private static List<Map<String, Object>> serialize(List<QuizQuestion> questions) {
        return questions.stream().map(QuizQuestion::toSettings).toList();
    }
}
