package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Duration and cohort-window validations of an offer publication, shared by
 * {@link OfferPublicationPolicy} (Task #9331). Create and edit failures are
 * the standard {@code validation-error}; a rejected reactivation is an
 * {@code offer-update-not-allowed} on {@code active}. Both use
 * {@code VALIDATION_OUT_OF_RANGE} and a Spanish detail for the professor.
 */
final class OfferPublicationLimits {

    /**
     * Wire field of the configured duration.
     */
    static final String DURATION_FIELD = "publication_duration_minutes";

    /**
     * Wire field of the active flag.
     */
    static final String ACTIVE_FIELD = "active";

    /**
     * Smallest configurable duration in minutes.
     */
    private static final int MIN_DURATION_MINUTES = 1;

    /**
     * Minutes in one hour.
     */
    private static final long MINUTES_PER_HOUR = 60L;

    /**
     * Minutes in one day.
     */
    private static final long MINUTES_PER_DAY = 24L * MINUTES_PER_HOUR;

    /**
     * Message parameter carrying the minimum duration.
     */
    private static final String MIN_PARAM = "min";

    /**
     * Not instantiable: static helpers only.
     */
    private OfferPublicationLimits() {
        // Utility class.
    }

    /**
     * Rejects publishing or restarting with less than one minute left.
     *
     * @param left seconds left until the cutoff, null when unlimited
     */
    static void requireTimeLeft(Long left) {
        if (left != null && left < OfferPublicationTimeline.SECONDS_PER_MINUTE) {
            throw outOfRange(ACTIVE_FIELD, left, "Queda menos de un minuto para que termine la cohorte.");
        }
    }

    /**
     * Rejects a balance longer than the time left until the cutoff.
     *
     * @param balance balance in seconds, null without own duration
     * @param left seconds left until the cutoff, null when unlimited
     * @param field wire field reported on rejection
     */
    static void requireBalanceFits(Long balance, Long left, String field) {
        if (balance != null && left != null && balance > left) {
            throw outOfRange(field, left, "La duración de la publicación supera el tiempo restante de la cohorte.");
        }
    }

    /**
     * Rejects a reactivation with less than one minute left or whose frozen
     * balance exceeds the time left until the cutoff (D16).
     *
     * @param offer offer being activated
     * @param balance frozen balance in seconds, null without own duration
     * @param left seconds left until the cutoff, null when unlimited
     */
    static void requireActivationFits(CourseCatalogOfferEntity offer, Long balance, Long left) {
        if (left == null) {
            return;
        }
        String name = offer.getCustomName();
        if (left < OfferPublicationTimeline.SECONDS_PER_MINUTE) {
            throw activationRejected(left, "No se puede activar «" + name
                    + "»: queda menos de un minuto para que termine la cohorte.");
        }
        if (balance != null && balance > left) {
            long balanceMinutes = Math.ceilDiv(balance, OfferPublicationTimeline.SECONDS_PER_MINUTE);
            throw activationRejected(left, "No se puede activar «" + name + "»: su duración ("
                    + describe(balanceMinutes) + ") supera el tiempo restante de la cohorte ("
                    + describe(maxMinutes(left)) + "). Edite la oferta y ajuste la duración.");
        }
    }

    /**
     * Normalizes a requested duration: null or 0 means none.
     *
     * @param minutes requested duration
     * @return duration in minutes, or null for none
     */
    static Integer normalizeDuration(Integer minutes) {
        if (minutes == null || minutes == 0) {
            return null;
        }
        if (minutes < MIN_DURATION_MINUTES) {
            throw new CatalogValidationException(DURATION_FIELD, "La duración de la publicación debe ser positiva.",
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE, MarketException.params(MIN_PARAM, MIN_DURATION_MINUTES));
        }
        return minutes;
    }

    /**
     * Formats minutes as days, hours and minutes for the professor.
     *
     * @param minutes non-negative minutes
     * @return text such as {@code 1 d 2 h 3 min}
     */
    private static String describe(long minutes) {
        return minutes / MINUTES_PER_DAY + " d " + minutes % MINUTES_PER_DAY / MINUTES_PER_HOUR + " h "
                + minutes % MINUTES_PER_HOUR + " min";
    }

    /**
     * Whole minutes left, never negative.
     *
     * @param left seconds left until the cutoff
     * @return minutes left rounded down
     */
    private static long maxMinutes(long left) {
        return Math.max(0L, left / OfferPublicationTimeline.SECONDS_PER_MINUTE);
    }

    /**
     * Range parameters carrying the maximum minutes left.
     *
     * @param left seconds left until the cutoff
     * @return message parameters
     */
    private static Map<String, Object> rangeParams(long left) {
        return MarketException.params(MIN_PARAM, MIN_DURATION_MINUTES, "max", maxMinutes(left));
    }

    /**
     * Builds the rejected-reactivation failure on {@code active}.
     *
     * @param left seconds left until the cutoff
     * @param message Spanish detail for the professor
     * @return edit-rule failure
     */
    private static OfferUpdateNotAllowedException activationRejected(long left, String message) {
        return new OfferUpdateNotAllowedException(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                rangeParams(left), ACTIVE_FIELD, message);
    }

    /**
     * Builds the out-of-range failure carrying the maximum minutes left.
     *
     * @param field wire field reported on rejection
     * @param left seconds left until the cutoff
     * @param message explanation for the caller
     * @return validation failure
     */
    private static CatalogValidationException outOfRange(String field, long left, String message) {
        return new CatalogValidationException(field, message, MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                rangeParams(left));
    }
}
