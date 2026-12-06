package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Moderation seam for text that is not itself a chat message, such as the labels of a poll.
 *
 * <p>It keeps the same fail-closed contract as the send path: a blocked or deferred text never
 * reaches the room.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ContentModerationGate {

    /** Moderation port. */
    private final ModerationPort moderation;

    /**
     * Creates the gate.
     *
     * @param moderationPort moderation port.
     */
    public ContentModerationGate(final ModerationPort moderationPort) {
        this.moderation = moderationPort;
    }

    /**
     * Evaluates one piece of display text without storing a chat message.
     *
     * @param probeId identifier used as the moderation idempotency key.
     * @param content text to evaluate.
     * @return the verdict.
     */
    public ModerationVerdict evaluate(final UUID probeId, final String content) {
        return moderation.moderate(probeId, content, ThreadContext.empty());
    }

    /**
     * Requires the text to be approved.
     *
     * @param probeId identifier used as the moderation idempotency key.
     * @param content text to evaluate.
     * @throws ContentModerationRejectedException when the text is blocked or cannot be evaluated.
     */
    public void requireApproved(final UUID probeId, final String content) {
        final ModerationVerdict verdict = evaluate(probeId, content);
        if (verdict == ModerationVerdict.BLOCKED) {
            throw new ContentModerationRejectedException(
                    "El contenido fue bloqueado por incumplir las normas.");
        }
        if (verdict == ModerationVerdict.DEFERRED) {
            throw new ContentModerationRejectedException(
                    "El servicio de moderación no pudo evaluar el contenido; intente nuevamente.");
        }
    }
}
