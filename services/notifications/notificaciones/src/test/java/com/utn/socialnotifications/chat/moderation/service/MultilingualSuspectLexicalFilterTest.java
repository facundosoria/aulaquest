package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Verifies the multilingual SUSPECT literals introduced by V136. */
class MultilingualSuspectLexicalFilterTest {

    private static final List<String> V136_MULTILINGUAL_SUSPECT_TERMS = List.of(
            "connard", "connasse", "salaud", "enfoire", "encule", "abruti", "cretin",
            "trou du cul", "fils de pute", "pauvre con",
            "arschloch", "vollidiot", "drecksack", "wichser", "hurensohn", "missgeburt",
            "dummkopf", "schwachkopf", "mistkerl", "schei kerl",
            "stronzo", "coglione", "deficiente", "testa di cazzo", "figlio di puttana",
            "pezzo di merda", "bastardo", "imbecille", "rompicoglioni");

    private LexicalFilterService lexicalFilterService;

    @BeforeEach
    void setUp() {
        final List<ModerationDictionaryTerm> terms = V136_MULTILINGUAL_SUSPECT_TERMS.stream()
                .map(this::suspectLiteral)
                .toList();
        final ModerationDictionaryRepository dictionaryRepository = (ModerationDictionaryRepository) Proxy.newProxyInstance(
                ModerationDictionaryRepository.class.getClassLoader(),
                new Class<?>[]{ModerationDictionaryRepository.class},
                (proxy, method, args) -> "findAll".equals(method.getName()) ? terms : null);
        lexicalFilterService = new LexicalFilterServiceImpl(dictionaryRepository);
        lexicalFilterService.reloadDictionary();
    }

    static Stream<String> multilingualSuspectTerms() {
        return V136_MULTILINGUAL_SUSPECT_TERMS.stream();
    }

    static Stream<Arguments> normalizedMultilingualForms() {
        return Stream.of(
                Arguments.of("enfoiré", "enfoire"),
                Arguments.of("enculé", "encule"),
                Arguments.of("crétin", "cretin"),
                Arguments.of("scheißkerl", "schei kerl"));
    }

    @ParameterizedTest
    @MethodSource("multilingualSuspectTerms")
    void routesEveryNewMultilingualLiteralToTheLlm(final String term) {
        final LexicalFilterResult result = lexicalFilterService.scanText("mensaje: " + term + ".");

        assertEquals(LocalFilterStatus.SUSPECT, result.status());
        assertEquals(term, result.matchedTerm());
    }

    @ParameterizedTest
    @MethodSource("normalizedMultilingualForms")
    void routesUnicodeUserInputThroughItsCanonicalDictionaryForm(
            final String userInput,
            final String canonicalTerm
    ) {
        final TextNormalizationService normalizationService = new TextNormalizationServiceImpl();
        final LexicalFilterResult result = lexicalFilterService.scanText(
                normalizationService.normalize("mensaje: " + userInput + "."));

        assertEquals(LocalFilterStatus.SUSPECT, result.status());
        assertEquals(canonicalTerm, result.matchedTerm());
    }

    @ParameterizedTest
    @MethodSource("multilingualSuspectTerms")
    void doesNotMatchNewMultilingualLiteralsInsideOtherWords(final String term) {
        final LexicalFilterResult result = lexicalFilterService.scanText("prefijo" + term + "sufijo");

        assertEquals(LocalFilterStatus.ALLOWED, result.status());
    }

    private ModerationDictionaryTerm suspectLiteral(final String term) {
        return ModerationDictionaryTerm.builder()
                .termId(UUID.randomUUID())
                .term(term)
                .category(TermCategory.SUSPECT)
                .isRegex(false)
                .patternVersion("v1.0.0")
                .build();
    }
}
