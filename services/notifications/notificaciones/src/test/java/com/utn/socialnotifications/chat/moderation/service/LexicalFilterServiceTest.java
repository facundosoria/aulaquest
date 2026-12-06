package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LexicalFilterServiceTest {

    @Mock
    private ModerationDictionaryRepository dictionaryRepository;

    private LexicalFilterService lexicalFilterService;

    @BeforeEach
    void setUp() {
        ModerationDictionaryTerm explicitTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("mierda")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm suspectTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("matar")
                .category(TermCategory.SUSPECT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm regexTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("bad\\d+")
                .category(TermCategory.EXPLICIT)
                .isRegex(true)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm putoTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("puto")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm pegarTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("pegar")
                .category(TermCategory.SUSPECT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm cacaTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("caca")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm asesinoTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("asesino")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm naziTerm = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("nazi")
                .category(TermCategory.EXPLICIT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm putRootRegex = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("\\bput(az[oa]s?|ead[oa]s?|e[ao]r?|it[oa]s?|[oa]s?)\\b")
                .category(TermCategory.EXPLICIT)
                .isRegex(true)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm pelotudRootRegex = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("\\bpelotud(ec[eé]s|it[oa]s?|e[ao]r?|[oa]s?)\\b")
                .category(TermCategory.EXPLICIT)
                .isRegex(true)
                .patternVersion("v1.0.0")
                .build();

        ModerationDictionaryTerm trolRootRegex = ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term("\\btrol(az[oa]s?|it[oa]s?|[oa]s?)\\b")
                .category(TermCategory.EXPLICIT)
                .isRegex(true)
                .patternVersion("v1.0.0")
                .build();

        when(dictionaryRepository.findAll()).thenReturn(
                List.of(explicitTerm, suspectTerm, regexTerm, putoTerm, pegarTerm,
                        cacaTerm, asesinoTerm, naziTerm, putRootRegex, pelotudRootRegex, trolRootRegex));

        lexicalFilterService = new LexicalFilterServiceImpl(dictionaryRepository);
        lexicalFilterService.reloadDictionary();
    }

    @Test
    @DisplayName("Should return ALLOWED for clean text with no dictionary matches")
    void shouldReturnAllowedForCleanText() {
        LexicalFilterResult result = lexicalFilterService.scanText("hola mundo");

        assertNotNull(result);
        assertEquals(LocalFilterStatus.ALLOWED, result.status());
    }

    @Test
    @DisplayName("Should return BLOCKED_LOCAL when text matches an EXPLICIT term with word boundary")
    void shouldReturnBlockedLocalForExplicitTerm() {
        LexicalFilterResult result = lexicalFilterService.scanText("esto es una mierda total");

        assertNotNull(result);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, result.status());
        assertEquals("mierda", result.matchedTerm());
        assertEquals(TermCategory.EXPLICIT, result.matchedCategory());
    }

    @Test
    @DisplayName("Should return SUSPECT when text matches a SUSPECT term with word boundary")
    void shouldReturnSuspectForSuspectTerm() {
        LexicalFilterResult result = lexicalFilterService.scanText("me parece que lo quiero matar");

        assertNotNull(result);
        assertEquals(LocalFilterStatus.SUSPECT, result.status());
        assertEquals("matar", result.matchedTerm());
        assertEquals(TermCategory.SUSPECT, result.matchedCategory());
    }

    @Test
    @DisplayName("Should detect regex pattern matches and block EXPLICIT regex match with boundaries")
    void shouldBlockExplicitRegexMatch() {
        LexicalFilterResult result = lexicalFilterService.scanText("test bad123 value");

        assertNotNull(result);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, result.status());
        assertEquals("bad\\d+", result.matchedTerm());
    }

    @Test
    @DisplayName("Should NOT trigger false positives for words containing substrings like computo or campeon")
    void shouldNotTriggerFalsePositivesForSubstrings() {
        LexicalFilterResult computoResult = lexicalFilterService.scanText("el computo del ejercicio dio bien");
        assertEquals(LocalFilterStatus.ALLOWED, computoResult.status());

        LexicalFilterResult campeonResult = lexicalFilterService.scanText("el auto es un campeon garantizado");
        assertEquals(LocalFilterStatus.ALLOWED, campeonResult.status());

        LexicalFilterResult disputaResult = lexicalFilterService.scanText("estan en una disputa");
        assertEquals(LocalFilterStatus.ALLOWED, disputaResult.status());
    }

    @Test
    @DisplayName("Should trigger BLOCKED_LOCAL for exact insult with punctuation boundaries")
    void shouldBlockExactInsultWithPunctuationBoundaries() {
        LexicalFilterResult result = lexicalFilterService.scanText("sos un puto");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, result.status());
        assertEquals("puto", result.matchedTerm());
    }

    @Test
    @DisplayName("Should detect phonetic and visual evasions using secondary scan")
    void shouldDetectPhoneticAndVisualEvasions() {
        // v -> u (pvto -> puto)
        LexicalFilterResult pvtoResult = lexicalFilterService.scanText("sos un pvto");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, pvtoResult.status());
        assertEquals("puto", pvtoResult.matchedTerm());

        // k -> c (kaka -> caca)
        LexicalFilterResult kakaResult = lexicalFilterService.scanText("eso es una kaka");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, kakaResult.status());
        assertEquals("caca", kakaResult.matchedTerm());

        // z -> s (azezino -> asesino)
        LexicalFilterResult azezinoResult = lexicalFilterService.scanText("sos un azezino");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, azezinoResult.status());
        assertEquals("asesino", azezinoResult.matchedTerm());

        // dictionary has nazi, user writes nasi
        LexicalFilterResult nasiResult = lexicalFilterService.scanText("sos un nasi");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, nasiResult.status());
        assertEquals("nasi", nasiResult.matchedTerm());
    }

    @Test
    @DisplayName("Should not trigger false positives in legitimate words with similar letters")
    void shouldNotTriggerFalsePositivesForLegitimateSimilarLetters() {
        LexicalFilterResult result = lexicalFilterService.scanText("vamos a ver el queso de la zona");
        assertEquals(LocalFilterStatus.ALLOWED, result.status());
    }

    @Test
    @DisplayName("Should block root regex matches across various suffixes and inflections")
    void shouldBlockRootRegexMatchesWithSuffixes() {
        LexicalFilterResult putitaResult = lexicalFilterService.scanText("sos una putita");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, putitaResult.status());

        LexicalFilterResult putearResult = lexicalFilterService.scanText("deja de putear");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, putearResult.status());

        LexicalFilterResult pelotudecesResult = lexicalFilterService.scanText("que pelotudeces decis");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, pelotudecesResult.status());

        LexicalFilterResult pelotuditoResult = lexicalFilterService.scanText("sos un pelotudito");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, pelotuditoResult.status());

        LexicalFilterResult trolazoResult = lexicalFilterService.scanText("sos un trolazo");
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, trolazoResult.status());
    }

    @Test
    @DisplayName("Should NOT block negative cases like computadora, disputa, input, output, control")
    void shouldNotBlockNegativeCasesForRootRegexes() {
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("arregla la computadora por favor").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("la disputa fue resuelta pacíficamente").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("el diputado presentó el proyecto de ley").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("no se puede imputar este cargo a la cuenta").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("el profesor tiene buena reputacion").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("el input y el output de la función son correctos").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("perdí el control de versiones en git").status());
        assertEquals(LocalFilterStatus.ALLOWED,
                lexicalFilterService.scanText("vamos a jugar a la pelota el fin de semana").status());
    }
}
