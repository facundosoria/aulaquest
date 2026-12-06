package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.dto.ConversationResponse;
import java.util.UUID;

/**
 * Facts the authorization rules read for one send attempt.
 *
 * @param senderId who sends.
 * @param room the room as the sender sees it, with {@code canWrite} for that sender.
 */
@SuppressWarnings("PMD.CommentSize")
public record SendContext(UUID senderId, ConversationResponse room) {
}
