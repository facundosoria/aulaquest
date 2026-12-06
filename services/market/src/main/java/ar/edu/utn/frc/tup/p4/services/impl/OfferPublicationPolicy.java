package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.ACTIVE_FIELD;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.DURATION_FIELD;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.normalizeDuration;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.requireActivationFits;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.requireBalanceFits;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.requireTimeLeft;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.earliest;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.frozenBalance;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.isActive;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.ownDeadline;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.secondsUntil;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.start;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.stop;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.toSeconds;

/**
 * Clock-driven publication lifecycle of a catalog offer (Task #9331): the
 * own duration starts on activation, freezes while paused, can be restarted,
 * expires for good and never outlives the cohort cutoff. Every cutoff is a
 * {@link LocalDateTime} in the zone of the injected {@link Clock}.
 */
@Component
public class OfferPublicationPolicy {

    /**
     * Wire field of the restart request.
     */
    private static final String RESTART_FIELD = "restart_publication";

    /**
     * Message parameter carrying the offer identifier.
     */
    private static final String OFFER_ID = "offerId";

    /**
     * Application time source.
     */
    private final Clock clock;

    /**
     * Constructs the policy.
     *
     * @param appClock application clock
     */
    public OfferPublicationPolicy(Clock appClock) {
        this.clock = appClock;
    }

    /**
     * Initializes the publication of a new offer and snapshots the cutoff.
     *
     * @param offer new offer
     * @param active whether the clock starts now
     * @param minutes configured duration; null or 0 runs until the cutoff
     * @param cutoff current cohort cutoff, null when unknown
     */
    public void create(CourseCatalogOfferEntity offer, boolean active, Integer minutes, LocalDateTime cutoff) {
        LocalDateTime now = LocalDateTime.now(clock);
        Integer duration = normalizeDuration(minutes);
        Long balance = toSeconds(duration);
        Long left = secondsUntil(cutoff, now);
        requireTimeLeft(left);
        requireBalanceFits(balance, left, DURATION_FIELD);
        offer.setPublicationDurationMinutes(duration);
        offer.setPublicationRemainingSeconds(balance);
        offer.setPublicationCohortCutoffAt(cutoff);
        offer.setPublicationExpiredAt(null);
        if (active) {
            start(offer, now);
        } else {
            stop(offer);
        }
    }

    /**
     * Activates the offer, continuing its frozen balance (never re-snapshots).
     * A balance longer than the time left until the cutoff is rejected (D16).
     *
     * @param offer offer to activate
     * @param cutoff current cohort cutoff, null when unknown
     */
    public void activate(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        LocalDateTime now = LocalDateTime.now(clock);
        requireNotExpired(offer, cutoff, now, ACTIVE_FIELD);
        if (isActive(offer)) {
            return;
        }
        Long balance = frozenBalance(offer, now);
        Long left = secondsUntil(earliest(offer.getPublicationCohortCutoffAt(), cutoff), now);
        requireActivationFits(offer, balance, left);
        offer.setPublicationRemainingSeconds(balance);
        start(offer, now);
    }

    /**
     * Pauses the offer and freezes its remaining own balance.
     *
     * @param offer offer to pause
     * @param cutoff current cohort cutoff, null when unknown
     */
    public void pause(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (evaluate(offer, cutoff, now)) {
            offer.setActive(Boolean.FALSE);
            return;
        }
        if (isActive(offer)) {
            offer.setPublicationRemainingSeconds(secondsUntil(ownDeadline(offer), now));
            stop(offer);
        }
    }

    /**
     * Saves a professor edit that restores the full configured duration. An
     * offer without own duration (legacy fixed date or until cohort end)
     * cannot be restarted (decision 18); changing its duration can.
     *
     * @param offer offer being edited
     * @param cutoff current cohort cutoff, null when unknown
     */
    public void restart(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        LocalDateTime now = LocalDateTime.now(clock);
        requireNotExpired(offer, cutoff, now, RESTART_FIELD);
        Integer minutes = offer.getPublicationDurationMinutes();
        if (minutes == null) {
            throw new OfferUpdateNotAllowedException(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_INVALID_VALUE,
                    MarketException.params("allowed", List.of(Boolean.FALSE)), RESTART_FIELD,
                    "No se puede reiniciar «" + offer.getCustomName() + "»: no tiene una duración propia configurada. "
                            + "Defina una duración para reiniciar su publicación.");
        }
        applyRestart(offer, minutes, cutoff, now);
    }

