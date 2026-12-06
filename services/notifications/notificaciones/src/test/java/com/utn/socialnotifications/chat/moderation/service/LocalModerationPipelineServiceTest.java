package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;
import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LocalModerationPipelineServiceTest {

    @Mock
    private TextNormalizationService normalizationService;

    @Mock
    private ApprovedMessageCacheService cacheService;

    @Mock
    private LexicalFilterService lexicalFilterService;

    private LocalModerationPipelineService pipelineService;

    @BeforeEach
    void setUp() {
        pipelineService = new LocalModerationPipelineServiceImpl(
                normalizationService,
                cacheService,
                lexicalFilterService
        );
    }

    @Test
    @DisplayName("Should return CACHE_HIT without invoking Aho-Corasick when hash is in Caffeine L1")
    void shouldReturnCacheHitWithoutInvokingAhoCorasick() {
        when(normalizationService.normalize("hola profe")).thenReturn("hola profe");
        when(cacheService.computeHash("hola profe")).thenReturn("hash123");
        when(cacheService.containsHash("hash123")).thenReturn(true);

        LocalModerationVerdict verdict = pipelineService.evaluate("hola profe");

        assertNotNull(verdict);
        assertEquals(LocalFilterStatus.CACHE_HIT, verdict.status());
        assertFalse(verdict.blocked());
        assertFalse(verdict.requiresAi());
        verify(lexicalFilterService, never()).scanText(anyString());
    }

    @Test
    @DisplayName("Should return BLOCKED_LOCAL when lexical filter matches an EXPLICIT term")
    void shouldReturnBlockedLocalForExplicitMatch() {
        when(normalizationService.normalize("sos una mierda")).thenReturn("sos una mierda");
        when(cacheService.computeHash("sos una mierda")).thenReturn("hash456");
        when(cacheService.containsHash("hash456")).thenReturn(false);
        when(lexicalFilterService.scanText("sos una mierda")).thenReturn(
                new LexicalFilterResult(LocalFilterStatus.BLOCKED_LOCAL, "mierda", TermCategory.EXPLICIT)
        );

        LocalModerationVerdict verdict = pipelineService.evaluate("sos una mierda");

        assertNotNull(verdict);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, verdict.status());
        assertTrue(verdict.blocked());
        assertFalse(verdict.requiresAi());
        assertEquals("mierda", verdict.matchedTerm());
    }

    @Test
    @DisplayName("Should return SUSPECT requiring AI when lexical filter matches a SUSPECT term")
    void shouldReturnSuspectForAmbiguousTerm() {
        when(normalizationService.normalize("me quiero matar")).thenReturn("me quiero matar");
        when(cacheService.computeHash("me quiero matar")).thenReturn("hash789");
        when(cacheService.containsHash("hash789")).thenReturn(false);
        when(lexicalFilterService.scanText("me quiero matar")).thenReturn(
                new LexicalFilterResult(LocalFilterStatus.SUSPECT, "matar", TermCategory.SUSPECT)
        );

        LocalModerationVerdict verdict = pipelineService.evaluate("me quiero matar");

        assertNotNull(verdict);
        assertEquals(LocalFilterStatus.SUSPECT, verdict.status());
        assertFalse(verdict.blocked());
        assertTrue(verdict.requiresAi());
        assertEquals("matar", verdict.matchedTerm());
    }

    @Test
    @DisplayName("Should return ALLOWED when message is clean and passes both cache and dictionary")
    void shouldReturnAllowedForCleanMessage() {
        when(normalizationService.normalize("consulta clase")).thenReturn("consultaclase");
        when(cacheService.computeHash("consultaclase")).thenReturn("hashclean");
        when(cacheService.containsHash("hashclean")).thenReturn(false);
        when(lexicalFilterService.scanText("consultaclase")).thenReturn(LexicalFilterResult.allowed());

        LocalModerationVerdict verdict = pipelineService.evaluate("consulta clase");

        assertNotNull(verdict);
        assertEquals(LocalFilterStatus.ALLOWED, verdict.status());
        assertFalse(verdict.blocked());
        assertFalse(verdict.requiresAi());
    }

    @Test
    @DisplayName("Should block blank or null messages directly")
    void shouldBlockBlankMessages() {
        LocalModerationVerdict nullVerdict = pipelineService.evaluate(null);
        LocalModerationVerdict blankVerdict = pipelineService.evaluate("   ");

        assertTrue(nullVerdict.blocked());
        assertTrue(blankVerdict.blocked());
    }
}
