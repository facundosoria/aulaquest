package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatMessageMention;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Mentions of a send (HU3/16): which of the people the client picked the message may mention, and
 * storing them with it.
 *
 * <p>Only a course group mentions anybody: in a direct, support or closed room the {@code @} is plain
 * text, and the room reaching the send already means it accepts messages. Somebody who is not an active
 * member, the sender and a repeat are dropped without refusing the message; more distinct people than
 * {@link #MAX_MENTIONS} is a validation error.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MentionStage {

    /** Most distinct people one message may mention. */
    public static final int MAX_MENTIONS = 10;

    /** Mention storage. */
    private final ChatMessageMentionRepository mentions;

    /**
     * Creates the stage.
     *
     * @param mentionRepository mention storage.
     */
    public MentionStage(final ChatMessageMentionRepository mentionRepository) {
        this.mentions = Objects.requireNonNull(mentionRepository, "mentionRepository must not be null");
    }

    /**
     * The people the message will mention.
     *
     * @param room the room, as the access check resolved it.
     * @param command the send.
     * @return members of the course group to mention, in the order they were picked; empty elsewhere.
     * @throws ContentRejectedException when it names more than {@link #MAX_MENTIONS} distinct people.
     */
    public List<UUID> resolve(final ConversationResponse room, final SendMessageCommand command) {
        final Set<UUID> requested = new LinkedHashSet<>(command.mentions());
        requested.remove(null);
        if (requested.size() > MAX_MENTIONS) {
            throw new ContentRejectedException(ContentRejection.TOO_MANY_MENTIONS);
        }
        if (requested.isEmpty() || ChannelType.from(room.kind()) != ChannelType.COURSE_GROUP) {
            return List.of();
        }
        final Set<UUID> members = Set.copyOf(room.memberIds());
        return requested.stream()
                .filter(userId -> !userId.equals(command.senderId()))
                .filter(members::contains)
                .toList();
    }

    /**
     * Stores the mentions of a message, in the transaction that stores the message.
     *
     * @param messageId the stored message.
     * @param mentioned the people it mentions, from {@link #resolve}.
     */
    public void record(final UUID messageId, final List<UUID> mentioned) {
        if (mentioned.isEmpty()) {
            return;
        }
        mentions.saveAll(mentioned.stream().map(userId -> new ChatMessageMention(messageId, userId)).toList());
    }
}