    /**
     * Saves a professor edit that changes the duration; it always restarts.
     *
     * @param offer offer being edited
     * @param minutes new duration; null or 0 runs until the cutoff
     * @param cutoff current cohort cutoff, null when unknown
     */
    public void changeDuration(CourseCatalogOfferEntity offer, Integer minutes, LocalDateTime cutoff) {
        LocalDateTime now = LocalDateTime.now(clock);
        requireNotExpired(offer, cutoff, now, DURATION_FIELD);
        applyRestart(offer, normalizeDuration(minutes), cutoff, now);
    }

    /**
     * Saves a professor edit without restart: re-snapshots the cohort cutoff
     * and keeps the running balance. An expired offer is left untouched.
     *
     * @param offer offer being edited
     * @param cutoff current cohort cutoff, null when unknown
     */
    public void snapshotOnEdit(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (evaluate(offer, cutoff, now) || cutoff == null) {
            return;
        }
        offer.setPublicationCohortCutoffAt(cutoff);
        if (isActive(offer)) {
            if (offer.getPublicationActivatedAt() == null) {
                // A legacy active row moves to the duration model keeping its date.
                offer.setPublicationRemainingSeconds(secondsUntil(ownDeadline(offer), now));
                offer.setPublicationActivatedAt(now);
            }
            offer.setPublicationExpiresAt(earliest(ownDeadline(offer), cutoff));
        }
    }

    /**
     * Earliest of the own deadline, the stored and the current cutoff.
     *
     * @param offer offer to inspect
     * @param cutoff current cohort cutoff, null when unknown
     * @return effective deadline, or null when nothing limits the offer
     */
    public LocalDateTime effectiveDeadline(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        return OfferPublicationAvailability.effectiveDeadline(offer, cutoff);
    }

    /**
     * Marks the final expiry when the effective deadline has passed and
     * fills a missing stored cutoff on the first cohort consult.
     *
     * @param offer offer to evaluate
     * @param cutoff current cohort cutoff, null when unknown
     * @return whether the offer is expired for good
     */
    public boolean evaluateExpiry(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        return evaluate(offer, cutoff, LocalDateTime.now(clock));
    }

    /**
     * Evaluates the final expiry at the given instant.
     *
     * @param offer offer to evaluate
     * @param cutoff current cohort cutoff, null when unknown
     * @param now evaluation instant
     * @return whether the offer is expired for good
     */
    private boolean evaluate(CourseCatalogOfferEntity offer, LocalDateTime cutoff, LocalDateTime now) {
        if (offer.getPublicationCohortCutoffAt() == null) {
            offer.setPublicationCohortCutoffAt(cutoff);
        }
        if (offer.getPublicationExpiredAt() != null) {
            return true;
        }
        LocalDateTime deadline = effectiveDeadline(offer, cutoff);
        if (deadline != null && !deadline.isAfter(now)) {
            offer.setPublicationExpiredAt(deadline);
            return true;
        }
        return false;
    }

    /**
     * Restarts the balance with a duration, re-snapshotting the cutoff.
     *
     * @param offer offer being edited
     * @param minutes normalized duration, null for none
     * @param cutoff current cohort cutoff, null when unknown
     * @param now edit instant
     */
    private void applyRestart(CourseCatalogOfferEntity offer, Integer minutes, LocalDateTime cutoff,
                              LocalDateTime now) {
        LocalDateTime stored = cutoff != null ? cutoff : offer.getPublicationCohortCutoffAt();
        Long balance = toSeconds(minutes);
        Long left = secondsUntil(stored, now);
        requireBalanceFits(balance, left, DURATION_FIELD);
        if (isActive(offer)) {
            requireTimeLeft(left);
        }
        offer.setPublicationCohortCutoffAt(stored);
        offer.setPublicationDurationMinutes(minutes);
        offer.setPublicationRemainingSeconds(balance);
        if (isActive(offer)) {
            start(offer, now);
        }
    }

    /**
     * Rejects any revival of an expired offer.
     *
     * @param offer offer to check
     * @param cutoff current cohort cutoff, null when unknown
     * @param now evaluation instant
     * @param field wire field reported on rejection
     */
    private void requireNotExpired(CourseCatalogOfferEntity offer, LocalDateTime cutoff, LocalDateTime now,
                                   String field) {
        if (evaluate(offer, cutoff, now)) {
            throw new OfferUpdateNotAllowedException(HttpStatus.BAD_REQUEST,
                    MarketErrorCode.MARKET_OFFER_EXPIRED_NOT_REACTIVABLE,
                    MarketException.params(OFFER_ID, offer.getId()), field,
                    "Una oferta vencida no puede reactivarse ni reiniciarse; publique una nueva oferta.");
        }
    }
}
