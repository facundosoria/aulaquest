package com.utn.socialnotifications.notifications.filter;

import java.time.Instant;
import java.util.List;

/**
 * One word of the bell search. A notification matches the term when its search text contains any
 * of {@code fragments}, or, for a term that reads as a date, when it was created on that day.
 *
 * @param fragments normalized substrings to look for; never empty.
 * @param dayStart start of the day the term names, or {@code null} when it is not a date.
 * @param dayEnd end (exclusive) of that day, or {@code null} when it is not a date.
 */
@SuppressWarnings("PMD.CommentSize")
public record SearchTerm(List<String> fragments, Instant dayStart, Instant dayEnd) {

    /**
     * Defensive copy of the fragments.
     *
     * @param fragments normalized substrings.
     * @param dayStart start of the named day.
     * @param dayEnd end of the named day.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public SearchTerm {
        fragments = List.copyOf(fragments);
    }

    /**
     * Builds a plain text term.
     *
     * @param fragment normalized substring.
     * @return the term.
     */
    public static SearchTerm text(final String fragment) {
        return new SearchTerm(List.of(fragment), null, null);
    }

    /**
     * Tells whether the term names a day.
     *
     * @return {@code true} for a date term.
     */
    public boolean isDate() {
        return dayStart != null;
    }
}
