package com.utn.socialnotifications.chat.model;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * What a message shows of the message it answers: who wrote it and the first words, so the client
 * can draw the quote without loading the parent.
 *
 * <p>A parent that moderation kept out of the room, that an AI interaction produced, that belongs to
 * another channel or that no longer exists is never revealed: the reference stays, with
 * {@code available} false and no author or text, so the client can say the original is not available.</p>
 *
 * @param messageId message it answers.
 * @param type how it relates to it: {@code QUOTE} or {@code THREAD_REPLY}.
 * @param authorId who wrote the parent, null when it is not available.
 * @param content first characters of the parent, null when it is not available.
 * @param available whether the parent can be shown.
 */
@SuppressWarnings("PMD.CommentSize")
public record ReplyReference(UUID messageId, String type, UUID authorId, String content, boolean available) {

    /** Longest text of the parent a reply carries, in characters. */
    public static final int PREVIEW_LENGTH = 140;

    /**
     * Builds the reference of a reply whose parent is already at hand.
     *
     * @param reply message that may answer another one.
     * @param parent message it answers, or null when it is gone.
     * @return the reference, or null when the message answers nothing.
     */
    public static ReplyReference of(final ChatMessage reply, final ChatMessage parent) {
        return of(reply.getParentMessageId(), reply.getReplyType().name(), reply.getChannelId(), parent);
    }

    /**
     * Builds the reference of a reply, reading the parent only when there is one.
     *
     * @param reply message that may answer another one.
     * @param lookup how to read a message by its identifier.
     * @return the reference, or null when the message answers nothing.
     */
    public static ReplyReference resolve(final ChatMessage reply,
                                         final Function<UUID, Optional<ChatMessage>> lookup) {
        if (reply.getParentMessageId() == null) {
            return null;
        }
        return of(reply, lookup.apply(reply.getParentMessageId()).orElse(null));
    }

    /**
     * Builds the reference from what a message says about its parent.
     *
     * @param parentId message it answers, or null.
     * @param type how it relates to it.
     * @param channelId channel of the reply: a parent of another channel is never shown.
     * @param parent the parent, or null when it is gone.
     * @return the reference, or null when the message answers nothing.
     */
    public static ReplyReference of(final UUID parentId, final String type, final UUID channelId,
                                    final ChatMessage parent) {
        if (parentId == null) {
            return null;
        }
        if (parent == null || !channelId.equals(parent.getChannelId()) || parent.isHiddenFromRoom()
                || parent.getRetentionClass() == RetentionClass.AI) {
            return new ReplyReference(parentId, type, null, null, false);
        }
        return new ReplyReference(parent.getId(), type, parent.getAuthorId(), preview(parent.visibleContent()), true);
    }

    /**
     * Cuts a text to the length of a preview without splitting a character made of two units.
     *
     * @param text full text.
     * @return the text, or its first {@link #PREVIEW_LENGTH} characters.
     */
    private static String preview(final String text) {
        if (text.codePointCount(0, text.length()) <= PREVIEW_LENGTH) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, PREVIEW_LENGTH));
    }
}
