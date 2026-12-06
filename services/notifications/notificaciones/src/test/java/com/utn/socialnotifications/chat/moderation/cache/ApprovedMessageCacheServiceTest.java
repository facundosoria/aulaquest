package com.utn.socialnotifications.chat.moderation.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ApprovedMessageCacheServiceTest {

    private ApprovedMessageCacheService cacheService;

    @BeforeEach
    void setUp() {
        cacheService = new ApprovedMessageCacheServiceImpl();
    }

    @Test
    @DisplayName("Should compute consistent SHA-256 hex hash for normalized text")
    void shouldComputeConsistentSha256() {
        String text = "holamundo";
        String hash1 = cacheService.computeHash(text);
        String hash2 = cacheService.computeHash(text);

        assertNotNull(hash1);
        assertEquals(64, hash1.length());
        assertEquals(hash1, hash2);
    }

    @Test
    @DisplayName("Should detect cache hit when hash was previously marked as approved")
    void shouldDetectCacheHit() {
        String hash = cacheService.computeHash("holamundo");

        assertFalse(cacheService.containsHash(hash));
        cacheService.markAsApproved(hash);
        assertTrue(cacheService.containsHash(hash));
    }

    @Test
    @DisplayName("Should return false for null or blank hash lookup")
    void shouldHandleNullOrBlankHash() {
        assertFalse(cacheService.containsHash(null));
        assertFalse(cacheService.containsHash("   "));
    }

    @Test
    @DisplayName("Should track cache size accurately")
    void shouldTrackCacheSize() {
        assertEquals(0, cacheService.size());
        cacheService.markAsApproved("hash1");
        cacheService.markAsApproved("hash2");
        assertEquals(2, cacheService.size());
    }

    @Test
    @DisplayName("Should invalidate all cached hashes when invalidateAll is called")
    void shouldInvalidateAllHashes() {
        cacheService.markAsApproved("hash1");
        cacheService.markAsApproved("hash2");
        assertEquals(2, cacheService.size());

        cacheService.invalidateAll();

        assertEquals(0, cacheService.size());
        assertFalse(cacheService.containsHash("hash1"));
        assertFalse(cacheService.containsHash("hash2"));
    }
}
