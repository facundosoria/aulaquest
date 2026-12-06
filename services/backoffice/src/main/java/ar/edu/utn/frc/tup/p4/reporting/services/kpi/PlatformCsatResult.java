package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.util.List;

/**
 * Platform view of the ADMIN: consolidated KPIs and a breakdown by course.
 * The breakdown has no ranking and never carries a teacher.
 *
 * @param consolidated KPIs over the courses whose values are shown
 * @param byCourse one entry per course, sorted by course id
 */
public record PlatformCsatResult(CsatKpiResult consolidated, List<CourseCsatKpi> byCourse) {
}
