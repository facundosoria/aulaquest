package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Student enrollment in a course roster from T02.
 */
@Entity
@Table(name = "cohort_roster", schema = "reporting")
@IdClass(CohortStudentId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CohortRoster {

    /** Maximum character length of identifiers. */
    private static final int ID_LENGTH = 64;

    /** Maximum character length of source identifier. */
    private static final int SOURCE_LENGTH = 32;

    /** Course/cohort identifier. */
    @Id
    @Column(name = "course_id", nullable = false, length = ID_LENGTH)
    private String courseId;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, length = ID_LENGTH)
    private String studentId;

    /** Organization that owns the course roster. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Timestamp when the student was enrolled in the course. */
    @Column(name = "enrolled_at", nullable = false)
    private OffsetDateTime enrolledAt;

    /** Origin system of the enrollment record (e.g. T02_SYNC). */
    @Column(name = "source", nullable = false, length = SOURCE_LENGTH)
    private String source;

    /**
     * Sets default UTC timestamp and source before persisting.
     */
    @PrePersist
    void prePersist() {
        if (enrolledAt == null) {
            enrolledAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
        if (source == null || source.isBlank()) {
            source = "T02_SYNC";
        }
    }

}
