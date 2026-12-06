package ar.edu.utn.frc.tup.p4.community.moderation.domain;

/**
 * What a piece of content said at one moment.
 *
 * @param title the title, or null for content that has none
 * @param content the body
 * @param contentFormat format of the body: MARKDOWN, HTML or TEXT
 */
public record ContentVersion(String title, String content, String contentFormat) {

    /**
     * A version whose body is Markdown.
     *
     * @param pTitle the title, or null for content that has none
     * @param pContent the body
     */
    public ContentVersion(final String pTitle, final String pContent) {
        this(pTitle, pContent, "MARKDOWN");
    }
}
