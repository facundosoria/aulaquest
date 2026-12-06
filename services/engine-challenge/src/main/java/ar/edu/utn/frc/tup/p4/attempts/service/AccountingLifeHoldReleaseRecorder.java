package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeHoldReleaseEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeHoldReleaseRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records Accounting life-hold releases without treating them as an attempt closure. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AccountingLifeHoldReleaseRecorder {
    /** Release audit trail for persisted and discarded Accounting events. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingLifeHoldReleaseRecorder.class);
    /** Longest Accounting reason code accepted by the release table. */
    private static final int MAX_REASON_LENGTH = 64;
    /** Longest Accounting life hold identifier accepted by the release table. */
    private static final int MAX_HOLD_LENGTH = 36;
    /** Release reason Accounting publishes when a reservation generation ends, not the attempt. */
    public static final String TECHNICAL_RESERVATION_RELEASE = "TECHNICAL_RESERVATION_RELEASE";

    /** Durable release storage keyed by the Accounting event identity. */
    private final AttemptLifeHoldReleaseRepository releases;
    /** Attempts whose recorded hold may already be stale. */
    private final AttemptRepository attempts;
    /** Clock writing the recorded receipt time. */
    private final Clock clock;

    /** Creates the release use case.
     * @param releaseRepository durable release storage
     * @param attemptRepository attempt lookup
     * @param applicationClock application clock
     */
    public AccountingLifeHoldReleaseRecorder(AttemptLifeHoldReleaseRepository releaseRepository,
            AttemptRepository attemptRepository, Clock applicationClock) {
        releases = releaseRepository;
        attempts = attemptRepository;
        clock = applicationClock;
    }

    /** Persists one release and drops the hold it names when it is still the attempt's own.
     *
     * <p>A technical release ends one reservation generation only: Accounting never closes the
     * attempt with it, and a later generation carries a different hold id. Clearing the recorded
     * hold is therefore guarded by the reason and by an exact id match, so an event about an
     * earlier generation, about another reason, or about a hold the attempt no longer carries
     * only leaves its audit row.
     *
     * @param eventId Accounting event identity, deduplicates redeliveries
     * @param attemptId Motor attempt named by the release payload
     * @param lifeHoldId Accounting life hold identifier that was released
     * @param releaseReason Accounting release reason code
     * @param releasedAt instant Accounting released the hold
     */
    @Transactional
    public void record(UUID eventId, UUID attemptId, String lifeHoldId, String releaseReason,
            Instant releasedAt) {
        validate(eventId, attemptId, lifeHoldId, releaseReason, releasedAt);
        if (releases.existsById(eventId)) {
            LOGGER.info("ACCOUNTING_LIFE_HOLD_RELEASE_DUPLICATE_IGNORED eventId={}", eventId);
            return;
        }
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown attempt: " + attemptId));
        boolean cleared = clearReleasedHold(attempt, lifeHoldId, releaseReason);
        releases.save(new AttemptLifeHoldReleaseEntity(eventId, attemptId, lifeHoldId, releaseReason,
                releasedAt, Instant.now(clock)));
        LOGGER.info("ACCOUNTING_LIFE_HOLD_RELEASE_RECORDED eventId={} attemptId={} lifeHoldId={} "
                + "reason={} holdCleared={}", eventId, attemptId, lifeHoldId, releaseReason, cleared);
    }

    private static void validate(UUID eventId, UUID attemptId, String lifeHoldId, String releaseReason,
            Instant releasedAt) {
        if (eventId == null || attemptId == null || releasedAt == null) {
            throw new IllegalArgumentException("Life hold release identities cannot be null");
        }
        if (lifeHoldId == null || lifeHoldId.isBlank()) {
            throw new IllegalArgumentException("Life hold release identifier cannot be blank");
        }
        if (lifeHoldId.length() > MAX_HOLD_LENGTH) {
            throw new IllegalArgumentException("Life hold release identifier exceeds 36 characters");
        }
        if (releaseReason == null || releaseReason.isBlank()) {
            throw new IllegalArgumentException("Life hold release reason cannot be blank");
        }
        if (releaseReason.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("Life hold release reason exceeds 64 characters");
        }
    }

    // Only a technical release invalidates the hold the attempt still points at, and only when
    // the attempt still points at it: any other release reason, or an id that a later generation
    // already replaced, leaves the attempt untouched.
    private boolean clearReleasedHold(AttemptEntity attempt, String lifeHoldId, String releaseReason) {
        if (!TECHNICAL_RESERVATION_RELEASE.equals(releaseReason)
                || !Objects.equals(lifeHoldId, attempt.getLifeHoldId())) {
            return false;
        }
        attempt.setLifeHoldId(null);
        attempt.setUpdatedAt(LocalDateTime.now(clock));
        attempts.save(attempt);
        return true;
    }
}
