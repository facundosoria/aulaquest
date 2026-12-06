package ar.edu.utn.frc.tup.p4.services;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Builds the key used to compare names for uniqueness, so that names which
 * only differ in case, accents or separators count as the same one:
 * "Inglés 2024", "INGLES-2024" and "ingles_2024" all share the key "ingles-2024".
 */
public final class NameKeys {

    /** Combining marks left behind by the NFD decomposition of accented letters. */
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    /** Runs of spaces, hyphens and underscores, treated as one separator. */
    private static final Pattern SEPARATORS = Pattern.compile("[\\s_-]+");

    /** Separators left at the start or the end of the key. */
    private static final Pattern EDGE_SEPARATORS = Pattern.compile("^-|-$");

    private NameKeys() {
    }

    /**
     * Returns the comparison key of a name.
     * @param name name to normalize, may be null
     * @return the key, or null when the name is null or has no letters or digits
     */
    public static String normalize(String name) {
        if (name == null) {
            return null;
        }
        String withoutAccents = ACCENTS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD)).replaceAll("");
        String key = EDGE_SEPARATORS.matcher(
                SEPARATORS.matcher(withoutAccents.toLowerCase(Locale.ROOT)).replaceAll("-")).replaceAll("");
        return key.isEmpty() ? null : key;
    }
}
