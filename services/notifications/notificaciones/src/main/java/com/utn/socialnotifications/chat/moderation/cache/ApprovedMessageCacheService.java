package com.utn.socialnotifications.chat.moderation.cache;

/**
 * Service managing Capa 0 Caffeine L1 cache for pre-approved message hashes.
 */
public interface ApprovedMessageCacheService {

    /**
     * Checks if the SHA-256 hash of normalized text exists in the cache.
     *
     * @param normalizedHash SHA-256 hash string.
     * @return true if present in cache (hit), false otherwise (miss).
     */
    boolean containsHash(String normalizedHash);

    /**
     * Stores a SHA-256 hash of an approved message into the cache.
     *
     * @param normalizedHash SHA-256 hash string.
     */
    void markAsApproved(String normalizedHash);

    /**
     * Computes the SHA-256 hex string for a given normalized text.
     *
     * @param normalizedText normalized text string.
     * @return SHA-256 hash as a lower-case hex string.
     */
    String computeHash(String normalizedText);

    /**
     * Returns the current number of items stored in the L1 cache.
     *
     * @return cache item count.
     */
    long size();

    /**
     * Evicts all entries from the approved message cache.
     */
    void invalidateAll();
}
