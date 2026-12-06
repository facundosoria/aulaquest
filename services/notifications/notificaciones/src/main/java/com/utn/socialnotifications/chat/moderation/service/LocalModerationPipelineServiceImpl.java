package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;
import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link LocalModerationPipelineService} coordinating
 * Capa 0 Caffeine L1 exact match cache and Capa 1 Aho-Corasick lexical scanner.
 */
@Service
public final class LocalModerationPipelineServiceImpl implements LocalModerationPipelineService {

    /** Text normalization service. */
    private final TextNormalizationService normalizationService;

    /** Capa 0 Caffeine L1 cache service. */
    private final ApprovedMessageCacheService cacheService;

    /** Capa 1 in-memory lexical filter service. */
    private final LexicalFilterService lexicalFilterService;

    /**
     * Constructs the orchestrator with required sub-services.
     *
     * @param normService text normalization service.
     * @param appCacheService approved message cache service.
     * @param lexFilterService lexical filter service.
     */
    @Autowired
    public LocalModerationPipelineServiceImpl(final TextNormalizationService normService,
                                              final ApprovedMessageCacheService appCacheService,
                                              final LexicalFilterService lexFilterService) {
        this.normalizationService = Objects.requireNonNull(normService, "normService must not be null");
        this.cacheService = Objects.requireNonNull(appCacheService, "appCacheService must not be null");
        this.lexicalFilterService = Objects.requireNonNull(lexFilterService, "lexFilterService must not be null");
    }

    @Override
    public LocalModerationVerdict evaluate(final String rawBody) {
        final long start = System.currentTimeMillis();

        if (rawBody == null || rawBody.isBlank()) {
            return new LocalModerationVerdict(
                    LocalFilterStatus.BLOCKED_LOCAL,
                    true,
                    false,
                    "",
                    "",
                    null,
                    null,
                    System.currentTimeMillis() - start
            );
        }

        // 1. Text normalization (HU4/1 T02)
        final String normalizedText = normalizationService.normalize(rawBody);
        final String hash = cacheService.computeHash(normalizedText);

        // 2. Capa 0 — Exact match Caffeine L1 Cache (<2ms, HU4/1 T03)
        if (cacheService.containsHash(hash)) {
            return new LocalModerationVerdict(
                    LocalFilterStatus.CACHE_HIT,
                    false,
                    false,
                    normalizedText,
                    hash,
                    null,
                    null,
                    System.currentTimeMillis() - start
            );
        }

        // 3. Capa 1 — Aho-Corasick in-memory automaton + regex (<25ms, HU4/1 T04)
        final LexicalFilterResult lexicalResult = lexicalFilterService.scanText(normalizedText);
        final long latency = System.currentTimeMillis() - start;

        if (lexicalResult.status() == LocalFilterStatus.BLOCKED_LOCAL) {
            return new LocalModerationVerdict(
                    LocalFilterStatus.BLOCKED_LOCAL,
                    true,
                    false,
                    normalizedText,
                    hash,
                    lexicalResult.matchedTerm(),
                    lexicalResult.matchedCategory(),
                    latency
            );
        }

        if (lexicalResult.status() == LocalFilterStatus.SUSPECT) {
            return new LocalModerationVerdict(
                    LocalFilterStatus.SUSPECT,
                    false,
                    true,
                    normalizedText,
                    hash,
                    lexicalResult.matchedTerm(),
                    TermCategory.SUSPECT,
                    latency
            );
        }

        cacheService.markAsApproved(hash);
        return new LocalModerationVerdict(
                LocalFilterStatus.ALLOWED,
                false,
                false,
                normalizedText,
                hash,
                null,
                null,
                latency
        );
    }
}
