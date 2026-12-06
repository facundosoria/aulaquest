package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;

import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionSuggestionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CriterionScoreResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PenaltyScoreResponse;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D24 T-R3 (review PR #165 I1): la vista del profesor muestra el desglose por criterio solo con
 * {@code ai_outcome = APPLIED}, igual que el {@code score} ({@link SuggestedScore#from}).
 */
class CorrectionSuggestionViewTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-10-31T12:00:00Z");
    private static final BigDecimal MAX = new BigDecimal("60");
    private static final String BREAKDOWN = "\"criteria_scores\":[{\"key\":\"concepto\",\"name\":\"Concepto\","
            + "\"weight\":60,\"score\":0.5,\"justification\":\"Explica a medias\"}]";

    private static CorrectionSuggestionResponse viewOf(final String detail) {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.recordSuggestion(false, "RUBRIC_NOT_MET", false, detail, NOW);
        return CorrectionSuggestionView.of(MAPPER, entry, MAX);
    }

    @Test
    @DisplayName("D24 T-R3: con APPLIED la vista muestra el desglose guardado")
    void anAppliedBreakdownIsShown() {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"ai_outcome\":\"APPLIED\",\"score\":0.5," + BREAKDOWN + "}");

        assertThat(suggestion.criteriaScores()).extracting(CriterionScoreResponse::key).containsExactly("concepto");
        assertThat(suggestion.criteriaScores().getFirst().weight()).isEqualByComparingTo("60");
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("30.00");
    }

    @ParameterizedTest(name = "ai_outcome {0}")
    @ValueSource(strings = {"NOT_APPLIED", "UNAVAILABLE"})
    @DisplayName("D24 T-R3 / review PR #165 I1: sin APPLIED un desglose residual no se muestra, como el score")
    void aResidualBreakdownIsNotShown(final String aiOutcome) {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"ai_outcome\":\"" + aiOutcome + "\",\"score\":0.5,"
                + BREAKDOWN + "}");

        assertThat(suggestion.criteriaScores()).isNull();
        assertThat(suggestion.score()).isNull();
        // Sin score cae en el binario: correct=false sugiere 0, sin un desglose que diga otra cosa al lado.
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("D24 T-R3 / review PR #165 I1: un detalle viejo sin ai_outcome no muestra desglose")
    void aDetailWithoutAiOutcomeShowsNoBreakdown() {
        assertThat(viewOf("{" + BREAKDOWN + "}").criteriaScores()).isNull();
    }

    @Test
    @DisplayName("Avisos de IA: sin sugerencia (UNAVAILABLE) la vista manda el motivo")
    void anUnavailableSuggestionCarriesItsReason() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.markSuggestionUnavailable(AiUnavailableReason.BLANK_ANSWER);

        final CorrectionSuggestionResponse suggestion = CorrectionSuggestionView.of(MAPPER, entry, MAX);

        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.UNAVAILABLE);
        assertThat(suggestion.unavailableReason()).isEqualTo(AiUnavailableReason.BLANK_ANSWER);
    }

    @Test
    @DisplayName("Avisos de IA: una respuesta UNAVAILABLE guardada antes del motivo se muestra como TECHNICAL")
    void anOldUnavailableSuggestionIsTechnical() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.markSuggestionUnavailable();
        entry.recordUnavailableReason(null);

        assertThat(CorrectionSuggestionView.of(MAPPER, entry, MAX).unavailableReason())
                .isEqualTo(AiUnavailableReason.TECHNICAL);
    }

    @Test
    @DisplayName("Avisos de IA: el respaldo por terminos (SUGGESTED + ai_outcome UNAVAILABLE) manda el motivo")
    void aPromotedFallbackCarriesItsReason() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.keepFallback(true, "FULL_COVERAGE", false, "{\"ai_outcome\":\"UNAVAILABLE\",\"coverage\":0.9}");
        entry.recordUnavailableReason(AiUnavailableReason.TEACHER_KEY_NO_BALANCE);
        entry.promoteFallback(NOW);

        assertThat(CorrectionSuggestionView.of(MAPPER, entry, MAX).unavailableReason())
                .isEqualTo(AiUnavailableReason.TEACHER_KEY_NO_BALANCE);
    }

    /**
     * @param aiOutcome un resultado en que la IA no fallo, o uno ausente
     */
    @ParameterizedTest(name = "ai_outcome {0}")
    @ValueSource(strings = {"\"APPLIED\",\"score\":0.5", "\"NOT_APPLIED\""})
    @DisplayName("Avisos de IA: con la IA aplicada o no aplicada no viaja motivo")
    void aSuggestionWithoutAiFailureHasNoReason(final String aiOutcome) {
        assertThat(viewOf("{\"ai_outcome\":" + aiOutcome + "}").unavailableReason()).isNull();
    }

    @Test
    @DisplayName("Avisos de IA: mientras se pide (REQUESTED) no viaja motivo, aunque un intento haya fallado")
    void aRequestedSuggestionHasNoReason() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.recordUnavailableReason(AiUnavailableReason.TECHNICAL);

        assertThat(CorrectionSuggestionView.of(MAPPER, entry, MAX).unavailableReason()).isNull();
    }

    @Test
    @DisplayName("HU91 respaldo lexico: mientras sigue REQUESTED, la vista no muestra el resultado sin IA guardado")
    void aWaitingFallbackIsNotShown() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.keepFallback(true, "FULL_COVERAGE", false, "{\"ai_outcome\":\"UNAVAILABLE\",\"coverage\":0.9}");

        final CorrectionSuggestionResponse suggestion = CorrectionSuggestionView.of(MAPPER, entry, MAX);

        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.REQUESTED);
        assertThat(suggestion.correct()).isNull();
        assertThat(suggestion.suggestedPoints()).isNull();
        assertThat(suggestion.reviewReason()).isNull();
        assertThat(suggestion.coverage()).isNull();
        assertThat(suggestion.aiOutcome()).isNull();
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D20: al rendirse se ve la sugerencia sin IA, con puntaje binario y sin score")
    void aPromotedFallbackIsShownWithoutScore() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.keepFallback(true, "FULL_COVERAGE", false,
                "{\"ai_outcome\":\"UNAVAILABLE\",\"correction_path\":\"NO_AI\",\"coverage\":0.9,\"score\":0.2}");
        entry.promoteFallback(NOW);

        final CorrectionSuggestionResponse suggestion = CorrectionSuggestionView.of(MAPPER, entry, MAX);

        assertThat(suggestion.status()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(suggestion.aiOutcome()).isEqualTo("UNAVAILABLE");
        assertThat(suggestion.correctionPath()).isEqualTo("NO_AI");
        assertThat(suggestion.score()).as("D20: un score residual no se lee sin APPLIED").isNull();
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("60.00");
        assertThat(suggestion.coverage()).isEqualTo(0.9);
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D19: un ai_outcome desconocido se manda como UNAVAILABLE, con los terminos")
    void anUnknownAiOutcomeIsSentAsUnavailable() {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.keepFallback(true, "FULL_COVERAGE", false, "{\"ai_outcome\":\"PARTIALLY_APPLIED\",\"correction_path\":"
                + "\"NO_AI\",\"coverage\":0.9,\"matched_terms\":[\"pila\"],\"score\":0.2," + BREAKDOWN + "}");
        entry.promoteFallback(NOW);

        final CorrectionSuggestionResponse suggestion = CorrectionSuggestionView.of(MAPPER, entry, MAX);

        assertThat(suggestion.aiOutcome()).isEqualTo("UNAVAILABLE");
        assertThat(suggestion.matchedTerms()).containsExactly("pila");
        assertThat(suggestion.score()).as("D20: un valor desconocido nunca es APPLIED").isNull();
        assertThat(suggestion.criteriaScores()).isNull();
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("Issue #202: con APPLIED no se muestran la cobertura ni los terminos del camino sin IA")
    void anAppliedSuggestionHidesTheLexicalTerms() {
        // El caso del issue: la IA da por correcta "Es 42" y el camino sin IA trae terminos de otro material.
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.recordSuggestion(true, "RUBRIC_MET", false, "{\"ai_outcome\":\"APPLIED\",\"correction_path\":\"AI\","
                + "\"score\":1.0,\"coverage\":0.0,\"matched_terms\":[],\"missing_terms\":[\"cordoba\",\"despliegue\"],"
                + "\"reference_kind\":\"STATEMENT_SEARCH\",\"needs_review\":true}", NOW);

        final CorrectionSuggestionResponse suggestion = CorrectionSuggestionView.of(MAPPER, entry, MAX);

        assertThat(suggestion.coverage()).isNull();
        assertThat(suggestion.matchedTerms()).isNull();
        assertThat(suggestion.missingTerms()).isNull();
        assertThat(suggestion.score()).isEqualTo(1.0);
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("60.00");
        assertThat(suggestion.needsReview()).as("el contrato del Tema 07 la manda siempre true").isTrue();
    }

    @ParameterizedTest(name = "ai_outcome {0}")
    @ValueSource(strings = {"NOT_APPLIED", "UNAVAILABLE"})
    @DisplayName("Issue #202: sin APPLIED la cobertura y los terminos se siguen mostrando, son el fundamento")
    void aSuggestionWithoutAiKeepsTheLexicalTerms(final String aiOutcome) {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"ai_outcome\":\"" + aiOutcome + "\",\"coverage\":0.5,"
                + "\"matched_terms\":[\"pila\"],\"missing_terms\":[\"lifo\"]}");

        assertThat(suggestion.coverage()).isEqualTo(0.5);
        assertThat(suggestion.matchedTerms()).containsExactly("pila");
        assertThat(suggestion.missingTerms()).containsExactly("lifo");
    }

    @Test
    @DisplayName("Issue #202: una sugerencia anterior a D19, sin ai_outcome, sigue mostrando los terminos")
    void aSuggestionWithoutAiOutcomeKeepsTheLexicalTerms() {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"coverage\":0.5,\"matched_terms\":[\"pila\"],"
                + "\"missing_terms\":[\"lifo\"]}");

        assertThat(suggestion.aiOutcome()).isNull();
        assertThat(suggestion.coverage()).isEqualTo(0.5);
        assertThat(suggestion.matchedTerms()).containsExactly("pila");
        assertThat(suggestion.missingTerms()).containsExactly("lifo");
    }

    @Test
    @DisplayName("D19: un ai_outcome que no es texto se trata como ausente")
    void aNonTextAiOutcomeIsAbsent() {
        assertThat(viewOf("{\"ai_outcome\":7}").aiOutcome()).isNull();
    }

    private static ManualCorrectionEntity lexical(final String reason, final boolean suspect, final String detail) {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        entry.requestSuggestion(NOW);
        entry.recordSuggestion(false, reason, suspect, detail, NOW);
        return entry;
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"{\"correction_path\":\"NO_AI\",\"coverage\":0.5}",
        "{\"ai_outcome\":\"NOT_APPLIED\",\"coverage\":0.5}",
        "{\"ai_outcome\":\"UNAVAILABLE\",\"coverage\":0.5}"})
    @DisplayName("Cambio D21 (2026-11-08): una PARTIAL_COVERAGE sin IA muestra coverage x el puntaje, no 0,00")
    void aLexicalPartialShowsTheProportionalPoints(final String detail) {
        final CorrectionSuggestionResponse suggestion = CorrectionSuggestionView.of(MAPPER,
                lexical("PARTIAL_COVERAGE", false, detail), MAX);

        assertThat(suggestion.correct()).as("una parcial sigue siendo incorrecta: el docente confirma").isFalse();
        assertThat(suggestion.coverage()).isEqualTo(0.5);
        assertThat(suggestion.score()).as("score es solo de la IA").isNull();
        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08): una PARTIAL_COVERAGE sospechosa o un NO_COVERAGE siguen mostrando 0,00")
    void aSuspectPartialOrNoCoverageShowsZero() {
        assertThat(CorrectionSuggestionView.of(MAPPER, lexical("PARTIAL_COVERAGE", true, "{\"coverage\":0.5}"), MAX)
                .suggestedPoints()).isEqualByComparingTo("0.00");
        assertThat(CorrectionSuggestionView.of(MAPPER, lexical("NO_COVERAGE", false, "{\"coverage\":0.9}"), MAX)
                .suggestedPoints()).isEqualByComparingTo("0.00");
    }

    private static final String PENALIZED = "\"rubric_score\":0.8,\"penalty_scores\":[{\"key\":\"sin_ejemplo\","
            + "\"name\":\"Sin ejemplo\",\"weight\":30,\"breach\":0.5,\"deduction\":0.15,"
            + "\"justification\":\"Ejemplo incompleto\"}]";

    @Test
    @DisplayName("Penalizaciones: con APPLIED se muestran el puntaje de la rubrica y cada descuento en puntos; "
            + "suggested_points es el neto")
    void anAppliedPenaltyBreakdownIsShownInPoints() {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"ai_outcome\":\"APPLIED\",\"score\":0.65,"
                + PENALIZED + "}");

        assertThat(suggestion.suggestedPoints()).isEqualByComparingTo("39.00");
        assertThat(suggestion.rubricScore()).isEqualTo(0.8);
        assertThat(suggestion.rubricPoints()).isEqualByComparingTo("48.00");
        final PenaltyScoreResponse penalty = suggestion.penaltyScores().getFirst();
        assertThat(penalty.key()).isEqualTo("sin_ejemplo");
        assertThat(penalty.breach()).isEqualTo(0.5);
        assertThat(penalty.deductionPoints()).isEqualByComparingTo("9.00");
        assertThat(penalty.justification()).isEqualTo("Ejemplo incompleto");
    }

    @ParameterizedTest(name = "ai_outcome {0}")
    @ValueSource(strings = {"NOT_APPLIED", "UNAVAILABLE"})
    @DisplayName("Penalizaciones: sin APPLIED un desglose de penalizaciones residual no se muestra")
    void aResidualPenaltyBreakdownIsNotShown(final String aiOutcome) {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"ai_outcome\":\"" + aiOutcome + "\",\"score\":0.65,"
                + PENALIZED + "}");

        assertThat(suggestion.penaltyScores()).isNull();
        assertThat(suggestion.rubricScore()).isNull();
        assertThat(suggestion.rubricPoints()).isNull();
    }

    @Test
    @DisplayName("Penalizaciones: sin penalizaciones los campos nuevos viajan nulos")
    void withoutPenaltiesTheNewFieldsAreNull() {
        final CorrectionSuggestionResponse suggestion = viewOf("{\"ai_outcome\":\"APPLIED\",\"score\":0.5," + BREAKDOWN
                + "}");

        assertThat(suggestion.penaltyScores()).isNull();
        assertThat(suggestion.rubricScore()).isNull();
        assertThat(suggestion.rubricPoints()).isNull();
    }
}
