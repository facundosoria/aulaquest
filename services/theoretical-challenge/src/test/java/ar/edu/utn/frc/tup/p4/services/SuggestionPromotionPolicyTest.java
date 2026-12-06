package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU96 - Solo la sugerencia del juez seguro se asienta sin el profesor: motivo {@code JUDGED_CONFIDENT}, camino con
 * IA y {@code needs_review = false} (registro de P-01 del Tema 07, review del PR #108).
 */
class SuggestionPromotionPolicyTest {

    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    private final SuggestionPromotionPolicy policy = HandoffTestSettings.policy(HandoffTestSettings.defaults());

    @Test
    @DisplayName("HU96 review PR #108 - el juez seguro (JUDGED_CONFIDENT, AI, needs_review false) se asienta")
    void promotesTheConfidentJudge() {
        assertThat(policy.isPromotable(suggested("JUDGED_CONFIDENT", false, HandoffTestSettings.JUDGE_DETAIL))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"FULL_COVERAGE", "NO_COVERAGE", "SEMANTIC_MATCH", "SEMANTIC_MISMATCH", "PARTIAL_COVERAGE",
        "JUDGED_LOW_CONFIDENCE", "SEMANTIC_UNCERTAIN", "NO_SUPPORT", "REVIEW", "UN_MOTIVO_NUEVO"})
    @DisplayName("HU96 review PR #108 - cualquier otro motivo queda para el profesor, aunque el detalle diga juez")
    void keepsEveryOtherReason(final String reason) {
        assertThat(policy.isPromotable(suggested(reason, false, HandoffTestSettings.JUDGE_DETAIL))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"correction_path\":\"NO_AI\",\"needs_review\":false}",
        "{\"correction_path\":\"AI\",\"needs_review\":true}",
        "{\"correction_path\":\"AI\"}",
        "{\"needs_review\":false}",
        "{\"correction_path\":\"AI\",\"needs_review\":\"false\"}",
        // D20: camino con IA y needs_review false, pero sin que la IA haya corregido, no se asienta: ai_outcome
        // ausente (una sugerencia vieja), UNAVAILABLE (falla tecnica) o un valor desconocido.
        "{\"correction_path\":\"AI\",\"needs_review\":false}",
        "{\"correction_path\":\"AI\",\"needs_review\":false,\"ai_outcome\":\"UNAVAILABLE\"}",
        "{\"correction_path\":\"AI\",\"needs_review\":false,\"ai_outcome\":\"NOT_APPLIED\"}",
        "{\"correction_path\":\"AI\",\"needs_review\":false,\"ai_outcome\":\"OTRO\"}",
        "no es json"})
    @DisplayName("HU96 review PR #108 / D20 - sin camino con IA, needs_review false y ai_outcome APPLIED, no se asienta")
    void requiresTheJudgeInTheDetail(final String detail) {
        assertThat(policy.isPromotable(suggested("JUDGED_CONFIDENT", false, detail))).isFalse();
    }

    @Test
    @DisplayName("HU96 - sin detalle o con respuesta sospechosa, queda para el profesor")
    void keepsMissingDetailAndSuspectAnswers() {
        assertThat(policy.isPromotable(suggested("JUDGED_CONFIDENT", false, null))).isFalse();
        assertThat(policy.isPromotable(suggested("JUDGED_CONFIDENT", true, HandoffTestSettings.JUDGE_DETAIL))).isFalse();
    }

    @Test
    @DisplayName("HU96 - sin sugerencia guardada (pedida, fallida o cargada a mano) no se asienta")
    void keepsAnswersWithoutSuggestion() {
        final ManualCorrectionEntity requested = entry();
        requested.requestSuggestion(NOW);
        final ManualCorrectionEntity unavailable = entry();
        unavailable.requestSuggestion(NOW);
        unavailable.markSuggestionUnavailable();
        final ManualCorrectionEntity manual = entry();
        manual.markWithoutOrigin(NOW);

        assertThat(policy.isPromotable(requested)).isFalse();
        assertThat(policy.isPromotable(unavailable)).isFalse();
        assertThat(policy.isPromotable(manual)).isFalse();
    }

    @Test
    @DisplayName("HU91 respaldo lexico / D20 - el resultado sin IA no se asienta solo, ni esperando ni al rendirse")
    void neverPromotesTheLexicalFallback() {
        final String detail = "{\"correction_path\":\"AI\",\"needs_review\":false,\"ai_outcome\":\"UNAVAILABLE\"}";
        final ManualCorrectionEntity waiting = entry();
        waiting.requestSuggestion(NOW);
        waiting.keepFallback(true, "JUDGED_CONFIDENT", false, detail);
        final ManualCorrectionEntity promoted = entry();
        promoted.requestSuggestion(NOW);
        promoted.keepFallback(true, "JUDGED_CONFIDENT", false, detail);
        promoted.promoteFallback(NOW);

        assertThat(policy.isPromotable(waiting)).as("REQUESTED: no es una sugerencia").isFalse();
        assertThat(promoted.hasSuggestion()).isTrue();
        assertThat(policy.isPromotable(promoted)).as("SUGGESTED con ai_outcome UNAVAILABLE").isFalse();
    }

    private static ManualCorrectionEntity suggested(final String reason, final boolean suspect, final String detail) {
        final ManualCorrectionEntity entry = entry();
        entry.requestSuggestion(NOW);
        entry.recordSuggestion(true, reason, suspect, detail, NOW);
        return entry;
    }

    private static ManualCorrectionEntity entry() {
        return new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
    }
}
