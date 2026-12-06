package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;

/**
 * Headers of the columns of a dynamic metrics export. They are the names of
 * the report builder, with the unit of the value when it has one.
 */
final class DynamicReportLabels {

    /** Static helpers only: it must not be instantiated. */
    private DynamicReportLabels() {
    }

    /**
     * Header of the column of a dimension.
     *
     * @param dimension dimension of the group-by
     * @return its header
     */
    static String dimensionHeader(final ReportDimension dimension) {
        return switch (dimension) {
            case WEEK -> "Semana";
            case CHALLENGE -> "Desafío";
            case RISK_LEVEL -> "Nivel de riesgo";
            case COURSE -> "Curso";
        };
    }

    /**
     * Header of the column of a metric.
     *
     * @param metric metric of the report
     * @return its header, with the unit of the value when it has one
     */
    static String metricHeader(final ReportMetric metric) {
        return switch (metric) {
            case ACTIVE_STUDENTS -> "Alumnos activos";
            case WEEKLY_ACTIVITY -> "Actividad semanal (intentos)";
            case RESOLUTION_PACE -> "Ritmo de resolución (desafíos por alumno por semana)";
            case APPROVAL_RATE -> "Tasa de aprobación (%)";
            case FAILURE_RATE -> "Tasa de reprobación (%)";
            case AVG_RESOLUTION_TIME -> "Tiempo promedio de resolución (segundos)";
            case AI_TUTOR_USAGE -> "Uso del tutor IA (%)";
            case XP_EARNED -> "XP ganada";
            case RISK_DISTRIBUTION -> "Distribución de riesgo (alumnos)";
            case CSAT_SATISFIED_PCT -> "CSAT: satisfechos (%)";
            case CSAT_DETRACTOR_PCT -> "CSAT: detractores (%)";
            case SURVEY_RESPONSES -> "Respuestas de encuesta";
            case SURVEY_ABSTENTIONS -> "Abstenciones de encuesta";
            case PROMOTION_RATE -> "Tasa de promoción (%)";
            case DROPOUT_RATE -> "Tasa de abandono (%)";
            case LATE_SUBMISSIONS -> "Entregas tardías";
        };
    }
}
