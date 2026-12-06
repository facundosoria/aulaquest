package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Contratos agregados y anónimos del dashboard de cohorte. */
@SuppressWarnings("PMD.CommentSize")
public interface CohortDashboardDtos {

    /** Conteos agregados por estado.
     * @param completed completados
     * @param enabled null hasta PR 2
     * @param blocked null hasta PR 2
     */
    record NodeStatus(@JsonProperty("completed") Long completed, @JsonProperty("enabled") Long enabled,
                      @JsonProperty("blocked") Long blocked) { }

    /** Estadísticas agregadas de nodos.
     * @param completedPctAverage promedio de avance porcentual
     * @param byStatus conteos por estado
     */
    record Nodes(@JsonProperty("completed_pct_average") Double completedPctAverage,
                 @JsonProperty("by_status") NodeStatus byStatus) { }

    /** Estadísticas de XP.
     * @param total XP total
     * @param average promedio
     * @param median mediana aritmética
     * @param p10 percentil 10
     * @param p90 percentil 90
     */
    record XpStats(Long total, Double average, Double median, Long p10, Long p90) { }

    /** Rachas agregadas.
     * @param averageCurrent racha actual promedio
     * @param max racha máxima histórica
     */
    record StreakStats(@JsonProperty("average_current") Double averageCurrent, Integer max) { }

    /** Conteos anónimos de un nodo.
     * @param nodeId id de nodo
     * @param completed alumnos que completaron
     * @param blocked null hasta PR 2
     */
    record NodeRow(@JsonProperty("node_id") UUID nodeId, Long completed, Long blocked) { }

    /** Resumen anónimo de cohorte.
     * @param courseId cohorte
     * @param roadmapId roadmap principal
     * @param generatedAt instante de cálculo
     * @param status estado del conjunto de datos
     * @param totalEnrolled matrículas activas
     * @param activeLast7Days actividad en los últimos siete días
     * @param xp estadísticas de XP
     * @param nodes estadísticas de nodos
     * @param streak rachas
     * @param studentsWithoutLives recuperación pendiente
     * @param blockedReasons null hasta PR 2
     * @param byNode conteos por nodo
     * @param period período aplicado; null es el acumulado
     */
    @Schema(description = "Dashboard anónimo; percentiles nearest-rank; bloqueos no calculados en PR 1. "
            + "Con period, xp.*, by_node[].completed y nodes.by_status.completed cuentan sólo lo ocurrido "
            + "en el rango; total_enrolled, active_last_7_days, streak, students_without_lives y "
            + "nodes.completed_pct_average son la foto actual.")
    record CohortSummaryView(@JsonProperty("course_id") UUID courseId,
            @JsonProperty("roadmap_id") UUID roadmapId, @JsonProperty("generated_at") Instant generatedAt,
            String status, @JsonProperty("total_enrolled") Integer totalEnrolled,
            @JsonProperty("active_last_7_days") Integer activeLast7Days, XpStats xp, Nodes nodes, StreakStats streak,
            @JsonProperty("students_without_lives") Integer studentsWithoutLives,
            @JsonProperty("blocked_reasons") Object blockedReasons,
            @JsonProperty("by_node") List<NodeRow> byNode, SummaryPeriodView period) {
        /** Resumen acumulado, sin período: la forma previa a #355.
         * @param cohortId cohorte
         * @param primaryRoadmapId roadmap principal
         * @param computedAt instante de cálculo
         * @param dataStatus estado del conjunto de datos
         * @param enrolled matrículas activas
         * @param activeWeek actividad en los últimos siete días
         * @param xpStats estadísticas de XP
         * @param nodeStats estadísticas de nodos
         * @param streakStats rachas
         * @param withoutLives recuperación pendiente
         * @param reasons null hasta PR 2
         * @param nodeRows conteos por nodo
         */
        public CohortSummaryView(UUID cohortId, UUID primaryRoadmapId, Instant computedAt, String dataStatus,
                Integer enrolled, Integer activeWeek, XpStats xpStats, Nodes nodeStats, StreakStats streakStats,
                Integer withoutLives, Object reasons, List<NodeRow> nodeRows) {
            this(cohortId, primaryRoadmapId, computedAt, dataStatus, enrolled, activeWeek, xpStats, nodeStats,
                    streakStats, withoutLives, reasons, nodeRows, null);
        }

        /** Obtiene los alumnos activos en siete días con nombre de cable explícito.
         * @return cantidad de alumnos activos
         */
        @Override
        @JsonProperty("active_last_7_days")
        public Integer activeLast7Days() {
            return activeLast7Days;
        }

        /** Copia del resumen con el período que se aplicó.
         * @param applied período del request
         * @return el mismo resumen informando el período
         */
        public CohortSummaryView withPeriod(SummaryPeriodView applied) {
            return new CohortSummaryView(courseId, roadmapId, generatedAt, status, totalEnrolled, activeLast7Days,
                    xp, nodes, streak, studentsWithoutLives, blockedReasons, byNode, applied);
        }
    }

    /** Período aplicado al resumen de cohorte (#355), inclusivo en StudentZone.
     * @param from primer día incluido
     * @param to último día incluido
     */
    record SummaryPeriodView(LocalDate from, LocalDate to) { }

    /** Punto de la serie semanal.
     * @param period semana ISO
     * @param xpTotal XP semanal
     * @param activeStudents alumnos activos
     */
    record TimelinePoint(String period, @JsonProperty("xp_total") Long xpTotal,
                         @JsonProperty("active_students") Integer activeStudents) { }

    /** Serie semanal del curso.
     * @param courseId cohorte
     * @param generatedAt instante de cálculo
     * @param granularity granularidad solicitada
     * @param from inicio inclusivo
     * @param to fin inclusivo
     * @param status estado del conjunto de datos
     * @param points semanas del rango
     */
    @Schema(description = "Semanas ISO calculadas en StudentZone.ID. Con muestra insuficiente, xp_total y "
            + "active_students son null por privacidad.")
    record XpTimelineView(@JsonProperty("course_id") UUID courseId, @JsonProperty("generated_at") Instant generatedAt,
            String granularity, LocalDate from, LocalDate to, String status, List<TimelinePoint> points) { }
}
