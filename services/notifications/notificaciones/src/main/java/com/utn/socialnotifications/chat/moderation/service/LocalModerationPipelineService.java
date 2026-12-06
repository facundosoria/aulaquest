package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;

/**
 * Orchestrator for Phase 1 local moderation pipeline
 * (Capa 0 Caffeine L1 + Capa 1 Lexical).
 */
public interface LocalModerationPipelineService {

    /**
     * Evaluates a message body through Capa 0 (Caffeine L1) and Capa 1 (Aho-Corasick).
     *
     * @param rawBody raw text of the message.
     * @return verdict containing moderation status, normalized text, and metadata.
     */
    LocalModerationVerdict evaluate(String rawBody);
}
