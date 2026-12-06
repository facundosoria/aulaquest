package ar.edu.utn.frc.tup.p4.community.posts.domain;

/**
 * Format in which the body of a post, an answer or a comment is written.
 * Posts and answers are {@link #MARKDOWN} or {@link #HTML}; comments are
 * {@link #MARKDOWN} or, when they were written before formats existed,
 * {@link #TEXT}. The body columns keep their names: the format says how to
 * read them.
 */
public enum ContentFormat {

    /** Markdown source; any HTML written inside it is shown as text. */
    MARKDOWN,

    /** HTML restricted by the reader to a closed list of tags. */
    HTML,

    /** Plain text, the format of comments written before formats existed. */
    TEXT;

    /** Regular expression accepted for posts and answers. */
    public static final String POST_PATTERN = "MARKDOWN|HTML";

    /** Regular expression accepted for new and edited comments. */
    public static final String COMMENT_PATTERN = "MARKDOWN";

    /**
     * Reads a stored or requested format.
     *
     * @param value format name, possibly null
     * @return the format, or {@link #MARKDOWN} when the value is null or unknown
     */
    public static ContentFormat of(final String value) {
        if (value != null) {
            for (final ContentFormat format : values()) {
                if (format.name().equals(value)) {
                    return format;
                }
            }
        }
        return MARKDOWN;
    }

    /**
     * Tells whether a stored or requested format is HTML.
     *
     * @param value format name, possibly null
     * @return true only for {@code HTML}
     */
    public static boolean isHtml(final String value) {
        return HTML.name().equals(value);
    }
}
