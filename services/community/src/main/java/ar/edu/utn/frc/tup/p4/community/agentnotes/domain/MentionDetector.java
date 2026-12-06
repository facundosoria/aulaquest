package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import java.util.regex.Pattern;

/**
 * Finds a standalone {@code @agente} mention in markdown or HTML. The match
 * ignores case, needs a word boundary on both sides and skips fenced code
 * blocks and inline code (in HTML, {@code pre} and {@code code}), so pasted
 * code never calls the agent.
 */
public final class MentionDetector {

    /** Fenced code blocks opened and closed by ``` or ~~~. */
    private static final Pattern FENCED_CODE = Pattern.compile("(?s)(```|~~~).*?(\\1|\\z)");

    /** Inline code spans between backticks. */
    private static final Pattern INLINE_CODE = Pattern.compile("`[^`\\n]*`");

    /** Pre and code elements of HTML; an unclosed one runs to the end. */
    private static final Pattern HTML_CODE = Pattern.compile(
            "(?is)<(pre|code)\\b[^>]*>.*?(</\\1\\s*>|\\z)");

    /** The mention, not glued to a word, an e-mail or a longer handle. */
    private static final Pattern MENTION = Pattern.compile(
            "(?<![\\p{L}\\p{N}_@.])@agente(?![\\p{L}\\p{N}_])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private MentionDetector() {
    }

    /**
     * Tells whether a text mentions the agent outside code.
     *
     * @param text markdown or plain text, possibly null
     * @return true when the text mentions {@code @agente}
     */
    public static boolean mentions(final String text) {
        return mentions(text, null);
    }

    /**
     * Tells whether a text mentions the agent outside code.
     *
     * @param text body in the given format, possibly null
     * @param format HTML, MARKDOWN or TEXT; null reads as Markdown
     * @return true when the text mentions {@code @agente}
     */
    public static boolean mentions(final String text, final String format) {
        if (text == null || text.isBlank()) {
            return false;
        }
        // In HTML the code is what sits inside pre and code elements; in any
        // other format it is the Markdown code.
        if (ContentFormat.isHtml(format)) {
            return MENTION.matcher(HTML_CODE.matcher(text).replaceAll(" ")).find();
        }
        final String withoutFences = FENCED_CODE.matcher(text).replaceAll(" ");
        final String withoutCode = INLINE_CODE.matcher(withoutFences).replaceAll(" ");
        return MENTION.matcher(withoutCode).find();
    }

    /**
     * Tells whether an edit adds a mention the previous text did not have.
     *
     * @param previous text before the edit
     * @param current text after the edit
     * @return true only when the new text mentions the agent and the old one did not
     */
    public static boolean addedMention(final String previous, final String current) {
        return mentions(current) && !mentions(previous);
    }

    /**
     * Tells whether an edit adds a mention, each text in its own format.
     * @param previous text before the edit
     * @param previousFormat format of the text before the edit
     * @param current text after the edit
     * @param currentFormat format of the text after the edit
     * @return true when only the new text mentions the agent
     */
    public static boolean addedMention(final String previous, final String previousFormat,
                                       final String current, final String currentFormat) {
        return mentions(current, currentFormat) && !mentions(previous, previousFormat);
    }
}
