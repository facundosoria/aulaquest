package com.utn.socialnotifications.chat.live;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Stable identifier of this replica inside the Redis fan-out.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatReplicaId {

    /** Identifier built from the application name and a random suffix. */
    private final String identifier;

    /**
     * Creates the identifier.
     *
     * @param applicationName application name used as a readable prefix.
     */
    public ChatReplicaId(@Value("${spring.application.name:chat}") final String applicationName) {
        this.identifier = applicationName + "-" + UUID.randomUUID();
    }

    /**
     * Returns the replica identifier.
     *
     * @return identifier.
     */
    public String value() {
        return identifier;
    }
}
