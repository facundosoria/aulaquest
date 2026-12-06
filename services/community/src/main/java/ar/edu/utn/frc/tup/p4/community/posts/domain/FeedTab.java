package ar.edu.utn.frc.tup.p4.community.posts.domain;

import java.util.Locale;

/** Feed tabs: each one filters and/or orders the visible posts. */
public enum FeedTab {

    /** Highest score first. */
    POPULAR,

    /** Newest first; the default tab. */
    RECENT,

    /** Posts with no answers, newest first. */
    UNANSWERED,

    /** Posts with at least one answer, newest first. */
    ANSWERED,

    /** Featured posts, newest first. */
    FEATURED,

    /** Challenge resolutions, newest first. */
    RESOLUTIONS;

    /**
     * Parses an already validated lowercase query parameter.
     * @param value tab name as sent by the client
     * @return the tab
     */
    public static FeedTab fromParam(final String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
