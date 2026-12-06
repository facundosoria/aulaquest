package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.grading.impl.CalculatedCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MissingWordCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MultipleChoiceCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.NumericCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.TrueFalseCorrector;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HU52 (CI-68) - {@link GradingService} corrige con el criterio de la version vigente de la copia
 * (HU50), cruzando la respuesta por la version que vio el alumno. Sin Spring ni base: la regla de
 * punta a punta la prueba {@code CurrentCriterionGradingIntegrationTest}.
 */
class CurrentCriterionGradingTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Instant NOW = Instant.parse("2026-10-08T12:00:00Z");

    private static final UUID ATTEMPT = UUID.randomUUID();

    /** El id de la version que vio el alumno, la que guarda su respuesta. */
    private static final long SEEN = 7L;

    private static final String ANSWERED_FALSE = "[{\"item_version_id\":7,\"response\":{\"value\":false}}]";

    private final CalculatedDrawService draws = mock(CalculatedDrawService.class);

    private final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();

    private final GradingService service = new GradingService(List.of(new TrueFalseCorrector(),
            new MultipleChoiceCorrector(), new CalculatedCorrector(new NumericCorrector(), evaluator)),
            MAPPER, draws, false);

    /**
     * Un contenido con una sola pregunta de 100 puntos, cuya version compuesta es la que vio el alumno.
     *
     * @param item la pregunta, ya con sus versiones
     * @return el contenido que apunta a la primera version
     */
    private static ContentEntity contentShowing(final ItemEntity item) {
        final ItemVersionEntity seen = item.getVersions().get(0);
        seen.setId(SEEN);
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        content.addItem(seen, 1, new BigDecimal("100.00")).setId(70L);
        return content;
    }

    private static ItemEntity copy() {
        final ItemEntity copy = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW);
        copy.setSourceItemId(1L);
        copy.setSourceItemVersionId(2L);
        return copy;
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68) - la copia corrige con la clave de su ultima version, no con la que vio el alumno")
    void aCopyIsGradedWithTheKeyOfItsCurrentVersion() {
        final ItemEntity copy = copy();
        copy.addVersion("Java compila a nativo", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        copy.addVersion("Java compila a nativo", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW).setId(8L);

        assertThat(service.grade(contentShowing(copy), ANSWERED_FALSE, ATTEMPT).grade()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68, CI-72) - un contenido anterior a HU50 apunta al banco y sigue corrigiendo con la version compuesta")
    void aBankVersionKeepsTheComposedKey() {
        final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW);
        bank.addVersion("Java compila a nativo", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        bank.addVersion("Java compila a nativo", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW).setId(8L);

        assertThat(service.grade(contentShowing(bank), ANSWERED_FALSE, ATTEMPT).grade()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU52 (CI-68) - una version vigente dada de baja no cuenta: rige la ultima que sigue activa")
    void aDeletedLatestVersionIsIgnored() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW).setId(8L);
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW).markDeleted(NOW);

        assertThat(service.grade(contentShowing(copy), ANSWERED_FALSE, ATTEMPT).grade()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68) - opcion multiple: el indice visto se traduce por el id de la opcion a la version vigente")
    void aMultipleChoiceAnswerIsTranslatedToTheCurrentOptions() {
        final ItemEntity copy = copy();
        // La v1 tenia la clave mal cargada en B; la v2 reordena y pone la correcta en A, que el alumno marco.
        copy.addVersion("Q", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"A\",\"B\",\"C\"]}", "{\"correct_index\":1}", NOW);
        copy.addVersion("Q", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"C\",\"B\",\"A\"],\"option_ids\":[\"c\",\"b\",\"a\"]}",
                "{\"correct_index\":2}", NOW).setId(8L);

        assertThat(service.grade(contentShowing(copy), "[{\"item_version_id\":7,\"response\":{\"selected_index\":0}}]",
                ATTEMPT).grade()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68) - si la pregunta automatica cambio de tipo, la respuesta contesta otra pregunta: obtiene 0")
    void aTypeChangeScoresZero() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW);
        copy.addVersion("Q", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"A\",\"B\"]}", "{\"correct_index\":0}", NOW).setId(8L);

        final GradingResult result = service.grade(contentShowing(copy), ANSWERED_FALSE, ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU52 (CI-68, R1) - una automatica que pasa a abierta obtiene 0 y no queda pendiente: quien corrige lo fija la version vista")
    void anAutomaticQuestionTurnedOpenIsNotLeftPending() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW);
        copy.addVersion("Q", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explique\"}", "{}", NOW).setId(8L);

        final GradingResult result = service.grade(contentShowing(copy), ANSWERED_FALSE, ATTEMPT);

        assertThat(result.grade()).isEqualByComparingTo("0.00");
        assertThat(result.items().get(0).obtained()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU52 (CI-68, R1, CI-73) - una abierta que pasa a automatica sigue pendiente del profesor")
    void anOpenQuestionTurnedAutomaticStaysPending() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explique\"}", "{}", NOW);
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", NOW).setId(8L);

        final GradingResult result = service.grade(contentShowing(copy),
                "[{\"item_version_id\":7,\"response\":{\"answer\":\"texto\"}}]", ATTEMPT);

        assertThat(result.grade()).isNull();
        assertThat(result.items().get(0).obtained()).isNull();
    }

    /** Palabra perdida con un hueco: el alumno ve {@code [Java, Go]} y la correcta es Java. */
    private static ItemEntity missingWordSeenAs(final String options, final int correct) {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.MISSING_WORD, "{\"text\":\"Compila a bytecode: ___\",\"gaps\":[{\"options\":" + options + "}]}",
                "{\"gaps\":[{\"correct_index\":" + correct + "}]}", NOW);
        return copy;
    }

    @Test
    @DisplayName("HU52 (CI-68) - palabra perdida reordenada: la respuesta correcta no pierde puntos, se corrige con la version vista")
    void aReorderedMissingWordKeepsARightAnswerRight() {
        final ItemEntity copy = missingWordSeenAs("[\"Java\",\"Go\"]", 0);
        copy.addVersion("Q", ItemType.MISSING_WORD, "{\"text\":\"Compila a bytecode: ___\",\"gaps\":[{\"options\":[\"Go\",\"Java\"]}]}",
                "{\"gaps\":[{\"correct_index\":1}]}", NOW).setId(8L);

        assertThat(missingWordService().grade(contentShowing(copy),
                "[{\"item_version_id\":7,\"response\":{\"selected_indexes\":[0]}}]", ATTEMPT).grade())
                .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68) - palabra perdida reordenada: la respuesta incorrecta no gana puntos")
    void aReorderedMissingWordKeepsAWrongAnswerWrong() {
        final ItemEntity copy = missingWordSeenAs("[\"Java\",\"Go\"]", 0);
        copy.addVersion("Q", ItemType.MISSING_WORD, "{\"text\":\"Compila a bytecode: ___\",\"gaps\":[{\"options\":[\"Go\",\"Java\"]}]}",
                "{\"gaps\":[{\"correct_index\":1}]}", NOW).setId(8L);

        assertThat(missingWordService().grade(contentShowing(copy),
                "[{\"item_version_id\":7,\"response\":{\"selected_indexes\":[1]}}]", ATTEMPT).grade())
                .isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68) - palabra perdida con el mismo texto y las mismas opciones: el arreglo de la clave se aplica")
    void aMissingWordKeyFixWithTheSameOptionsUsesTheCurrentKey() {
        // La v1 tenia la clave mal cargada en Go; la v2 solo la arregla.
        final ItemEntity copy = missingWordSeenAs("[\"Java\",\"Go\"]", 1);
        copy.addVersion("Q", ItemType.MISSING_WORD, "{\"text\":\"Compila a bytecode: ___\",\"gaps\":[{\"options\":[\"Java\",\"Go\"]}]}",
                "{\"gaps\":[{\"correct_index\":0}]}", NOW).setId(8L);

        assertThat(missingWordService().grade(contentShowing(copy),
                "[{\"item_version_id\":7,\"response\":{\"selected_indexes\":[0]}}]", ATTEMPT).grade())
                .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68) - palabra perdida con el texto cambiado: el texto da sentido al hueco y se corrige con la version vista")
    void aMissingWordWithAChangedTextIsGradedOnTheSeenVersion() {
        final ItemEntity copy = missingWordSeenAs("[\"Java\",\"Go\"]", 1);
        copy.addVersion("Q", ItemType.MISSING_WORD, "{\"text\":\"Se compila a bytecode: ___\",\"gaps\":[{\"options\":[\"Java\",\"Go\"]}]}",
                "{\"gaps\":[{\"correct_index\":0}]}", NOW).setId(8L);

        assertThat(missingWordService().grade(contentShowing(copy),
                "[{\"item_version_id\":7,\"response\":{\"selected_indexes\":[1]}}]", ATTEMPT).grade())
                .as("la clave vista daba Go por correcta").isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68) - verdadero/falso: un dato nuevo en el payload no impide aplicar la clave arreglada")
    void aTrueFalseKeyFixAppliesEvenIfThePayloadGainsAField() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        copy.addVersion("Q", ItemType.TRUE_FALSE, "{\"hint\":\"Considere la JVM\"}", "{\"correct_value\":false}", NOW)
                .setId(8L);

        assertThat(service.grade(contentShowing(copy), ANSWERED_FALSE, ATTEMPT).grade()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68, HU39) - pasar palabra perdida a arrastrar es solo presentacion: el arreglo de la clave se aplica")
    void switchingAMissingWordToDragStillUsesTheFixedKey() {
        final ItemEntity copy = missingWordSeenAs("[\"Java\",\"Go\"]", 1);
        copy.addVersion("Q", ItemType.MISSING_WORD, "{\"text\":\"Compila a bytecode: ___\",\"interaction\":\"drag\","
                + "\"gaps\":[{\"options\":[\"Java\",\"Go\"]}]}", "{\"gaps\":[{\"correct_index\":0}]}", NOW).setId(8L);

        assertThat(missingWordService().grade(contentShowing(copy),
                "[{\"item_version_id\":7,\"response\":{\"selected_indexes\":[0]}}]", ATTEMPT).grade())
                .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68, HU38) - calculada con variables cambiadas: el sorteo visto no sirve para la vigente, se corrige con la vista")
    void aCalculatedWithChangedVariablesUsesTheSeenVersion() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.CALCULATED, "{\"variables\":[{\"name\":\"x\"}]}",
                "{\"formula\":\"x + 1\",\"tolerance\":0.1}", NOW);
        copy.addVersion("Q", ItemType.CALCULATED, "{\"variables\":[{\"name\":\"y\"}]}",
                "{\"formula\":\"y * 2\",\"tolerance\":0.1}", NOW).setId(8L);
        when(draws.find(ATTEMPT, SEEN)).thenReturn(Optional.of(new CalculatedDrawResult(ATTEMPT, SEEN,
                Map.of("x", new BigDecimal("3")), null)));

        assertThat(service.grade(contentShowing(copy), "[{\"item_version_id\":7,\"response\":{\"value\":4}}]", ATTEMPT)
                .grade()).isEqualByComparingTo("100.00");
    }

    private GradingService missingWordService() {
        return new GradingService(List.of(new MissingWordCorrector()), MAPPER, draws, false);
    }

    @Test
    @DisplayName("HU52 (CI-68, HU38) - calculada: el sorteo es el que vio el alumno y la formula, la vigente")
    void aCalculatedUsesTheSeenDrawAndTheCurrentFormula() {
        final ItemEntity copy = copy();
        copy.addVersion("Q", ItemType.CALCULATED, "{\"variables\":[]}", "{\"formula\":\"x + 1\",\"tolerance\":0.1}", NOW);
        copy.addVersion("Q", ItemType.CALCULATED, "{\"variables\":[]}", "{\"formula\":\"x * 2\",\"tolerance\":0.1}", NOW)
                .setId(8L);
        when(draws.find(ATTEMPT, SEEN)).thenReturn(Optional.of(new CalculatedDrawResult(ATTEMPT, SEEN,
                Map.of("x", new BigDecimal("3")), null)));

        assertThat(service.grade(contentShowing(copy), "[{\"item_version_id\":7,\"response\":{\"value\":6}}]", ATTEMPT)
                .grade()).isEqualByComparingTo("100.00");
    }
}
