package com.utn.socialnotifications.chat.message;

import java.util.UUID;

/**
 * Port to evaluate if an {@code @agente} invocation is permitted under quota/rate limits (HU 5/4 - T01, BR-03).
 */
public interface AgentInvocationLimiter {

    /**
     * Checks if the invocation is allowed for the given sender in the channel.
     *
     * @param channelId destination channel.
     * @param senderId who sent the invocation.
     * @return true if allowed; false if rejected by invocation limit (BR-03).
     */
    boolean allowInvocation(UUID channelId, UUID senderId);
}
