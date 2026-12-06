package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** O-6 / HU53: el conflicto de nota total se muestra por intento, aunque no tenga correccion manual. */
class RecalculationConflictReaderTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Test
    @DisplayName("O-6 / HU53: el lector muestra nota manual y calculada del intento sin identificar al alumno")
    void manualTotalConflictShowsBothGrades() {
        final EvaluationRevisionRepository preparations = mock(EvaluationRevisionRepository.class);
        final RecalculationScorer scorer = mock(RecalculationScorer.class);
        final UUID attemptId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        when(preparations.findTotalGradeConflictsOf(ORGANIZATION_ID, "prof-1")).thenReturn(List.of(
                new EvaluationRevisionRepository.TotalGradeConflictRow(attemptId, contentId,
                        new BigDecimal("80.00"), 100, "candidato")));
        when(scorer.read("candidato")).thenReturn(List.of(new RecalculationScorer.Score(1L,
                new BigDecimal("100.00"), new BigDecimal("90.00"))));

        final var conflicts = new RecalculationConflictReader(mock(ContentAccessGuard.class), preparations, scorer, new GradeConsolidator())
                .totalGradeConflicts(ORGANIZATION_ID, "prof-1");

        assertThat(conflicts).hasSize(1);
        assertThat(conflicts.getFirst().attemptId()).isEqualTo(attemptId);
        assertThat(conflicts.getFirst().contentId()).isEqualTo(contentId);
        assertThat(conflicts.getFirst().currentGrade()).isEqualByComparingTo("80.00");
        assertThat(conflicts.getFirst().calculatedGrade()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("O-6 / HU53: un intento con varias preparaciones en conflicto aparece una vez, con la mas nueva")
    void onlyTheNewestPreparationOfAnAttemptIsListed() {
        final EvaluationRevisionRepository preparations = mock(EvaluationRevisionRepository.class);
        final RecalculationScorer scorer = mock(RecalculationScorer.class);
        final UUID attemptId = UUID.randomUUID();
        final UUID contentId = UUID.randomUUID();
        when(preparations.findTotalGradeConflictsOf(ORGANIZATION_ID, "prof-1")).thenReturn(List.of(
                new EvaluationRevisionRepository.TotalGradeConflictRow(attemptId, contentId,
                        new BigDecimal("80.00"), 100, "nuevo"),
                new EvaluationRevisionRepository.TotalGradeConflictRow(attemptId, contentId,
                        new BigDecimal("80.00"), 100, "viejo")));
        when(scorer.read("nuevo")).thenReturn(List.of(new RecalculationScorer.Score(1L,
                new BigDecimal("100.00"), new BigDecimal("90.00"))));
        when(scorer.read("viejo")).thenReturn(List.of(new RecalculationScorer.Score(1L,
                new BigDecimal("100.00"), new BigDecimal("60.00"))));

        final var conflicts = new RecalculationConflictReader(mock(ContentAccessGuard.class), preparations, scorer, new GradeConsolidator())
                .totalGradeConflicts(ORGANIZATION_ID, "prof-1");

        assertThat(conflicts).hasSize(1);
        assertThat(conflicts.getFirst().calculatedGrade()).isEqualByComparingTo("90.00");
    }
}
