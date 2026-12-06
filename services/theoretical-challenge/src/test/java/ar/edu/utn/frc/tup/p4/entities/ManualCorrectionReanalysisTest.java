package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Re-analisis de la sugerencia - Las transiciones de {@link ManualCorrectionEntity}: el re-analisis tiene su propio
 * estado y nunca toca la sugerencia mientras esta en curso.
 */
class ManualCorrectionReanalysisTest {

    private static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");
    private static final String TEACHER = "prof-reanalisis";
    private static final String DETAIL = "{\"ai_outcome\":\"APPLIED\"}";

    private static ManualCorrectionEntity suggested() {
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), 1L, NOW);
        correction.requestSuggestion(NOW);
        correction.recordSuggestion(false, "RUBRIC_NOT_MET", false, DETAIL, NOW);
        return correction;
    }

    @Test
    @DisplayName("Re-analisis: pedirlo suma uno, queda REQUESTED y la sugerencia anterior no cambia")
    void requestingKeepsTheSuggestion() {
        final ManualCorrectionEntity correction = suggested();

        correction.requestReanalysis(TEACHER, "Solo dos ejemplos", NOW.plusSeconds(60));

        assertThat(correction.getReanalysisStatus()).isEqualTo(ReanalysisStatus.REQUESTED);
        assertThat(correction.getReanalysisCount()).isEqualTo(1);
        assertThat(correction.getReanalysisSequence()).isEqualTo(1);
        assertThat(correction.getReanalysisRequestedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(correction.getReanalysisRequestedBy()).isEqualTo(TEACHER);
        assertThat(correction.getReanalysisContext()).isEqualTo("Solo dos ejemplos");
        assertThat(correction.isReanalysisInProgress()).isTrue();
        assertThat(correction.getSuggestionStatus()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(correction.getSuggestionCorrect()).isFalse();
        assertThat(correction.getSuggestionReason()).isEqualTo("RUBRIC_NOT_MET");
    }

    @Test
    @DisplayName("Re-analisis: un re-analisis en curso no se lee como respaldo lexico (hasFallback)")
    void aReanalysisInProgressIsNotAFallback() {
        final ManualCorrectionEntity correction = suggested();
        assertThat(correction.hasFallback()).isFalse();

        correction.requestReanalysis(TEACHER, null, NOW);

        assertThat(correction.hasFallback()).isFalse();
        assertThat(correction.hasSuggestion()).isTrue();
    }

    @Test
    @DisplayName("Re-analisis: completarlo reemplaza la sugerencia y deja COMPLETED")
    void completingReplacesTheSuggestion() {
        final ManualCorrectionEntity correction = suggested();
        correction.requestReanalysis(TEACHER, null, NOW);

        correction.completeReanalysis(true, "RUBRIC_MET", false, DETAIL, NOW.plusSeconds(30));

        assertThat(correction.getReanalysisStatus()).isEqualTo(ReanalysisStatus.COMPLETED);
        assertThat(correction.getSuggestionStatus()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(correction.getSuggestionCorrect()).isTrue();
        assertThat(correction.getSuggestionReason()).isEqualTo("RUBRIC_MET");
        assertThat(correction.getSuggestedAt()).isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    @DisplayName("Contrato 2026-11-10: un not_applied termina en NOT_APPLIED y devuelve el pedido al tope, pero la secuencia no baja")
    void aNotAppliedFailureGivesTheRequestBack() {
        final ManualCorrectionEntity correction = suggested();
        correction.requestReanalysis(TEACHER, "Aclaracion privada", NOW);

        correction.failReanalysisWithoutCharge();

        assertThat(correction.getReanalysisStatus()).isEqualTo(ReanalysisStatus.NOT_APPLIED);
        assertThat(correction.getReanalysisCount()).isZero();
        assertThat(correction.getReanalysisSequence()).isEqualTo(1);
        assertThat(correction.getReanalysisContext()).isNull();
        assertThat(correction.getSuggestionReason()).isEqualTo("RUBRIC_NOT_MET");

        correction.requestReanalysis(TEACHER, null, NOW);
        assertThat(correction.getReanalysisCount()).isEqualTo(1);
        assertThat(correction.getReanalysisSequence()).isEqualTo(2);
    }

    @Test
    @DisplayName("Re-analisis: si falla queda FAILED y la sugerencia anterior intacta")
    void failingKeepsTheSuggestion() {
        final ManualCorrectionEntity correction = suggested();
        correction.requestReanalysis(TEACHER, null, NOW);

        correction.failReanalysis();

        assertThat(correction.getReanalysisStatus()).isEqualTo(ReanalysisStatus.FAILED);
        assertThat(correction.getSuggestionCorrect()).isFalse();
        assertThat(correction.getSuggestionReason()).isEqualTo("RUBRIC_NOT_MET");
    }

    @Test
    @DisplayName("Re-analisis / review PR #209: descartarlo olvida el estado y la aclaracion, pero conserva la cuenta")
    void discardingKeepsTheCount() {
        final ManualCorrectionEntity correction = suggested();
        correction.requestReanalysis(TEACHER, "Aclaracion privada", NOW);

        correction.discardReanalysis();

        assertThat(correction.getReanalysisStatus()).isNull();
        assertThat(correction.getReanalysisContext()).isNull();
        assertThat(correction.getReanalysisCount()).isEqualTo(1);
        assertThat(correction.hasSuggestion()).isTrue();
    }

    @Test
    @DisplayName("Review PR #209: al terminar bien o mal, la aclaracion del profesor ya no se guarda")
    void finishingForgetsTheContext() {
        final ManualCorrectionEntity completed = suggested();
        completed.requestReanalysis(TEACHER, "Aclaracion privada", NOW);
        completed.completeReanalysis(true, "RUBRIC_MET", false, DETAIL, NOW);
        final ManualCorrectionEntity failed = suggested();
        failed.requestReanalysis(TEACHER, "Aclaracion privada", NOW);
        failed.failReanalysis();

        assertThat(completed.getReanalysisContext()).isNull();
        assertThat(failed.getReanalysisContext()).isNull();
    }

    @Test
    @DisplayName("Re-analisis: un nuevo pedido limpia el intento anterior y el plazo se cuenta desde el pedido")
    void aNewRequestStartsAgain() {
        final ManualCorrectionEntity correction = suggested();
        correction.requestReanalysis(TEACHER, "uno", NOW);
        correction.recordReanalysisAttempt(NOW.plusSeconds(10));
        correction.failReanalysis();
        final Instant second = NOW.plusSeconds(3600);

        correction.requestReanalysis(TEACHER, null, second);

        assertThat(correction.getReanalysisCount()).isEqualTo(2);
        assertThat(correction.getReanalysisAttemptedAt()).isNull();
        assertThat(correction.getReanalysisContext()).isNull();
        assertThat(correction.reanalysisGaveUpAt(second.plusSeconds(59), Duration.ofMinutes(1))).isFalse();
        assertThat(correction.reanalysisGaveUpAt(second.plusSeconds(60), Duration.ofMinutes(1))).isTrue();
    }
}
