package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU19 - La regla de D13 sin Spring ni base: cuando un alumno ya cumplio el plazo de retencion y
 * cuando todavia no, con los bordes exactos del plazo.
 */
class RetentionRuleTest {

    private static final Instant NOW = Instant.parse("2031-03-01T12:00:00Z");
    private static final int YEARS = 5;
    private static final Instant CUTOFF = RetentionRule.cutoff(NOW, YEARS);

    @Test
    @DisplayName("D13 - el corte se resta en anos calendario y en UTC")
    void theCutoffIsFiveCalendarYearsBackInUtc() {
        assertThat(CUTOFF).isEqualTo(Instant.parse("2026-03-01T12:00:00Z"));
    }

    @Test
    @DisplayName("D13 - un 29 de febrero no corre el corte un dia: cinco anos no son 5 x 365 dias")
    void aLeapDayDoesNotShiftTheCutoff() {
        final Instant leapDay = Instant.parse("2032-02-29T08:00:00Z");

        assertThat(RetentionRule.cutoff(leapDay, YEARS)).isEqualTo(Instant.parse("2027-02-28T08:00:00Z"));
    }

    @Test
    @DisplayName("D13 - una actividad anterior al corte ya cumplio el plazo: se puede anonimizar")
    void anActivityBeforeTheCutoffDoesNotBlock() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("ana"),
                Map.of("ana", CUTOFF.minusSeconds(1)), Set.of(), CUTOFF);

        assertThat(verdict.blocked()).isFalse();
        assertThat(verdict.blockedStudents()).isZero();
    }

    @Test
    @DisplayName("D13 - una actividad justo en el corte ya cumplio el plazo: el aniversario cuenta a favor")
    void anActivityExactlyAtTheCutoffDoesNotBlock() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("ana"),
                Map.of("ana", CUTOFF), Set.of(), CUTOFF);

        assertThat(verdict.blocked()).isFalse();
    }

    @Test
    @DisplayName("D13 - una actividad un segundo despues del corte todavia esta dentro del plazo: 409")
    void anActivityOneSecondAfterTheCutoffBlocks() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("ana"),
                Map.of("ana", CUTOFF.plusSeconds(1)), Set.of(), CUTOFF);

        assertThat(verdict.blocked()).isTrue();
        assertThat(verdict.withRecentActivity()).isEqualTo(1);
        assertThat(verdict.withOpenAttempt()).isZero();
    }

    @Test
    @DisplayName("D13 - un intento que todavia puede estar vigente bloquea aunque la actividad sea vieja")
    void anOpenAttemptBlocksEvenWithOldActivity() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("bruno"),
                Map.of("bruno", CUTOFF.minusSeconds(1)), Set.of("bruno"), CUTOFF);

        assertThat(verdict.blocked()).isTrue();
        assertThat(verdict.withOpenAttempt()).isEqualTo(1);
        assertThat(verdict.withRecentActivity()).isZero();
    }

    @Test
    @DisplayName("D13 - un alumno que bloquea por los dos motivos cuenta una sola vez en el total")
    void aStudentBlockedForBothReasonsCountsOnce() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("carla"),
                Map.of("carla", NOW), Set.of("carla"), CUTOFF);

        assertThat(verdict.withOpenAttempt()).isEqualTo(1);
        assertThat(verdict.withRecentActivity()).isEqualTo(1);
        assertThat(verdict.blockedStudents()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU19 - un alumno sin ninguna actividad no bloquea: no tiene nada que anonimizar")
    void aStudentWithoutActivityDoesNotBlock() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("desconocido"), Map.of(), Set.of(), CUTOFF);

        assertThat(verdict.blocked()).isFalse();
    }

    @Test
    @DisplayName("D13 - en un lote mixto se cuentan solo los que bloquean, cada uno por su motivo")
    void aMixedBatchCountsOnlyTheBlockingStudents() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("vieja", "reciente", "abierto", "sin-nada"),
                Map.of("vieja", CUTOFF.minusSeconds(60), "reciente", NOW, "abierto", CUTOFF.minusSeconds(60)),
                Set.of("abierto"), CUTOFF);

        assertThat(verdict.blockedStudents()).isEqualTo(2);
        assertThat(verdict.withRecentActivity()).isEqualTo(1);
        assertThat(verdict.withOpenAttempt()).isEqualTo(1);
    }

    @Test
    @DisplayName("D13 - los intentos abiertos de alumnos que no estan en el lote no cuentan")
    void openAttemptsOutsideTheBatchAreIgnored() {
        final RetentionRule.Verdict verdict = RetentionRule.evaluate(Set.of("ana"),
                Map.of("ana", CUTOFF.minusSeconds(1)), Set.of("otro"), CUTOFF);

        assertThat(verdict.blocked()).isFalse();
    }
}
