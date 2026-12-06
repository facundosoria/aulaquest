package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Shape of a pairing code: 8 characters from an alphabet without look-alikes
 * (no 0/O, 1/I), shown to the student as {@code XXXX-XXXX}. With 32 symbols the
 * code carries 40 bits of entropy; its exact format is still an open point of
 * the session spec (SES open point 4).
 */
public final class PairingCodeFormat {

    /** Symbols a code is made of: letters and digits without 0, 1, I and O. */
    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    /** Number of symbols of a code. */
    public static final int CODE_LENGTH = 8;

    /** Number of symbols of each group of the displayed code. */
    private static final int GROUP_LENGTH = 4;

    /** Separator of the displayed groups. */
    private static final char SEPARATOR = '-';

    private PairingCodeFormat() {
    }

    /**
     * Shows a normalized code in its {@code XXXX-XXXX} form.
     * @param normalizedCode the 8 symbols of the code
     * @return the displayed code
     */
    public static String display(String normalizedCode) {
        return normalizedCode.substring(0, GROUP_LENGTH) + SEPARATOR + normalizedCode.substring(GROUP_LENGTH);
    }

    /**
     * Turns what a caller typed into the canonical code: ignores case, spaces and
     * dashes, and refuses anything that cannot be a code.
     * @param raw the value received, possibly null
     * @return the 8 symbol code, or empty when the value cannot be a code
     */
    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String candidate = raw.replace("-", "").replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (candidate.length() != CODE_LENGTH || !candidate.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0)) {
            return Optional.empty();
        }
        return Optional.of(candidate);
    }
}
