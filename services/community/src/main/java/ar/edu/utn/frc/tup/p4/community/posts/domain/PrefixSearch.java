package ar.edu.utn.frc.tup.p4.community.posts.domain;

import java.text.Normalizer;
import java.util.Optional;

/**
 * Last word of a feed query, searched as a prefix, and the text before it.
 *
 * <p>Only a plain word qualifies: not excluded, quoted or compound. It is cut
 * to letters and digits, so it never carries a {@code tsquery} operator.
 *
 * @param head text before the word, kept as {@code websearch_to_tsquery}
 * @param word sanitized last word: letters and digits only, never empty
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record PrefixSearch(String head, String word) {

    /** Opens and closes a phrase in {@code websearch_to_tsquery}. */
    private static final char QUOTE = '"';

    /** Joins alternatives in {@code websearch_to_tsquery}. */
    private static final String OR = "or";

    /**
     * Splits a feed query into its head and a prefix word.
     * @param query normalized query, may be null
     * @return the split, or empty when the last word must not be treated as a prefix
     */
    public static Optional<PrefixSearch> of(final String query) {
        if (query == null || query.isEmpty() || isSeparator(query.charAt(query.length() - 1))) {
            return Optional.empty();
        }
        final int start = wordStart(query);
        final String raw = query.substring(start);
        final String head = query.substring(0, start);
        final boolean inPhrase = head.chars().filter(c -> c == QUOTE).count() % 2 != 0;
        if (raw.charAt(0) == '-' || raw.indexOf(QUOTE) >= 0 || inPhrase) {
            return Optional.empty();
        }
        final String word = plainWord(Normalizer.normalize(raw, Normalizer.Form.NFC));
        if (word.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new PrefixSearch(headBefore(head), word));
    }

    /**
     * Text of the prefix {@code tsquery}.
     * @return the word followed by the prefix operator
     */
    public String tsquery() {
        return word + ":*";
    }

    // Operators around the word are dropped; one inside it is a compound word.
    private static String plainWord(final String raw) {
        int from = 0;
        int to = raw.length();
        while (from < to && !isWordChar(raw.codePointAt(from))) {
            from += Character.charCount(raw.codePointAt(from));
        }
        while (to > from && !isWordChar(raw.codePointBefore(to))) {
            to -= Character.charCount(raw.codePointBefore(to));
        }
        final String word = raw.substring(from, to);
        return word.codePoints().allMatch(PrefixSearch::isWordChar) ? word : "";
    }

    // "a or w" is a union: after an "or" the word stands on its own.
    private static String headBefore(final String head) {
        final String trimmed = head.stripTrailing();
        return OR.equalsIgnoreCase(trimmed.substring(wordStart(trimmed))) ? "" : head;
    }

    private static int wordStart(final String text) {
        int start = text.length();
        while (start > 0 && !isSeparator(text.charAt(start - 1))) {
            start--;
        }
        return start;
    }

    private static boolean isWordChar(final int codePoint) {
        return Character.isLetterOrDigit(codePoint);
    }

    private static boolean isSeparator(final char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }
}
