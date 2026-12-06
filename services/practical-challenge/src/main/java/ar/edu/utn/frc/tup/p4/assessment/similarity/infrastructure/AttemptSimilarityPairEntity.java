package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_similarity_pairs} (V137); see {@link AttemptSimilarityJobEntity} for why it
 * exists. {@code attempt_a_id < attempt_b_id} is enforced by a check of the migration.
 */
@Entity
@Table(name = "attempt_similarity_pairs")
@IdClass(AttemptSimilarityPairEntity.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class AttemptSimilarityPairEntity {

    /** Length of an attempt or variant identifier, as V137 declares it. */
    private static final int ID_LENGTH = 36;

    /** Length of the challenge identifier, as V137 declares it. */
    private static final int CHALLENGE_LENGTH = 255;

    /** Length of the algorithm version, as V137 declares it. */
    private static final int VERSION_LENGTH = 32;

    /** Precision of the score, as V137 declares it. */
    private static final int SCORE_PRECISION = 5;

    /** Scale of the score, as V137 declares it. */
    private static final int SCORE_SCALE = 4;

    /** Organization of both attempts, copied from their persisted rows. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The challenge the students saw. */
    @Column(name = "challenge_id", nullable = false, length = CHALLENGE_LENGTH)
    private String challengeId;

    /** The variant row both attempts were drawn to. */
    @Column(name = "variant_id", nullable = false, length = ID_LENGTH)
    private String variantId;

    /** The smaller attempt id of the pair. */
    @Id
    @Column(name = "attempt_a_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptAId;

    /** The larger attempt id of the pair. */
    @Id
    @Column(name = "attempt_b_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptBId;

    /** Similarity between 0 and 1. */
    @Column(name = "score", nullable = false, precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal score;

    /** The matched fragments with their lines and a bounded snippet of each side. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "matched_fragments", nullable = false)
    private String matchedFragments;

    /** The algorithm that produced the pair. */
    @Id
    @Column(name = "algorithm_version", nullable = false, updatable = false, length = VERSION_LENGTH)
    private String algorithmVersion;

    /** When the pair was computed. */
    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    /** Composite identifier. */
    @EqualsAndHashCode
    public static class Key implements Serializable {

        /** Serialization version. */
        private static final long serialVersionUID = 1L;

        /** The smaller attempt id. */
        private String attemptAId;

        /** The larger attempt id. */
        private String attemptBId;

        /** The algorithm version. */
        private String algorithmVersion;
    }
}
