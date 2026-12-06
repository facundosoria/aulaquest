package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

// Written only through the upserts of StudentLivesBalanceRepository, which
// keep the newest data; JPA reads it.
/**
 * Current lives of a student in a cohort, read from accounting-service (V51).
 */
@Entity
@Table(name = "student_lives_balance", schema = "reporting")
@IdClass(CohortStudentId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class StudentLivesBalance {

    /** Maximum character length of identifiers. */
    private static final int ID_LENGTH = 64;

    /** Maximum character length of the source. */
    private static final int SOURCE_LENGTH = 16;

    /** Course/cohort identifier. */
    @Id
    @Column(name = "course_id", nullable = false, length = ID_LENGTH)
    private String courseId;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, length = ID_LENGTH)
    private String studentId;

    /** Lives the student has now; null for NO_ACCOUNT and LOOKUP_FAILED. */
    @Column(name = "current_lives")
    private Integer currentLives;

    /** Where the values came from. */
    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = SOURCE_LENGTH)
    private LivesBalanceSource source;

    /** Instant the values hold at: event timestamp or T08 read. */
    @Column(name = "as_of", nullable = false)
    private OffsetDateTime asOf;

    /** Event that wrote the values; null for a seed. */
    @Column(name = "last_event_id", length = ID_LENGTH)
    private String lastEventId;

    /** Instant the row was last written. */
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}
