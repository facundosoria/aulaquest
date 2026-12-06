package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads a course cohort identifier sent by a client. Only canonical UUID text is
 * accepted, so a stored value always matches a query value.
 */
public final class CourseCohortIds {

    /** Canonical 8-4-4-4-12 hexadecimal UUID text. */
    private static final Pattern CANONICAL_UUID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private CourseCohortIds() {
    }

    /** Normalizes an optional course cohort to its canonical UUID text.
     * @param requested value sent by the client, or null when none was sent
     * @return canonical lower-case identifier, or null when none was sent
     */
    public static String canonical(String requested) {
        if (requested == null) {
            return null;
        }
        if (!CANONICAL_UUID.matcher(requested).matches()) {
            throw ValidationException.invalidValue("course_cohort_id must be a UUID", "courseCohortId", requested);
        }
        return requested.toLowerCase(Locale.ROOT);
    }
}
