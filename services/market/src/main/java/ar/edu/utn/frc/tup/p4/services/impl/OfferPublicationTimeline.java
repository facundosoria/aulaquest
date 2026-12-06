package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Time arithmetic and state transitions of an offer publication, shared by
 * {@link OfferPublicationPolicy} (Task #9331). Null instants mean unknown or
 * unlimited; null balances mean no own duration.
 */
final class OfferPublicationTimeline {

    /**
     * Seconds in one minute.
     */
    static final long SECONDS_PER_MINUTE = 60L;

    /**
     * Not instantiable: static helpers only.
     */
    private OfferPublicationTimeline() {
        // Utility class.
    }

    /**
     * Starts the clock of an offer whose balance is already set.
     *
     * @param offer offer to activate
     * @param now activation instant
     */
    static void start(CourseCatalogOfferEntity offer, LocalDateTime now) {
        offer.setActive(Boolean.TRUE);
        offer.setPublicationActivatedAt(now);
        offer.setPublicationExpiresAt(earliest(ownDeadline(offer), offer.getPublicationCohortCutoffAt()));
    }

    /**
     * Leaves the offer inactive with no running deadline.
     *
     * @param offer offer to deactivate
     */
    static void stop(CourseCatalogOfferEntity offer) {
        offer.setActive(Boolean.FALSE);
        offer.setPublicationActivatedAt(null);
        offer.setPublicationExpiresAt(null);
    }

    /**
     * Own deadline: running balance while active, the fixed date of a legacy
     * row, or null while paused or without own duration.
     *
     * @param offer offer to inspect
     * @return own deadline, or null
     */
    static LocalDateTime ownDeadline(CourseCatalogOfferEntity offer) {
        if (isActive(offer)) {
            LocalDateTime activatedAt = offer.getPublicationActivatedAt();
            return activatedAt == null ? offer.getPublicationExpiresAt()
                    : plusSeconds(activatedAt, offer.getPublicationRemainingSeconds());
        }
        return offer.getPublicationRemainingSeconds() == null ? offer.getPublicationExpiresAt() : null;
    }

    /**
     * Balance of an inactive offer; a legacy row not frozen by the migration
     * freezes its date minus now.
     *
     * @param offer inactive offer
     * @param now current instant
     * @return balance in seconds, or null without own duration
     */
    static Long frozenBalance(CourseCatalogOfferEntity offer, LocalDateTime now) {
        Long remaining = offer.getPublicationRemainingSeconds();
        return remaining != null ? remaining : secondsUntil(offer.getPublicationExpiresAt(), now);
    }

    /**
     * Whether the manual active flag is set.
     *
     * @param offer offer to inspect
     * @return true only for an explicitly active offer
     */
    static boolean isActive(CourseCatalogOfferEntity offer) {
        return Boolean.TRUE.equals(offer.getActive());
    }

    /**
     * Earliest of two optional instants.
     *
     * @param first first instant, may be null
     * @param second second instant, may be null
     * @return earliest non-null instant, or null
     */
    static LocalDateTime earliest(LocalDateTime first, LocalDateTime second) {
        if (first == null) {
            return second;
        }
        return second == null || first.isBefore(second) ? first : second;
    }

    /**
     * Seconds from now until an optional instant.
     *
     * @param target target instant, may be null
     * @param now current instant
     * @return seconds left (negative when past), or null
     */
    static Long secondsUntil(LocalDateTime target, LocalDateTime now) {
        return target == null ? null : Duration.between(now, target).getSeconds();
    }

    /**
     * Converts a duration in minutes to seconds.
     *
     * @param minutes duration, may be null
     * @return seconds, or null
     */
    static Long toSeconds(Integer minutes) {
        return minutes == null ? null : minutes * SECONDS_PER_MINUTE;
    }

    /**
     * Adds an optional number of seconds to an instant.
     *
     * @param base base instant
     * @param seconds seconds to add, may be null
     * @return shifted instant, or null when seconds is null
     */
    private static LocalDateTime plusSeconds(LocalDateTime base, Long seconds) {
        return seconds == null ? null : base.plusSeconds(seconds);
    }
}
