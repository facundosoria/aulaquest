package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Re-analisis de la sugerencia - La regla de disponibilidad que comparten el pedido y la cola: la primera razon que
 * aplica es la que viaja.
 */
class ReanalysisAvailabilityTest {

    private static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");
    private static final int MAX = 3;
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final ReanalysisAvailability OPEN =
            new ReanalysisAvailability(false, false, true, AiOutcome.APPLIED, MAX);

    private static ManualCorrectionEntity suggested(final String detail) {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        correction.requestSuggestion(NOW);
        correction.recordSuggestion(true, "RUBRIC_MET", false, detail, NOW);
        return correction;
    }

    private static ManualCorrectionEntity suggested() {
        return suggested("{\"ai_outcome\":\"APPLIED\"}");
    }

    private static ReanalysisAvailability openFor(final ManualCorrectionEntity entry) {
        return new ReanalysisAvailability(false, false, true, ReanalysisAvailability.aiOutcomeOf(MAPPER, entry), MAX);
    }

    @Test
    @DisplayName("Re-analisis: con sugerencia APPLIED, IA, sin nota y dentro del plazo se puede pedir")
    void availableWhenEverythingHolds() {
        assertThat(openFor(suggested()).viewOf(suggested())).isEqualTo(new ReanalysisResponse(null, 0, MAX, true,
                null));
    }

    @Test
    @DisplayName("Contrato 2026-11-10: con la IA intentada y caida (ai_outcome UNAVAILABLE) tambien se puede")
    void anUnavailableAiOutcomeCanBeReanalyzed() {
        final ManualCorrectionEntity entry = suggested("{\"ai_outcome\":\"UNAVAILABLE\"}");

        assertThat(ReanalysisAvailability.aiOutcomeOf(MAPPER, entry)).isEqualTo(AiOutcome.UNAVAILABLE);
        assertThat(openFor(entry).reasonFor(entry)).isNull();
    }

    @Test
    @DisplayName("Contrato 2026-11-10: con ai_outcome NOT_APPLIED o sin ai_outcome el motivo es NO_AI_RESULT")
    void withoutAnAiResultItIsNotAvailable() {
        final ManualCorrectionEntity notApplied = suggested("{\"ai_outcome\":\"NOT_APPLIED\"}");
        final ManualCorrectionEntity withoutOutcome = suggested("{\"matched_terms\":[\"pila\"]}");

        assertThat(openFor(notApplied).reasonFor(notApplied)).isEqualTo(ReanalysisUnavailableReason.NO_AI_RESULT);
        assertThat(ReanalysisAvailability.aiOutcomeOf(MAPPER, withoutOutcome)).isNull();
        assertThat(openFor(withoutOutcome).viewOf(withoutOutcome)).isEqualTo(new ReanalysisResponse(null, 0, MAX,
                false, ReanalysisUnavailableReason.NO_AI_RESULT));
    }

    @Test
    @DisplayName("Contrato 2026-11-10: un ai_outcome desconocido se lee como UNAVAILABLE, igual que en la vista")
    void anUnknownAiOutcomeIsReadAsUnavailable() {
        assertThat(ReanalysisAvailability.aiOutcomeOf(MAPPER, suggested("{\"ai_outcome\":\"FUTURE\"}")))
                .isEqualTo(AiOutcome.UNAVAILABLE);
        assertThat(ReanalysisAvailability.aiOutcomeOf(MAPPER, null)).isNull();
    }

    @Test
    @DisplayName("Review PR #217: AiOutcome.ofDetail es la unica lectura de ai_outcome; un valor que no es texto es "
            + "ausente")
    void aiOutcomeIsReadOnlyFromText() {
        assertThat(AiOutcome.ofDetail(MAPPER.readTree("{\"ai_outcome\":\"APPLIED\"}"))).isEqualTo(AiOutcome.APPLIED);
        assertThat(AiOutcome.ofDetail(MAPPER.readTree("{\"ai_outcome\":1}"))).isNull();
        assertThat(AiOutcome.ofDetail(MAPPER.readTree("{}"))).isNull();
        assertThat(AiOutcome.ofDetail(null)).isNull();
    }

