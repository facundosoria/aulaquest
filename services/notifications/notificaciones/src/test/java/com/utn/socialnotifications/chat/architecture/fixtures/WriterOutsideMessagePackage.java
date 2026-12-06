package com.utn.socialnotifications.chat.architecture.fixtures;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;

/**
 * Fixture for R1: it lives outside {@code ..chat.message..} and inserts through the chat message
 * repository, which is exactly what R1 must catch. Never referenced by production code.
 */
public class WriterOutsideMessagePackage {

    private final ChatMessageRepository chatMessageRepository;

    /**
     * Creates the fixture.
     *
     * @param chatMessageRepository repository the fixture must reach to break the rule
     */
    public WriterOutsideMessagePackage(final ChatMessageRepository chatMessageRepository) {
        this.chatMessageRepository = chatMessageRepository;
    }

    /**
     * Inserts through the repository, which R1 must reject.
     *
     * @param message row to insert
     * @return the saved row
     */
    public ChatMessage insert(final ChatMessage message) {
        return chatMessageRepository.save(message);
    }
}
