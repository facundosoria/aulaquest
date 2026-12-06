package ar.edu.utn.frc.tup.p4.community.posts.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reduces an HTML body to the text a person reads, for excerpts. Not a
 * sanitizer: the result is plain text that is never rendered as HTML. Pure
 * text in, plain text out, so the rules are unit tested without a context.
 */
public final class HtmlText {

    /** Radix of a hexadecimal character reference. */
    private static final int HEX_RADIX = 16;

    /** Single space used to replace every removed fragment. */
    private static final String SPACE = " ";

    /** Elements whose content is not prose, dropped with their content. */
    private static final Pattern NON_PROSE = Pattern.compile(
            "(?is)<(script|style)\\b[^>]*>.*?(</\\1\\s*>|\\z)");

    /** Comments, dropped whole; an unclosed one runs to the end. */
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?(-->|\\z)");

    /** A complete tag, with quoted attribute values that may contain {@code >}. */
    private static final Pattern TAG = Pattern.compile(
            "</?[A-Za-z!?][^>\"']*(?:(?:\"[^\"]*\"|'[^']*')[^>\"']*)*>");

    /** A tag cut off at the end of the text, as a prefix of a body leaves it. */
    private static final Pattern CUT_TAG = Pattern.compile("(?s)</?[A-Za-z!?][^>]*\\z");

    /** Numeric character reference. */
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(?:[xX]([0-9A-Fa-f]{1,6})|([0-9]{1,7}));");

    /** Prevents instantiation of this stateless utility. */
    private HtmlText() {
        // Utility class.
    }

    /**
     * Removes the tags of an HTML body and decodes its basic entities. Tags
     * become spaces so that adjacent blocks do not glue their words. The
     * content of {@code script} and {@code style} is dropped.
     *
     * @param html HTML body; a bounded prefix of it is enough
     * @return the text, or null when {@code html} is null
     */
    public static String toPlain(final String html) {
        if (html == null) {
            return null;
        }
        String text = NON_PROSE.matcher(html).replaceAll(SPACE);
        text = COMMENT.matcher(text).replaceAll(SPACE);
        text = TAG.matcher(text).replaceAll(SPACE);
        text = CUT_TAG.matcher(text).replaceAll(SPACE);
        return decode(text);
    }

    // Tags go first: an escaped "&lt;b&gt;" stays as the text "<b>".
    private static String decode(final String text) {
        final Matcher numeric = NUMERIC_ENTITY.matcher(text);
        final StringBuilder out = new StringBuilder(text.length());
        while (numeric.find()) {
            numeric.appendReplacement(out, Matcher.quoteReplacement(codePoint(numeric)));
        }
        numeric.appendTail(out);
        return out.toString()
                .replace("&nbsp;", SPACE)
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    private static String codePoint(final Matcher numeric) {
        final int value = numeric.group(1) != null
                ? Integer.parseInt(numeric.group(1), HEX_RADIX)
                : Integer.parseInt(numeric.group(2));
        return Character.isValidCodePoint(value) && value != 0
                ? new String(Character.toChars(value))
                : SPACE;
    }
}
