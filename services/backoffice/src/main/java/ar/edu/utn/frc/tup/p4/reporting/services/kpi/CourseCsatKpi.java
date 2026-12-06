package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

/**
 * KPIs of one course inside the platform breakdown.
 *
 * @param courseId course the KPIs belong to
 * @param kpi the KPIs, or why they are hidden
 */
public record CourseCsatKpi(String courseId, CsatKpiResult kpi) {
}
