package ar.edu.utn.frc.tup.p4.vpcr.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Persisted grade of a VPCR submission. */
@Entity
@Immutable
@Table(name = "vpcr_submission_grade",
        uniqueConstraints = @UniqueConstraint(name = "uq_vpcr_submission_grade_revision",
                columnNames = {"attempt_id", "revision"}),
        indexes = @Index(name = "ix_vpcr_submission_grade_attempt", columnList = "attempt_id"))
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewSubmissionGradeEntity {
    /** Source of a grade produced by the automatic matcher. */
    public static final String AUTOMATIC = "AUTOMATIC";
    /** Source of a grade entered by a teacher. */
    public static final String MANUAL = "MANUAL";

    /** Attempt identifier length. */
    private static final int ATTEMPT_ID_LENGTH = 36;
    /** Grade source length. */
    private static final int SOURCE_LENGTH = 16;
    /** Algorithm version length. */
    private static final int ALGORITHM_VERSION_LENGTH = 32;
    /** Teacher identifier length. */
    private static final int GRADED_BY_LENGTH = 128;
    /** Quality column precision. */
    private static final int QUALITY_PRECISION = 5;
    /** Quality column scale. */
    private static final int QUALITY_SCALE = 2;

    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Submission the grade belongs to. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_id", nullable = false)
    private ReviewSubmissionEntity submission;

    /** Attempt the grade belongs to. */
    @Column(name = "attempt_id", nullable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** Monotonic revision of the grade, starting at 1. */
    @Column(nullable = false)
    private Integer revision;

    /** Source of the grade: automatic or manual. */
    @Column(nullable = false, length = SOURCE_LENGTH)
    private String source;

    /** Automatic quality on the 0-100 scale. */
    @Column(nullable = false, precision = QUALITY_PRECISION, scale = QUALITY_SCALE)
    private BigDecimal quality;

    /** Version of the matching algorithm that produced the grade. */
    @Column(name = "algorithm_version", nullable = false, length = ALGORITHM_VERSION_LENGTH)
    private String algorithmVersion;

    /** Private matching detail, stored as JSON text. */
    @Column(columnDefinition = "TEXT")
    private String details;

    /** Moment the grade was produced. */
    @Column(name = "graded_at", nullable = false)
    private Instant gradedAt;

    /** Teacher who produced a manual grade, null for an automatic grade. */
    @Column(name = "graded_by", length = GRADED_BY_LENGTH)
    private String gradedBy;
}
