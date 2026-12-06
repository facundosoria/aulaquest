package com.utn.socialnotifications.chat.websocket.fixtures;

import com.utn.socialnotifications.chat.repository.ChatMessageRepository;

/**
 * Fixture for R2: it lives in {@code ..chat.websocket..} and holds a repository, which is exactly
 * what R2 must catch. Kept in its own subpackage so importing it for the negative proof never drags
 * the real websocket classes in. Never referenced by production code.
 */
public class WebsocketHoldingRepository {

    private final ChatMessageRepository chatMessageRepository;

    /**
     * Creates the fixture.
     *
     * @param chatMessageRepository repository the fixture must hold to break the rule
     */
    public WebsocketHoldingRepository(final ChatMessageRepository chatMessageRepository) {
        this.chatMessageRepository = chatMessageRepository;
    }

    /**
     * Hands back the repository it was given, which R2 must reject.
     *
     * @return the repository held from the transport layer
     */
    public ChatMessageRepository chatMessageRepository() {
        return chatMessageRepository;
    }
}
