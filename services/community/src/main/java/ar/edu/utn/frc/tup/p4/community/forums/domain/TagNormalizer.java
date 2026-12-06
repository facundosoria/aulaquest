package ar.edu.utn.frc.tup.p4.community.forums.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Converts tag names to the canonical names used for cohort-scoped uniqueness. */
public final class TagNormalizer {

    /** Combining accents removed after canonical Unicode decomposition. */
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    /** Unicode whitespace collapsed before trimming and joining tag words. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    /** Prevents instantiation of this stateless utility. */
    private TagNormalizer() {
        // Utility class.
    }

    /**
     * Normalizes accents, case and whitespace without restricting tag punctuation.
     *
     * @param rawName user-supplied tag name
     * @return lowercase, accent-free name with words separated by a single hyphen
     * @throws IllegalArgumentException for a null or normalized-empty name
     */
    public static String normalize(final String rawName) {
        if (rawName == null) {
            throw new IllegalArgumentException("Tag name must not be null");
        }
        final String decomposed = Normalizer.normalize(rawName, Normalizer.Form.NFD);
        final String unaccented = MARKS.matcher(decomposed).replaceAll("");
        final String trimmed = WHITESPACE.matcher(unaccented).replaceAll(" ").strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Tag name must not be blank");
        }
        return trimmed.toLowerCase(Locale.ROOT).replace(' ', '-');
    }
}
