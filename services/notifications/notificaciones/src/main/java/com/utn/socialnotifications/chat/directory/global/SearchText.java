package com.utn.socialnotifications.chat.directory.global;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalization shared by the stored names and the search term, so "Gómez" is found by "gomez".
 *
 * <p>Text is lower-cased, accents are removed and anything that is not a letter or a digit becomes
 * a single space. The result only holds {@code [a-z0-9 ]}, which also makes the tokens safe to pass
 * as a PostgreSQL array literal.</p>
 */
@SuppressWarnings("PMD.CommentSize")
final class SearchText {

    /** Combining marks left by the NFD decomposition (the accents). */
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    /** Runs of anything that is not a lower-case letter or a digit. */
    private static final Pattern SEPARATORS = Pattern.compile("[^a-z0-9]+");

    private SearchText() {
    }

    /**
     * Normalizes a text.
     *
     * @param value text, possibly {@code null}.
     * @return the normalized text, empty when nothing searchable is left.
     */
    static String normalize(final String value) {
        if (value == null) {
            return "";
        }
        final String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        final String plain = MARKS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(plain).replaceAll(" ").trim();
    }

    /**
     * Splits a search term in the words a person must contain, in any order.
     *
     * @param term raw search term, possibly {@code null}.
     * @return the distinct normalized words, empty when the term has none.
     */
    static List<String> tokens(final String term) {
        final String normalized = normalize(term);
        if (normalized.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(normalized.split(" ")).distinct().toList();
    }

    /**
     * Writes the words as a PostgreSQL {@code text[]} literal.
     *
     * @param words normalized words, only {@code [a-z0-9]}.
     * @return the literal, {@code {}} when there are none.
     */
    static String arrayLiteral(final List<String> words) {
        return "{" + String.join(",", words) + "}";
    }
}
