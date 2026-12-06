package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifica la XP y los completados de una cohorte dentro de un período (#355). */
class CohortPeriodStatsServiceTest {
    /** Octubre de 2026. */
    private static final SummaryPeriod OCTOBER =
            new SummaryPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
    /** Instante cualquiera dentro de octubre. */
    private static final Instant MID_OCTOBER = Instant.parse("2026-10-15T12:00:00Z");

    private final XpMovementRepository movements = mock(XpMovementRepository.class);
    private final CompletedNodeRepository completed = mock(CompletedNodeRepository.class);
    private final ContentReadingRepository readings = mock(ContentReadingRepository.class);
    private final CohortPeriodStatsService service = new CohortPeriodStatsService(movements, completed, readings);
    private final UUID course = UUID.randomUUID();
    private final UUID ana = UUID.randomUUID();
    private final UUID beto = UUID.randomUUID();

    /** XP ganada por alumno. */
    @Nested
    class XpEarnedBy {
        /** Pide los movimientos con el inicio inclusivo y el fin exclusivo del período. */
        @Test
        void queriesTheLedgerWithThePeriodInstants() {
            service.xpEarnedBy(course, List.of(ana), OCTOBER);
            verify(movements).findCourseMovementsBetween(course, OCTOBER.start(), OCTOBER.end());
        }

        /** Suma los movimientos de cada alumno y devuelve la lista ordenada. */
        @Test
        void sumsMovementsPerStudentSorted() {
            movementsAre(row(ana, 100), row(beto, 30), row(ana, 50));
            assertThat(service.xpEarnedBy(course, List.of(ana, beto), OCTOBER)).containsExactly(30L, 150L);
        }

        /** Un alumno sin movimientos aporta 0, no desaparece del cálculo. */
        @Test
        void studentWithoutMovementsEarnsZero() {
            movementsAre(row(ana, 100));
            assertThat(service.xpEarnedBy(course, List.of(ana, beto), OCTOBER)).containsExactly(0L, 100L);
        }

        /** Una rectificación negativa en el período resta XP. */
        @Test
        void negativeRectificationSubtracts() {
            movementsAre(row(ana, 100), row(ana, -30));
            assertThat(service.xpEarnedBy(course, List.of(ana), OCTOBER)).containsExactly(70L);
        }

        /** El neto del período puede ser negativo si sólo hubo una corrección hacia abajo. */
        @Test
        void netCanBeNegative() {
            movementsAre(row(ana, -40));
            assertThat(service.xpEarnedBy(course, List.of(ana), OCTOBER)).containsExactly(-40L);
        }

        /** Los movimientos de alumnos fuera de la población (otra comisión) se ignoran. */
        @Test
        void ignoresStudentsOutsideThePopulation() {
            movementsAre(row(UUID.randomUUID(), 999), row(ana, 10));
            assertThat(service.xpEarnedBy(course, List.of(ana), OCTOBER)).containsExactly(10L);
        }

        /** Una fila que no suma al curso llega con XP 0 desde la consulta y no cambia el total. */
        @Test
        void rowsNotCountedInCourseAddNothing() {
            movementsAre(row(ana, 0), row(ana, 25));
            assertThat(service.xpEarnedBy(course, List.of(ana), OCTOBER)).containsExactly(25L);
        }

        /** Sin población devuelve una lista vacía. */
        @Test
        void emptyPopulationReturnsEmptyList() {
            assertThat(service.xpEarnedBy(course, List.of(), OCTOBER)).isEmpty();
        }

        private void movementsAre(Object[]... rows) {
            when(movements.findCourseMovementsBetween(course, OCTOBER.start(), OCTOBER.end()))
                    .thenReturn(new ArrayList<>(List.of(rows)));
        }

        private Object[] row(UUID student, long xp) {
            return new Object[] {student, MID_OCTOBER, xp};
        }
    }

    /** Nodos completados por alumno. */
    @Nested
    class CompletionsBetween {
        private final UUID quiz = UUID.randomUUID();
        private final UUID lectura = UUID.randomUUID();

        /** Une completados de desafíos y lecturas de contenido. */
        @Test
        void mergesCompletionsAndReadings() {
            when(completed.findDashboardCompletionsBetween(List.of(quiz, lectura), List.of(ana),
                    OCTOBER.start(), OCTOBER.end())).thenReturn(rows(new Object[] {ana, quiz}));
            when(readings.findDashboardReadingsBetween(List.of(quiz, lectura), List.of(ana),
                    OCTOBER.start(), OCTOBER.end())).thenReturn(rows(new Object[] {ana, lectura}));
            Map<UUID, Set<UUID>> done = service.completionsBetween(List.of(quiz, lectura), List.of(ana), OCTOBER);
            assertThat(done).containsOnlyKeys(ana);
            assertThat(done.get(ana)).containsExactlyInAnyOrder(quiz, lectura);
        }

        /** Separa los nodos de cada alumno. */
        @Test
        void groupsByStudent() {
            when(completed.findDashboardCompletionsBetween(any(), any(), any(), any()))
                    .thenReturn(rows(new Object[] {ana, quiz}, new Object[] {beto, quiz}));
            when(readings.findDashboardReadingsBetween(any(), any(), any(), any())).thenReturn(List.of());
            Map<UUID, Set<UUID>> done = service.completionsBetween(List.of(quiz), List.of(ana, beto), OCTOBER);
            assertThat(done.get(ana)).containsExactly(quiz);
            assertThat(done.get(beto)).containsExactly(quiz);
        }

        /** Sin nodos no consulta la base: un IN vacío no aporta filas. */
        @Test
        void withoutNodesSkipsTheQueries() {
            assertThat(service.completionsBetween(List.of(), List.of(ana), OCTOBER)).isEmpty();
            verifyNoInteractions(completed, readings);
        }

        /** Sin alumnos no consulta la base. */
        @Test
        void withoutStudentsSkipsTheQueries() {
            assertThat(service.completionsBetween(List.of(quiz), List.of(), OCTOBER)).isEmpty();
            verifyNoInteractions(completed, readings);
        }

        /** Los conjuntos son mutables: el resumen los recorta con la visibilidad de la comisión. */
        @Test
        void returnsMutableSets() {
            when(completed.findDashboardCompletionsBetween(any(), any(), any(), any()))
                    .thenReturn(rows(new Object[] {ana, quiz}));
            when(readings.findDashboardReadingsBetween(any(), any(), any(), any())).thenReturn(List.of());
            Map<UUID, Set<UUID>> done = service.completionsBetween(List.of(quiz), List.of(ana), OCTOBER);
            done.get(ana).retainAll(Set.of());
            assertThat(done.get(ana)).isEmpty();
        }

        private List<Object[]> rows(Object[]... rows) {
            return new ArrayList<>(List.of(rows));
        }
    }
}
