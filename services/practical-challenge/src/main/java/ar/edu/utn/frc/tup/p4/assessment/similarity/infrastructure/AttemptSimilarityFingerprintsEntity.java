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
import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_similarity_fingerprints} (V137); see {@link AttemptSimilarityJobEntity}
 * for why it exists.
 */
@Entity
@Table(name = "attempt_similarity_fingerprints")
@IdClass(AttemptSimilarityFingerprintsEntity.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class AttemptSimilarityFingerprintsEntity {

    /** Length of an attempt or variant identifier, as V137 declares it. */
    private static final int ID_LENGTH = 36;

    /** Length of the challenge identifier, as V137 declares it. */
    private static final int CHALLENGE_LENGTH = 255;

    /** Length of the algorithm version, as V137 declares it. */
    private static final int VERSION_LENGTH = 32;

    /** The attempt the fingerprints describe. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /** The algorithm that produced them. */
    @Id
    @Column(name = "algorithm_version", nullable = false, updatable = false, length = VERSION_LENGTH)
    private String algorithmVersion;

    /** Organization of the attempt, copied from its persisted row. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The challenge the student saw. */
    @Column(name = "challenge_id", nullable = false, length = CHALLENGE_LENGTH)
    private String challengeId;

    /** The variant row the attempt was drawn to. */
    @Column(name = "variant_id", nullable = false, length = ID_LENGTH)
    private String variantId;

    /** Tokens left after the starter was removed. */
    @Column(name = "effective_tokens", nullable = false)
    private int effectiveTokens;

    /** The fingerprint set as compact JSON. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "fingerprints", nullable = false)
    private String fingerprints;

    /** When they were computed. */
    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    /** Composite identifier. */
    @EqualsAndHashCode
    public static class Key implements Serializable {

        /** Serialization version. */
        private static final long serialVersionUID = 1L;

        /** The attempt. */
        private String attemptId;

        /** The algorithm version. */
        private String algorithmVersion;
    }
}
