package com.utn.socialnotifications.chat.architecture.fixtures;

import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;

/**
 * Fixture for R9: it lives outside {@code ..chat.outbox..} and holds the chat outbox repository,
 * which is exactly what R9 must catch. Never referenced by production code.
 */
public class OutboxRepositoryUserOutsideOutbox {

    private final ChatOutboxEventRepository chatOutboxEventRepository;

    /**
     * Creates the fixture.
     *
     * @param chatOutboxEventRepository repository the fixture must hold to break the rule
     */
    public OutboxRepositoryUserOutsideOutbox(final ChatOutboxEventRepository chatOutboxEventRepository) {
        this.chatOutboxEventRepository = chatOutboxEventRepository;
    }

    /**
     * Hands back the repository it was given, which R9 must reject.
     *
     * @return the repository held from outside the outbox package
     */
    public ChatOutboxEventRepository chatOutboxEventRepository() {
        return chatOutboxEventRepository;
    }
}
