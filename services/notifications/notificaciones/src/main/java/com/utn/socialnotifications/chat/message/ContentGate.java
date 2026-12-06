package com.utn.socialnotifications.chat.message;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Text-only stage of the send path: the filter decides, and every refusal is counted and logged.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ContentGate {

    /** Text-only filter. */
    private final TextOnlyFilter filter;

    /** Counts and logs refused content. */
    private final RejectionMetrics metrics;

    /**
     * Creates the gate.
     *
     * @param textFilter text-only filter.
     * @param rejectionMetrics counts and logs refused content.
     */
    public ContentGate(final TextOnlyFilter textFilter, final RejectionMetrics rejectionMetrics) {
        this.filter = textFilter;
        this.metrics = rejectionMetrics;
    }

    /**
     * Lets the content through or refuses it.
     *
     * @param roomId destination room, for the log.
     * @param senderId sender, for the log.
     * @param content message text.
     * @throws ContentRejectedException when the text is blank, too long or not plain text.
     */
    public void require(final UUID roomId, final UUID senderId, final String content) {
        Optional<ContentRejection> rejection = filter.inspect(content);
        if (rejection.isPresent()) {
            metrics.record(rejection.get(), roomId, senderId);
            throw new ContentRejectedException(rejection.get());
        }
    }
}
