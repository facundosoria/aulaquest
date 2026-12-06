package com.utn.socialnotifications.chat.message;

import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Filters message content so that only plain text is accepted.
 *
 * <p>Rejects, in this order: blank content (400), content longer than
 * {@value #MAX_LENGTH} characters (400), and non-text content (422). Non-text content is either an
 * image data URI, a dense run of base64 characters appearing outside a properly closed fenced code
 * block, or an emoji outside the agreed list. The emoji rule also applies inside a fenced block.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class TextOnlyFilter {

    /**
     * Maximum accepted content length in characters.
     */
    public static final int MAX_LENGTH = 2000;

    /**
     * Minimum length of a maximal base64 character run treated as dense encoded data.
     *
     * <p>One character above a natural long word: a run of exactly {@value #DENSE_RUN_BELOW}
     * base64 characters is still readable text, so the threshold is exclusive on that value.
     */
    private static final int MIN_DENSE_RUN_LENGTH = 101;

    /**
     * Length of the longest run that is still considered readable text.
     */
    private static final int DENSE_RUN_BELOW = 100;

    /**
     * Length of the markdown fence marker.
     */
    private static final int FENCE_LENGTH = 3;

    /**
     * Character that composes a markdown fence marker.
     */
    private static final char BACKTICK = '`';

    /**
     * Image data URI carrying inline base64 payload.
     */
    private static final Pattern IMAGE_DATA_URI =
            Pattern.compile("(?i)data:image/[a-z0-9.+-]+;base64,");

    /** A web link. Its body may contain a long token that must not be mistaken for base64 data. */
    private static final Pattern WEB_LINK = Pattern.compile("(?i)https?://\\S+");

    /**
     * Inspects message content and reports why it is not plain text, if it is not.
     *
     * @param content the message content to inspect
     * @return the rejection reason, or empty when the content is accepted
     */
    public Optional<ContentRejection> inspect(final String content) {
        if (content == null || content.isBlank()) {
            return Optional.of(ContentRejection.BLANK);
        }

        if (content.length() > MAX_LENGTH) {
            return Optional.of(ContentRejection.TOO_LONG);
        }

        if (hasUnsupportedContent(content) || !AllowedEmojis.acceptsAll(content)) {
            return Optional.of(ContentRejection.UNSUPPORTED_CONTENT);
        }

        return Optional.empty();
    }

    /**
     * Scans the regions of the content that are not inside a properly closed fenced code block.
     *
     * <p>The interior of a closed fence is exempt. When the content ends while a fence is still
     * open, the fence itself is not a rejection reason, but its tail is scanned as ordinary text.
     *
     * @param content the message content to inspect
     * @return true when a non-text construct is found in an inspectable region
     */
    private boolean hasUnsupportedContent(final String content) {
        final int length = content.length();
        int regionStart = 0;
        int openFenceTail = -1;
        int index = 0;

        while (index < length) {
            if (isFenceAt(content, index, length)) {
                if (openFenceTail < 0) {
                    if (hasUnsupportedIn(content, regionStart, index)) {
                        return true;
                    }
                    openFenceTail = index + FENCE_LENGTH;
                } else {
                    openFenceTail = -1;
                }
                index += FENCE_LENGTH;
                regionStart = index;
                continue;
            }
            index++;
        }

        final int tailStart = openFenceTail < 0 ? regionStart : openFenceTail;
        return hasUnsupportedIn(content, tailStart, length);
    }

    /**
     * Checks whether the given region holds an image data URI or a dense base64 run.
     *
     * @param content the message content being inspected
     * @param from    first index of the region, inclusive
     * @param to      last index of the region, exclusive
     * @return true when the region holds a non-text construct
     */
    @SuppressWarnings("PMD.SimplifyBooleanReturns")
    private boolean hasUnsupportedIn(final String content, final int from, final int to) {
        if (from >= to) {
            return false;
        }
        final String region = content.substring(from, to);
        if (IMAGE_DATA_URI.matcher(region).find()) {
            return true;
        }
        // Links are plain text. A long query token inside one is not an inline binary payload.
        return hasDenseRun(WEB_LINK.matcher(region).replaceAll(" "));
    }

    /**
     * Reports whether the region contains a maximal run of base64 characters at or above the
     * dense-run threshold. A run is broken by any character outside the base64 alphabet.
     *
     * @param region the inspectable region of the content
     * @return true when a dense run is present
     */
    private boolean hasDenseRun(final String region) {
        int runLength = 0;
        for (int i = 0; i < region.length(); i++) {
            if (isBase64Char(region.charAt(i))) {
                runLength++;
                if (runLength >= MIN_DENSE_RUN_LENGTH) {
                    return true;
                }
            } else {
                runLength = 0;
            }
        }
        return false;
    }

    /**
     * Checks whether a fence marker starts at the given index.
     *
     * @param content the message content being inspected
     * @param index   index to test
     * @param length  total content length
     * @return true when three consecutive backticks start at the index
     */
    private boolean isFenceAt(final String content, final int index, final int length) {
        return index + FENCE_LENGTH <= length
                && content.charAt(index) == BACKTICK
                && content.charAt(index + 1) == BACKTICK
                && content.charAt(index + 2) == BACKTICK;
    }

    /**
     * Checks whether a character belongs to the base64 alphabet.
     *
     * @param c the character to test
     * @return true when the character can appear in base64 data
     */
    private boolean isBase64Char(final char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '+'
                || c == '/'
                || c == '=';
    }
}
