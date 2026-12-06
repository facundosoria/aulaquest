package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChatMessageMention;
import com.utn.socialnotifications.chat.model.ChatMessageMentionId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * People each group message mentions (HU3/16).
 */
public interface ChatMessageMentionRepository extends JpaRepository<ChatMessageMention, ChatMessageMentionId> {

    /**
     * Mentions of one message.
     *
     * @param messageId message identifier.
     * @return its mentions.
     */
    List<ChatMessageMention> findByMessageId(UUID messageId);

    /**
     * Mentions of several messages, read in one query for a history page.
     *
     * @param messageIds message identifiers.
     * @return their mentions.
     */
    List<ChatMessageMention> findByMessageIdIn(Collection<UUID> messageIds);

    /**
     * People one message mentions.
     *
     * @param messageId message identifier.
     * @return the people mentioned, empty when it mentions nobody.
     */
    default List<UUID> mentionedUserIds(final UUID messageId) {
        return findByMessageId(messageId).stream().map(ChatMessageMention::getMentionedUserId).toList();
    }

    /**
     * People each message of a page mentions.
     *
     * @param messageIds message identifiers.
     * @return people mentioned, by message; absent when nobody is.
     */
    default Map<UUID, List<UUID>> mentionedUserIdsByMessage(final Collection<UUID> messageIds) {
        if (messageIds.isEmpty()) {
            return Map.of();
        }
        return findByMessageIdIn(messageIds).stream().collect(Collectors.groupingBy(
                ChatMessageMention::getMessageId,
                Collectors.mapping(ChatMessageMention::getMentionedUserId, Collectors.toList())));
    }
}
