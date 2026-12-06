package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.model.ChatMessage;
import java.util.UUID;

/**
 * Service to persist the AI agent's response to an invocation (HU 5/4 - T01, RF-IA-02).
 * Assigns retention_class = AI and the shared invocation_id.
 */
public interface AgentResponseService {

    /**
     * Persists the agent's response linked to the invocation unit.
     *
     * @param channelId destination channel.
     * @param agentAuthorId identifier the agent writes under.
     * @param content agent response text.
     * @param invocationId shared invocation identifier with the prompt.
     * @param parentMessageId student message being answered (or null).
     * @return persisted message with AuthorRole.AGENT, RetentionClass.AI, and invocationId.
     */
    ChatMessage persistResponse(UUID channelId, UUID agentAuthorId, String content, UUID invocationId, UUID parentMessageId);
}
