package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for the Phase 1 local moderation pipeline (Capa 0 + Capa 1).
 */
@SpringBootTest
@Transactional
@DisplayName("HU 4/1 / T07 - Local Moderation Pipeline Integration Suite")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class LocalModerationPipelineIntegrationTest {

    @Autowired
    private LocalModerationPipelineService pipelineService;

    @Autowired
    private ModerationDictionaryRepository dictionaryRepository;

    @Autowired
    private LexicalFilterService lexicalFilterService;

    @BeforeEach
    void setUp() {
        // Prepare dictionary terms
        dictionaryRepository.save(ModerationDictionaryTerm.builder()
                .term("insulto fuerte")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .build());
        dictionaryRepository.save(ModerationDictionaryTerm.builder()
                .term("palabra rara")
                .category(TermCategory.SUSPECT)
                .isRegex(false)
                .build());
        dictionaryRepository.save(ModerationDictionaryTerm.builder()
                .term(".*t[o0]xic[o0].*")
                .category(TermCategory.EXPLICIT)
                .isRegex(true)
                .build());
        dictionaryRepository.flush();

        // Reload lexical filter to pick up db changes
        lexicalFilterService.reloadDictionary();
    }

    @Test
    @DisplayName("T07-01: Message with EXPLICIT term should be blocked by Capa 1")
    void testExplicitTermBlocksMessage() {
        LocalModerationVerdict verdict = pipelineService
                .evaluate("Este es un insulto fuerte !!");

        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, verdict.status());
        assertTrue(verdict.blocked());
        assertFalse(verdict.requiresAi());
        assertEquals("insulto fuerte", verdict.matchedTerm());
    }

    @Test
    @DisplayName("T07-02: Message with SUSPECT term should require AI validation")
    void testSuspectTermRequiresAi() {
        LocalModerationVerdict verdict = pipelineService
                .evaluate("Una palabra rara en el texto");

        assertEquals(LocalFilterStatus.SUSPECT, verdict.status());
        assertFalse(verdict.blocked());
        assertTrue(verdict.requiresAi());
        assertEquals("palabra rara", verdict.matchedTerm());
    }

    @Test
    @DisplayName("T07-03: Message with EXPLICIT regex match should be blocked by Capa 1")
    void testExplicitRegexTermBlocksMessage() {
        LocalModerationVerdict verdict = pipelineService.evaluate("Eres muy t0xic0");

        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, verdict.status());
        assertTrue(verdict.blocked());
        assertFalse(verdict.requiresAi());
        assertEquals(".*t[o0]xic[o0].*", verdict.matchedTerm());
    }

    @Test
    @DisplayName("T07-04: Clean message should be allowed and cached")
    void testCleanMessageAllowedAndCached() {
        String cleanMessage = "Hola a todos, ¿como estan?";

        // First pass: goes through Aho-Corasick, returns ALLOWED
        LocalModerationVerdict firstVerdict = pipelineService.evaluate(cleanMessage);

        assertEquals(LocalFilterStatus.ALLOWED, firstVerdict.status());
        assertFalse(firstVerdict.blocked());
        assertFalse(firstVerdict.requiresAi());

        // Second pass: should be a CACHE_HIT
        LocalModerationVerdict secondVerdict = pipelineService.evaluate(cleanMessage);

        assertEquals(LocalFilterStatus.CACHE_HIT, secondVerdict.status());
        assertFalse(secondVerdict.blocked());
        assertFalse(secondVerdict.requiresAi());
    }

    @Test
    @DisplayName("T07-05: Normalized clean message hits the cache")
    void testNormalizedCleanMessageHitsCache() {
        String baseMessage = "Mensaje normal";
        pipelineService.evaluate(baseMessage); // First pass, stores in cache

        // Different spacing/accents, should normalize to same hash
        String trickyMessage = "   Ménsajé   normál   ";
        LocalModerationVerdict trickyVerdict = pipelineService.evaluate(trickyMessage);

        assertEquals(LocalFilterStatus.CACHE_HIT, trickyVerdict.status());
    }

    @Test
    @DisplayName("T07-06: Message with phonetic evasion should be blocked by Capa 1 secondary scan")
    void testPhoneticEvasionBlockedBySecondaryScan() {
        dictionaryRepository.save(ModerationDictionaryTerm.builder()
                .term("putito")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .build());
        dictionaryRepository.flush();
        lexicalFilterService.reloadDictionary();

        LocalModerationVerdict verdict = pipelineService.evaluate("Sos un pvtito");

        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, verdict.status());
        assertTrue(verdict.blocked());
        assertFalse(verdict.requiresAi());
        assertEquals("putito", verdict.matchedTerm());
    }
}
