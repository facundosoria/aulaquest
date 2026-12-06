package ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Build state of the toolchain layers of one practical challenge for the microVM guest. The row follows the
 * challenge's template commit: when the commit moves, the challenge is buildable again.
 */
@Entity
@Table(name = "challenge_stack_layer")
@Getter
@Setter
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeStackLayerEntity {

    /** Error text kept, at most, so a long build log never overflows the column. */
    public static final int ERROR_LENGTH = 500;

    /** Length of a challenge id. */
    private static final int ID_LENGTH = 36;

    /** Length of a commit sha column (SHA-1 or SHA-256 in hex). */
    private static final int SHA_LENGTH = 64;

    /** Length of the state column. */
    private static final int STATE_LENGTH = 16;

    /** Length of a claim token (a UUID, with room to spare). */
    private static final int TOKEN_LENGTH = 64;

    /** The practical challenge. */
    @Id
    @Column(name = "practical_challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** Commit the current or last build worked on. */
    @Column(name = "commit_sha", nullable = false, length = SHA_LENGTH)
    private String commitSha;

    /** Commit whose layers are published, or null before the first successful build. */
    @Column(name = "built_commit_sha", length = SHA_LENGTH)
    private String builtCommitSha;

    /** Where the build of {@link #commitSha} stands. */
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = STATE_LENGTH)
    private ChallengeStackLayerState state;

    /** Token of the worker that holds the build. */
    @Column(name = "claim_token", length = TOKEN_LENGTH)
    private String claimToken;

    /** Until when the worker holds the build; after it, another worker may take it. */
    @Column(name = "lease_until")
    private Instant leaseUntil;

    /** Failed builds of {@link #commitSha}. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Last failure, shortened to {@link #ERROR_LENGTH}. */
    @Column(name = "error", length = ERROR_LENGTH)
    private String error;

    /** Last change. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic lock: two workers never claim the same build. */
    @Version
    @Column(name = "row_version", nullable = false)
    private Long rowVersion;
}
