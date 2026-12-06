package com.utn.socialnotifications.chat.broadcast;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the campaign header and its first message in one transaction, so a failed insert cannot
 * leave a campaign without a message thread.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChatBroadcastStore {

    /** Campaigns. */
    private final ChatBroadcastRepository campaigns;

    /** Campaign messages. */
    private final ChatBroadcastMessageRepository messages;

    /**
     * Creates the store.
     *
     * @param campaignRepository campaigns.
     * @param messageRepository campaign messages.
     */
    public ChatBroadcastStore(final ChatBroadcastRepository campaignRepository,
                              final ChatBroadcastMessageRepository messageRepository) {
        this.campaigns = campaignRepository;
        this.messages = messageRepository;
    }

    /**
     * Persists a campaign and its first message atomically.
     *
     * @param campaign campaign header.
     * @param message first message.
     */
    @Transactional
    public void create(final ChatBroadcast campaign, final ChatBroadcastMessage message) {
        campaigns.save(campaign);
        messages.save(message);
    }

    /**
     * Persists one campaign message.
     *
     * @param message campaign message.
     * @return the persisted message.
     */
    @Transactional
    public ChatBroadcastMessage save(final ChatBroadcastMessage message) {
        return messages.save(message);
    }
}
