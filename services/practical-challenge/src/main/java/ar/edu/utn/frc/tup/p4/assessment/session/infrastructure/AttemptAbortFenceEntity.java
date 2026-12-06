package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Identity fence for attempt creation and absent-attempt abort identities; an
 * attempt row cannot represent an identity that failed before challenge
 * resolution. Keyed by organization and attempt id, it blocks late creates,
 * in-flight READY transitions and cross-organization overwrites, and stays
 * the lock target every later create/abort waits on, even after a restart.
 */
@Entity
@Table(name = "attempt_abort_fences", uniqueConstraints = @UniqueConstraint(name = "uq_attempt_abort_fence",
        columnNames = {"organization_id", "attempt_id"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AttemptAbortFenceEntity {

    /** Creation owns the identity but has not aborted it. */
    public static final String CREATING = "CREATING";

    /** The identity is durably terminal; no attempt row or repository may appear later. */
    public static final String ABORTED = "ABORTED";

    /** Maximum length of an attempt identifier. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of the state marker column. */
    private static final int STATE_LENGTH = 16;

    /** Maximum length of the abort key and reason columns. */
    private static final int CODE_LENGTH = 64;

    /** Maximum accepted diagnostic detail. */
    private static final int DETAIL_LENGTH = 500;

    /** Generated fence identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false)
    private UUID id;

    /** Authenticated service organization that owns this identity. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Attempt identity the Motor asked to create or abort. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** CREATING while creation owns the identity, ABORTED once the fence is terminal. */
    @Column(name = "state", nullable = false, length = STATE_LENGTH)
    private String state;

    /** First abort identity persisted for this fence; immutable once written. */
    @Column(name = "abort_key", length = CODE_LENGTH)
    private String abortKey;

    /** First abort reason persisted for this fence. */
    @Column(name = "reason", length = CODE_LENGTH)
    private String reason;

    /** Bounded diagnostic detail of the first abort. */
    @Column(name = "detail", length = DETAIL_LENGTH)
    private String detail;

    /** Instant the first abort was applied. */
    @Column(name = "aborted_at")
    private Instant abortedAt;

    /** Instant the fence row was reserved. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Tells whether creation must refuse this identity.
     * @return true once the fence is terminal, even before abort metadata
     */
    public boolean isAborted() {
        return ABORTED.equals(state);
    }

    /**
     * Persists the first abort identity exactly once.
     * @param key caller abort key to echo on the acknowledgement
     * @param abortReason stable technical reason
     * @param diagnosticDetail bounded diagnostic detail, may be null
     * @param now server instant of the abort
     */
    public void recordAbort(String key, String abortReason, String diagnosticDetail, Instant now) {
        if (abortKey != null) {
            throw new IllegalStateException("The abort identity of a fence is immutable");
        }
        if (key == null || key.isBlank() || abortReason == null || abortReason.isBlank() || now == null) {
            throw new IllegalArgumentException("The abort identity and reason are required");
        }
        this.abortKey = key;
        this.reason = abortReason;
        this.detail = diagnosticDetail;
        this.abortedAt = now;
        this.state = ABORTED;
    }
}
