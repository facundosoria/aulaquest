package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;

/**
 * HTTP client for synchronous evaluation of candidate messages by the LLM
 * moderation service (Capa 2).
 */
public interface LlmModerationClient {

    /**
     * Calls the LLM moderation service via API Gateway.
     *
     * @param request evaluation request with the candidate message and context.
     * @return decision response, or a fallback PENDING response on failure.
     */
    LlmModerationResponse evaluate(LlmModerationRequest request);
}
