package com.utn.socialnotifications.chat.message;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Whitelist of the emojis a message may contain.
 *
 * <p>Only the emojis the product owner agreed on pass; every other pictographic code point is
 * refused. The agreed order is kept because the frontend picker mirrors it: {@link #list()} returns
 * the same text so a test can compare both character by character.
 */
@SuppressWarnings("PMD.CommentSize")
final class AllowedEmojis {

    /** Code point from which a symbol can be pictographic. */
    private static final int FIRST_PICTOGRAPHIC = 0x2190;

    /** Variation selector that asks for the emoji presentation of the previous character. */
    private static final int VARIATION_SELECTOR_16 = 0xFE0F;

    /** Joiner that composes a multi-code-point emoji. */
    private static final int ZERO_WIDTH_JOINER = 0x200D;

    /** Mark that turns a digit, {@code #} or {@code *} into a keycap emoji. */
    private static final int KEYCAP_MARK = 0x20E3;

    /** First regional indicator; two of them in a row spell a flag. */
    private static final int FIRST_REGIONAL_INDICATOR = 0x1F1E6;

    /** Last regional indicator. */
    private static final int LAST_REGIONAL_INDICATOR = 0x1F1FF;

    /** First tag character; a run of them tags a flag with a subdivision. */
    private static final int FIRST_TAG_CHARACTER = 0xE0020;

    /** Last tag character. */
    private static final int LAST_TAG_CHARACTER = 0xE007F;

    /** The agreed emojis, in the agreed order. */
    private static final int[] AGREED = {
        0x1F600, 0x1F603, 0x1F604, 0x1F601, 0x1F606, 0x1F605, 0x1F602, 0x1F923,
        0x1F60A, 0x1F607, 0x1F642, 0x1F643, 0x1F609, 0x1F60C, 0x1F60D, 0x1F970,
        0x1F618, 0x1F617, 0x1F619, 0x1F61A, 0x1F60B, 0x1F61B, 0x1F61C, 0x1F92A,
        0x1F61D, 0x1F917, 0x1F92D, 0x1F914, 0x1F928, 0x1F610, 0x1F611, 0x1F636,
        0x1F60F, 0x1F612, 0x1F644, 0x1F62C, 0x1F614, 0x1F62A, 0x1F634, 0x1F637,
        0x1F912, 0x1F915, 0x1F922, 0x1F975, 0x1F976, 0x1F974, 0x1F635, 0x1F92F,
        0x1F920, 0x1F973, 0x1F60E, 0x1F913, 0x1F9D0, 0x1F615, 0x1F61F, 0x1F641,
        0x1F62E, 0x1F632, 0x1F633, 0x1F97A, 0x1F622, 0x1F62D, 0x1F631, 0x1F616,
        0x1F61E, 0x1F613, 0x1F629, 0x1F62B, 0x1F971, 0x1F624, 0x1F621, 0x1F620,
        0x1F92C, 0x1F44D, 0x1F44E, 0x1F44F, 0x1F64C, 0x1F64F, 0x1F91D, 0x270C,
        0x1F91E, 0x1F91F, 0x1F918, 0x1F44C, 0x1F44B, 0x1F919, 0x1F4AA, 0x1F440,
        0x270B, 0x2764, 0x1F9E1, 0x1F49B, 0x1F49A, 0x1F499, 0x1F49C, 0x1F5A4,
        0x1F90D, 0x1F494, 0x1F4AF, 0x1F525, 0x2728, 0x1F389, 0x2B50
    };

    /** Membership test for {@link #AGREED}. */
    private static final Set<Integer> ALLOWED = Arrays.stream(AGREED).boxed()
            .collect(Collectors.toUnmodifiableSet());

    /** Utility class. */
    private AllowedEmojis() {
    }

    /**
     * Reports whether every emoji of the content is on the agreed list.
     *
     * <p>The content is read as code points, and variation selectors are dropped first so a text
     * emoji and its emoji presentation are the same emoji. Any other pictographic code point
     * outside the list rejects the whole content, including the inside of a code fence.
     *
     * @param content the message content to inspect
     * @return true when no emoji outside the list appears
     */
    static boolean acceptsAll(final String content) {
        final int[] codePoints = content.codePoints()
                .filter(codePoint -> codePoint != VARIATION_SELECTOR_16)
                .toArray();
        for (int index = 0; index < codePoints.length; index++) {
            if (!isAllowedAt(codePoints, index)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the agreed emojis in the agreed order.
     *
     * @return the whitelist text
     */
    static String list() {
        return new String(AGREED, 0, AGREED.length);
    }

    /**
     * Checks one code point, and the joiners whose meaning depends on their neighbours.
     *
     * @param codePoints content without variation selectors
     * @param index position of the code point
     * @return true when the code point is allowed at that position
     */
    private static boolean isAllowedAt(final int[] codePoints, final int index) {
        final int codePoint = codePoints[index];
        if (codePoint == ZERO_WIDTH_JOINER) {
            return !isPictographic(neighbour(codePoints, index - 1))
                    && !isPictographic(neighbour(codePoints, index + 1));
        }
        return !isPictographic(codePoint) || ALLOWED.contains(codePoint);
    }

    /**
     * Reads the code point at the position, or -1 when the position is outside the content.
     *
     * @param codePoints content without variation selectors
     * @param index position to read
     * @return the code point, or -1
     */
    private static int neighbour(final int[] codePoints, final int index) {
        if (index < 0 || index >= codePoints.length) {
            return -1;
        }
        return codePoints[index];
    }

    /**
     * Reports whether a code point renders as a picture instead of as text.
     *
     * @param codePoint code point to test
     * @return true when the code point is pictographic
     */
    private static boolean isPictographic(final int codePoint) {
        return isRegionalIndicator(codePoint)
                || isTagCharacter(codePoint)
                || codePoint == KEYCAP_MARK
                || Character.isEmojiModifier(codePoint)
                || (codePoint >= FIRST_PICTOGRAPHIC
                        && (Character.isEmojiPresentation(codePoint)
                                || Character.isExtendedPictographic(codePoint)));
    }

    /**
     * Reports whether a code point is a regional indicator, which spells a flag in pairs.
     *
     * @param codePoint code point to test
     * @return true for a regional indicator
     */
    private static boolean isRegionalIndicator(final int codePoint) {
        return codePoint >= FIRST_REGIONAL_INDICATOR && codePoint <= LAST_REGIONAL_INDICATOR;
    }

    /**
     * Reports whether a code point is a tag character, used by subdivision flags.
     *
     * @param codePoint code point to test
     * @return true for a tag character
     */
    private static boolean isTagCharacter(final int codePoint) {
        return codePoint >= FIRST_TAG_CHARACTER && codePoint <= LAST_TAG_CHARACTER;
    }
}
