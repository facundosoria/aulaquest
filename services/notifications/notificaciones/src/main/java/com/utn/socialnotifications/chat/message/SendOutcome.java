package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;

/**
 * What a send produced.
 *
 * @param message the stored message.
 * @param replayed true when the client had already sent it under the same identifier, so nothing new
 *                 was stored, moderated or announced.
 */
@SuppressWarnings("PMD.CommentSize")
public record SendOutcome(ChatMessage message, boolean replayed) {

    /**
     * Whether the message is kept but not delivered yet because moderation did not decide in time. The
     * author gets it accepted, the room does not see it.
     *
     * @return true when the message is pending moderation.
     */
    public boolean pending() {
        return message.getModerationStatus() == ModerationStatus.PENDING;
    }
}
