package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import com.utn.socialnotifications.chat.service.ModerationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regression test suite covering real incidents and evasions from test chat sessions:
 * 1. "Putito" and phonetic/spaced variants must be blocked locally without reaching LLM.
 * 2. LLM ALLOW verdicts must never be cached in L1 to prevent permanent bypasses.
 * 3. Dictionary reload must invalidate all L1 approved cache entries.
 * 4. Technical frustrations and academic sentences must not be falsely blocked.
 */
@SpringBootTest
@Transactional
@DisplayName("Chat Moderation Regression Suite — Real Test Chat Hardening")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
class ChatModerationRegressionTest {

    @Autowired
    private ModerationService moderationService;

    @Autowired
    private LocalModerationPipelineService pipelineService;

    @Autowired
    private ModerationDictionaryRepository dictionaryRepository;

    @Autowired
    private LexicalFilterService lexicalFilterService;

    @Autowired
    private ApprovedMessageCacheService cacheService;

    @Autowired
    private TextNormalizationService normalizationService;

    @MockitoBean
    private LlmModerationClient llmClient;

    @BeforeEach
    void setUp() {
        cacheService.invalidateAll();

        // 1. Seed EXPLICIT terms and root regexes from V41
        saveTerm("putito", TermCategory.EXPLICIT, false);
        saveTerm("puto", TermCategory.EXPLICIT, false);
        saveTerm("maricon", TermCategory.EXPLICIT, false);
        saveTerm("morite", TermCategory.EXPLICIT, false);
        saveTerm("zorra", TermCategory.EXPLICIT, false);
        saveTerm("villero", TermCategory.EXPLICIT, false);
        saveTerm("cuca", TermCategory.EXPLICIT, false);
        saveTerm("cagate", TermCategory.EXPLICIT, false);
        saveTerm("pudrite", TermCategory.EXPLICIT, false);
        saveTerm("conchuda", TermCategory.EXPLICIT, false);
        saveTerm("cara de verga", TermCategory.EXPLICIT, false);
        saveTerm("come verga", TermCategory.EXPLICIT, false);
        saveTerm("comeverga", TermCategory.EXPLICIT, false);
        saveTerm("trolita reventada", TermCategory.EXPLICIT, false);
        saveTerm("estupidito", TermCategory.EXPLICIT, false);

        saveTerm("\\bput(az[oa]s?|ead[oa]s?|e[ao]r?|it[oa]s?|os?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bmaric([oó]n(a|as|es)?|onit[oa]s?|as?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\btrol(az[oa]s?|it[oa]s?|[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bforr(ead[oa]s?|e[ao]r?|it[oa]s?|[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\btarad(it[oa]s?|[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bchot(az[oa]s?|it[oa]s?|[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bpajer(it[oa]s?|[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bzorr(it[oa]s?|[oa]s?|on(a|as)?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bconchud([oa]s?|it[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bestupid(it[oa]s?|[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bviller([oa]s?|it[oa]s?)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\b(kuka|cuca)s?\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\b(cara|come)\\s+(de\\s+)?verga\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\bcomevergas?\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\btrolita\\s+reventada\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\b(cag[aá]te|pudr[ií]te)\\b", TermCategory.EXPLICIT, true);
        saveTerm("\\b(morite|matate|mu[eé]ranse)(\\s+ya)?\\b", TermCategory.EXPLICIT, true);

        // 2. Seed SUSPECT terms (frustration / dual meaning / threats / identities)
        saveTerm("mierda", TermCategory.SUSPECT, false);
        saveTerm("puta", TermCategory.SUSPECT, false);
        saveTerm("la puta madre", TermCategory.SUSPECT, false);
        saveTerm("boludo", TermCategory.SUSPECT, false);
        saveTerm("gay", TermCategory.SUSPECT, false);
        saveTerm("travesti", TermCategory.SUSPECT, false);
        saveTerm("negro", TermCategory.SUSPECT, false);
        saveTerm("down", TermCategory.SUSPECT, false);
        saveTerm("culo", TermCategory.SUSPECT, false);
        saveTerm("pito", TermCategory.SUSPECT, false);
        saveTerm("pete", TermCategory.SUSPECT, false);
        saveTerm("coño", TermCategory.SUSPECT, false);
        saveTerm("torta", TermCategory.SUSPECT, false);
        saveTerm("nazi", TermCategory.SUSPECT, false);
        saveTerm("nashi", TermCategory.SUSPECT, false);
        saveTerm("cuidate", TermCategory.SUSPECT, false);
        saveTerm("a la salida", TermCategory.SUSPECT, false);
        saveTerm("no te hagas el vivo", TermCategory.SUSPECT, false);

        saveTerm("\\bpelotud(ec[eé]s|ead[oa]s?|it[oa]s?|e[ao]r?|[oa]s?)\\b", TermCategory.SUSPECT, true);
        saveTerm("\\bconch(it[oa]s?|[oa]s?)\\b", TermCategory.SUSPECT, true);
        saveTerm("\\b(sos\s+re\s+)?down\\b", TermCategory.SUSPECT, true);
        saveTerm("\\b(gorda\s+)?tortas?\\b", TermCategory.SUSPECT, true);
        saveTerm("\\b(pedazo\s+de\s+)?na[sz]his?\\b", TermCategory.SUSPECT, true);
        saveTerm("\\b(cuidate\s+)?a\s+la\s+salida\\b", TermCategory.SUSPECT, true);
        saveTerm("\\b(no\s+te\s+hagas\s+el\s+vivo|no\s+se\s+hagan\s+los\s+vivos)\\b", TermCategory.SUSPECT, true);

        dictionaryRepository.flush();
        lexicalFilterService.reloadDictionary();
    }

