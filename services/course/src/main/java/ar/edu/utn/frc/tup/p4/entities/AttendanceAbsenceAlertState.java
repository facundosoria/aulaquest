package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** Whether a student is already on absence alert in a cohort, so the alert is sent once per entry. */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "attendance_absence_alert_state",
        uniqueConstraints = @UniqueConstraint(columnNames = {"course_cohort_id", "student_id"}))
@Getter
@Setter
@NoArgsConstructor
public class AttendanceAbsenceAlertState extends AttendanceAudited {

    /** Cohort the state belongs to. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** User identifier of the student. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** True while the student is on alert. */
    @Column(name = "flagged", nullable = false)
    private boolean flagged;

    /** When the student was last told about the alert. */
    @Column(name = "notified_at")
    private LocalDateTime notifiedAt;
}
