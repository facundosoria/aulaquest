package com.utn.socialnotifications.chat.moderation.dto;

import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;

/**
 * Complete verdict of Phase 1 local moderation (Capa 0 cache + Capa 1 lexicon).
 *
 * @param status verdict enum (CACHE_HIT, ALLOWED, SUSPECT, BLOCKED_LOCAL).
 * @param blocked whether the message is blocked by local rules.
 * @param requiresAi whether the message needs Capa 2 LLM analysis (SUSPECT).
 * @param normalizedText pre-processed normalized text.
 * @param normalizedHash SHA-256 hash of normalized text.
 * @param matchedTerm matched word or regex, if any.
 * @param matchedCategory category of matched term, if any.
 * @param latencyMs execution time in milliseconds.
 */
@SuppressWarnings("PMD.CommentSize")
public record LocalModerationVerdict(
        LocalFilterStatus status,
        boolean blocked,
        boolean requiresAi,
        String normalizedText,
        String normalizedHash,
        String matchedTerm,
        TermCategory matchedCategory,
        long latencyMs
) {
}
