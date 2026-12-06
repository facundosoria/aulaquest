package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests validating Portuguese moderation dictionary behavior (PT-BR and PT-PT).
 * Loads real terms directly from the V130 Flyway migration file to ensure tests
 * run against the actual production dictionary corpus and accurately verify false positive rates.
 */
class PortugueseLexicalFilterTest {

    private LexicalFilterService lexicalFilterService;
    private List<ModerationDictionaryTerm> loadedMigrationTerms;

    @BeforeEach
    void setUp() throws Exception {
        loadedMigrationTerms = loadTermsFromMigrationSql();

        final ModerationDictionaryRepository dictionaryRepository = (ModerationDictionaryRepository) Proxy.newProxyInstance(
                ModerationDictionaryRepository.class.getClassLoader(),
                new Class<?>[]{ModerationDictionaryRepository.class},
                (proxy, method, args) -> {
                    if ("findAll".equals(method.getName())) {
                        return loadedMigrationTerms;
                    }
                    return null;
                }
        );

        lexicalFilterService = new LexicalFilterServiceImpl(dictionaryRepository);
        lexicalFilterService.reloadDictionary();
    }

    private List<ModerationDictionaryTerm> loadTermsFromMigrationSql() throws Exception {
        final List<ModerationDictionaryTerm> terms = new ArrayList<>();
        final String migrationPath = "db/migration/V130__add_portuguese_moderation_dictionary.sql";

        final InputStream is = getClass().getClassLoader().getResourceAsStream(migrationPath);
        assertNotNull(is, "Migration file must be found in classpath: " + migrationPath);

        final Pattern sqlValuePattern = Pattern.compile(
                "\\(gen_random_uuid\\(\\),\\s*'((?:''|[^'])+)',\\s*'(EXPLICIT|SUSPECT)',\\s*(true|false)",
                Pattern.CASE_INSENSITIVE
        );

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                final Matcher matcher = sqlValuePattern.matcher(line);
                if (matcher.find()) {
                    final String rawTerm = matcher.group(1).replace("''", "'");
                    final TermCategory category = TermCategory.valueOf(matcher.group(2).toUpperCase());
                    final boolean isRegex = Boolean.parseBoolean(matcher.group(3));

                    terms.add(ModerationDictionaryTerm.builder()
                            .termId(UUID.randomUUID())
                            .term(rawTerm)
                            .category(category)
                            .isRegex(isRegex)
                            .patternVersion("v1.0.0")
                            .build());
                }
            }
        }

        return terms;
    }

    @Test
    @DisplayName("Should load complete real corpus from V130 migration file")
    void shouldLoadCompleteCorpusFromMigration() {
        assertNotNull(loadedMigrationTerms);
        assertFalse(loadedMigrationTerms.isEmpty());
        // Verify we parsed substantial terms across EXPLICIT and SUSPECT categories
        assertTrue(loadedMigrationTerms.size() > 70,
                "Expected over 70 terms from V130, got: " + loadedMigrationTerms.size());
    }

    @Test
    @DisplayName("Should block unequivocal Portuguese slurs and severe insults (PT-BR and PT-PT) locally")
    void shouldBlockExplicitPortugueseTermsLocally() {
        // PT-BR slurs and insults
        LexicalFilterResult brResult = lexicalFilterService.scanText("voce e um arrombado cara");
        assertNotNull(brResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, brResult.status());

        LexicalFilterResult fdpResult = lexicalFilterService.scanText("ele e um filho da puta");
        assertNotNull(fdpResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, fdpResult.status());

        LexicalFilterResult otarioResult = lexicalFilterService.scanText("seu otário idiota");
        assertNotNull(otarioResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, otarioResult.status());

        // PT-PT slurs
        LexicalFilterResult ptResult = lexicalFilterService.scanText("es um paneleiro de merda");
        assertNotNull(ptResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, ptResult.status());

        // Death incitement
        LexicalFilterResult deathResult = lexicalFilterService.scanText("morra desgraçado");
        assertNotNull(deathResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, deathResult.status());

        LexicalFilterResult suicideResult = lexicalFilterService.scanText("mate-se");
        assertNotNull(suicideResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, suicideResult.status());

        // Aggressive sexual harassment / directed insults
        LexicalFilterResult sexualResult = lexicalFilterService.scanText("vai tomar no cu");
        assertNotNull(sexualResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, sexualResult.status());
    }

    @Test
    @DisplayName("Should match root regexes with complex suffixes in Portuguese")
    void shouldMatchPortugueseRegexWithSuffixes() {
        // Diminutive over participle (arromb + ad + inho)
        LexicalFilterResult result = lexicalFilterService.scanText("aquele arrombadinho nao fez nada");
        assertNotNull(result);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, result.status());

        // Feminine plural
        LexicalFilterResult feminineResult = lexicalFilterService.scanText("sao todas umas arrombadas");
        assertNotNull(feminineResult);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, feminineResult.status());

        // Paneleiro variants
        LexicalFilterResult ptRegex = lexicalFilterService.scanText("que paneleiragem");
        assertNotNull(ptRegex);
        assertEquals(LocalFilterStatus.BLOCKED_LOCAL, ptRegex.status());
    }

    @Test
    @DisplayName("Should route actual threats and crisis expressions to SUSPECT (Layer 2)")
    void shouldRouteThreatsAndCrisisToSuspect() {
        // Self-Harm / Crisis
        LexicalFilterResult crisisResult = lexicalFilterService.scanText("estou mal e quero me matar");
        assertNotNull(crisisResult);
        assertEquals(LocalFilterStatus.SUSPECT, crisisResult.status());

        LexicalFilterResult pulsosResult = lexicalFilterService.scanText("vou cortar os pulsos");
        assertNotNull(pulsosResult);
        assertEquals(LocalFilterStatus.SUSPECT, pulsosResult.status());

        // Direct threats
        LexicalFilterResult threatResult = lexicalFilterService.scanText("vou te arrebentar hoje");
        assertNotNull(threatResult);
        assertEquals(LocalFilterStatus.SUSPECT, threatResult.status());

        LexicalFilterResult addressThreat = lexicalFilterService.scanText("eu sei onde você mora");
        assertNotNull(addressThreat);
        assertEquals(LocalFilterStatus.SUSPECT, addressThreat.status());

        // Academic integrity
        LexicalFilterResult cheatResult = lexicalFilterService.scanText("me passa a cola da prova");
        assertNotNull(cheatResult);
        assertEquals(LocalFilterStatus.SUSPECT, cheatResult.status());
    }

    @Test
    @DisplayName("Should NOT trigger false positives on ambiguous or common colloquial words and phrases")
    void shouldNotTriggerFalsePositivesOnColloquialWordsAndPhrases() {
        // Common colloquial interjections (porra, caralho, bosta used without direct attack)
        LexicalFilterResult caralhoResult = lexicalFilterService.scanText("Caralho, que exercicio dificil mas consegui!");
        assertEquals(LocalFilterStatus.ALLOWED, caralhoResult.status());

        LexicalFilterResult porraResult = lexicalFilterService.scanText("Porra, esqueci meu caderno na faculdade!");
        assertEquals(LocalFilterStatus.ALLOWED, porraResult.status());

        LexicalFilterResult bostaResult = lexicalFilterService.scanText("Que bosta de transito hoje");
        assertEquals(LocalFilterStatus.ALLOWED, bostaResult.status());

        // Polysemic / common nouns (pau, pinto, rola, pica, bunda, peitos)
        LexicalFilterResult pauResult = lexicalFilterService.scanText("Nossa, deu pau no meu codigo aqui");
        assertEquals(LocalFilterStatus.ALLOWED, pauResult.status());

        LexicalFilterResult pintoResult = lexicalFilterService.scanText("Olha que lindo esse pinto amarelinho na fazenda");
        assertEquals(LocalFilterStatus.ALLOWED, pintoResult.status());

        LexicalFilterResult rolaResult = lexicalFilterService.scanText("A rola voou para cima da arvore");
        assertEquals(LocalFilterStatus.ALLOWED, rolaResult.status());

        LexicalFilterResult picaResult = lexicalFilterService.scanText("Tomei uma pica da vacina ontem no posto");
        assertEquals(LocalFilterStatus.ALLOWED, picaResult.status());

        LexicalFilterResult bundaResult = lexicalFilterService.scanText("Cai de bunda no chao");
        assertEquals(LocalFilterStatus.ALLOWED, bundaResult.status());

        // Ambiguous phrases (cuidado na saida, olhe para tras, vai ter volta, me machucar)
        LexicalFilterResult saidaResult = lexicalFilterService.scanText("Tenha cuidado na saida que esta chovendo");
        assertEquals(LocalFilterStatus.ALLOWED, saidaResult.status());

        LexicalFilterResult trasResult = lexicalFilterService.scanText("Olhe para tras antes de atravessar a rua");
        assertEquals(LocalFilterStatus.ALLOWED, trasResult.status());

        LexicalFilterResult voltaResult = lexicalFilterService.scanText("Essa materia vai ter volta no proximo semestre");
        assertEquals(LocalFilterStatus.ALLOWED, voltaResult.status());

        LexicalFilterResult machucarResult = lexicalFilterService.scanText("Acho que vou me machucar se correr hoje");
        assertEquals(LocalFilterStatus.ALLOWED, machucarResult.status());
    }

    @Test
    @DisplayName("Should allow clean Portuguese conversational messages")
    void shouldAllowCleanConversationalMessages() {
        LexicalFilterResult result = lexicalFilterService.scanText("ola tudo bem vamos estudar para a prova de amanha");
        assertNotNull(result);
        assertEquals(LocalFilterStatus.ALLOWED, result.status());
    }
}
