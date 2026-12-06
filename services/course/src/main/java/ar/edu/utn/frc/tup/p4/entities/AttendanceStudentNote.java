package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** General note of the professors about the attendance of one student in a cohort, not about a class. */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "attendance_student_note",
        uniqueConstraints = @UniqueConstraint(columnNames = {"course_cohort_id", "student_id"}))
@Getter
@Setter
@NoArgsConstructor
public class AttendanceStudentNote extends AttendanceAudited {

    /** Longest note the professor can write. */
    public static final int MAX_LENGTH = 200;

    /** Cohort the note belongs to. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** User identifier of the student. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** The note. */
    @Column(name = "observation", nullable = false, length = MAX_LENGTH)
    private String observation;
}
