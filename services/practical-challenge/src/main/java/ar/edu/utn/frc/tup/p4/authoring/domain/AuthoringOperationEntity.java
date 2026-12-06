package ar.edu.utn.frc.tup.p4.authoring.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Durable intent of a professor to obtain a change set for one challenge. It is
 * written before the LLM is called, so a Gateway or LLM outage never loses the
 * instruction, and it is the source of every authority check of the flow: the
 * teacher, the challenge and the persisted course cohort.
 */
@Entity
@Table(name = "authoring_operations")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AuthoringOperationEntity {

    /** Length of a UUID column. */
    private static final int UUID_LENGTH = 36;

    /** Length of an identifier column. */
    private static final int IDENTIFIER_LENGTH = 64;

    /** Length of a SHA-256 hex column. */
    private static final int HASH_LENGTH = 64;

    /** Length of an idempotency key column. */
    private static final int IDEMPOTENCY_KEY_LENGTH = 200;

    /** Length of a correlation request id column. */
    private static final int REQUEST_ID_LENGTH = 200;

    /** Length of a status column. */
    private static final int STATUS_LENGTH = 20;

    /** Operation identifier, a client-independent UUID. */
    @Id
    @Column(name = "id", nullable = false, updatable = false, length = UUID_LENGTH)
    private String id;

    /** Challenge the operation belongs to. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = UUID_LENGTH)
    private String challengeId;

    /** Professor that requested the operation, from the gateway identity. */
    @Column(name = "teacher_id", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String teacherId;

    /** Persisted cohort of the challenge, never the browser query. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false, length = UUID_LENGTH)
    private String courseCohortId;

    /** Idempotency key of the professor request. */
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = IDEMPOTENCY_KEY_LENGTH)
    private String idempotencyKey;

    /** Payload hash that detects key reuse. */
    @Column(name = "payload_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String payloadSha256;

    /** Challenge version commit the snapshot was read at. */
    @Column(name = "base_revision", nullable = false, updatable = false, length = HASH_LENGTH)
    private String baseRevision;

    /** Canonical hash of the snapshot manifest sent to the LLM. */
    @Column(name = "snapshot_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String snapshotSha256;

    /** Professor instruction, never returned by the read endpoints. */
    @Column(name = "instruction", nullable = false, updatable = false)
    private String instruction;

    /** Snapshot manifest sent to the LLM, as a JSON document. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "snapshot", nullable = false, updatable = false)
    private String snapshot;

    /** Lifecycle state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private AuthoringOperationStatus status;

    /** Durable request UUID returned by the LLM service. */
    @Column(name = "remote_request_id", length = IDENTIFIER_LENGTH)
    private String remoteRequestId;

    /** Number of dispatch attempts already made. */
    @Column(name = "dispatch_attempts", nullable = false)
    private int dispatchAttempts;

    /** Fencing token of the dispatcher run that holds the row. */
    @Setter(AccessLevel.PRIVATE)
    @Column(name = "dispatch_claim_token", length = UUID_LENGTH)
    private String dispatchClaimToken;

    /** Instant the dispatcher lease expires. */
    @Setter(AccessLevel.PRIVATE)
    @Column(name = "dispatch_claimed_until")
    private Instant dispatchClaimedUntil;

    /** Instant the next dispatch may start. */
    @Column(name = "next_dispatch_at", nullable = false)
    private Instant nextDispatchAt;

    /** Instant the next remote status poll may start. */
    @Setter(AccessLevel.PRIVATE)
    @Column(name = "next_poll_at")
    private Instant nextPollAt;

    /** Fencing token of the poller that holds the row. */
    @Setter(AccessLevel.PRIVATE)
    @Column(name = "poll_claim_token", length = UUID_LENGTH)
    private String pollClaimToken;

    /** Instant the poll lease expires. */
    @Setter(AccessLevel.PRIVATE)
    @Column(name = "poll_claimed_until")
    private Instant pollClaimedUntil;

    /** Instant the operation stops being dispatchable. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Safe error code exposed to the front. */
    @Setter(AccessLevel.PRIVATE)
    @Column(name = "error_code", length = IDENTIFIER_LENGTH)
    private String errorCode;

    /** Correlation request id propagated to the LLM service. */
    @Column(name = "request_id", nullable = false, length = REQUEST_ID_LENGTH)
    private String requestId;

    /** W3C trace context propagated to the LLM service. */
    @Column(name = "traceparent", nullable = false, length = IDENTIFIER_LENGTH)
    private String traceparent;

    /** Creation instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last transition instant. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Marks the operation accepted by the LLM service.
     * @param llmRequestId the durable request UUID returned by the LLM
     * @param now the transition instant
     * @param pollAt the first instant the remote status may be polled
     */
    public void markAccepted(String llmRequestId, Instant now, Instant pollAt) {
        this.status = AuthoringOperationStatus.ACCEPTED;
        this.remoteRequestId = llmRequestId;
        this.nextPollAt = pollAt;
        setDispatchClaimToken(null);
        setDispatchClaimedUntil(null);
        setPollClaimToken(null);
        setPollClaimedUntil(null);
        setErrorCode(null);
        this.updatedAt = now;
    }

    /**
     * Records that the LLM service is generating the change set.
     * @param now the transition instant
     * @param pollAt the next instant the remote status may be polled
     */
    public void markGenerating(Instant now, Instant pollAt) {
        this.status = AuthoringOperationStatus.GENERATING;
        this.nextPollAt = pollAt;
        setPollClaimToken(null);
        setPollClaimedUntil(null);
        this.updatedAt = now;
    }

    /**
     * Tells whether the operation is waiting for a change set to review.
     * @return true for ACCEPTED and GENERATING
     */
    public boolean awaitsChangeSet() {
        return status == AuthoringOperationStatus.ACCEPTED
                || status == AuthoringOperationStatus.GENERATING;
    }

    /**
     * Tells whether the recorded poll lease is still alive.
     * @param now the current instant
     * @return true when a poll lease exists and has not expired
     */
    public boolean hasLivePollLease(Instant now) {
        return pollClaimedUntil != null && pollClaimedUntil.isAfter(now);
    }

    /**
     * Marks the operation ready, after the validated proposal was stored.
     * @param now the transition instant
     */
    public void markReady(Instant now) {
        this.status = AuthoringOperationStatus.READY;
        setNextPollAt(null);
        setPollClaimToken(null);
        setPollClaimedUntil(null);
        setErrorCode(null);
        this.updatedAt = now;
    }

    /**
     * Marks the operation failed with a safe error code.
     * @param code the stable safe code
     * @param now the transition instant
     */
    public void markFailed(String code, Instant now) {
        this.status = AuthoringOperationStatus.FAILED;
        this.errorCode = code;
        setNextPollAt(null);
        setDispatchClaimToken(null);
        setDispatchClaimedUntil(null);
        setPollClaimToken(null);
        setPollClaimedUntil(null);
        this.updatedAt = now;
    }

    /**
     * Marks the operation expired.
     * @param now the transition instant
     */
    public void markExpired(Instant now) {
        this.status = AuthoringOperationStatus.EXPIRED;
        setErrorCode(null);
        setNextPollAt(null);
        setDispatchClaimToken(null);
        setDispatchClaimedUntil(null);
        setPollClaimToken(null);
        setPollClaimedUntil(null);
        this.updatedAt = now;
    }

    /**
     * Releases the dispatch lease and schedules a retry.
     * @param dispatchAt the instant the next dispatch may start
     * @param code safe failure code, or null
     * @param now the transition instant
     */
    public void scheduleDispatch(Instant dispatchAt, String code, Instant now) {
        this.nextDispatchAt = dispatchAt;
        this.errorCode = code;
        setDispatchClaimToken(null);
        setDispatchClaimedUntil(null);
        this.updatedAt = now;
    }

    /**
     * Records a successful dispatch attempt.
     * @param now the transition instant
     */
    public void countDispatchAttempt(Instant now) {
        this.dispatchAttempts++;
        this.updatedAt = now;
    }

    /**
     * Updates the instant of the next remote poll.
     * @param pollAt the next poll instant
     * @param now the transition instant
     */
    public void schedulePoll(Instant pollAt, Instant now) {
        this.nextPollAt = pollAt;
        setPollClaimToken(null);
        setPollClaimedUntil(null);
        this.updatedAt = now;
    }
}
