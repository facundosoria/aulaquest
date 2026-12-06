package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;

import java.util.List;

/**
 * Use case of the CSAT KPIs (HU13): the KPIs of one course for its PROFESSOR
 * or an ADMIN, and the platform view reserved to the ADMIN. Both apply the
 * PAR-18 minimum sample and wait for the survey to close, whatever the role.
 */
public interface CsatKpiService {

    /**
     * Returns the CSAT KPIs of one course. Throws {@code AccessDeniedException}
     * (403) when the caller may not read the course.
     *
     * @param courseId course identifier, not blank
     * @return the KPIs, or why they are hidden, with the freshness of the data
     * @throws IllegalArgumentException when the course id is null or blank
     */
    CsatKpiDto getCourseKpis(String courseId);

    // The consolidated goes first with the platform marker as its course id,
    // which no real course can carry (V22). The courses follow sorted by id,
    // never by a metric: there is no ranking.
    /**
     * Returns the platform view: the consolidated KPIs and one entry per course.
     * Throws {@code AccessDeniedException} (403) when the caller is not an ADMIN.
     *
     * @return the consolidated first, then every course sorted by id
     */
    List<CsatKpiDto> getPlatformKpis();

    // Same visibility rules and scope as the platform view, without its
    // consolidated entry. The names and the dates of the courses live in
    // Courses, so the caller sends the identifiers that match its search.
    /**
     * Returns one page of the KPIs by course of the platform view.
     * Throws {@code AccessDeniedException} (403) when the caller is not an ADMIN.
     *
     * @param request the courses, the status, the order and the page asked for
     * @return the page, with the total of the matching courses
     */
    PageDto<CsatKpiDto> getPlatformCoursePage(CourseKpiPageRequestDto request);

    // The same consolidated as the first entry of the platform view, without
    // the list of every course, which a screen that shows only it never reads.
    /**
     * Returns only the consolidated KPIs of the platform view.
     * Throws {@code AccessDeniedException} (403) when the caller is not an ADMIN.
     *
     * @return the consolidated, with the platform marker as its course id
     */
    CsatKpiDto getPlatformConsolidated();
}
