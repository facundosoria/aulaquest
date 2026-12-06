package com.utn.socialnotifications.chat.moderation.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link ApprovedMessageCacheService} using Caffeine L1
 * cache with LRU eviction and TTL support.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class ApprovedMessageCacheServiceImpl implements ApprovedMessageCacheService {

    /** Maximum number of hash entries stored in L1 cache (LRU eviction). */
    private static final long MAXIMUM_CACHE_SIZE = 10_000L;

    /** Default time-to-live for approved hash cache entries. */
    private static final Duration DEFAULT_TTL = Duration.ofHours(1);

    /** Algorithm name for SHA-256 computation. */
    private static final String HASH_ALGORITHM = "SHA-256";

    /** In-memory Caffeine cache storing approved message hashes with TTL. */
    private final Cache<String, Boolean> approvedHashCache;

    /**
     * Constructs the cache service with the default TTL of 1 hour.
     */
    public ApprovedMessageCacheServiceImpl() {
        this(DEFAULT_TTL);
    }

    /**
     * Constructs the cache service with a configurable TTL.
     *
     * @param ttl duration to retain entries before expiration.
     */
    public ApprovedMessageCacheServiceImpl(
            @Value("${app.chat.moderation.cache.ttl:PT1H}") final Duration ttl) {
        final Duration effectiveTtl = ttl != null ? ttl : DEFAULT_TTL;
        this.approvedHashCache = Caffeine.newBuilder()
                .maximumSize(MAXIMUM_CACHE_SIZE)
                .expireAfterWrite(effectiveTtl)
                .build();
    }

    @Override
    public boolean containsHash(final String normalizedHash) {
        if (normalizedHash == null || normalizedHash.isBlank()) {
            return false;
        }
        return approvedHashCache.getIfPresent(normalizedHash) != null;
    }

    @Override
    public void markAsApproved(final String normalizedHash) {
        if (normalizedHash != null && !normalizedHash.isBlank()) {
            approvedHashCache.put(normalizedHash, Boolean.TRUE);
        }
    }

    @Override
    public String computeHash(final String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return "";
        }
        try {
            final MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            final byte[] hashBytes = digest.digest(normalizedText.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    @Override
    public long size() {
        return approvedHashCache.estimatedSize();
    }

    @Override
    public void invalidateAll() {
        approvedHashCache.invalidateAll();
    }
}
