package com.utn.socialnotifications.chat.architecture.fixtures;

import com.utn.socialnotifications.chat.message.MessageWriter;

/**
 * Fixture for R3: it reaches {@link MessageWriter} without going through {@code SendMessageUseCase},
 * which is exactly what R3 must catch. Never referenced by production code.
 */
public class MessageWriterUserOutsideUseCase {

    private final MessageWriter messageWriter;

    /**
     * Creates the fixture.
     *
     * @param messageWriter writer the fixture must reach to break the rule
     */
    public MessageWriterUserOutsideUseCase(final MessageWriter messageWriter) {
        this.messageWriter = messageWriter;
    }

    /**
     * Hands back the writer it was given, which R3 must reject.
     *
     * @return the writer outside the use case
     */
    public MessageWriter messageWriter() {
        return messageWriter;
    }
}
