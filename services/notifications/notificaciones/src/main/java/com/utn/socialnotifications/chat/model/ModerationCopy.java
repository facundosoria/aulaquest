package com.utn.socialnotifications.chat.model;

/**
 * User-facing copy for moderation outcomes. HTTP, WebSocket and history share the same strings
 * so the room never sees a different sentence than the author.
 */
public final class ModerationCopy {

    /** Dictionary or LLM block, and a published message later taken down. */
    public static final String DELETED = "Mensaje eliminado por incumplir las normas de convivencia";

    /** A message waiting for a verdict: unpublished holds (author only) or a report in the room. */
    public static final String IN_REVIEW = "Mensaje en revisión";

    private ModerationCopy() {
        // Constants only.
    }

    /**
     * Text the caller may read. A published tombstone or in-review placeholder replaces the original;
     * everything else keeps the stored content.
     *
     * @param message message whose public text is needed.
     * @return the text to render.
     */
    public static String visibleContent(final ChatMessage message) {
        if (message.getModerationStatus() == ModerationStatus.BLOCKED && message.getPublishedAt() != null) {
            return DELETED;
        }
        if (message.getModerationStatus() == ModerationStatus.PENDING && message.getPublishedAt() != null) {
            return IN_REVIEW;
        }
        return message.getContent();
    }
}
