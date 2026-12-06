package ar.edu.utn.frc.tup.p4.repositories;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Name search shared by the goal and chest lists (US-14145, Taiga #14157):
 * a substring match that ignores case and the Spanish accented vowels.
 *
 * <p>The stored name is folded in the query and the term in Java with the
 * same letters, so any other letter, accented or not, matches itself; the
 * {@code ñ} stays distinct from {@code n}. The term is matched literally:
 * {@code %}, {@code _} and {@code !} are escaped. Control characters are
 * dropped from the term.</p>
 */
public final class NameSearch {

    /** Letters folded on both sides, after lower-casing. */
    private static final String FOLDED_LETTERS = "áéíóúü";

    /** Replacement of each folded letter, at the same index. */
    private static final String PLAIN_LETTERS = "aeiouu";

    /** Canonical decompositions handled on both sides, including the distinct enye. */
    private static final String[] DECOMPOSED_LETTERS = {"a\u0301", "e\u0301", "i\u0301", "o\u0301",
        "u\u0301", "u\u0308", "n\u0303"};

    /** Composed counterparts of {@link #DECOMPOSED_LETTERS}. */
    private static final String COMPOSED_LETTERS = FOLDED_LETTERS + "ñ";

    /** Escape character of the {@code LIKE} pattern. */
    private static final char ESCAPE_CHAR = '!';

    /** Control characters (U+0000–U+001F, U+007F–U+009F), dropped from the term. */
    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("\\p{Cc}");

    private NameSearch() {
    }

    /**
     * Folds a stored name in the query: lower case, then the Spanish accented
     * vowels replaced by the plain ones, including decomposed spellings.
     *
     * @param cb criteria builder of the query
     * @param column stored name
     * @return the folded name
     */
    public static Expression<String> folded(CriteriaBuilder cb, Expression<String> column) {
        Expression<String> result = cb.lower(column);
        for (int index = 0; index < DECOMPOSED_LETTERS.length; index++) {
            result = cb.function("replace", String.class, result,
                    cb.literal(DECOMPOSED_LETTERS[index]),
                    cb.literal(String.valueOf(COMPOSED_LETTERS.charAt(index))));
        }
        for (int index = 0; index < FOLDED_LETTERS.length(); index++) {
            result = cb.function("replace", String.class, result,
                    cb.literal(String.valueOf(FOLDED_LETTERS.charAt(index))),
                    cb.literal(String.valueOf(PLAIN_LETTERS.charAt(index))));
        }
        return result;
    }

    /**
     * Folds a search term like {@link #folded}: control characters dropped,
     * composed Spanish accents, lower case, outer spaces stripped and the Spanish
     * accented vowels replaced. PostgreSQL rejects a U+0000 in a parameter,
     * and no stored name can hold one, so dropping the controls never loses
     * a match.
     *
     * @param search raw search term, may be null
     * @return the folded term, or null when the search is null, blank or made
     *         only of control characters
     */
    public static String term(String search) {
        if (search == null) {
            return null;
        }
        String visible = CONTROL_CHARACTERS.matcher(search).replaceAll("");
        if (visible.isBlank()) {
            return null;
        }
        String result = visible.toLowerCase(Locale.ROOT).strip();
        for (int index = 0; index < DECOMPOSED_LETTERS.length; index++) {
            result = result.replace(DECOMPOSED_LETTERS[index],
                    String.valueOf(COMPOSED_LETTERS.charAt(index)));
        }
        for (int index = 0; index < FOLDED_LETTERS.length(); index++) {
            result = result.replace(FOLDED_LETTERS.charAt(index), PLAIN_LETTERS.charAt(index));
        }
        return result;
    }

    /**
     * Matches the stored names that contain the search term.
     *
     * @param cb criteria builder of the query
     * @param column stored name
     * @param search raw search term, may be null
     * @return the predicate, or null when the search is null or blank and
     *         nothing has to be filtered
     */
    public static Predicate contains(CriteriaBuilder cb, Expression<String> column, String search) {
        String term = term(search);
        if (term == null) {
            return null;
        }
        return cb.like(folded(cb, column), "%" + escape(term) + "%", ESCAPE_CHAR);
    }

    /**
     * Escapes the pattern characters of a term; the escape character goes
     * first so its own escapes are not doubled.
     *
     * @param term folded term
     * @return the term to put between the wildcards
     */
    private static String escape(String term) {
        String bang = String.valueOf(ESCAPE_CHAR);
        return term.replace(bang, bang + bang).replace("%", bang + "%").replace("_", bang + "_");
    }
}
