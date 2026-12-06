package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;

import java.util.regex.Pattern;

// Course and student ids are UUIDs in T02 and T03, and short codes such as
// CURS-A in the tests: letters, digits, dash and underscore cover them.
// Anything else (dots, slashes, spaces, invisible or non ASCII characters)
// never reaches the read model nor the URL of T08.
/**
 * Validation of the course and student ids of the lives (V51).
 */
public final class LivesIds {

    /** Letters, digits, dash and underscore, 1 to 64 characters (V51). */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** Static helpers only: it must not be instantiated. */
    private LivesIds() {
    }

    /**
     * Tells whether a course or student id is acceptable.
     *
     * @param value the id, as received
     * @return true when it matches the pattern exactly
     */
    public static boolean isValid(String value) {
        return value != null && ID.matcher(value).matches();
    }

    /**
     * Tells whether a course id is acceptable: an id that is not the ALL marker.
     *
     * @param value the course id, as received
     * @return true when valid and not the platform scope marker
     */
    public static boolean isValidCourse(String value) {
        return isValid(value) && !TenantContext.ALL_COURSES.equalsIgnoreCase(value);
    }
}
