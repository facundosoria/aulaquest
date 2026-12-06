package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.CohortSummaryView;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.NodeRow;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.SummaryPeriodView;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import static com.utn.tpi.roadmap.services.dashboard.CohortSummaryPeriodFixture.OCTOBER;
import static com.utn.tpi.roadmap.services.dashboard.CohortSummaryPeriodFixture.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Resumen de cohorte con y sin período (#355). */
class CohortSummaryServicePeriodTest {

    /** Sin período el resumen no cambia respecto del acumulado. */
    @Nested
    class WithoutPeriod {
        /** La XP sale de total_xp y no se consulta el ledger por rango. */
        @Test
        void usesAccumulatedXp() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(10, 20, 30, 40, 50);
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, null);
            assertThat(result.xp().total()).isEqualTo(150);
            assertThat(result.period()).isNull();
            verify(fixture.movements, never()).findCourseMovementsBetween(any(), any(), any());
        }

        /** El método de dos argumentos sigue respondiendo el acumulado. */
        @Test
        void legacySignatureDelegatesWithoutPeriod() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(10, 20, 30, 40, 50);
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null);
            assertThat(result.xp().total()).isEqualTo(150);
            assertThat(result.period()).isNull();
        }

        /** Sin período by_node cuenta todos los completados históricos. */
        @Test
        void byNodeCountsEveryCompletion() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(1, 0, 0, 0, 0);
            UUID node = fixture.addNode();
            fixture.completedEver(row(fixture.student(0), node), row(fixture.student(1), node));
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, null);
            assertThat(result.byNode()).containsExactly(new NodeRow(node, 2L, null));
        }
    }

    /** XP con período. */
    @Nested
    class XpInPeriod {
        /** Las estadísticas salen de la XP ganada en el rango, no del acumulado. */
        @Test
        void statsUseXpEarnedInsideTheRange() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(1000, 1000, 1000, 1000, 1000);
            fixture.octoberMovements(row(fixture.student(0), 10L), row(fixture.student(1), 20L),
                    row(fixture.student(2), 30L), row(fixture.student(3), 40L), row(fixture.student(4), 50L));
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.xp().total()).isEqualTo(150);
            assertThat(result.xp().average()).isEqualTo(30.0);
            assertThat(result.xp().median()).isEqualTo(30.0);
            assertThat(result.xp().p10()).isEqualTo(10);
            assertThat(result.xp().p90()).isEqualTo(50);
        }

        /** Los alumnos sin XP en el rango cuentan como 0 en el promedio y en la mediana. */
        @Test
        void studentsWithoutXpInRangeCountAsZero() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(500, 0, 0, 0, 0);
            fixture.octoberMovements(row(fixture.student(0), 100L));
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.xp().total()).isEqualTo(100);
            assertThat(result.xp().average()).isEqualTo(20.0);
            assertThat(result.xp().median()).isEqualTo(0.0);
        }

        /** Una rectificación negativa dentro del rango baja el total del período. */
        @Test
        void negativeRectificationLowersThePeriodTotal() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(70, 0, 0, 0, 0);
            fixture.octoberMovements(row(fixture.student(0), 100L), row(fixture.student(0), -30L));
            assertThat(fixture.service.summaryOf(fixture.course, null, OCTOBER).xp().total()).isEqualTo(70);
        }

        /** Un rango sin movimientos deja la XP del período en cero, no en null. */
        @Test
        void emptyRangeReportsZeroXp() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(300, 0, 0, 0, 0);
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.xp().total()).isZero();
            assertThat(result.xp().p90()).isZero();
        }

        /** Informa el período aplicado. */
        @Test
        void reportsTheAppliedPeriod() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(1, 0, 0, 0, 0);
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.period())
                    .isEqualTo(new SummaryPeriodView(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)));
        }
    }

    /** Completados con período. */
    @Nested
    class NodesInPeriod {
        /** by_node y by_status cuentan sólo los completados del rango. */
        @Test
        void byNodeCountsOnlyCompletionsInsideTheRange() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(1, 0, 0, 0, 0);
            UUID node = fixture.addNode();
            fixture.completedEver(row(fixture.student(0), node), row(fixture.student(1), node));
            fixture.completedInOctober(row(fixture.student(1), node));
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.byNode()).containsExactly(new NodeRow(node, 1L, null));
            assertThat(result.nodes().byStatus().completed()).isEqualTo(1);
        }

        /** El avance promedio sigue siendo acumulado: mide cuánto del roadmap lleva cada alumno. */
        @Test
        void completedPctAverageStaysAccumulated() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(1, 0, 0, 0, 0);
            UUID node = fixture.addNode();
            fixture.completedEver(row(fixture.student(0), node), row(fixture.student(1), node));
            fixture.completedInOctober();
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.nodes().completedPctAverage()).isEqualTo(40.0);
            assertThat(result.nodes().byStatus().completed()).isZero();
        }

        /** Un completado viejo sigue evitando NO_DATA aunque el rango esté vacío. */
        @Test
        void oldCompletionStillMeansTheCohortHasData() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            UUID node = fixture.addNode();
            fixture.completedEver(row(fixture.student(0), node));
            assertThat(fixture.service.summaryOf(fixture.course, null, OCTOBER).status()).isEqualTo("AVAILABLE");
        }
    }

    /** Lo que es foto del momento no depende del período. */
    @Nested
    class Snapshots {
        /** Sin vidas, matrícula y activos salen igual con o sin período. */
        @Test
        void snapshotFieldsIgnoreThePeriod() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            fixture.totalXp(1, 0, 0, 0, 0);
            fixture.students.getFirst().setRecoveryPending(true);
            CohortSummaryView accumulated = fixture.service.summaryOf(fixture.course, null, null);
            CohortSummaryView inPeriod = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(inPeriod.studentsWithoutLives()).isEqualTo(1).isEqualTo(accumulated.studentsWithoutLives());
            assertThat(inPeriod.totalEnrolled()).isEqualTo(accumulated.totalEnrolled());
            assertThat(inPeriod.activeLast7Days()).isEqualTo(accumulated.activeLast7Days());
            assertThat(inPeriod.streak()).isEqualTo(accumulated.streak());
        }
    }

    /** Período combinado con muestra chica y comisión. */
    @Nested
    class Combined {
        /** Con muestra insuficiente la XP sigue oculta, pero by_node usa el período. */
        @Test
        void insufficientSampleHidesXpButCountsNodesInRange() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(3);
            fixture.totalXp(5, 0, 0);
            UUID node = fixture.addNode();
            fixture.completedEver(row(fixture.student(0), node), row(fixture.student(1), node));
            fixture.completedInOctober(row(fixture.student(0), node));
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.status()).isEqualTo("INSUFFICIENT_SAMPLE");
            assertThat(result.xp()).isNull();
            assertThat(result.byNode()).containsExactly(new NodeRow(node, 1L, null));
            assertThat(result.period()).isNotNull();
        }

        /** Con comisión, la población se filtra antes de aplicar el período. */
        @Test
        void commissionLimitsThePeriodPopulation() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(5);
            UUID groupId = UUID.randomUUID();
            CourseGroup group = new CourseGroup(groupId, "A");
            fixture.totalXp(5, 5, 5, 5, 5);
            fixture.inCommission(group, Map.of(fixture.student(0), List.of(group)));
            fixture.octoberMovements(row(fixture.student(0), 10L), row(fixture.student(1), 999L));
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, groupId, OCTOBER);
            assertThat(result.totalEnrolled()).isEqualTo(1);
            assertThat(result.status()).isEqualTo("INSUFFICIENT_SAMPLE");
            assertThat(result.period()).isNotNull();
        }

        /** Sin alumnos el resumen es NO_DATA y aun así informa el período pedido. */
        @Test
        void emptyCohortReportsNoDataWithPeriod() {
            CohortSummaryPeriodFixture fixture = new CohortSummaryPeriodFixture(0);
            CohortSummaryView result = fixture.service.summaryOf(fixture.course, null, OCTOBER);
            assertThat(result.status()).isEqualTo("NO_DATA");
            assertThat(result.period().from()).isEqualTo(OCTOBER.from());
        }
    }
}
