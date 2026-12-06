package com.utn.socialnotifications.common.text;

/**
 * Fits plain text into a fixed column, marking a cut with the same ellipsis the bell already uses.
 */
public final class TextLimiter {

    /** Suffix appended when a value does not fit. One character, so the cut keeps the column limit. */
    public static final String ELLIPSIS = "…";

    private TextLimiter() {
        // Utility class.
    }

    /**
     * Truncates {@code value} so its length is at most {@code maxLength}.
     *
     * <p>A {@code null} stays {@code null}. A value that already fits is returned unchanged, including
     * the empty string and a value whose length is exactly {@code maxLength}. A longer value is cut
     * so the result, including {@value #ELLIPSIS}, is exactly {@code maxLength} characters.
     *
     * @param value text to fit; may be {@code null}.
     * @param maxLength maximum length, including the ellipsis when the text is cut. Must be at least
     *                  the length of {@value #ELLIPSIS}.
     * @return {@code value} when it is {@code null} or already fits; otherwise a copy ending in
     *         {@value #ELLIPSIS}.
     */
    public static String truncate(final String value, final int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        int head = maxLength - ELLIPSIS.length();
        return value.substring(0, head) + ELLIPSIS;
    }
}
