package ar.edu.utn.frc.tup.p4.services.courseCohort;

import java.time.Duration;
import java.util.Map;

/**
 * Invitation rules of a Course Cohort, kept in its settings. A missing or out
 * of range value falls back to its default.
 * @param linkTtlHours hours an invitation link stays valid
 * @param registrationAlertDays days before the professor is alerted
 */
public record CohortInvitationRules(int linkTtlHours, int registrationAlertDays) {

    /** Settings key holding the hours an invitation link stays valid. */
    public static final String LINK_TTL_HOURS_KEY = "invitationLinkTtlHours";

    /** Settings key holding the days before the professor is alerted. */
    public static final String REGISTRATION_ALERT_DAYS_KEY = "registrationAlertDays";

    /** Lowest link lifetime a cohort may configure. */
    public static final int MIN_LINK_TTL_HOURS = 1;

    /** Highest link lifetime a cohort may configure: 30 days. */
    public static final int MAX_LINK_TTL_HOURS = 720;

    /** Link lifetime of a cohort that configures none. */
    public static final int DEFAULT_LINK_TTL_HOURS = 72;

    /** Lowest alert delay a cohort may configure. */
    public static final int MIN_REGISTRATION_ALERT_DAYS = 1;

    /** Highest alert delay a cohort may configure. */
    public static final int MAX_REGISTRATION_ALERT_DAYS = 60;

    /** Alert delay of a cohort that configures none. */
    public static final int DEFAULT_REGISTRATION_ALERT_DAYS = 7;

    /**
     * Reads the invitation rules from a cohort settings map, ignoring missing
     * or out of range values.
     * @param settings cohort settings, may be null
     * @return the rules found in the settings, with defaults for the rest
     */
    public static CohortInvitationRules from(Map<String, Object> settings) {
        if (settings == null) {
            return new CohortInvitationRules(DEFAULT_LINK_TTL_HOURS, DEFAULT_REGISTRATION_ALERT_DAYS);
        }
        return new CohortInvitationRules(
                readBounded(settings.get(LINK_TTL_HOURS_KEY),
                        MIN_LINK_TTL_HOURS, MAX_LINK_TTL_HOURS, DEFAULT_LINK_TTL_HOURS),
                readBounded(settings.get(REGISTRATION_ALERT_DAYS_KEY),
                        MIN_REGISTRATION_ALERT_DAYS, MAX_REGISTRATION_ALERT_DAYS,
                        DEFAULT_REGISTRATION_ALERT_DAYS));
    }

    /**
     * Tells how long a link lives, as the event to the users service carries it.
     * @return the link lifetime
     */
    public Duration linkTtl() {
        return Duration.ofHours(linkTtlHours);
    }

    /**
     * Tells how long an unfinished invitation waits before the alert.
     * @return the alert delay
     */
    public Duration registrationAlertDelay() {
        return Duration.ofDays(registrationAlertDays);
    }

    private static int readBounded(Object value, int min, int max, int fallback) {
        if (value instanceof Number number && number.intValue() >= min && number.intValue() <= max) {
            return number.intValue();
        }
        return fallback;
    }
}
