package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Single-use, short-lived state that binds a GitHub App installation callback
 * to the cohort and actor that started the flow.
 */
@Entity
@Table(name = "cohort_git_installation_flow")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CohortGitInstallationFlow {

    /** Maximum allowed characters for the provider type column. */
    public static final int MAX_PROVIDER_TYPE_LENGTH = 50;

    /** Maximum allowed characters for the status column. */
    public static final int MAX_STATUS_LENGTH = 20;

    /** Length of a lowercase SHA-256 hash in hexadecimal characters. */
    public static final int STATE_HASH_LENGTH = 64;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohort the installation belongs to. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** User that started the installation flow. */
    @Column(name = "actor_user_id", nullable = false)
    private UUID actorUserId;

    /** Provider type the flow was issued for (always GITHUB). */
    @Column(name = "provider_type", nullable = false, length = MAX_PROVIDER_TYPE_LENGTH)
    private String providerType;

    /** SHA-256 hash of the raw state; the raw state is never persisted. */
    @Column(name = "state_hash", nullable = false, length = STATE_HASH_LENGTH, unique = true)
    private String stateHash;

    /** First installation ID submitted for verification; never a result. */
    @Column(name = "verification_installation_id")
    private Long verificationInstallationId;

    /** Current lifecycle status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = MAX_STATUS_LENGTH)
    private CohortGitInstallationFlowStatus status;

    /** Instant after which the state can no longer be consumed. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Instant the flow was consumed, or null while it is still usable. */
    @Column(name = "consumed_at")
    private Instant consumedAt;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private Instant createdDatetime;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private Instant lastUpdatedDatetime;

    /**
     * JPA lifecycle callback executed before the entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        Instant now = Instant.now();
        if (this.createdDatetime == null) {
            this.createdDatetime = now;
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
    }
}
