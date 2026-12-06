package ar.edu.utn.frc.tup.p4.engine.motor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_published_grades} (V85).
 *
 * <p>The application reads and writes the table with JDBC ({@link PublishedGradeStore} and the grade
 * adjustment repository), so this entity has no repository. It exists so that Hibernate creates the
 * table on H2 (dev and the in-memory tests, where Flyway is off) and so that {@code ddl-auto=validate}
 * accepts it on PostgreSQL. The checks and the backfill live only in V85.
 */
@Entity
@Table(name = "attempt_published_grades")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class AttemptPublishedGradeEntity {

    /** Precision of a grade, as V85 declares it. */
    private static final int QUALITY_PRECISION = 5;

    /** Decimal places of a grade, as V85 declares it. */
    private static final int QUALITY_SCALE = 2;

    /** Length of the attempt identifier, as V85 declares it. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of the announced status, as V85 declares it. */
    private static final int STATUS_LENGTH = 16;

    /** The announced attempt. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** The announced status, {@code COMPLETED} or {@code NO_COMPILE}. */
    @Column(name = "status", nullable = false, updatable = false, length = STATUS_LENGTH)
    private String status;

    /** The announced grade, 0.00 for {@code NO_COMPILE}. */
    @Column(name = "quality", nullable = false, precision = QUALITY_PRECISION, scale = QUALITY_SCALE,
            updatable = false)
    private BigDecimal quality;

    /** The announced correction, or null when the grade has no correction row. */
    @Column(name = "correction_id", updatable = false)
    private UUID correctionId;

    /** When the grade was announced. */
    @Column(name = "published_at", nullable = false, updatable = false)
    private Instant publishedAt;

    /** The announced global plan fact, or null when no fact was announced (V106). */
    @Column(name = "required_minimums_met", updatable = false)
    private Boolean requiredMinimumsMet;
}
