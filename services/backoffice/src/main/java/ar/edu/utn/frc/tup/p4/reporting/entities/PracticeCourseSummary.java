package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Attempt counts of one course, as Practicals (T05) answered them in its
 * course summary (tpi-practical-challenge#293). Counts only: no attempt, no
 * student and no instant of a submission. A refresh replaces the row.
 */
@Entity
@Table(name = "practice_course_summary", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PracticeCourseSummary {

    /** Maximum character length of the course identifier. */
    private static final int COURSE_ID_LENGTH = 64;

    /** Cohort the counts belong to. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false, length = COURSE_ID_LENGTH)
    private String courseId;

    /** Organization that owns the cohort. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Attempts opened in the course. */
    @Column(name = "attempts_total", nullable = false)
    private int attemptsTotal;

    /** Attempts already submitted. */
    @Column(name = "attempts_submitted", nullable = false)
    private int attemptsSubmitted;

    /** Attempts submitted after their deadline. */
    @Column(name = "attempts_late", nullable = false)
    private int attemptsLate;

    /** Moment Practicals answered these figures. */
    @Column(name = "synced_at", nullable = false)
    private OffsetDateTime syncedAt;
}