    @Test
    @DisplayName("Re-analisis: la nota y el plazo ganan sobre el traspaso a la IA")
    void gradedAndDeadlineComeFirst() {
        final ManualCorrectionEntity correction = suggested();
        correction.markHandedToAi(NOW);

        assertThat(new ReanalysisAvailability(true, true, false, null, MAX).reasonFor(correction))
                .isEqualTo(ReanalysisUnavailableReason.GRADED);
        assertThat(new ReanalysisAvailability(false, true, false, null, MAX).reasonFor(correction))
                .isEqualTo(ReanalysisUnavailableReason.DEADLINE_PASSED);
        assertThat(OPEN.reasonFor(correction)).isEqualTo(ReanalysisUnavailableReason.HANDED_TO_AI);
    }

    @Test
    @DisplayName("Re-analisis: sin sugerencia guardada (REQUESTED, NO_ORIGIN, UNAVAILABLE o sin fila) no se puede")
    void noSuggestionYet() {
        final ManualCorrectionEntity requested = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        requested.requestSuggestion(NOW);
        final ManualCorrectionEntity withoutOrigin = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        withoutOrigin.markWithoutOrigin(NOW);
        final ManualCorrectionEntity unavailable = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        unavailable.requestSuggestion(NOW);
        unavailable.markSuggestionUnavailable();

        assertThat(OPEN.reasonFor(requested)).isEqualTo(ReanalysisUnavailableReason.NO_SUGGESTION);
        assertThat(OPEN.reasonFor(withoutOrigin)).isEqualTo(ReanalysisUnavailableReason.NO_SUGGESTION);
        // Contrato 2026-11-10: sin sugerencia ya no se ofrece, aunque el Tema 07 haya fallado.
        assertThat(OPEN.reasonFor(unavailable)).isEqualTo(ReanalysisUnavailableReason.NO_SUGGESTION);
        assertThat(OPEN.viewOf(null)).isEqualTo(new ReanalysisResponse(null, 0, MAX, false,
                ReanalysisUnavailableReason.NO_SUGGESTION));
    }

    @Test
    @DisplayName("Re-analisis: una pregunta sin ai_correction no admite re-analisis, antes que NO_AI_RESULT")
    void withoutAiCorrection() {
        assertThat(new ReanalysisAvailability(false, false, false, AiOutcome.NOT_APPLIED, MAX).reasonFor(suggested()))
                .isEqualTo(ReanalysisUnavailableReason.NO_AI_CORRECTION);
    }

    @Test
    @DisplayName("Re-analisis: uno en curso bloquea otro, y despues del tope no se puede mas")
    void inProgressAndLimit() {
        final ManualCorrectionEntity correction = suggested();
        correction.requestReanalysis("prof", null, NOW);

        assertThat(OPEN.viewOf(correction)).isEqualTo(new ReanalysisResponse(ReanalysisStatus.REQUESTED, 1, MAX,
                false, ReanalysisUnavailableReason.IN_PROGRESS));

        correction.failReanalysis();
        correction.requestReanalysis("prof", null, NOW);
        correction.failReanalysis();
        assertThat(OPEN.reasonFor(correction)).isNull();
        correction.requestReanalysis("prof", null, NOW);
        correction.failReanalysis();

        assertThat(OPEN.viewOf(correction)).isEqualTo(new ReanalysisResponse(ReanalysisStatus.FAILED, MAX, MAX,
                false, ReanalysisUnavailableReason.LIMIT_REACHED));
    }

    @Test
    @DisplayName("Contrato 2026-11-10: un re-analisis sin IA (not_applied) no descuenta del tope")
    void aNotAppliedReanalysisDoesNotCountTowardsTheLimit() {
        final ManualCorrectionEntity correction = suggested();
        for (int i = 0; i < MAX; i++) {
            correction.requestReanalysis("prof", null, NOW);
            correction.failReanalysisWithoutCharge();
        }

        assertThat(correction.getReanalysisCount()).isZero();
        assertThat(correction.getReanalysisSequence()).isEqualTo(MAX);
        assertThat(OPEN.reasonFor(correction)).isNull();
    }
}
