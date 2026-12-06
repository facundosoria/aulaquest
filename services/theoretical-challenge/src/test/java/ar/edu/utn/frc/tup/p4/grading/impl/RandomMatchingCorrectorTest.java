package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.GeneratedRandomMatching;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.impl.RandomMatchingGeneratorImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HU41 - Correccion de emparejamiento aleatorio (#3087, #3092).
 *
 * <p>El item no tiene un criterion escrito por un profesor: lo arma
 * {@link RandomMatchingGeneratorImpl} (HU37) tomando N preguntas de respuesta
 * corta del banco, y cada par guarda como {@code right} la primera respuesta
 * aceptada del criterion de su pregunta de origen ({@code sourceItemVersionId}).
 * Por eso los tests de BDD 3 generan el item con el generador real y arman la
 * respuesta del alumno mirando el criterion de cada pregunta de origen, no el
 * {@code criterion.pairs} generado: si el generador o el corrector dejaran de
 * resolver contra el origen, el puntaje no cerraria.</p>
 */
class RandomMatchingCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String TEACHER = "42";
    private static final Instant NOW = Instant.parse("2026-09-25T12:00:00Z");
    private static final String CRITERION = "{\"pairs\":["
            + "{\"left\":\"Capital de Francia\",\"right\":\"Paris\",\"source_item_version_id\":1},"
            + "{\"left\":\"Capital de Espana\",\"right\":\"Madrid\",\"source_item_version_id\":2}]}";
    private static final String THREE_PAIRS = "{\"pairs\":["
            + "{\"left\":\"A\",\"right\":\"1\",\"source_item_version_id\":11},"
            + "{\"left\":\"B\",\"right\":\"2\",\"source_item_version_id\":12},"
            + "{\"left\":\"C\",\"right\":\"3\",\"source_item_version_id\":13}]}";

    private final RandomMatchingCorrector corrector = new RandomMatchingCorrector(new MatchingCorrector());

    /** Las preguntas de respuesta corta de origen, por id de version, tal como las cargo el profesor. */
    private final Map<Long, ItemVersionEntity> sources = new HashMap<>();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static BigDecimal fraction(final int hits, final int total) {
        return BigDecimal.valueOf(hits).divide(BigDecimal.valueOf(total), MathContext.DECIMAL64);
    }

    private static JsonNode pairs(final String... leftRight) {
        final StringBuilder json = new StringBuilder("{\"pairs\":[");
        for (int i = 0; i < leftRight.length; i += 2) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"left\":\"").append(leftRight[i]).append("\",\"right\":\"").append(leftRight[i + 1]).append("\"}");
        }
        return json(json.append("]}").toString());
    }

    /**
     * Una pregunta de respuesta corta del banco del profesor, en memoria.
     *
     * @param versionId el id de su version vigente
     * @param statement el enunciado, que en el emparejamiento queda del lado izquierdo
     * @param answers   las respuestas aceptadas; la primera es la principal
     * @return el item, listo para que lo devuelva el repositorio mockeado
     */
    private ItemEntity shortAnswer(final long versionId, final String statement, final String... answers) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        final ArrayNode accepted = MAPPER.createArrayNode();
        for (final String answer : answers) {
            accepted.add(answer);
        }
        final ObjectNode criterion = MAPPER.createObjectNode();
        criterion.set("answers", accepted);
        final ItemVersionEntity version = item.addVersion(statement, ItemType.SHORT_ANSWER, "{}", criterion.toString(), NOW);
        version.setId(versionId);
        sources.put(versionId, version);
        return item;
    }

    /** Genera un emparejamiento de 3 con el generador real de HU37, sobre 3 preguntas de origen. */
    private GeneratedRandomMatching generateFromThreeShortAnswers() {
        final ItemRepository repository = mock(ItemRepository.class);
        when(repository.findAllByAuthorIdAndDeletedAtIsNullAndSourceItemIdIsNull(TEACHER)).thenReturn(List.of(
                shortAnswer(101L, "Capital de Francia", "Paris", "París"),
                shortAnswer(102L, "Capital de Espana", "Madrid"),
                shortAnswer(103L, "Capital de Italia", "Roma", "Rome")));
        return new RandomMatchingGeneratorImpl(repository, MAPPER).generate(TEACHER, 3);
    }

    /**
     * La respuesta correcta de un enunciado, sacada del criterion de su pregunta
     * de origen (la primera aceptada) y no del criterion generado.
     */
    private String answerFromSource(final String statement) {
        return sources.values().stream()
                .filter(version -> version.getStatement().equals(statement))
                .map(version -> json(version.getCriterion()).path("answers").get(0).stringValue())
                .findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("supportedType is RANDOM_MATCHING")
    void supportedType_isRandomMatching() {
        assertEquals(ItemType.RANDOM_MATCHING, corrector.supportedType());
    }

    @Test
    @DisplayName("All pairs right score 1")
    void score_allPairsRightScoreOne() {
        JsonNode response = pairs("Capital de Francia", "Paris", "Capital de Espana", "Madrid");

        assertThat(corrector.score(json(CRITERION), response)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("One of two pairs right scores half")
    void score_oneOfTwoPairsScoresHalf() {
        JsonNode response = pairs("Capital de Francia", "Madrid", "Capital de Espana", "Madrid");

        assertThat(corrector.score(json(CRITERION), response)).isEqualByComparingTo("0.5");
    }

    @Test
    @DisplayName("BDD 3 / CA2 - generated from 3 short answers, 2 sub-answers right against their source criterion score 2/3")
    void score_bdd3TwoOfThreeRightAgainstTheSourceCriterionScoreTwoThirds() {
        GeneratedRandomMatching generated = generateFromThreeShortAnswers();

        final List<String> leftRight = new ArrayList<>();
        for (final JsonNode statement : generated.payload().path("left")) {
            leftRight.add(statement.stringValue());
            // El alumno se equivoca solo en Italia: elige la capital de Francia.
            leftRight.add("Capital de Italia".equals(statement.stringValue())
                    ? answerFromSource("Capital de Francia")
                    : answerFromSource(statement.stringValue()));
        }

        BigDecimal score = corrector.score(generated.criterion(), pairs(leftRight.toArray(String[]::new)));

        assertThat(score).isEqualByComparingTo(fraction(2, 3));
    }

    @Test
    @DisplayName("CA2 - every generated pair resolves to the first accepted answer of its source short-answer question")
    void generatedKey_everyPairResolvesToItsSourceCriterion() {
        GeneratedRandomMatching generated = generateFromThreeShortAnswers();

        JsonNode generatedPairs = generated.criterion().path("pairs");
        assertThat(generatedPairs).hasSize(3);
        for (final JsonNode pair : generatedPairs) {
            ItemVersionEntity source = sources.get(pair.path("source_item_version_id").asLong());
            assertThat(source).as("cada par apunta a una pregunta de origen del banco").isNotNull();
            assertThat(pair.path("left").stringValue()).isEqualTo(source.getStatement());
            assertThat(pair.path("right").stringValue())
                    .isEqualTo(json(source.getCriterion()).path("answers").get(0).stringValue());
        }
    }

    @Test
    @DisplayName("CA2 - a second accepted answer of the source is not a key of its own: only the first one was offered")
    void score_onlyTheFirstAcceptedAnswerOfTheSourceIsTheKey() {
        GeneratedRandomMatching generated = generateFromThreeShortAnswers();

        final List<String> leftRight = new ArrayList<>();
        for (final JsonNode statement : generated.payload().path("left")) {
            leftRight.add(statement.stringValue());
            leftRight.add("Capital de Francia".equals(statement.stringValue())
                    ? "París"
                    : answerFromSource(statement.stringValue()));
        }

        BigDecimal score = corrector.score(generated.criterion(), pairs(leftRight.toArray(String[]::new)));

        assertThat(score).isEqualByComparingTo(fraction(2, 3));
    }

    @Test
    @DisplayName("Matching by the visible position of the payload scores nothing: the key does not follow the visible order")
    void score_matchingByVisiblePositionDoesNotScore() {
        // Orden visible del lado derecho en el payload: 3, 1, 2.
        JsonNode byPosition = pairs("A", "3", "B", "1", "C", "2");
        JsonNode byKey = pairs("A", "1", "B", "2", "C", "3");

        assertThat(corrector.score(json(THREE_PAIRS), byPosition)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json(THREE_PAIRS), byKey)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("source_item_version_id is traceability only: changing or dropping it does not change the score")
    void score_sourceItemVersionIdDoesNotChangeTheScore() {
        JsonNode response = pairs("A", "1", "B", "2", "C", "1");
        JsonNode otherSources = json(THREE_PAIRS.replace(":11}", ":99}").replace(":12}", ":98}"));
        JsonNode withoutSources = json("{\"pairs\":[{\"left\":\"A\",\"right\":\"1\"},"
                + "{\"left\":\"B\",\"right\":\"2\"},{\"left\":\"C\",\"right\":\"3\"}]}");

        assertThat(corrector.score(json(THREE_PAIRS), response)).isEqualByComparingTo(fraction(2, 3));
        assertThat(corrector.score(otherSources, response)).isEqualByComparingTo(fraction(2, 3));
        assertThat(corrector.score(withoutSources, response)).isEqualByComparingTo(fraction(2, 3));
    }

    @Test
    @DisplayName("Repeating the same right pair does not add hits")
    void score_repeatingAPairDoesNotAddHits() {
        JsonNode response = pairs("A", "1", "A", "1", "A", "1");

        assertThat(corrector.score(json(THREE_PAIRS), response)).isEqualByComparingTo(fraction(1, 3));
    }

    @Test
    @DisplayName("A malformed sub-answer scores 0 in that pair only: the rest still count")
    void score_aMalformedPairOnlyLosesThatPair() {
        JsonNode response = json("{\"pairs\":[{\"left\":\"A\"},{\"left\":\"B\",\"right\":\"2\"},"
                + "{\"left\":\"C\",\"right\":3},{\"left\":7,\"right\":\"1\"}, 5]}");

        assertThat(corrector.score(json(THREE_PAIRS), response)).isEqualByComparingTo(fraction(1, 3));
    }

    @Test
    @DisplayName("An unanswered question scores 0 without throwing")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json(CRITERION), MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json(CRITERION), null)).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
