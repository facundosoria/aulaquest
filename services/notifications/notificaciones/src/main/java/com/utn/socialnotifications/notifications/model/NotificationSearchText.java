package com.utn.socialnotifications.notifications.model;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Builds the accent- and case-insensitive text the bell search runs against.
 *
 * <p>Both the stored {@code search_text} and every search term go through {@link #normalize(String)},
 * so {@code "Conservación"} and {@code "conservacion"} match. Punctuation is kept on purpose: a date
 * such as {@code 15/10/2026} in a body must still be found when the user types it.
 */
@SuppressWarnings("PMD.CommentSize")
public final class NotificationSearchText {

    /** Maximum stored length: title (100) + separator + body (512), rounded up. */
    public static final int MAX_LENGTH = 640;

    /** Combining marks left behind by NFD decomposition (the accents). */
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    /** Runs of whitespace, collapsed to a single space. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private NotificationSearchText() {
        // Static helpers only.
    }

    /**
     * Builds the stored search text of a notification.
     *
     * @param title notification title.
     * @param body notification body.
     * @return normalized {@code title body}, at most {@link #MAX_LENGTH} characters.
     */
    public static String of(final String title, final String body) {
        String joined = normalize((title == null ? "" : title) + " " + (body == null ? "" : body));
        return joined.length() <= MAX_LENGTH ? joined : joined.substring(0, MAX_LENGTH);
    }

    /**
     * Lowercases, removes accents and collapses whitespace.
     *
     * @param value raw text, may be {@code null}.
     * @return normalized text; empty for {@code null}.
     */
    public static String normalize(final String value) {
        if (value == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        String withoutAccents = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        return WHITESPACE.matcher(withoutAccents.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }
}
