package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.progress.model.CountedAttemptRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProgressRulesTest {

    @Test
    @DisplayName("attemptsLeft calcula correctamente el presupuesto de reintentos")
    void attemptsLeftCalculations() {
        assertThat(ProgressRules.attemptsLeft(null, 0)).isEqualTo(1);
        assertThat(ProgressRules.attemptsLeft(null, 1)).isZero();
        assertThat(ProgressRules.attemptsLeft(2, 0)).isEqualTo(3);
        assertThat(ProgressRules.attemptsLeft(2, 1)).isEqualTo(2);
        assertThat(ProgressRules.attemptsLeft(2, 3)).isZero();
        assertThat(ProgressRules.attemptsLeft(2, 5)).isZero();
    }

    @Test
    @DisplayName("status determina NOT_STARTED si no se usaron intentos")
    void statusNotStartedWhenZeroAttemptsUsed() {
        ChallengeProgressStatus status = ProgressRules.status(0, 1, List.of(), List.of());
        assertThat(status).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
    }

    @Test
    @DisplayName("status determina IN_PROGRESS si hay intentos normales pendientes")
    void statusInProgressWhenPendingNormalAttempts() {
        AttemptEntity provisioning = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.PROVISIONING);
        AttemptEntity started = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.STARTED);
        AttemptEntity submitted = attempt(3, ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED);
        AttemptEntity evaluating = attempt(4, ChallengeCategory.NORMAL, AttemptStatus.EVALUATING);

        assertThat(ProgressRules.status(1, 1, List.of(provisioning), List.of()))
                .isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(ProgressRules.status(2, 1, List.of(started), List.of()))
                .isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(ProgressRules.status(3, 1, List.of(submitted), List.of()))
                .isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(ProgressRules.status(4, 1, List.of(evaluating), List.of()))
                .isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("status ignora intentos pendientes que no son NORMAL")
    void statusIgnoresPendingNonNormalAttempts() {
        AttemptEntity recovery = attempt(1, ChallengeCategory.RECOVERY, AttemptStatus.STARTED);
        AttemptResultEntity failed = result(recovery.getId(), AcademicResultStatus.FAILED, new BigDecimal("30"));

        ChallengeProgressStatus status = ProgressRules.status(1, 0, List.of(recovery), List.of(failed));
        assertThat(status).isEqualTo(ChallengeProgressStatus.FAILED);
    }

    @Test
    @DisplayName("status determina COMPLETED si algun resultado normal fue PASSED")
    void statusCompletedWhenPassedResultPresent() {
        AttemptEntity attempt = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity passed = result(attempt.getId(), AcademicResultStatus.PASSED, new BigDecimal("80"));

        ChallengeProgressStatus status = ProgressRules.status(1, 1, List.of(attempt), List.of(passed));
        assertThat(status).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("status es irreversible: se mantiene COMPLETED aunque el ultimo intento haya desaprobado bajo estrategia LAST")
    void statusRemainsCompletedEvenWhenSubsequentAttemptFailsUnderLastRule() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a2 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);

        AttemptResultEntity r1Passed = result(a1.getId(), AcademicResultStatus.PASSED, new BigDecimal("85.00"));
        AttemptResultEntity r2Failed = result(a2.getId(), AcademicResultStatus.FAILED, new BigDecimal("40.00"));

        // Bajo regla LAST, el intento contado es a2 con nota 40.00
        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1Passed, a2.getId(), r2Failed);
        AttemptEntity counted = countedAttempt(List.of(a1, a2), results, CountedAttemptRule.LAST);
        assertThat(counted).isEqualTo(a2);

        BigDecimal countedScore = countedScore(List.of(a1, a2), results, CountedAttemptRule.LAST);
        assertThat(countedScore).isEqualByComparingTo("40.00");

        // Sin embargo, el status del progreso es COMPLETED porque la aprobacion curricular es irreversible
        ChallengeProgressStatus status = ProgressRules.status(2, 1, List.of(a1, a2), List.of(r1Passed, r2Failed));
        assertThat(status).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("status determina FAILED si no aprobo y se agotaron los intentos")
    void statusFailedWhenNoAttemptsLeftAndNotPassed() {
        AttemptEntity attempt = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity failed = result(attempt.getId(), AcademicResultStatus.FAILED, new BigDecimal("40"));

        ChallengeProgressStatus status = ProgressRules.status(1, 0, List.of(attempt), List.of(failed));
        assertThat(status).isEqualTo(ChallengeProgressStatus.FAILED);
    }

    @Test
    @DisplayName("status determina IN_PROGRESS si no aprobo pero aun le quedan intentos")
    void statusInProgressWhenAttemptsLeftRemain() {
        AttemptEntity attempt = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity failed = result(attempt.getId(), AcademicResultStatus.FAILED, new BigDecimal("40"));

        ChallengeProgressStatus status = ProgressRules.status(1, 1, List.of(attempt), List.of(failed));
        assertThat(status).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("bestScore calcula el maximo y maneja listas vacias o nulos")
    void bestScoreCalculations() {
        assertThat(ProgressRules.bestScore(List.of())).isNull();

        AttemptResultEntity r1 = result(UUID.randomUUID(), AcademicResultStatus.FAILED, null);
        assertThat(ProgressRules.bestScore(List.of(r1))).isNull();

        AttemptResultEntity r2 = result(UUID.randomUUID(), AcademicResultStatus.FAILED, new BigDecimal("50.00"));
        AttemptResultEntity r3 = result(UUID.randomUUID(), AcademicResultStatus.PASSED, new BigDecimal("85.00"));
        assertThat(ProgressRules.bestScore(List.of(r2, r3))).isEqualByComparingTo("85.00");
    }

    @Test
    @DisplayName("countedAttempt y countedScore retornan null para colecciones vacias o no normales")
    void countedAttemptDefensiveNulls() {
        assertThat(countedAttempt(null, Map.of(), CountedAttemptRule.BEST)).isNull();
        assertThat(countedAttempt(List.of(), Map.of(), CountedAttemptRule.BEST)).isNull();
        assertThat(countedScore(null, Map.of(), CountedAttemptRule.BEST)).isNull();

        AttemptEntity recovery = attempt(1, ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED);
        assertThat(countedAttempt(List.of(recovery), Map.of(), CountedAttemptRule.BEST)).isNull();
    }

    @Test
    @DisplayName("countedAttempt y countedScore operan con mapa de resultados nulo")
    void countedAttemptAndScoreWithNullResultsMap() {
        AttemptEntity a1 = attempt(1, null, AttemptStatus.COMPLETED);

        AttemptEntity counted = countedAttempt(List.of(a1), null, CountedAttemptRule.LAST);
        assertThat(counted).isEqualTo(a1);

        BigDecimal score = countedScore(List.of(a1), (Map<UUID, AttemptResultEntity>) null,
                CountedAttemptRule.LAST);
        assertThat(score).isNull();
    }

    @Test
    @DisplayName("isNormal admite categoria nula como intento normal")
    void isNormalAcceptsNullCategory() {
        AttemptEntity normalNullCategory = attempt(1, null, AttemptStatus.COMPLETED);
        assertThat(ProgressRules.isNormal(normalNullCategory)).isTrue();
    }

    @Test
    @DisplayName("countsForGrade cuenta NORMAL y LLM, y nunca RECOVERY")
    void countsForGradeAcceptsNormalAndLlmOnly() {
        assertThat(ProgressRules.countsForGrade(attempt(1, null, AttemptStatus.COMPLETED))).isTrue();
        assertThat(ProgressRules.countsForGrade(attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED))).isTrue();
        assertThat(ProgressRules.countsForGrade(attempt(null, ChallengeCategory.LLM, AttemptStatus.COMPLETED))).isTrue();
        assertThat(ProgressRules.countsForGrade(attempt(null, ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED))).isFalse();
    }

    @Test
    @DisplayName("LLM no gasta presupuesto de reintentos aunque cuente para la nota")
    void llmDoesNotSpendTheRetryBudget() {
        AttemptEntity llm = attempt(null, ChallengeCategory.LLM, AttemptStatus.COMPLETED);
        assertThat(ProgressRules.countsTowardBudget(llm)).isFalse();
        assertThat(ProgressRules.countsAsAttemptUsed(llm)).isTrue();
    }

    @Test
    @DisplayName("status es COMPLETED cuando el unico intento aprobado es LLM")
    void statusCompletedWhenOnlyLlmAttemptPassed() {
        AttemptEntity llm = attempt(null, ChallengeCategory.LLM, AttemptStatus.COMPLETED);
        AttemptResultEntity passed = result(llm.getId(), AcademicResultStatus.PASSED, new BigDecimal("85"));

        ChallengeProgressStatus status = ProgressRules.status(0, 1, List.of(llm), List.of(passed));
        assertThat(status).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("status es IN_PROGRESS mientras un intento LLM esta pendiente")
    void statusInProgressWhenLlmAttemptPending() {
        AttemptEntity llm = attempt(null, ChallengeCategory.LLM, AttemptStatus.EVALUATING);

        ChallengeProgressStatus status = ProgressRules.status(0, 1, List.of(llm), List.of());
        assertThat(status).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("un RECOVERY aprobado no completa el desafio ni cuenta como intento usado")
    void recoveryPassDoesNotCompleteOrCountAsUsed() {
        AttemptEntity recovery = attempt(null, ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED);
        AttemptResultEntity passed = result(recovery.getId(), AcademicResultStatus.PASSED, new BigDecimal("100"));

        assertThat(ProgressRules.status(0, 1, List.of(recovery), List.of(passed)))
                .isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(ProgressRules.countsAsAttemptUsed(recovery)).isFalse();
    }

    @Test
    @DisplayName("Estrategia BEST: BDD Escenario 1 (50 y luego 80 -> queda 80)")
    void strategyBestBddScenarioOne() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a2 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity r1 = result(a1.getId(), AcademicResultStatus.FAILED, new BigDecimal("50.00"));
        AttemptResultEntity r2 = result(a2.getId(), AcademicResultStatus.PASSED, new BigDecimal("80.00"));

        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1, a2.getId(), r2);

        AttemptEntity counted = countedAttempt(List.of(a1, a2), results, null);
        assertThat(counted).isEqualTo(a2);

        BigDecimal score = countedScore(List.of(a1, a2), results, CountedAttemptRule.BEST);
        assertThat(score).isEqualByComparingTo("80.00");
    }

    @Test
    @DisplayName("Estrategia BEST ante empate de nota preserva el primer intento")
    void strategyBestOnTiePreservesFirstAttempt() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a2 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity r1 = result(a1.getId(), AcademicResultStatus.PASSED, new BigDecimal("80.00"));
        AttemptResultEntity r2 = result(a2.getId(), AcademicResultStatus.PASSED, new BigDecimal("80.00"));

        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1, a2.getId(), r2);

        AttemptEntity counted = countedAttempt(List.of(a1, a2), results, CountedAttemptRule.BEST);
        assertThat(counted).isEqualTo(a1);
    }

    @Test
    @DisplayName("Estrategia BEST sin notas validas retorna null")
    void strategyBestWithoutScoresReturnsNull() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.FAILED);
        Map<UUID, AttemptResultEntity> emptyResults = Map.of();

        assertThat(countedAttempt(List.of(a1), emptyResults, CountedAttemptRule.BEST)).isNull();
        assertThat(countedScore(List.of(a1), emptyResults, CountedAttemptRule.BEST)).isNull();
    }

    @Test
    @DisplayName("Estrategia LAST selecciona el ultimo intento normal finalizado y su nota")
    void strategyLastSelectsLatestNormalAttempt() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a2 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity r1 = result(a1.getId(), AcademicResultStatus.PASSED, new BigDecimal("90.00"));
        AttemptResultEntity r2 = result(a2.getId(), AcademicResultStatus.PASSED, new BigDecimal("70.00"));

        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1, a2.getId(), r2);

        AttemptEntity counted = countedAttempt(List.of(a1, a2), results, CountedAttemptRule.LAST);
        assertThat(counted).isEqualTo(a2);

        BigDecimal score = countedScore(List.of(a1, a2), results, CountedAttemptRule.LAST);
        assertThat(score).isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("Estrategia LAST: intento abierto posterior no anula la nota del intento calificado previo")
    void strategyLastWithPendingAttemptPreservesPreviousGradedAttempt() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a2Pending = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.STARTED);
        AttemptResultEntity r1 = result(a1.getId(), AcademicResultStatus.PASSED, new BigDecimal("90.00"));

        // a2Pending no tiene resultado calificado todavía
        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1);

        AttemptEntity counted = countedAttempt(List.of(a1, a2Pending), results, CountedAttemptRule.LAST);
        assertThat(counted).isEqualTo(a1);

        BigDecimal score = countedScore(List.of(a1, a2Pending), results, CountedAttemptRule.LAST);
        assertThat(score).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("LAST ignores aborted attempts without a result instead of selecting the last one")
    void strategyLastIgnoresAbortedAttemptWithoutResult() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.STARTED);
        AttemptEntity a2 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.FAILED);

        Map<UUID, AttemptResultEntity> results = Map.of();

        AttemptEntity counted = countedAttempt(List.of(a1, a2), results, CountedAttemptRule.LAST);
        assertThat(counted).isNull();

        BigDecimal score = countedScore(List.of(a1, a2), results, CountedAttemptRule.LAST);
        assertThat(score).isNull();
    }

    @Test
    @DisplayName("status does not credit a preliminary PASSED result of an annulled attempt")
    void statusIgnoresPreliminaryPassedResultOfAnAnnulledAttempt() {
        AttemptEntity annulled = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.FAILED);
        annulled.setClosureReason("CANCELLED");
        AttemptResultEntity preliminary = result(
                annulled.getId(), AcademicResultStatus.PASSED, new BigDecimal("86.00"));

        ChallengeProgressStatus status = ProgressRules.status(1, 0, List.of(annulled), List.of(preliminary));

        assertThat(status).isEqualTo(ChallengeProgressStatus.FAILED);
    }

    @Test
    @DisplayName("counted selection ignores the preliminary result of a PENDING_MANUAL attempt")
    void countedSelectionIgnoresPreliminaryManualResult() {
        AttemptEntity graded = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity pending = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.PENDING_MANUAL);
        AttemptResultEntity gradedResult = result(
                graded.getId(), AcademicResultStatus.PASSED, new BigDecimal("80.00"));
        AttemptResultEntity preliminary = result(
                pending.getId(), AcademicResultStatus.PASSED, new BigDecimal("100.00"));
        Map<UUID, AttemptResultEntity> results = Map.of(
                graded.getId(), gradedResult, pending.getId(), preliminary);

        assertThat(countedAttempt(List.of(graded, pending), results, CountedAttemptRule.BEST))
                .isEqualTo(graded);
        assertThat(countedScore(List.of(graded, pending), results, CountedAttemptRule.BEST))
                .isEqualByComparingTo("80.00");
        assertThat(countedAttempt(List.of(graded, pending), results, CountedAttemptRule.LAST))
                .isEqualTo(graded);
        assertThat(countedScore(List.of(graded, pending), results, CountedAttemptRule.LAST))
                .isEqualByComparingTo("80.00");
    }

    @Test
    @DisplayName("counted selection ignores an annulled last attempt and keeps the graded one")
    void countedSelectionIgnoresAnnulledAttempt() {
        AttemptEntity graded = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity annulled = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.FAILED);
        annulled.setClosureReason("CANCELLED");
        AttemptResultEntity gradedResult = result(
                graded.getId(), AcademicResultStatus.PASSED, new BigDecimal("80.00"));
        AttemptResultEntity preliminary = result(
                annulled.getId(), AcademicResultStatus.PASSED, new BigDecimal("100.00"));
        Map<UUID, AttemptResultEntity> results = Map.of(
                graded.getId(), gradedResult, annulled.getId(), preliminary);

        assertThat(countedAttempt(List.of(graded, annulled), results, CountedAttemptRule.LAST))
                .isEqualTo(graded);
        assertThat(countedScore(List.of(graded, annulled), results, CountedAttemptRule.LAST))
                .isEqualByComparingTo("80.00");
    }

    @Test
    @DisplayName("counted selection ignores a provisional result while the AI evaluation is pending")
    void countedSelectionIgnoresProvisionalResultWhileAiEvaluationIsPending() {
        AttemptEntity aiPending = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED);
        AttemptEntity graded = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity provisional = result(
                aiPending.getId(), AcademicResultStatus.PASSED, new BigDecimal("95.00"));
        AttemptResultEntity gradedResult = result(
                graded.getId(), AcademicResultStatus.FAILED, new BigDecimal("40.00"));
        Map<UUID, AttemptResultEntity> results = Map.of(
                aiPending.getId(), provisional, graded.getId(), gradedResult);

        assertThat(countedAttempt(List.of(aiPending, graded), results, CountedAttemptRule.BEST))
                .isEqualTo(graded);
        assertThat(countedScore(List.of(aiPending, graded), results, CountedAttemptRule.BEST))
                .isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("isDefinitive only accepts attempts closed with a COMPLETED verdict")
    void isDefinitiveOnlyAcceptsCompletedStatus() {
        assertThat(ProgressRules.isDefinitive(attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED))).isTrue();
        assertThat(ProgressRules.isDefinitive(attempt(1, ChallengeCategory.NORMAL, AttemptStatus.PENDING_MANUAL)))
                .isFalse();
        assertThat(ProgressRules.isDefinitive(attempt(1, ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED)))
                .isFalse();
        assertThat(ProgressRules.isDefinitive(attempt(1, ChallengeCategory.NORMAL, AttemptStatus.STARTED))).isFalse();
        assertThat(ProgressRules.isDefinitive(attempt(1, ChallengeCategory.NORMAL, AttemptStatus.FAILED))).isFalse();
    }

    @Test
    @DisplayName("Estrategia LAST con todos los intentos pendientes retorna null en vez del ultimo pendiente")
    void strategyLastWithAllPendingReturnsNull() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.STARTED);
        AttemptEntity a2 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED);

        Map<UUID, AttemptResultEntity> results = Map.of();

        assertThat(countedAttempt(List.of(a1, a2), results, CountedAttemptRule.LAST)).isNull();
        assertThat(countedScore(List.of(a1, a2), results, CountedAttemptRule.LAST)).isNull();
    }

    @Test
    @DisplayName("Estrategia FIRST_PASSED selecciona el primer intento aprobado e ignora intentos previos sin resultado")
    void strategyFirstPassedSelectsFirstApprovedAttempt() {
        AttemptEntity a0 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.FAILED);
        AttemptEntity a1 = attempt(2, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a2 = attempt(3, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptEntity a3 = attempt(4, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);

        // a0 sin resultado en mapa
        AttemptResultEntity r1 = result(a1.getId(), AcademicResultStatus.FAILED, new BigDecimal("40.00"));
        AttemptResultEntity r2 = result(a2.getId(), AcademicResultStatus.PASSED, new BigDecimal("90.00"));
        AttemptResultEntity r3 = result(a3.getId(), AcademicResultStatus.PASSED, new BigDecimal("100.00"));

        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1, a2.getId(), r2, a3.getId(), r3);

        AttemptEntity counted = countedAttempt(List.of(a0, a1, a2, a3), results,
                CountedAttemptRule.FIRST_PASSED);
        assertThat(counted).isEqualTo(a2);

        BigDecimal score = countedScore(List.of(a0, a1, a2, a3), results,
                CountedAttemptRule.FIRST_PASSED);
        assertThat(score).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("Estrategia FIRST_PASSED: si ninguno aprobo retorna null (Opcion A)")
    void strategyFirstPassedReturnsNullWhenNoAttemptPassed() {
        AttemptEntity a1 = attempt(1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED);
        AttemptResultEntity r1 = result(a1.getId(), AcademicResultStatus.FAILED, new BigDecimal("40.00"));

        Map<UUID, AttemptResultEntity> results = Map.of(a1.getId(), r1);

        assertThat(countedAttempt(List.of(a1), results, CountedAttemptRule.FIRST_PASSED)).isNull();
        assertThat(countedScore(List.of(a1), results, CountedAttemptRule.FIRST_PASSED)).isNull();
    }

    @Test
    @DisplayName("bestScore devuelve null cuando no hay notas registradas")
    void bestScoreReturnsNullWhenEmpty() {
        assertThat(ProgressRules.bestScore(List.of())).isNull();
    }

    @Test
    @DisplayName("seriesRetries sigue el presupuesto que persistio la ultima apertura")
    void seriesRetriesFollowsTheLatestOpening() {
        // The professor raised the node override after the first attempt: the second opening
        // recomputed and persisted the new allowance, so every read must answer with it.
        AttemptEntity first = budgetedAttempt(1, 0);
        AttemptEntity second = budgetedAttempt(2, 2);

        assertThat(ProgressRules.seriesRetries(List.of(first, second), 5, 5)).isEqualTo(2);
        assertThat(ProgressRules.closureSeriesRetries(List.of(first, second))).isEqualTo(2);
    }

    @Test
    @DisplayName("seriesRetries baja el presupuesto cuando la ultima apertura lo redujo")
    void seriesRetriesDropsWhenTheLatestOpeningLoweredIt() {
        AttemptEntity first = budgetedAttempt(1, 3);
        AttemptEntity second = budgetedAttempt(2, 0);

        assertThat(ProgressRules.seriesRetries(List.of(first, second), 5, 5)).isZero();
        assertThat(ProgressRules.closureSeriesRetries(List.of(first, second))).isZero();
        assertThat(ProgressRules.attemptsLeft(
                ProgressRules.seriesRetries(List.of(first, second), 5, 5), 2)).isZero();
    }

    @Test
    @DisplayName("seriesRetries ignora un intento de recuperacion posterior para el presupuesto")
    void seriesRetriesIgnoresARecoveryAttempt() {
        AttemptEntity first = budgetedAttempt(1, 1);
        AttemptEntity recovery = attempt(null, ChallengeCategory.RECOVERY, AttemptStatus.STARTED);

        assertThat(ProgressRules.seriesRetries(List.of(first, recovery), 5, 5)).isEqualTo(1);
        assertThat(ProgressRules.closureSeriesRetries(List.of(first, recovery))).isEqualTo(1);
    }

    @Test
    @DisplayName("LAST elige el NORMAL de las 02:00 sobre el LLM de las 01:00")
    void lastPicksLaterNormalOverEarlierLlm() {
        AttemptEntity llm = endedAttempt(null, ChallengeCategory.LLM, 1);
        AttemptEntity normal = endedAttempt(1, ChallengeCategory.NORMAL, 2);
        Map<UUID, AttemptResultEntity> results = passed(llm, normal);

        assertThat(countedAttempt(List.of(llm, normal), results, CountedAttemptRule.LAST)).isSameAs(normal);
        assertThat(countedAttempt(List.of(normal, llm), results, CountedAttemptRule.LAST)).isSameAs(normal);
    }

    @Test
    @DisplayName("FIRST_PASSED elige el LLM de las 01:00 sobre el NORMAL de las 02:00")
    void firstPassedPicksEarlierLlmOverLaterNormal() {
        AttemptEntity llm = endedAttempt(null, ChallengeCategory.LLM, 1);
        AttemptEntity normal = endedAttempt(1, ChallengeCategory.NORMAL, 2);
        Map<UUID, AttemptResultEntity> results = passed(llm, normal);

        assertThat(countedAttempt(List.of(normal, llm), results, CountedAttemptRule.FIRST_PASSED)).isSameAs(llm);
        assertThat(countedAttempt(List.of(llm, normal), results, CountedAttemptRule.FIRST_PASSED)).isSameAs(llm);
    }

    @Test
    @DisplayName("Un LLM en la serie no altera el orden por numero de los NORMAL corregidos tarde")
    void anLlmAttemptKeepsTheNormalNumberOrderWhenAnOlderOneIsGradedLate() {
        // NORMAL #1 is graded by hand at 12:00, after NORMAL #2 closed at 10:00.
        AttemptEntity llm = endedAttempt(null, ChallengeCategory.LLM, 9);
        AttemptEntity first = endedAttempt(1, ChallengeCategory.NORMAL, 12);
        AttemptEntity second = endedAttempt(2, ChallengeCategory.NORMAL, 10);
        Map<UUID, AttemptResultEntity> results = passed(llm, first, second);

        assertThat(countedAttempt(List.of(first, llm, second), results, CountedAttemptRule.LAST))
                .isSameAs(second);
        assertThat(countedAttempt(List.of(second, first, llm), results, CountedAttemptRule.FIRST_PASSED))
                .isSameAs(llm);
    }

    @Test
    @DisplayName("LAST elige el LLM posterior cuando cierra despues del NORMAL")
    void lastPicksLaterLlmOverEarlierNormal() {
        AttemptEntity normal = endedAttempt(1, ChallengeCategory.NORMAL, 1);
        AttemptEntity llm = endedAttempt(null, ChallengeCategory.LLM, 2);

        assertThat(countedAttempt(List.of(llm, normal), passed(llm, normal), CountedAttemptRule.LAST))
                .isSameAs(llm);
    }

    @Test
    @DisplayName("Una serie solo LLM se ordena por hora y desempata por id de forma estable")
    void llmOnlySeriesIsChronologicalAndStable() {
        AttemptEntity early = endedAttempt(null, ChallengeCategory.LLM, 1);
        AttemptEntity late = endedAttempt(null, ChallengeCategory.LLM, 3);
        AttemptEntity tie = endedAttempt(null, ChallengeCategory.LLM, 3);
        Map<UUID, AttemptResultEntity> results = passed(early, late, tie);
        AttemptEntity tieWinner = late.getId().compareTo(tie.getId()) > 0 ? late : tie;

        assertThat(countedAttempt(List.of(late, early, tie), results, CountedAttemptRule.FIRST_PASSED))
                .isSameAs(early);
        assertThat(countedAttempt(List.of(late, early, tie), results, CountedAttemptRule.LAST))
                .isSameAs(tieWinner);
        assertThat(countedAttempt(List.of(tie, early, late), results, CountedAttemptRule.LAST))
                .isSameAs(tieWinner);
    }

    @Test
    @DisplayName("Sin LLM la serie NORMAL conserva el orden por numero de intento")
    void normalOnlySeriesKeepsAttemptNumberOrder() {
        // The numbers win over the clock: this series has no unnumbered attempt.
        AttemptEntity first = endedAttempt(1, ChallengeCategory.NORMAL, 5);
        AttemptEntity second = endedAttempt(2, ChallengeCategory.NORMAL, 3);
        Map<UUID, AttemptResultEntity> results = passed(first, second);

        assertThat(countedAttempt(List.of(second, first), results, CountedAttemptRule.LAST)).isSameAs(second);
        assertThat(countedAttempt(List.of(second, first), results, CountedAttemptRule.FIRST_PASSED))
                .isSameAs(first);
    }

    @Test
    @DisplayName("El intento sin cierre se ordena por su envio, su inicio o su creacion")
    void endedAtFallsBackToSubmissionStartAndCreation() {
        AttemptEntity normal = endedAttempt(1, ChallengeCategory.NORMAL, 2);
        AttemptEntity llm = attempt(null, ChallengeCategory.LLM, AttemptStatus.COMPLETED);
        llm.setSubmittedAt(LocalDateTime.of(2026, 9, 20, 3, 0));
        Map<UUID, AttemptResultEntity> results = passed(normal, llm);
        assertThat(countedAttempt(List.of(normal, llm), results, CountedAttemptRule.LAST)).isSameAs(llm);

        llm.setSubmittedAt(null);
        llm.setStartedAt(LocalDateTime.of(2026, 9, 20, 1, 0));
        assertThat(countedAttempt(List.of(normal, llm), results, CountedAttemptRule.LAST)).isSameAs(normal);

        llm.setStartedAt(null);
        llm.setCreatedAt(LocalDateTime.of(2026, 9, 20, 4, 0));
        assertThat(countedAttempt(List.of(normal, llm), results, CountedAttemptRule.LAST)).isSameAs(llm);
    }

    private static AttemptEntity endedAttempt(Integer number, ChallengeCategory category, int hour) {
        AttemptEntity attempt = attempt(number, category, AttemptStatus.COMPLETED);
        attempt.setCompletedAt(LocalDateTime.of(2026, 9, 20, hour, 0));
        return attempt;
    }

    private static Map<UUID, AttemptResultEntity> passed(AttemptEntity... attempts) {
        Map<UUID, AttemptResultEntity> results = new java.util.HashMap<>();
        for (AttemptEntity attempt : attempts) {
            results.put(attempt.getId(),
                    result(attempt.getId(), AcademicResultStatus.PASSED, new BigDecimal("80.00")));
        }
        return results;
    }

    private static AttemptEntity budgetedAttempt(Integer number, Integer effectiveRetries) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(number)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.FAILED)
                .effectiveRetries(effectiveRetries)
                .createdAt(LocalDateTime.of(2026, 9, 20, 12, 0))
                .build();
    }

    private static AttemptEntity attempt(Integer number, ChallengeCategory category, AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(number)
                .category(category)
                .status(status)
                .build();
    }

    private static AttemptResultEntity result(UUID attemptId, AcademicResultStatus status, BigDecimal score) {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(status)
                .score(score)
                .build();
    }

    private static AttemptEntity countedAttempt(List<AttemptEntity> attempts,
            Map<UUID, AttemptResultEntity> resultsByAttemptId, CountedAttemptRule rule) {
        return ProgressRules.countedAttempt(attempts, resultsByAttemptId, rule);
    }

    /** Raw score of the attempt the configured rule selects. */
    private static BigDecimal countedScore(List<AttemptEntity> attempts,
            Map<UUID, AttemptResultEntity> resultsByAttemptId, CountedAttemptRule rule) {
        AttemptEntity counted = countedAttempt(attempts, resultsByAttemptId, rule);
        if (counted == null) {
            return null;
        }
        AttemptResultEntity result = resultsByAttemptId != null ? resultsByAttemptId.get(counted.getId()) : null;
        return result == null ? null : result.getScore();
    }
}
