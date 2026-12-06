package ar.edu.utn.frc.tup.p4.community.posts.util;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import java.util.regex.Pattern;

/**
 * Turns post Markdown into the short plain-text excerpt the feed shows under
 * the title (issue #140). Pure text in, plain text out: Spring-free, so the
 * rules are unit tested without a context.
 */
public final class MarkdownExcerpt {

    /** Longest clean excerpt, before the ellipsis; the contract fixes it. */
    public static final int MAX_LENGTH = 200;

    /** Ends a shortened excerpt; one character, not three dots. */
    private static final String ELLIPSIS = "\u2026";

    /** Single space used to replace every removed fragment. */
    private static final String SPACE = " ";

    /** Fenced code blocks, dropped whole; their content is not prose. */
    private static final Pattern FENCED_CODE = Pattern.compile("(?s)```.*?```|~~~.*?~~~");

    /** Images, dropped whole: the alt text is not the post's body. */
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)");

    /** Links: the link text stays, the URL does not. */
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");

    /** Inline code: the text stays, the backticks do not. */
    private static final Pattern INLINE_CODE = Pattern.compile("`([^`]*)`");

    /** ATX headings: the hashes go, the title stays. */
    private static final Pattern HEADING = Pattern.compile("(?m)^[ \\t]{0,3}#{1,6}[ \\t]*");

    /** Blockquote marker: the {@code >} goes, the quoted text stays. */
    private static final Pattern BLOCKQUOTE = Pattern.compile("(?m)^[ \\t]{0,3}>[ \\t]?");

    /** Unordered list marker: the bullet goes, the item text stays. */
    private static final Pattern BULLET = Pattern.compile("(?m)^[ \\t]*[-*+][ \\t]+");

    /** Ordered list marker: the number goes, the item text stays. */
    private static final Pattern NUMBERED_ITEM = Pattern.compile("(?m)^[ \\t]*\\d+[.)][ \\t]+");

    /** Table separator row (| --- | :---: |), dropped entirely. */
    private static final Pattern TABLE_SEPARATOR = Pattern.compile("(?m)^[ \\t]*\\|?[ \\t:|-]*-[ \\t:|-]*\\|?[ \\t]*$");

    /** Table cell delimiter, replaced by a space to keep the cell texts. */
    private static final Pattern TABLE_PIPE = Pattern.compile("\\|");

    /** Strong emphasis with asterisks. */
    private static final Pattern STRONG_ASTERISK = Pattern.compile("\\*\\*([^*]+)\\*\\*");

    /** Strong emphasis with underscores, only at word boundaries. */
    private static final Pattern STRONG_UNDERSCORE = Pattern.compile("(?<!\\w)__([^_]+)__(?!\\w)");

    /** Emphasis with asterisks. */
    private static final Pattern EMPHASIS_ASTERISK = Pattern.compile("\\*([^*\\n]+)\\*");

    /** Emphasis with underscores, only at word boundaries. */
    private static final Pattern EMPHASIS_UNDERSCORE = Pattern.compile("(?<!\\w)_([^_\\n]+)_(?!\\w)");

    /** Strikethrough. */
    private static final Pattern STRIKETHROUGH = Pattern.compile("~~([^~]+)~~");

    /** Backslash escape of a Markdown punctuation character. */
    private static final Pattern ESCAPED_MARK = Pattern.compile("\\\\([\\\\`*_{}\\[\\]()#+\\-.!>~|])");

    /** Any run of whitespace, including the line breaks of the original. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Prevents instantiation of this stateless utility. */
    private MarkdownExcerpt() {
        // Utility class.
    }

    /**
     * Builds the excerpt of a body written in the given format.
     *
     * @param content post body; a bounded prefix of it is enough
     * @param format HTML, MARKDOWN or TEXT; null reads as Markdown
     * @return the plain-text excerpt, or {@code null} if nothing is left
     */
    public static String of(final String content, final String format) {
        if (content == null || !ContentFormat.isHtml(format)) {
            return of(content);
        }
        // HTML loses its tags before the cut, so no tag is left half open.
        final String clean = WHITESPACE.matcher(HtmlText.toPlain(content)).replaceAll(SPACE).strip();
        return clean.isEmpty() ? null : shorten(clean);
    }

    /**
     * Strips the Markdown of a post body and shortens the result to
     * {@value #MAX_LENGTH} characters, cut on a word boundary.
     *
     * @param markdown post body; a bounded prefix of it is enough
     * @return the plain-text excerpt, or {@code null} when nothing readable is left
     */
    public static String of(final String markdown) {
        if (markdown == null) {
            return null;
        }
        String text = FENCED_CODE.matcher(markdown).replaceAll(SPACE);
        text = IMAGE.matcher(text).replaceAll(SPACE);
        text = LINK.matcher(text).replaceAll("$1");
        text = INLINE_CODE.matcher(text).replaceAll("$1");
        text = HEADING.matcher(text).replaceAll(SPACE);
        text = BLOCKQUOTE.matcher(text).replaceAll(SPACE);
        text = BULLET.matcher(text).replaceAll(SPACE);
        text = NUMBERED_ITEM.matcher(text).replaceAll(SPACE);
        text = TABLE_SEPARATOR.matcher(text).replaceAll(SPACE);
        text = TABLE_PIPE.matcher(text).replaceAll(SPACE);
        text = STRONG_ASTERISK.matcher(text).replaceAll("$1");
        text = STRONG_UNDERSCORE.matcher(text).replaceAll("$1");
        text = EMPHASIS_ASTERISK.matcher(text).replaceAll("$1");
        text = EMPHASIS_UNDERSCORE.matcher(text).replaceAll("$1");
        text = STRIKETHROUGH.matcher(text).replaceAll("$1");
        text = ESCAPED_MARK.matcher(text).replaceAll("$1");
        final String clean = WHITESPACE.matcher(text).replaceAll(SPACE).strip();
        return clean.isEmpty() ? null : shorten(clean);
    }

    /**
     * Cuts the clean text at the last space before the limit and adds the ellipsis.
     *
     * @param clean plain text longer than the limit
     * @return the shortened excerpt
     */
    private static String shorten(final String clean) {
        if (clean.length() <= MAX_LENGTH) {
            return clean;
        }
        int cut = clean.lastIndexOf(' ', MAX_LENGTH);
        if (cut <= 0) {
            cut = MAX_LENGTH;
        }
        return clean.substring(0, cut).strip() + ELLIPSIS;
    }
}
