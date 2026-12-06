package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Port that checks that courses belong to an organization, so a report of
 * that organization never carries the courses of another one, and that
 * tells what the report may print about each of them.
 */
public interface CourseOrganizationVerifier {

    /**
     * Requires every course to belong to the organization (403, or 503).
     * @param courses courses a report names, as the caller sent them
     * @param organizationId organization the report belongs to
     * @return one course per id, in order, with the data the report prints
     */
    List<CourseSummaryItemDto> requireAllInOrganization(
            List<CourseSummaryItemDto> courses, UUID organizationId);

    /**
     * Lists the organization's non-deleted cohorts that start or end in the
     * inclusive period. Any failure or inconsistent catalog answer is a 503.
     * @param organizationId target organization
     * @param from inclusive start date
     * @param to inclusive end date
     * @return the courses in the period, in catalog order
     */
    List<CourseSummaryItemDto> listOrganizationCoursesForPeriod(
            UUID organizationId, LocalDate from, LocalDate to);
}
