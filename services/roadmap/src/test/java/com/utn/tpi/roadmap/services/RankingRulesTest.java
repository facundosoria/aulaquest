package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingEntry.Tiebreak;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-24 (T-24.2) y HU-25 (T-25.4): todos los casos de
 * {@code ranking.rules.spec.ts} del front, para que el backend ordene, marque
 * zonas y detecte candidatos igual.
 */
class RankingRulesTest {

    /** XP compartido por las filas de los casos de empate. */
    private static final long TIED_XP = 1000;

    /** Momento de referencia para el desempate por tiempo. */
    private static final Instant EARLIER = Instant.parse("2026-10-20T14:03:27Z");

    /** Alumno A. */
    private static final UUID A = UUID.randomUUID();

    /** Alumno B. */
    private static final UUID B = UUID.randomUUID();

    /** Alumno C. */
    private static final UUID C = UUID.randomUUID();

    @Test
    @DisplayName("Ordena por XP descendente y numera los puestos")
    void sortsByXpDescendingAndNumbersPositions() {
        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(
                row(B, 500, 0, 0, 0), row(A, 900, 0, 0, 0), row(C, 100, 0, 0, 0)), RankingOrder.XP);

        assertEquals(List.of(A, B, C), ranked.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2, 3), ranked.stream().map(RankingEntry::position).toList());
    }

    @Test
    @DisplayName("Empate de XP: primero quien tiene más insignias")
    void tiebreakByBadges() {
        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(
                row(A, TIED_XP, 2, 0, 0), row(B, TIED_XP, 6, 0, 0)), RankingOrder.XP);

        assertEquals(B, ranked.get(0).studentId());
    }

    @Test
    @DisplayName("Igual XP e insignias: primero quien perdió menos vidas")
    void tiebreakByLostLives() {
        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(
                row(A, TIED_XP, 3, 2, 0), row(B, TIED_XP, 3, 0, 0)), RankingOrder.XP);

        assertEquals(B, ranked.get(0).studentId());
    }

    @Test
    @DisplayName("Igual XP, insignias y vidas: primero quien superó más ejercicios")
    void tiebreakByCompletedExercises() {
        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(
                row(A, TIED_XP, 3, 1, 10), row(B, TIED_XP, 3, 1, 30)), RankingOrder.XP);

        assertEquals(B, ranked.get(0).studentId());
    }

    @Test
    @DisplayName("Iguales en la cascada: primero quien llegó antes a su XP")
    void tiebreakByXpReachedFirst() {
        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(
                rowReachedAt(A, EARLIER.plusSeconds(1)), rowReachedAt(B, EARLIER)), RankingOrder.XP);

        assertEquals(List.of(B, A), ranked.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2), ranked.stream().map(RankingEntry::position).toList());
        assertEquals(List.of(RankingTiebreakCriterion.REACHED_FIRST, RankingTiebreakCriterion.REACHED_FIRST),
                RankingRules.tiebreakCriteria(RankingRules.rank(ranked, RankingOrder.XP), RankingOrder.XP));
    }

    @Test
    @DisplayName("Mismo segundo: comparten puesto")
    void sameSecondSharesPosition() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                rowReachedAt(A, EARLIER), rowReachedAt(B, EARLIER)), RankingOrder.XP);

        assertEquals(List.of(1, 1), ranked.stream().map(RankingEntry::position).toList());
        assertEquals(List.of(RankingTiebreakCriterion.SHARED, RankingTiebreakCriterion.SHARED),
                RankingRules.tiebreakCriteria(ranked, RankingOrder.XP));
    }

    @Test
    @DisplayName("Iguales en todo: comparten puesto y el siguiente salta")
    void fullTieSharesPosition() {
        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(
                row(C, 500, 0, 0, 0), row(A, TIED_XP, 3, 1, 10), row(B, TIED_XP, 3, 1, 10)), RankingOrder.XP);

        assertEquals(List.of(A, B, C), ranked.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 1, 3), ranked.stream().map(RankingEntry::position).toList());
    }

    @Test
    @DisplayName("Quienes comparten puesto comparten percentil y zona")
    void sharedPositionSharesStanding() {
        List<RankingEntry> rows = new ArrayList<>(List.of(row(A, TIED_XP, 0, 0, 0), row(B, TIED_XP, 0, 0, 0)));
        for (int xp = 1; xp <= 10; xp++) {
            rows.add(row(UUID.randomUUID(), xp, 0, 0, 0));
        }

        List<RankingEntry> ranked = RankingRules.rank(rows, RankingOrder.XP);

        assertEquals(1, ranked.get(1).position());
        assertEquals(ranked.get(0).percentile(), ranked.get(1).percentile());
        assertEquals(RankingZone.P90, ranked.get(1).zone());
        assertEquals(3, ranked.get(2).position());
    }

    @Test
    @DisplayName("Quien cumple promoción precede a otro con más XP y ocupa P90")
    void promotionRequirementsPrecedeXp() {
        List<RankingEntry> rows = new ArrayList<>(List.of(
                row(A, 11_766, 5, 10, 8), row(B, 5_738, 4, 0, 114)));
        for (int i = 0; i < 10; i++) {
            rows.add(row(UUID.randomUUID(), 100 - i, 0, 1, 0));
        }

        List<RankingEntry> ranked = RankingRules.rank(rows, RankingOrder.XP, Set.of(B));

        assertEquals(B, ranked.get(0).studentId());
        assertEquals(RankingZone.P90, ranked.get(0).zone());
        assertEquals(A, ranked.get(1).studentId());
        assertEquals(RankingZone.NONE, ranked.get(1).zone());
        assertTrue(ranked.get(1).percentile() < 90);
    }

    @Test
    @DisplayName("Sin alumnos habilitados no hay zona P90")
    void noEligibleStudentsLeavesP90Empty() {
        List<RankingEntry> rows = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            rows.add(row(UUID.randomUUID(), 120 - i, 0, 1, 0));
        }

        List<RankingEntry> ranked = RankingRules.rank(rows, RankingOrder.XP, Set.of());

        assertTrue(ranked.stream().noneMatch(row -> row.zone() == RankingZone.P90));
        assertTrue(ranked.stream().allMatch(row -> row.percentile() < 90));
    }

    @Test
    @DisplayName("Con menos de diez inscriptos, los requisitos no alteran el orden por XP")
    void inactiveCutoffsKeepXpOrder() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, 1000, 0, 1, 0), row(B, 100, 0, 0, 1)), RankingOrder.XP, Set.of(B));

        assertEquals(List.of(A, B), ranked.stream().map(RankingEntry::studentId).toList());
        assertTrue(ranked.stream().allMatch(row -> row.zone() == RankingZone.NONE));
    }

    @Test
    @DisplayName("No modifica la lista de entrada")
    void doesNotMutateTheInput() {
        List<RankingEntry> input = new ArrayList<>(List.of(row(A, 1, 0, 0, 0), row(B, 2, 0, 0, 0)));
        List<RankingEntry> copy = List.copyOf(input);

        RankingRules.sortCohort(input, RankingOrder.XP);

        assertEquals(copy, input);
    }

    @Test
    @DisplayName("Los cortes se activan solo con 10 o más inscriptos")
    void cutoffsNeedTenEnrolled() {
        assertFalse(RankingRules.activeCutoffs(9));
        assertTrue(RankingRules.activeCutoffs(10));
    }

    @Test
    @DisplayName("Con menos de 10 inscriptos ningún puesto tiene zona")
    void noZonesBelowTheMinimum() {
        assertEquals(RankingZone.NONE, RankingRules.zoneOf(1, 9));
        assertEquals(RankingZone.NONE, RankingRules.zoneOf(9, 9));
    }

    @Test
    @DisplayName("Con 12 inscriptos marca P90 arriba y P10 abajo")
    void zonesWithTwelveEnrolled() {
        assertEquals(RankingZone.P90, RankingRules.zoneOf(1, 12));
        assertEquals(RankingZone.NONE, RankingRules.zoneOf(6, 12));
        assertEquals(RankingZone.P10, RankingRules.zoneOf(12, 12));
    }

    @Test
    @DisplayName("Con 24 inscriptos cada decil tiene dos puestos")
    void zonesWithTwentyFourEnrolled() {
        assertEquals(RankingZone.P90, RankingRules.zoneOf(2, 24));
        assertEquals(RankingZone.NONE, RankingRules.zoneOf(3, 24));
        assertEquals(RankingZone.NONE, RankingRules.zoneOf(22, 24));
        assertEquals(RankingZone.P10, RankingRules.zoneOf(23, 24));
    }

    @Test
    @DisplayName("Puestos de corte: último P90 y primer P10")
    void cutoffPositions() {
        assertEquals(1, RankingRules.p90Cutoff(12));
        assertEquals(12, RankingRules.p10Cutoff(12));
        assertEquals(2, RankingRules.p90Cutoff(24));
        assertEquals(23, RankingRules.p10Cutoff(24));
    }

    @Test
    @DisplayName("El percentil decrece con el puesto")
    void percentileDecreasesWithPosition() {
        assertEquals(100, RankingRules.percentileOf(1, 12));
        assertEquals(8, RankingRules.percentileOf(12, 12));
        assertEquals(0, RankingRules.percentileOf(1, 0));
    }

    @Test
    @DisplayName("rank completa puesto, percentil y zona de cada fila")
    void rankFillsStanding() {
        List<RankingEntry> rows = new ArrayList<>();
        for (int xp = 1; xp <= 12; xp++) {
            rows.add(row(UUID.randomUUID(), xp, 0, 0, 0));
        }

        List<RankingEntry> ranked = RankingRules.rank(rows, RankingOrder.XP);

        RankingEntry first = ranked.get(0);
        RankingEntry last = ranked.get(11);
        assertEquals(12, first.totalXp());
        assertEquals(1, first.position());
        assertEquals(100, first.percentile());
        assertEquals(RankingZone.P90, first.zone());
        assertEquals(12, last.position());
        assertEquals(8, last.percentile());
        assertEquals(RankingZone.P10, last.zone());
        assertEquals(RankingZone.NONE, ranked.get(5).zone());
    }

    @Test
    @DisplayName("Candidato a promoción: P90, 0 vidas perdidas y 100 % de obligatorios")
    void promotionCandidate() {
        assertTrue(RankingRules.isCandidatePromotion(RankingZone.P90, 0, 100));
        assertFalse(RankingRules.isCandidatePromotion(RankingZone.P90, 1, 100));
        assertFalse(RankingRules.isCandidatePromotion(RankingZone.NONE, 0, 100));
        assertFalse(RankingRules.isCandidatePromotion(RankingZone.P90, 0, 99));
    }

    @Test
    @DisplayName("Riesgo de regularidad: P10 con obligatorios sin superar")
    void regularityRisk() {
        assertTrue(RankingRules.inRiskRegularity(RankingZone.P10, 70));
        assertFalse(RankingRules.inRiskRegularity(RankingZone.P10, 100));
        assertFalse(RankingRules.inRiskRegularity(RankingZone.NONE, 40));
    }

    @Test
    @DisplayName("Criterio del empate: el primero de la cascada que distingue a las dos filas")
    void tiebreakCriterionIsTheFirstThatDiffers() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, TIED_XP, 5, 0, 1), row(B, TIED_XP, 3, 0, 9), row(C, 500, 0, 0, 0)), RankingOrder.XP);

        List<RankingTiebreakCriterion> criteria = RankingRules.tiebreakCriteria(ranked, RankingOrder.XP);

        assertEquals(RankingTiebreakCriterion.BADGES, criteria.get(0));
        assertEquals(RankingTiebreakCriterion.BADGES, criteria.get(1));
        assertNull(criteria.get(2));
    }

    @Test
    @DisplayName("Criterio del empate: ejercicios cuando las insignias y las vidas coinciden")
    void tiebreakCriterionFallsThroughToExercises() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, TIED_XP, 3, 1, 10), row(B, TIED_XP, 3, 1, 30)), RankingOrder.XP);

        assertEquals(List.of(RankingTiebreakCriterion.COMPLETED_EXERCISES,
                RankingTiebreakCriterion.COMPLETED_EXERCISES), RankingRules.tiebreakCriteria(ranked, RankingOrder.XP));
    }

    @Test
    @DisplayName("Criterio del empate: vidas perdidas antes que ejercicios")
    void tiebreakCriterionByLostLives() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, TIED_XP, 3, 2, 30), row(B, TIED_XP, 3, 0, 10)), RankingOrder.XP);

        assertEquals(RankingTiebreakCriterion.LOST_LIVES, RankingRules.tiebreakCriteria(ranked, RankingOrder.XP).get(0));
    }

    @Test
    @DisplayName("Criterio del empate: iguales en todo comparten el puesto")
    void tiebreakCriterionSharedWhenEverythingMatches() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, TIED_XP, 3, 1, 10), row(B, TIED_XP, 3, 1, 10)), RankingOrder.XP);

        assertEquals(List.of(RankingTiebreakCriterion.SHARED, RankingTiebreakCriterion.SHARED),
                RankingRules.tiebreakCriteria(ranked, RankingOrder.XP));
    }

    @Test
    @DisplayName("Sin empate de XP no hay criterio")
    void noTiebreakCriterionWithoutAnXpTie() {
        List<RankingEntry> ranked = RankingRules.rank(
                List.of(row(A, 900, 1, 0, 0), row(B, 500, 9, 0, 0)), RankingOrder.XP);

        assertNull(RankingRules.tiebreakCriteria(ranked, RankingOrder.XP).get(0));
        assertNull(RankingRules.tiebreakCriteria(ranked, RankingOrder.XP).get(1));
    }

    @Test
    @DisplayName("Criterio del empate: las filas de un mismo puesto informan todas compartido")
    void rowsSharingAPositionAllReportShared() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, TIED_XP, 3, 0, 1), row(B, TIED_XP, 2, 0, 5), row(C, TIED_XP, 2, 0, 5)), RankingOrder.XP);

        assertEquals(List.of(1, 2, 2), ranked.stream().map(RankingEntry::position).toList());
        assertEquals(List.of(RankingTiebreakCriterion.BADGES, RankingTiebreakCriterion.SHARED,
                RankingTiebreakCriterion.SHARED), RankingRules.tiebreakCriteria(ranked, RankingOrder.XP));
    }

    @Test
    @DisplayName("Criterio del empate: tres filas de igual XP y distinto puesto")
    void threeTiedRowsWithDifferentPositions() {
        List<RankingEntry> ranked = RankingRules.rank(List.of(
                row(A, TIED_XP, 3, 0, 1), row(B, TIED_XP, 2, 0, 9), row(C, TIED_XP, 2, 0, 5)), RankingOrder.XP);

        assertEquals(List.of(RankingTiebreakCriterion.BADGES, RankingTiebreakCriterion.BADGES,
                RankingTiebreakCriterion.COMPLETED_EXERCISES), RankingRules.tiebreakCriteria(ranked, RankingOrder.XP));
    }

    @Test
    @DisplayName("Modo SCORE: ordena por promedio de notas descendente y XP no entra")
    void scoreModeSortsByAverageScoreDescending() {
        // A tiene más XP pero menor nota; B tiene mayor nota con menos XP (D4)
        RankingEntry a = rowWithScore(A, 2000, 70.0, 0, 0, 0);
        RankingEntry b = rowWithScore(B, 100, 95.0, 0, 0, 0);
        RankingEntry c = rowWithScore(C, 500, 85.0, 0, 0, 0);

        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(a, b, c), RankingOrder.SCORE);

        assertEquals(List.of(B, C, A), ranked.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2, 3), ranked.stream().map(RankingEntry::position).toList());
    }

    @Test
    @DisplayName("Modo SCORE: empates de nota desempatan por la cascada (insignias, vidas, ejercicios)")
    void scoreModeTiebreakByCascade() {
        RankingEntry a = rowWithScore(A, 100, 90.0, 2, 0, 10);
        RankingEntry b = rowWithScore(B, 50, 90.0, 5, 0, 5);

        List<RankingEntry> ranked = RankingRules.sortCohort(List.of(a, b), RankingOrder.SCORE);

        assertEquals(B, ranked.get(0).studentId());
    }

    @Test
    @DisplayName("Modo SCORE: alumnos sin nota van al final en orden de desempate")
    void scoreModeStudentsWithoutScoreGoToEndInTiebreakOrder() {
        RankingEntry withScore = rowWithScore(A, 10, 60.0, 0, 0, 0);
        RankingEntry noScoreMoreBadges = rowWithScore(B, 5000, null, 5, 0, 10);
        RankingEntry noScoreFewerBadges = rowWithScore(C, 5000, null, 1, 0, 10);

        List<RankingEntry> ranked = RankingRules.sortCohort(
                List.of(noScoreFewerBadges, withScore, noScoreMoreBadges),
                RankingOrder.SCORE);

        assertEquals(List.of(A, B, C), ranked.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2, 3), ranked.stream().map(RankingEntry::position).toList());
    }

    @Test
    @DisplayName("Modo XP ordena por XP descendente")
    void xpModeSortsByXpDescending() {
        List<RankingEntry> rows = List.of(row(B, 500, 0, 0, 0), row(A, 900, 0, 0, 0), row(C, 100, 0, 0, 0));

        List<RankingEntry> ranked = RankingRules.sortCohort(rows, RankingOrder.XP);

        assertEquals(List.of(A, B, C), ranked.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2, 3), ranked.stream().map(RankingEntry::position).toList());
    }

    @Test
    void aHundredStudentsPreserveSharedPlacesAtBothCutoffs() {
        List<RankingEntry> rows = new ArrayList<>();
        Set<UUID> eligible = new java.util.HashSet<>();
        for (int place = 1; place <= 100; place++) {
            UUID id = new UUID(0, place);
            long xp = place == 11 || place == 92 ? 102 - place : 101 - place;
            rows.add(row(id, xp, 0, 0, 0));
            if (place <= 11) eligible.add(id);
        }

        List<RankingEntry> ranked = RankingRules.rank(rows, RankingOrder.XP, eligible);
        assertEquals(100, ranked.size());
        assertEquals(10, ranked.get(9).position());
        assertEquals(10, ranked.get(10).position());
        assertEquals(RankingZone.P90, ranked.get(10).zone());
        assertEquals(RankingZone.NONE, ranked.get(11).zone());
        assertEquals(RankingZone.NONE, ranked.get(89).zone());
        assertEquals(91, ranked.get(90).position());
        assertEquals(91, ranked.get(91).position());
        assertEquals(RankingZone.P10, ranked.get(91).zone());
        assertEquals(1, ranked.get(99).percentile());
    }

    private static RankingEntry row(UUID studentId, long xp, int badges, int lostLives, int exercises) {
        return new RankingEntry(studentId, xp, null, new Tiebreak(badges, lostLives, exercises, null),
                Standing.UNRANKED);
    }

    private static RankingEntry rowReachedAt(UUID studentId, Instant xpReachedAt) {
        return new RankingEntry(studentId, TIED_XP, null, new Tiebreak(3, 1, 10, xpReachedAt), Standing.UNRANKED);
    }

    private static RankingEntry rowWithScore(UUID studentId, long xp, Double score, int badges,
                                             int lostLives, int exercises) {
        return new RankingEntry(studentId, xp, score, new Tiebreak(badges, lostLives, exercises, null),
                Standing.UNRANKED);
    }
}
