package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Five-token shingles of a text and the Jaccard similarity of two texts. */
final class TextShingles {

    /** Tokens per shingle of the similarity comparison. */
    static final int SHINGLE_TOKENS = 5;

    private TextShingles() {
    }

    /**
     * Jaccard similarity over the normalized five-token shingles of both texts.
     * @param left one text
     * @param right the other text
     * @return a value between 0 and 1
     */
    static double similarity(String left, String right) {
        Set<String> leftShingles = shingles(left);
        Set<String> rightShingles = shingles(right);
        if (leftShingles.isEmpty() || rightShingles.isEmpty()) {
            return 0;
        }
        Set<String> intersection = new HashSet<>(leftShingles);
        intersection.retainAll(rightShingles);
        Set<String> union = new HashSet<>(leftShingles);
        union.addAll(rightShingles);
        return (double) intersection.size() / union.size();
    }

    /**
     * Splits a text into its normalized shingles.
     * @param text the text
     * @return the distinct shingles, empty when the text is shorter than one
     */
    static Set<String> shingles(String text) {
        List<String> tokens = tokens(text);
        Set<String> shingles = new HashSet<>();
        for (int index = 0; index + SHINGLE_TOKENS <= tokens.size(); index++) {
            shingles.add(String.join(" ", tokens.subList(index, index + SHINGLE_TOKENS)));
        }
        return shingles;
    }

    /**
     * Splits a text into its lowercase words.
     *
     * @param text the text
     * @return the words, empty for a blank text
     */
    static List<String> tokens(String text) {
        String normalized = text.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
        return normalized.isEmpty() ? List.of() : List.of(normalized.split(" "));
    }
}
