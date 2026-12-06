package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.CalculatedItemDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.grading.impl.CalculatedCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.CalculatedMultipleChoiceCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.CalculatedSimpleCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.NumericCorrector;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CalculatedItemDrawRepository;
import ar.edu.utn.frc.tup.p4.services.impl.CalculatedDistractorGeneratorImpl;
import ar.edu.utn.frc.tup.p4.services.impl.CalculatedDrawServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU38 #3105: dos ejecuciones de la correccion sobre el mismo sorteo persistido dan el
 * mismo resultado esperado, y por lo tanto la misma nota.
 *
 * <p>Arma la cadena real que usa el cierre: {@link GradingService} con los tres
 * correctores y {@code CalculatedDrawServiceImpl} leyendo el sorteo guardado. Solo el
 * repositorio es un doble, para fijar la fila persistida.</p>
 */
class CalculatedGradingReproducibilityTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-09-27T12:00:00Z");
    private static final UUID ATTEMPT = UUID.randomUUID();

    /** b = 7, h = 3.5: el resultado es 24.5; x = 4.25 en la simple da 14.75. */
    private static final String PERSISTED_VALUES = "{\"b\": 7, \"h\": 3.50}";

    private final CalculatedItemDrawRepository repository = mock(CalculatedItemDrawRepository.class);

    private ContentEntity content;

    @BeforeEach
    void aContentWithTheThreeVariantsAndItsPersistedDraws() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        add(1L, ItemType.CALCULATED, "{\"formula\": \"b * h\", \"tolerance\": 0}", PERSISTED_VALUES, null);
        add(2L, ItemType.CALCULATED_SIMPLE, "{\"formula\": \"3 * x + 2\", \"tolerance\": 0}", "{\"x\": 4.25}", null);
        add(3L, ItemType.CALCULATED_MULTIPLE_CHOICE, "{\"formula\": \"b * h\"}", PERSISTED_VALUES,
                "[12.00, 24.50, 31.00, 17.50]");
    }

    private void add(final long versionId, final ItemType type, final String criterion, final String values,
                     final String options) {
        final ItemVersionEntity version = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW)
                .addVersion("Q" + versionId, type, "{\"variables\": []}", criterion, NOW);
        version.setId(versionId);
        content.addItem(version, content.getItems().size() + 1, new BigDecimal("30.00")).setId(versionId * 10);
        when(repository.findByDeliveryIdAndItemVersionId(ATTEMPT, versionId)).thenReturn(Optional.of(
                CalculatedItemDrawEntity.builder().deliveryId(ATTEMPT).itemVersionId(versionId)
                        .variableValues(values).options(options).createdAt(NOW).build()));
    }

    private static GradingService gradingService(final CalculatedDrawService draws) {
        final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();
        return new GradingService(List.of(
                new CalculatedCorrector(new NumericCorrector(), evaluator),
                new CalculatedSimpleCorrector(new NumericCorrector(), evaluator),
                new CalculatedMultipleChoiceCorrector(evaluator)), MAPPER, draws, false);
    }

    private CalculatedDrawService drawService() {
        final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();
        return new CalculatedDrawServiceImpl(repository, evaluator, new CalculatedDistractorGeneratorImpl(evaluator),
                MAPPER, Clock.systemUTC());
    }

    private static String answers(final String calculated, final String simple, final int selected) {
        return "[{\"item_version_id\": 1, \"response\": {\"value\": " + calculated + "}},"
                + "{\"item_version_id\": 2, \"response\": {\"value\": " + simple + "}},"
                + "{\"item_version_id\": 3, \"response\": {\"selected_index\": " + selected + "}}]";
    }

    @Test
    @DisplayName("#3105 - Dos ejecuciones sobre el mismo sorteo persistido dan exactamente el mismo resultado")
    void twoRunsOnTheSameDrawGiveTheSameResult() {
        final GradingService grading = gradingService(drawService());
        final String answers = answers("24.5", "14.75", 1);

        final GradingResult first = grading.grade(content, answers, ATTEMPT);
        final GradingResult second = grading.grade(content, answers, ATTEMPT);

        assertThat(second).isEqualTo(first);
        // D-G: el fixture vale 3 x 30; la nota es lo obtenido sobre lo posible, asi que acertar todo da 100.
        assertThat(first.grade()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("#3105 - El resultado esperado es el del sorteo persistido: la respuesta correcta a esos valores acierta siempre")
    void theExpectedResultIsTheOneOfThePersistedDraw() {
        final GradingService grading = gradingService(drawService());

        for (int run = 0; run < 50; run++) {
            assertThat(grading.grade(content, answers("24.5", "14.75", 1), ATTEMPT).grade())
                    .as("ejecucion %d", run).isEqualByComparingTo("100.00");
            assertThat(grading.grade(content, answers("24.6", "14.76", 0), ATTEMPT).grade())
                    .as("ejecucion %d", run).isEqualByComparingTo("0.00");
        }
    }

    @Test
    @DisplayName("#3105 - Tambien con instancias nuevas (otro cierre, otro reinicio): mismo sorteo, mismo resultado")
    void freshInstancesGiveTheSameResult() {
        final String answers = answers("24.5", "14.75", 1);

        final GradingResult first = gradingService(drawService()).grade(content, answers, ATTEMPT);
        final GradingResult second = gradingService(drawService()).grade(content, answers, ATTEMPT);

        assertThat(second).isEqualTo(first);
    }

    @Test
    @DisplayName("#3105 - Corregir nunca sortea: no se guarda ningun sorteo nuevo entre ejecuciones")
    void gradingNeverDraws() {
        final GradingService grading = gradingService(drawService());

        grading.grade(content, answers("24.5", "14.75", 1), ATTEMPT);
        grading.grade(content, answers("1", "1", 0), ATTEMPT);

        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("#3105 - Leer el sorteo persistido dos veces da el mismo sorteo")
    void readingThePersistedDrawTwiceGivesTheSameDraw() {
        final CalculatedDrawService draws = drawService();

        assertThat(draws.find(ATTEMPT, 3L)).isEqualTo(draws.find(ATTEMPT, 3L));
        assertThat(draws.find(ATTEMPT, 1L).orElseThrow().variableValues().get("h")).isEqualByComparingTo("3.5");
    }
}
