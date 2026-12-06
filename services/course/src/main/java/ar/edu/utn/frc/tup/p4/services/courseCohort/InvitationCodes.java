package ar.edu.utn.frc.tup.p4.services.courseCohort;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalization and format rules shared by every place that stores or
 * matches a Course Cohort invitation code.
 */
public final class InvitationCodes {

    /** Allowed shape of a custom invitation code, checked before upper-casing. */
    private static final Pattern CUSTOM_CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,20}$");

    private InvitationCodes() {
    }

    /**
     * Trims a code and upper-cases it, so lookups ignore how it was typed.
     * @param code raw code as received, may be null
     * @return normalized code, or null when the input is null
     */
    public static String normalize(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Tells whether a raw code is a valid custom code. Checked before
     * upper-casing, which would turn characters such as 'ı' into 'I'.
     * @param code raw code as received, may be null
     * @return true for 1 to 20 ASCII letters, digits, '-' or '_' once trimmed
     */
    public static boolean isValidCustomCode(String code) {
        return code != null && CUSTOM_CODE_PATTERN.matcher(code.trim()).matches();
    }
}
