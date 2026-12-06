package com.utn.socialnotifications.chat.roster;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * One student enrolled in one cohort, with the phase chat last heard.
 */
@Entity
@Table(name = "chat_course_roster")
@IdClass(CourseRosterId.class)
public class CourseRosterEntry {

    /** Phase column length. */
    private static final int PHASE_LENGTH = 16;

    /** Cohort identifier. */
    @Id
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Whether this enrollment still legitimizes a private chat. */
    @Enumerated(EnumType.STRING)
    @Column(name = "phase", nullable = false, length = PHASE_LENGTH)
    private RosterPhase phase;

    /**
     * Required by JPA.
     */
    protected CourseRosterEntry() {
        // Required by JPA.
    }

    /**
     * Creates a row.
     *
     * @param cohortId cohort.
     * @param enrolledStudentId student.
     * @param rosterPhase phase to store.
     */
    public CourseRosterEntry(final UUID cohortId, final UUID enrolledStudentId, final RosterPhase rosterPhase) {
        this.courseCohortId = cohortId;
        this.studentId = enrolledStudentId;
        this.phase = rosterPhase;
    }

    /**
     * Gets the cohort.
     *
     * @return cohort identifier.
     */
    public UUID getCourseCohortId() {
        return courseCohortId;
    }

    /**
     * Gets the student.
     *
     * @return student identifier.
     */
    public UUID getStudentId() {
        return studentId;
    }

    /**
     * Gets the phase.
     *
     * @return stored phase.
     */
    public RosterPhase getPhase() {
        return phase;
    }

    /**
     * Replaces the phase. An enrollment event does not insert a second row.
     *
     * @param rosterPhase phase to store.
     */
    public void setPhase(final RosterPhase rosterPhase) {
        this.phase = rosterPhase;
    }
}
