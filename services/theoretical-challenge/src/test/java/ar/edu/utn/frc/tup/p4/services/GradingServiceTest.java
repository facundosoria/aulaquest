package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.grading.impl.CalculatedCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.CalculatedMultipleChoiceCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MatchingCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MissingWordCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MultipleChoiceCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.NumericCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.OrderingCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.TrueFalseCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.ShortAnswerCorrector;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU32: la cuenta de la nota con los correctores reales, sin Spring ni base.
 *
 * <p>Arma {@link GradingService} con el constructor de test (subconjunto, sin
 * el fail-fast de completitud): este test ejercita los cuatro tipos originales,
 * mas palabra perdida para el reparto parcial de CI-69 (HU41), y la completitud
 * de los ocho ya la prueba {@code ItemControllerTest} con el contexto real de
 * Spring.</p>
 */
class GradingServiceTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Instant NOW = Instant.parse("2026-09-23T12:00:00Z");

    private static final UUID ATTEMPT = UUID.randomUUID();

    private final CalculatedDrawService draws = mock(CalculatedDrawService.class);

    private GradingService service;

    private ContentEntity content;

    @BeforeEach
    void setUp() {
        service = new GradingService(List.of(new MultipleChoiceCorrector(), new TrueFalseCorrector(),
                new MatchingCorrector(), new OrderingCorrector(), new MissingWordCorrector()), MAPPER, draws, false);
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(1L, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\",\"c\"]}", "{\"correct_index\":1}", "25.00");
        add(2L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", "25.00");
        add(3L, ItemType.MATCHING, "{\"left\":[\"1\",\"2\",\"3\",\"4\"],\"right\":[\"a\",\"b\",\"c\",\"d\"]}",
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
                        + "{\"left\":\"3\",\"right\":\"c\"},{\"left\":\"4\",\"right\":\"d\"}]}", "25.00");
        add(4L, ItemType.ORDERING, "{\"items\":[\"x\",\"y\",\"z\"]}", "{\"order\":[\"x\",\"y\",\"z\"]}", "25.00");
    }

    @Test
    @DisplayName("TIP-06: Rosco distingue caña de cana con los correctores reales")
    void roscoPreservesEnyeThroughDispatch() {
        service = new GradingService(List.of(new ShortAnswerCorrector()), MAPPER, draws, false);
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(8L, ItemType.SHORT_ANSWER, "{\"letter\":\"Ñ\",\"mode\":\"CONTAINS\"}",
                "{\"answers\":[\"caña\"],\"fuzzy_tolerance\":false}", "100.00");
        assertThat(service.grade(content, "[{\"item_version_id\":8,\"response\":{\"answer\":\"cana\"}}]", ATTEMPT).grade())
                .isZero();
        assertThat(service.grade(content, "[{\"item_version_id\":8,\"response\":{\"answer\":\"can\u0303a\"}}]", ATTEMPT).grade())
                .isEqualByComparingTo("100");
        assertThat(service.keyedAnswer(content, content.getItems().getFirst(),
                MAPPER.readTree("{\"answer\":\"caña\"}"), ATTEMPT).orElseThrow().criterion().toString())
                .doesNotContain("preserve_enye");
    }

    private void add(final Long versionId, final ItemType type, final String payload, final String criterion,
                     final String points) {
        final ItemVersionEntity version = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW).addVersion("Q" + versionId, type, payload, criterion, NOW);
        version.setId(versionId);
        final ContentItemEntity item = content.addItem(version, content.getItems().size() + 1, new BigDecimal(points));
        item.setId(versionId * 10);
    }

    private static final String ALL_RIGHT = "["
            + "{\"item_version_id\":1,\"response\":{\"selected_index\":1}},"
            + "{\"item_version_id\":2,\"response\":{\"value\":false}},"
            + "{\"item_version_id\":3,\"response\":{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
            + "{\"left\":\"3\",\"right\":\"c\"},{\"left\":\"4\",\"right\":\"d\"}]}},"
            + "{\"item_version_id\":4,\"response\":{\"order\":[\"x\",\"y\",\"z\"]}}]";

    @Test
    @DisplayName("BDD 1 / CA1 / CA5 - the four types right give 100 and one detail per question in content order")
    void grade_fourTypesRight() {
        final GradingResult result = service.grade(content, ALL_RIGHT, ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("100.00");
        assertThat(result.items()).extracting(GradingResult.ItemScore::contentItemId).containsExactly(10L, 20L, 30L, 40L);
        assertThat(result.items()).allSatisfy(score -> assertThat(score.obtained()).isEqualByComparingTo(score.assigned()));
    }

    @Test
    @DisplayName("BDD 2 / BDD 3 - half the matching pairs and a swapped ordering: 25 + 25 + 12.50 + 0")
    void grade_partialMatchingAndWrongOrdering() {
        final String answers = "["
                + "{\"item_version_id\":1,\"response\":{\"selected_index\":1}},"
                + "{\"item_version_id\":2,\"response\":{\"value\":false}},"
                + "{\"item_version_id\":3,\"response\":{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
                + "{\"left\":\"3\",\"right\":\"d\"},{\"left\":\"4\",\"right\":\"c\"}]}},"
                + "{\"item_version_id\":4,\"response\":{\"order\":[\"y\",\"x\",\"z\"]}}]";

        final GradingResult result = service.grade(content, answers, ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("62.50");
        assertThat(result.items().get(2).obtained()).isEqualByComparingTo("12.50");
        assertThat(result.items().get(3).obtained()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("CA8 - unanswered questions score 0 and do not break the rest")
    void grade_unansweredQuestionsScoreZero() {
        final GradingResult result = service.grade(content, "[{\"item_version_id\":2,\"response\":{\"value\":false}}]", ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("25.00");
        assertThat(result.items()).hasSize(4);
    }

    @Test
    @DisplayName("CA8 - an empty, null or malformed answer document scores 0 everywhere without throwing")
    void grade_malformedDocumentScoresZero() {
        for (final String answers : new String[] {null, "[]", "{}", "not json", "[{\"item_version_id\":\"x\"}, 7]"}) {
            final GradingResult result = service.grade(content, answers, ATTEMPT);
            assertThat(result.grade()).isEqualByComparingTo("0.00");
            assertThat(result.items()).hasSize(4);
        }
    }

    @Test
    @DisplayName("snake_case item_version_id, as the shared front sends it, is accepted")
    void grade_acceptsSnakeCaseVersionId() {
        final GradingResult result = service.grade(content, "[{\"item_version_id\":1,\"response\":{\"selected_index\":1}}]", ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("An answer to a question that is not in the content is ignored")
    void grade_ignoresAnswersToOtherQuestions() {
        final GradingResult result = service.grade(content, "[{\"item_version_id\":99,\"response\":{\"selected_index\":1}}]", ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Rounding is HALF_UP per question: a third of 33.34 gives 11.11, and the grade adds the rounded values")
    void grade_roundsEachQuestionHalfUp() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(5L, ItemType.MATCHING, "{}", "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
                + "{\"left\":\"3\",\"right\":\"c\"}]}", "33.34");
        add(6L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", "66.66");

        final GradingResult result = service.grade(content,
                "[{\"item_version_id\":5,\"response\":{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"}]}}]", ATTEMPT);

        assertThat(result.items().getFirst().obtained()).isEqualByComparingTo("11.11");
        assertThat(result.grade()).isEqualByComparingTo("11.11");
    }

    @Test
    @DisplayName("HU41 / CI-69 - two of three missing-word gaps give 20 of its 30 points and the grade stays within 100")
    void grade_ci69MissingWordPartialPointsWithinAHundredPointContent() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(7L, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", "70.00");
        add(8L, ItemType.MISSING_WORD, "{}",
                "{\"gaps\":[{\"correct_index\":0},{\"correct_index\":1},{\"correct_index\":2}]}", "30.00");

        final GradingResult result = service.grade(content, "["
                + "{\"item_version_id\":7,\"response\":{\"selected_index\":0}},"
                + "{\"item_version_id\":8,\"response\":{\"selected_indexes\":[0,1,0]}}]", ATTEMPT);

        assertThat(result.items().get(1).assigned()).isEqualByComparingTo("30.00");
        assertThat(result.items().get(1).obtained()).isEqualByComparingTo("20.00");
        assertThat(result.grade()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("HU41 / CI-69 - a third of 33.34 points per gap rounds HALF_UP per question, never above the assigned points")
    void grade_ci69MissingWordRoundsPerQuestion() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(9L, ItemType.MISSING_WORD, "{}",
                "{\"gaps\":[{\"correct_index\":0},{\"correct_index\":1},{\"correct_index\":2}]}", "33.34");
        add(10L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", "66.66");

        final GradingResult oneGap = service.grade(content,
                "[{\"item_version_id\":9,\"response\":{\"selected_indexes\":[0,0,0]}}]", ATTEMPT);
        final GradingResult allRight = service.grade(content, "["
                + "{\"item_version_id\":9,\"response\":{\"selected_indexes\":[0,1,2]}},"
                + "{\"item_version_id\":10,\"response\":{\"value\":true}}]", ATTEMPT);

        assertThat(oneGap.items().getFirst().obtained()).isEqualByComparingTo("11.11");
        assertThat(allRight.items().getFirst().obtained()).isEqualByComparingTo("33.34");
        assertThat(allRight.grade()).isEqualByComparingTo("100.00");
    }

    /**
     * Three true/false questions worth 40, 30 and 30 whose key is "true"; the last
     * two take away what they are worth when answered wrong (scoring.floor -100).
     */
    private ContentEntity contentWithPenalties() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(5L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", "40.00");
        add(6L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true,\"scoring\":{\"floor\":-100}}", "30.00");
        add(7L, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true,\"scoring\":{\"floor\":-100}}", "30.00");
        return content;
    }

    private static String trueFalseAnswers(final String fifth, final String sixth, final String seventh) {
        return "[{\"item_version_id\":5,\"response\":" + fifth + "},"
                + "{\"item_version_id\":6,\"response\":" + sixth + "},"
                + "{\"item_version_id\":7,\"response\":" + seventh + "}]";
    }

    @Test
    @DisplayName("Penalty - a wrong answer on a penalized question subtracts its points: 40 + 30 - 30 = 40")
    void grade_penalizedWrongAnswerSubtractsItsPoints() {
        final GradingResult result = service.grade(contentWithPenalties(),
                trueFalseAnswers("{\"value\":true}", "{\"value\":true}", "{\"value\":false}"), ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("40.00");
        assertThat(result.items()).extracting(GradingResult.ItemScore::obtained)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("40"), new BigDecimal("30"), new BigDecimal("-30"));
    }

    @Test
    @DisplayName("Penalty - a blank penalized question scores 0, not its penalty")
    void grade_blankPenalizedQuestionScoresZero() {
        final GradingResult result = service.grade(contentWithPenalties(),
                "[{\"item_version_id\":5,\"response\":{\"value\":true}}]", ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("Penalty - penalties outweighing the rest leave the grade at 0, and the detail keeps them")
    void grade_penaltiesNeverTakeTheGradeBelowZero() {
        final GradingResult result = service.grade(contentWithPenalties(),
                trueFalseAnswers("{\"value\":false}", "{\"value\":false}", "{\"value\":false}"), ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("0.00");
        assertThat(result.items()).extracting(GradingResult.ItemScore::obtained)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(BigDecimal.ZERO, new BigDecimal("-30"), new BigDecimal("-30"));
    }

    @Test
    @DisplayName("HU69 / Moodle - pesos de 5 decimales: marcar las tres primeras vale 100, y la cuarta resta sin bajar del piso 0")
    void grade_fiveDecimalWeightsOnAMultipleChoice() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(11L, ItemType.MULTIPLE_CHOICE, "{\"options\":[\"A\",\"B\",\"C\",\"D\"]}",
                "{\"weights\":[33.33333,33.33333,33.33334,-83.33333]}", "100.00");

        final GradingResult threeRight = service.grade(content,
                "[{\"item_version_id\":11,\"response\":{\"selected_indexes\":[0,1,2]}}]", ATTEMPT);
        final GradingResult negative = service.grade(content,
                "[{\"item_version_id\":11,\"response\":{\"selected_indexes\":[3]}}]", ATTEMPT);

        assertThat(threeRight.grade()).isEqualByComparingTo("100.00");
        assertThat(negative.grade()).isEqualByComparingTo("0.00");
        assertThat(negative.items().getFirst().obtained()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("The service does not start if an ItemType has no Corrector")
    void constructor_failsWhenATypeHasNoCorrector() {
        assertThatThrownBy(() -> new GradingService(List.of(new MultipleChoiceCorrector()), MAPPER, draws))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TRUE_FALSE");
    }

    @Test
    @DisplayName("HU38-CA3, escenario 3: la calculada se corrige con el sorteo guardado del intento, sin sortear de nuevo")
    void aCalculatedIsGradedWithTheSavedDraw() {
        final ContentEntity calculated = calculatedContent(11L, ItemType.CALCULATED, "{\"formula\":\"x + y\",\"tolerance\":0.5}");
        when(draws.find(ATTEMPT, 11L)).thenReturn(Optional.of(new CalculatedDrawResult(ATTEMPT, 11L,
                Map.of("x", new BigDecimal("10"), "y", new BigDecimal("8.50")), null)));

        final GradingResult right = calculatedService().grade(calculated,
                "[{\"item_version_id\":11,\"response\":{\"value\":18.5}}]", ATTEMPT);
        final GradingResult wrong = calculatedService().grade(calculated,
                "[{\"item_version_id\":11,\"response\":{\"value\":20}}]", ATTEMPT);

        assertThat(right.grade()).isEqualByComparingTo("100.00");
        assertThat(wrong.grade()).isEqualByComparingTo("0.00");
        verify(draws, never()).drawOrGet(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("HU38: la opcion multiple se corrige contra las opciones guardadas con el sorteo")
    void aCalculatedMultipleChoiceIsGradedWithTheSavedOptions() {
        final ContentEntity calculated = calculatedContent(14L, ItemType.CALCULATED_MULTIPLE_CHOICE, "{\"formula\":\"b * h\"}");
        when(draws.find(ATTEMPT, 14L)).thenReturn(Optional.of(new CalculatedDrawResult(ATTEMPT, 14L,
                Map.of("b", new BigDecimal("7"), "h", new BigDecimal("3")),
                List.of(new BigDecimal("12"), new BigDecimal("21.00"), new BigDecimal("8")))));

        assertThat(calculatedService().grade(calculated, "[{\"item_version_id\":14,\"response\":{\"selected_index\":1}}]",
                ATTEMPT).grade()).isEqualByComparingTo("100.00");
        assertThat(calculatedService().grade(calculated, "[{\"item_version_id\":14,\"response\":{\"selected_index\":0}}]",
                ATTEMPT).grade()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU38 (#3100): sin sorteo guardado la correccion falla con 500, sin ids internos en el mensaje")
    void aCalculatedWithoutDrawFailsExplicitly() {
        final ContentEntity calculated = calculatedContent(12L, ItemType.CALCULATED, "{\"formula\":\"x\",\"tolerance\":0.1}");
        when(draws.find(ATTEMPT, 12L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> calculatedService().grade(calculated, "[]", ATTEMPT))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode().value()).isEqualTo(500);
                    assertThat(ex.getReason()).doesNotContain(ATTEMPT.toString()).doesNotContain("12");
                });
    }

    @Test
    @DisplayName("HU38 (#3100): sin intento no hay sorteo que buscar, y tambien falla explicito")
    void aCalculatedWithoutAttemptFailsExplicitly() {
        final ContentEntity calculated = calculatedContent(13L, ItemType.CALCULATED, "{\"formula\":\"x\",\"tolerance\":0.1}");

        assertThatThrownBy(() -> calculatedService().grade(calculated, "[]", null))
                .isInstanceOf(ResponseStatusException.class);
        verify(draws, never()).find(any(), any());
    }

    @Test
    @DisplayName("HU38: el servicio no se puede armar sin sorteos, para que una calculada nunca se corrija sin el suyo")
    void theServiceRequiresTheDrawService() {
        assertThatThrownBy(() -> new GradingService(List.of(new TrueFalseCorrector()), MAPPER, null, false))
                .isInstanceOf(NullPointerException.class);
    }

    private GradingService calculatedService() {
        final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();
        return new GradingService(List.of(new CalculatedCorrector(new NumericCorrector(), evaluator),
                new CalculatedMultipleChoiceCorrector(evaluator)), MAPPER, draws, false);
    }

    private static ContentEntity calculatedContent(final long versionId, final ItemType type, final String criterion) {
        final ContentEntity calculated = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        final ItemVersionEntity version = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW)
                .addVersion("Q" + versionId, type, "{\"variables\":[]}", criterion, NOW);
        version.setId(versionId);
        calculated.addItem(version, 1, new BigDecimal("100.00")).setId(versionId * 10);
        return calculated;
    }
}