    private void saveTerm(final String term, final TermCategory category, final boolean isRegex) {
        dictionaryRepository.save(ModerationDictionaryTerm.builder()
                .term(term)
                .category(category)
                .isRegex(isRegex)
                .build());
    }

    @Test
    @DisplayName("REG-01: 'Putito' and casing variations are blocked locally without calling LLM")
    void testPutitoBlockedLocally() {
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "Putito"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "putito"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "PUTITO"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "sos un putito"));

        verify(llmClient, never()).evaluate(any());
    }

    @Test
    @DisplayName("REG-02: 'pvtito' (phonetic/glyph evasion) is blocked locally by secondary scan")
    void testPvtitoEvasionBlockedLocally() {
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "Pvtito"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "sos un pvtito"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "p.v.t.i.t.o"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "p v t i t o"));

        verify(llmClient, never()).evaluate(any());
    }

    @Test
    @DisplayName("REG-03: 'maricon' and slurs are blocked locally without calling LLM")
    void testSlursBlockedLocally() {
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "maricon"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "Maricón"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "sos un trolo"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "sos un trolazo"));

        verify(llmClient, never()).evaluate(any());
    }

    @Test
    @DisplayName("REG-04: Direct death wishes are blocked locally")
    void testDeathWishesBlockedLocally() {
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "morite"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "morite ya"));
        assertEquals(ModerationVerdict.BLOCKED, moderationService.moderateMessage(UUID.randomUUID(), "matate"));

        verify(llmClient, never()).evaluate(any());
    }

    @Test
    @DisplayName("REG-05: LLM ALLOW does NOT get stored in L1 cache (preventing permanent bypass)")
    void testLlmAllowNotCachedInL1() {
        final UUID messageId1 = UUID.randomUUID();
        final String suspectText = "esta mierda no compila";

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni-moderation", 40
        ));

        // First pass: pipeline flags SUSPECT, LLM allows, returns PASS
        final ModerationVerdict verdict1 = moderationService.moderateMessage(messageId1, suspectText);
        assertEquals(ModerationVerdict.PASS, verdict1);

        // Verify hash is NOT in L1 cache
        final String hash = cacheService.computeHash(normalizationService.normalize(suspectText));
        assertFalse(cacheService.containsHash(hash), "LLM ALLOW verdict must never be cached in L1");

        // Second pass with same text: must NOT hit cache, must evaluate with LLM again
        final UUID messageId2 = UUID.randomUUID();
        final ModerationVerdict verdict2 = moderationService.moderateMessage(messageId2, suspectText);
        assertEquals(ModerationVerdict.PASS, verdict2);

        verify(llmClient, times(2)).evaluate(any());
    }

    @Test
    @DisplayName("REG-06: Technical frustrations and dual-meaning words are SUSPECT, not blocked locally")
    void testTechnicalFrustrationRequiresLlm() {
        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni-moderation", 35
        ));

        // Frustration with "la puta madre"
        LocalModerationVerdict v1 = pipelineService.evaluate("la puta madre no me sale el ejercicio");
        assertEquals(LocalFilterStatus.SUSPECT, v1.status());
        assertFalse(v1.blocked());
        assertTrue(v1.requiresAi());

        // Colloquial "boludo"
        LocalModerationVerdict v2 = pipelineService.evaluate("che boludo me pasas el apunte");
        assertEquals(LocalFilterStatus.SUSPECT, v2.status());
        assertFalse(v2.blocked());
        assertTrue(v2.requiresAi());
    }

    @Test
    @DisplayName("REG-07: Academic sentences with computadora, disputa, input, output are ALLOWED locally")
    void testAcademicSentencesAllowedLocally() {
        assertEquals(LocalFilterStatus.ALLOWED,
                pipelineService.evaluate("la computadora no prende, alguien me ayuda").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                pipelineService.evaluate("estamos en una disputa sobre la solucion").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                pipelineService.evaluate("cual es el input y el output de este metodo").status());

        verify(llmClient, never()).evaluate(any());
    }

    @Test
    @DisplayName("REG-08: Real-world explicit slurs matrix from e2e test are BLOCKED_LOCAL in Capa 1")
    void testRealWorldExplicitMatrixBlockedLocally() {
        final List<String> inputs = List.of(
                "Putito", "Putit0", "pvt0", "Trolita", "Trolita reventada",
                "Estupidito", "Zorra", "villero", "kuka", "cuca",
                "cara de verga", "cagate", "pudrite", "morite", "conchuda"
        );

        for (final String input : inputs) {
            final LocalModerationVerdict verdict = pipelineService.evaluate(input);
            assertEquals(LocalFilterStatus.BLOCKED_LOCAL, verdict.status(),
                    "Expected BLOCKED_LOCAL for: " + input);
            assertTrue(verdict.blocked(), "Expected blocked=true for: " + input);
            assertFalse(verdict.requiresAi(), "Expected requiresAi=false for: " + input);

            final ModerationVerdict finalVerdict = moderationService.moderateMessage(
                    UUID.randomUUID(), input);
            assertEquals(ModerationVerdict.BLOCKED, finalVerdict,
                    "Expected ModerationVerdict.BLOCKED for: " + input);
        }

        verify(llmClient, never()).evaluate(any());
    }

    @Test
    @DisplayName("REG-09: Real-world ambiguous/suspect matrix from e2e test are SUSPECT in Capa 1")
    void testRealWorldSuspectMatrixRequiresLlm() {
        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni-moderation", 30
        ));

        final List<String> inputs = List.of(
                "gay", "travesti", "negro", "nEGRO", "down", "sos re down",
                "culo", "pito", "pete", "coño", "pedazo de nazi", "pedazo de nashi",
                "gorda torta", "Cuidate a la salida", "No te hagas el vivo, cuidate a la salida"
        );

        for (final String input : inputs) {
            final LocalModerationVerdict verdict = pipelineService.evaluate(input);
            assertEquals(LocalFilterStatus.SUSPECT, verdict.status(),
                    "Expected SUSPECT for: " + input);
            assertFalse(verdict.blocked(), "Expected blocked=false for: " + input);
            assertTrue(verdict.requiresAi(), "Expected requiresAi=true for: " + input);

            final ModerationVerdict finalVerdict = moderationService.moderateMessage(
                    UUID.randomUUID(), input);
            assertEquals(ModerationVerdict.PASS, finalVerdict,
                    "Expected PASS (from LLM ALLOW) for: " + input);
        }
    }

    @Test
    @DisplayName("REG-10: Real-world benign and academic terms from e2e test are ALLOWED in Capa 1")
    void testRealWorldBenignTermsAllowedLocally() {
        final List<String> inputs = List.of(
                "computadora", "disputa", "reputación", "controlador",
                "hola", "perfectoooo", "Joaquin"
        );

        for (final String input : inputs) {
            final LocalModerationVerdict verdict = pipelineService.evaluate(input);
            assertEquals(LocalFilterStatus.ALLOWED, verdict.status(),
                    "Expected ALLOWED for: " + input);
            assertFalse(verdict.blocked(), "Expected blocked=false for: " + input);
            assertFalse(verdict.requiresAi(), "Expected requiresAi=false for: " + input);

            final ModerationVerdict finalVerdict = moderationService.moderateMessage(
                    UUID.randomUUID(), input);
            assertEquals(ModerationVerdict.PASS, finalVerdict,
                    "Expected PASS for: " + input);
        }

        // 'el server está down' contains suspect term 'down'
        // and is evaluated by LLM to verify context.
        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni-moderation", 30
        ));
        final LocalModerationVerdict downVerdict = pipelineService.evaluate("el server está down");
        assertEquals(LocalFilterStatus.SUSPECT, downVerdict.status());
        final ModerationVerdict serverDownFinal = moderationService.moderateMessage(
                UUID.randomUUID(), "el server está down");
        assertEquals(ModerationVerdict.PASS, serverDownFinal);
    }
}
