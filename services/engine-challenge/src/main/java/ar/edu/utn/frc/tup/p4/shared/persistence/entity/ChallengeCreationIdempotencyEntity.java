package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Idempotency claim and original response for challenge creation. */
// PMD CommentSize choca con Checkstyle, que exige un comentario por campo: se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "challenge_creation_idempotency")
@IdClass(ChallengeCreationIdempotencyId.class)
@Getter
@Setter
@NoArgsConstructor
public class ChallengeCreationIdempotencyEntity {
    /** Longest idempotency key the column holds. */
    private static final int KEY_LENGTH = 128;
    /** Length of a hexadecimal SHA-256 digest. */
    private static final int FINGERPRINT_LENGTH = 64;

    /** Organization of the author; part of the identity so keys never cross organizations. */
    @Id
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Author the key belongs to; part of the identity so two authors can reuse the same key. */
    @Id
    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    /** Key the client sent. */
    @Id
    @Column(name = "idempotency_key", nullable = false, length = KEY_LENGTH)
    private String idempotencyKey;

    /** Digest of the request the key was first used with. */
    @Column(name = "request_fingerprint", nullable = false, length = FINGERPRINT_LENGTH)
    private String requestFingerprint;

    /** Challenge the first request created; empty until that creation finishes. */
    @Column(name = "challenge_id")
    private UUID challengeId;

    /** Response of the first request, returned as it was on every replay. */
    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    /** When the key was claimed; set by the database. */
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
