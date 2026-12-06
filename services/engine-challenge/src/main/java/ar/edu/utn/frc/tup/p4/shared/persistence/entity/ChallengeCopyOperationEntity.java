package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Journal of an accepted copy-to-cohort request: stable destination identity, origin
 * coordinates, idempotency scope and recovery state.
 */
@Entity
@Table(name = "challenge_copy_operation")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCopyOperationEntity {

    /** Operation identifier. */
    @Id
    private UUID id;

    /** Organization of the requester, where the copy lands. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** External idempotency key, unique per requesting person. */
    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    /** Requesting person identifier. */
    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;

    /** Stable destination challenge, reserved when the request is accepted. */
    @Column(name = "destination_challenge_id", nullable = false)
    private UUID destinationChallengeId;

    /** Course cohort the copy lands in. */
    @Column(name = "destination_course_cohort_id", nullable = false)
    private UUID destinationCourseCohortId;

    /** Origin challenge the copy is taken from. */
    @Column(name = "source_challenge_id", nullable = false)
    private UUID sourceChallengeId;

    /** Origin academic version number. */
    @Column(name = "source_version")
    private Integer sourceVersion;

    /** Author of the origin challenge, kept as provenance. */
    @Column(name = "source_author_id")
    private UUID sourceAuthorId;

    /** Current operation state. */
    @Enumerated(EnumType.STRING)
    private CopyOperationStatus status;

    /** Confirmed destination content identity, once known. */
    @Column(name = "destination_content_id")
    private String destinationContentId;

    /** Remote attempts so far, for backoff. */
    @Column(name = "retry_count", nullable = false)
    private Integer retryCount;

    /** Earliest instant for the next automatic retry. */
    @Column(name = "next_retry_at")
    private LocalDateTime nextRetryAt;

    /** Last sanitized failure, kept for diagnosis. */
    @Column(name = "last_error")
    private String lastError;

    /** Optimistic lock so replicas never finalize the same operation twice. */
    @Version
    private Integer version;

    /** Acceptance time. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Last transition time. */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
