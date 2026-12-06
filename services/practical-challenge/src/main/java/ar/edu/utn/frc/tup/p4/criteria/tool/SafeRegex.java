package ar.edu.utn.frc.tup.p4.criteria.tool;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Regular expressions over text the author does not control, protected against catastrophic backtracking
 * (ReDoS). The pattern and the text have hard length limits, and the match runs over a character
 * sequence that checks a deadline: when the time is over, the match is abandoned with
 * {@link RegexTimeoutException} instead of hanging a thread.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SafeRegex {

    /** Longest pattern accepted. */
    public static final int MAX_PATTERN = 200;

    /** Longest text a single match may run over. */
    public static final int MAX_TEXT = 300_000;

    /** Time a single match may take. */
    private static final long DEFAULT_TIMEOUT_MILLIS = 500;

    /** Reads of the text between two looks at the clock. */
    private static final int CHECK_EVERY = 1024;

    /** Nanoseconds in a millisecond. */
    private static final long NANOS_PER_MILLI = 1_000_000L;

    /** Time a single match may take. */
    private final long timeoutMillis;

    /**
     * The match took too long and was abandoned.
     */
    public static class RegexTimeoutException extends RuntimeException {

        /** Serialization version of the exception. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         */
        public RegexTimeoutException() {
            super("La expresión regular tardó demasiado y se abandonó");
        }
    }

    /**
     * Creates the guard with the default time limit.
     */
    public SafeRegex() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * Creates the guard with a time limit.
     * @param timeout milliseconds a single match may take
     */
    public SafeRegex(long timeout) {
        this.timeoutMillis = timeout;
    }

    /**
     * Why a pattern cannot be used.
     * @param pattern the text of the pattern
     * @param regex whether it is a regular expression or a literal text
     * @return the problem in Spanish, or null if it can be used
     */
    public static String problem(String pattern, boolean regex) {
        if (pattern == null || pattern.isEmpty()) {
            return "El patrón está vacío";
        }
        if (pattern.length() > MAX_PATTERN) {
            return "El patrón supera " + MAX_PATTERN + " caracteres";
        }
        if (regex) {
            try {
                Pattern.compile(pattern);
            } catch (PatternSyntaxException invalid) {
                return "La expresión regular no es válida: " + invalid.getDescription();
            }
        }
        return null;
    }

    /**
     * Compiles a pattern.
     * @param pattern the text of the pattern
     * @param regex whether it is a regular expression; if not, it is a literal text
     * @param caseSensitive whether upper and lower case differ
     * @return the compiled pattern
     */
    public static Pattern compile(String pattern, boolean regex, boolean caseSensitive) {
        int flags = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        return regex ? Pattern.compile(pattern, flags) : Pattern.compile(Pattern.quote(pattern), flags);
    }

    /**
     * Counts the non-overlapping matches in a text.
     * @param pattern the pattern
     * @param text the text, at most {@link #MAX_TEXT} characters
     * @return how many times it matches
     * @throws RegexTimeoutException if the match took longer than the limit
     */
    public int count(Pattern pattern, String text) {
        if (text.length() > MAX_TEXT) {
            throw new RegexTimeoutException();
        }
        Matcher matcher = pattern.matcher(new DeadlineSequence(text, System.nanoTime() + timeoutMillis
                * NANOS_PER_MILLI));
        int count = 0;
        int last = -1;
        while (matcher.find()) {
            // An empty match would loop forever.
            if (matcher.end() == matcher.start() && matcher.start() == last) {
                continue;
            }
            last = matcher.start();
            count++;
        }
        return count;
    }

    /** A character sequence that gives up when its deadline passes. */
    private static final class DeadlineSequence implements CharSequence {

        /** The text. */
        private final String text;

        /** Moment, in nanoseconds, when the match must stop. */
        private final long deadline;

        /** Reads since the last look at the clock. */
        private int reads;

        DeadlineSequence(String content, long limit) {
            this.text = content;
            this.deadline = limit;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            reads++;
            if (reads % CHECK_EVERY == 0 && System.nanoTime() > deadline) {
                throw new RegexTimeoutException();
            }
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new DeadlineSequence(text.substring(start, end), deadline);
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
