package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * An assessment session: the trusted link between one attempt, one student and one
 * device (SES-002), and the attempt is a plain column with no relation to its entity.
 *
 * <p>The state changes through domain methods that never leave a terminal state.
 * It implements {@link Persistable} because the session id is assigned before the
 * insert, so the first {@code save()} must persist instead of merging.
 */
@Entity
@Table(name = "assessment_sessions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_session_active_attempt", columnNames = "active_attempt_id")},
        indexes = {
                @Index(name = "idx_session_attempt", columnList = "attempt_id")})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class AssessmentSessionEntity implements Persistable<UUID> {

    /** Maximum length of an attempt identifier. */
    private static final int ID_LENGTH = 36;

    /** Length of a hex encoded SHA-256. */
    private static final int HASH_LENGTH = 64;

    /** Maximum length of a short label (state, reason, version). */
    private static final int LABEL_LENGTH = 32;

    /** Maximum length of an operating system or application version text. */
    private static final int TEXT_LENGTH = 100;

    /** Maximum length of a free note. */
    private static final int NOTE_LENGTH = 500;

    /** Maximum length of the base64 SPKI DER public key. */
    private static final int KEY_LENGTH = 128;

    /** Session identifier, assigned by the application. */
    @Id
    @Column(name = "session_id", nullable = false, updatable = false)
    @Getter(AccessLevel.NONE)
    private UUID id;

    /** Marks whether the entity was not persisted yet, for {@link Persistable} semantics. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Builder.Default
    private boolean isNewEntity = true;

    /** Attempt the session operates on. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /** Student the session belongs to. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private String studentId;

    /**
     * Monotonic total deadline persisted at initial pairing; null when the
     * attempt has no deadline and the session is unlimited (Motor HU39).
     */
    @Column(name = "total_deadline_at")
    private Instant totalDeadlineAt;

    /**
     * Equals the attempt id while the session is active and null afterwards. Being
     * unique, it guarantees at most one active session per attempt.
     */
    @Column(name = "active_attempt_id", length = ID_LENGTH)
    private String activeAttemptId;

    /** Lifecycle state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = LABEL_LENGTH)
    private SessionState state;

    /** Online or offline flag of an active session. */
    @Enumerated(EnumType.STRING)
    @Column(name = "liveness", nullable = false, length = LABEL_LENGTH)
    private SessionLiveness liveness;

    /** Identifier of the device key: hex SHA-256 of the raw public key. */
    @Column(name = "device_key_id", nullable = false, updatable = false, length = HASH_LENGTH)
    private String deviceKeyId;

    /** Ed25519 public key of the device, canonical SPKI DER in base64. */
    @Column(name = "device_public_key", nullable = false, updatable = false, length = KEY_LENGTH)
    private String devicePublicKey;

    /** Stable id of the app installation. */
    @Column(name = "install_id", nullable = false, updatable = false)
    private UUID installId;

    /** Version of the app that paired. */
    @Column(name = "app_version", nullable = false, updatable = false, length = TEXT_LENGTH)
    private String appVersion;

    /** Operating system of the device. */
    @Column(name = "os", nullable = false, updatable = false, length = TEXT_LENGTH)
    private String os;

    /**
     * Canonical JSON snapshot of the challenge stack (CON-400) this session paired with.
     * It lets IMAGE_DIGEST_MISMATCH (TML-016) be evaluated at read time without calling
     * T02 again. Null for sessions opened before the snapshot existed. Mapped as a long
     * varchar so the column is text, never a PostgreSQL large object.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "stack_snapshot", updatable = false)
    private String stackSnapshot;

    /** Moment the current token stops working. */
    @Column(name = "token_expires_at", nullable = false)
    private Instant tokenExpiresAt;

    /** Signing time of the last accepted renewal, to refuse replays. */
    @Column(name = "last_refresh_signed_at")
    private Instant lastRefreshSignedAt;

    /** Comma separated permissions of the session. */
    @Column(name = "scopes", nullable = false, updatable = false, length = LABEL_LENGTH)
    private String scopes;

    /** Moment the session was opened. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Moment the session reached a terminal state. */
    @Column(name = "ended_at")
    private Instant endedAt;

    /** Why the session stopped. */
    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = LABEL_LENGTH)
    private SessionEndReason endReason;

    /** Who ended the session, when somebody did. */
    @Column(name = "ended_by")
    private String endedBy;

    /** Free note about the end. */
    @Column(name = "end_note", length = NOTE_LENGTH)
    private String endNote;

    /** Session this one replaced. */
    @Column(name = "previous_session_id")
    private UUID previousSessionId;

    /** Session that replaced this one. */
    @Column(name = "superseded_by_session_id")
    private UUID supersededBySessionId;

    /** Last moment the app showed signs of life. */
    @Column(name = "last_signal_at")
    private Instant lastSignalAt;

    /**
     * First moment the desktop app said it finished preparing (images and workspace) and is
     * ready to clone. Null until it says so; a new pairing is a new session and starts without it.
     */
    @Column(name = "desktop_ready_at")
    private Instant desktopReadyAt;

    /**
     * The paired desktop said at the exchange that it can seal its workspace and upload it at the academic
     * deadline. False for every session opened before the capability existed.
     */
    @Column(name = "supports_deadline_upload", nullable = false, updatable = false)
    private boolean supportsDeadlineUpload;

    /** Optimistic lock version. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * {@inheritDoc}
     */
    @Override
    public UUID getId() {
        return id;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isNew() {
        return isNewEntity;
    }

    /** Marks the entity as persisted. */
    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNewEntity = false;
    }

    /**
     * Joins the permissions into the stored form.
     * @param scopes the permissions
     * @return the comma separated text
     */
    public static String joinScopes(Set<SessionScope> scopes) {
        return scopes.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    /**
     * Gives the permissions of the session.
     * @return the permissions
     */
    public Set<SessionScope> scopeSet() {
        Set<SessionScope> result = EnumSet.noneOf(SessionScope.class);
        Arrays.stream(scopes.split(",")).map(SessionScope::valueOf).forEach(result::add);
        return result;
    }

    /**
     * Tells whether the session is active.
     * @return true while the state is {@link SessionState#ACTIVE}
     */
    public boolean isActive() {
        return state == SessionState.ACTIVE;
    }

    /**
     * Revokes the session at once (SES-007). It is refused once the session is in a
     * terminal state.
     * @param reason why it is revoked, one of logout, admin or superseded
     * @param actor who revoked it, null when the system did
     * @param now the revocation moment
     */
    public void revoke(SessionEndReason reason, String actor, Instant now) {
        revoke(reason, actor, null, now);
    }

    /**
     * Revokes the session at once, keeping a note of why (SES-007).
     * @param reason why it is revoked, one of logout, admin or superseded
     * @param actor who revoked it, null when the system did
     * @param note the reason given by the actor, null when there is none
     * @param now the revocation moment
     */
    public void revoke(SessionEndReason reason, String actor, String note, Instant now) {
        if (!reason.revokes()) {
            throw new IllegalArgumentException(reason + " ends a session, it does not revoke it");
        }
        close(SessionState.REVOKED, reason, actor, note, now);
    }

    /**
     * Revokes the session because a newer session of the attempt replaced it (SES-003).
     * @param newSessionId the session that replaced this one
     * @param now the replacement moment
     */
    public void supersede(UUID newSessionId, Instant now) {
        revoke(SessionEndReason.SUPERSEDED, null, null, now);
        this.supersededBySessionId = newSessionId;
    }

    /**
     * Ends the session after its attempt was submitted or its deadline expired
     * (SES-011). It is refused once the session is in a terminal state.
     * @param reason {@link SessionEndReason#SUBMIT} or {@link SessionEndReason#EXPIRED}
     * @param now the end moment
     */
    public void end(SessionEndReason reason, Instant now) {
        if (reason.revokes()) {
            throw new IllegalArgumentException(reason + " revokes a session, it does not end it");
        }
        close(SessionState.ENDED, reason, null, null, now);
    }

    /**
     * Marks the token lifetime as elapsed without any end trigger.
     * @param now the moment it was noticed
     */
    public void expire(Instant now) {
        close(SessionState.EXPIRED, null, null, null, now);
    }

    /**
     * Notes a sign of life of the app (SES-008). Only an active session reacts.
     * @param at when the signal was received
     * @return true when the session was offline and is online again
     */
    public boolean recordSignal(Instant at) {
        if (!isActive()) {
            return false;
        }
        boolean wasOffline = liveness == SessionLiveness.OFFLINE;
        this.liveness = SessionLiveness.ONLINE;
        if (lastSignalAt == null || at.isAfter(lastSignalAt)) {
            this.lastSignalAt = at;
        }
        return wasOffline;
    }

    /**
     * Notes that the desktop app finished preparing and is ready to clone. Only an active
     * session reacts, and the first moment is kept, so repeating the signal changes nothing.
     * @param at when the signal was received
     * @return true when this call recorded it
     */
    public boolean recordDesktopReady(Instant at) {
        if (!isActive() || desktopReadyAt != null) {
            return false;
        }
        this.desktopReadyAt = at;
        return true;
    }

    /**
     * Marks the session offline if it has been silent since the threshold. Going
     * offline never revokes the session nor penalizes anyone.
     * @param threshold last moment of silence that counts: a signal after it keeps the session online
     * @return true when the session went offline
     */
    public boolean goOfflineIfSilent(Instant threshold) {
        boolean silent = lastSignalAt == null || !lastSignalAt.isAfter(threshold);
        if (!isActive() || liveness != SessionLiveness.ONLINE || !silent) {
            return false;
        }
        this.liveness = SessionLiveness.OFFLINE;
        return true;
    }

    /** Records a Users-issued credential renewal without storing the credential or its hash.
     * @param newExpiresAt expiry of the newly issued credential
     * @param signedAt signing instant of the accepted refresh request
     */
    public void recordCredentialRefresh(Instant newExpiresAt, Instant signedAt) {
        requireActive();
        this.tokenExpiresAt = newExpiresAt;
        this.lastRefreshSignedAt = signedAt;
    }

    /**
     * Records the authoritative deadline applied at activation, so every later
     * token renewal is capped by it even when the attempt itself reports none.
     * @param deadline the activation deadline, null when the attempt is unlimited
     */
    public void recordActivationDeadline(Instant deadline) {
        if (deadline != null) {
            this.totalDeadlineAt = deadline;
        }
    }

    /**
     * Clamps a renewed token to the fixed attempt total deadline and flush grace.
     * A session without a fixed cap (the attempt was unlimited when it was
     * created) is capped by the attempt deadline alone.
     * @param attemptDeadline deadline imposed by the attempt
     * @param flushGrace permitted post-deadline flush interval
     * @return the earlier of the fixed session cap and current attempt cap
     */
    public Instant capToTotalDeadline(Instant attemptDeadline, java.time.Duration flushGrace) {
        Instant currentCap = attemptDeadline.plus(flushGrace);
        Instant fixedCap = fixedDeadlineCapOr(currentCap, flushGrace);
        return currentCap.isBefore(fixedCap) ? currentCap : fixedCap;
    }

    /**
     * The fixed renewal cap plus the flush grace, or {@code whenWithoutFixedCap}
     * when the session was created without one (an unlimited attempt). The cap is
     * monotonic: it clamps renewals even when the attempt currently reports no
     * deadline.
     * @param whenWithoutFixedCap the cap to answer when the session has none
     * @param flushGrace permitted post-deadline flush interval
     * @return the fixed session cap plus the grace, or the fallback
     */
    public Instant fixedDeadlineCapOr(Instant whenWithoutFixedCap, java.time.Duration flushGrace) {
        if (totalDeadlineAt == null) {
            return whenWithoutFixedCap;
        }
        Instant fixedCap = totalDeadlineAt;
        if (Instant.parse("9999-12-31T00:00:00Z").isBefore(fixedCap)) {
            throw new IllegalStateException("The legacy session has no trustworthy fixed deadline");
        }
        return fixedCap.plus(flushGrace);
    }

    @SuppressWarnings("PMD.NullAssignment")
    private void close(SessionState target, SessionEndReason reason, String actor, String note, Instant now) {
        requireActive();
        this.state = target;
        this.endReason = reason;
        this.endedBy = actor;
        this.endNote = note;
        this.endedAt = now;
        this.activeAttemptId = null;
    }

    private void requireActive() {
        if (state.isTerminal()) {
            throw new IllegalStateException("A session in state " + state + " cannot change");
        }
    }
}
