package ar.edu.utn.frc.tup.p4.services.studentRoster;

import ar.edu.utn.frc.tup.p4.entities.StudentRoster;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The one way a roster email is written down and compared. The invitation is
 * sent to this address and the users service looks accounts up by it, so every
 * entry point normalizes it the same way before it is stored or compared.
 */
public final class RosterEmails {

    /** Something@something.tld with no spaces, commas or semicolons. */
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]+$");

    private RosterEmails() {
    }

    /**
     * Trims the email and lowercases it.
     * @param email email as typed, may be null
     * @return the normalized email, or null when none was given
     */
    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Tells whether a normalized email can be stored and invited.
     * @param normalizedEmail email already normalized
     * @return true when it looks like an address and fits its column
     */
    public static boolean isValid(String normalizedEmail) {
        return normalizedEmail != null
                && normalizedEmail.length() <= StudentRoster.MAX_INSTITUTIONAL_EMAIL_LENGTH
                && EMAIL.matcher(normalizedEmail).matches();
    }
}
