package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Rules of an ORGANIZATION_SUMMARY export: checks the period and courses,
 * selects the courses inside the period and prints ten operational columns.
 */
public final class OrganizationSummaryRows {

    /** Ten operational Day-0/Day-1 headers of the course table in Spanish. */
    public static final List<String> HEADERS = List.of(
            "Materia", "Cohorte", "Estado", "Cursado", "Modalidad",
            "Visibilidad", "Inscripción", "Inscriptos / Cupo",
            "IA / Calib.", "Org. Git");

    /** Time zone in which the period days are read by default. */
    public static final ZoneId ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    private OrganizationSummaryRows() {
    }

    /**
     * Localized ten operational headers for an ORGANIZATION_SUMMARY table.
     *
     * @param texts bundle resolved for the export language
     * @return immutable ten-column header list
     */
    public static List<String> localizedHeaders(final ReportTexts texts) {
        final ReportTexts effective = texts != null
                ? texts : ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);
        return List.of(
                effective.get("header.org_summary.subject"),
                effective.get("header.org_summary.cohort"),
                effective.get("header.org_summary.status"),
                effective.get("header.org_summary.schedule"),
                effective.get("header.org_summary.modality"),
                effective.get("header.org_summary.visibility"),
                effective.get("header.org_summary.enrollment"),
                effective.get("header.org_summary.capacity"),
                effective.get("header.org_summary.ai_calibration"),
                effective.get("header.org_summary.git_org"));
    }

    /**
     * Refuses a period or a course list the summary cannot print.
     *
     * @param filters period and courses of the request
     * @param today   the current day in {@link #ZONE}
     * @throws ResponseStatusException 400 for an invalid period or course list
     */
    public static void validate(
            final OrganizationSummaryFiltersDto filters, final LocalDate today) {
        if (filters.getFrom() == null || filters.getTo() == null) {
            throw badRequest("period.from and period.to are mandatory");
        }
        if (filters.getFrom().isAfter(filters.getTo())) {
            throw badRequest("period.from must not be after period.to");
        }
        if (ChronoUnit.DAYS.between(filters.getFrom(), filters.getTo()) + 1
                > OrganizationSummaryFiltersDto.MAX_PERIOD_DAYS) {
            throw badRequest("period must not cover more than 366 days");
        }
        if (filters.getTo().isAfter(today)) {
            throw badRequest("period.to must not be in the future");
        }
        final List<CourseSummaryItemDto> courses = coursesOf(filters);
        if (courses.size() > OrganizationSummaryFiltersDto.MAX_COURSES) {
            throw badRequest("courses must have at most 200 items");
        }
        for (final CourseSummaryItemDto course : courses) {
            if (course == null) {
                throw badRequest("courses must not contain empty items");
            }
            if (course.getStartDate() != null && course.getEndDate() != null
                    && course.getStartDate().isAfter(course.getEndDate())) {
                throw badRequest(
                        "courses[].start_date must not be after courses[].end_date");
            }
        }
    }

    /**
     * Selects courses that start or end inside the period, latest start first.
     *
     * @param filters period and courses, already validated
     * @return the courses to print; may be empty
     */
    public static List<CourseSummaryItemDto> select(
            final OrganizationSummaryFiltersDto filters) {
        final List<CourseSummaryItemDto> selected = new ArrayList<>();
        for (final CourseSummaryItemDto course : coursesOf(filters)) {
            if (course != null && startsOrEndsInPeriod(
                    course.getStartDate(), course.getEndDate(),
                    filters.getFrom(), filters.getTo())) {
                selected.add(course);
            }
        }
        selected.sort(Comparator.comparing(CourseSummaryItemDto::getStartDate,
                Comparator.nullsLast(Comparator.<LocalDate>reverseOrder())));
        return selected;
    }

    /**
     * Turns selected courses into ten-column operational rows in Spanish.
     *
     * @param courses courses already selected
     * @param today   reference day for enrollment window labels
     * @return one row per course, in the order of {@link #HEADERS}
     */
    public static List<List<String>> toRows(
            final List<CourseSummaryItemDto> courses, final LocalDate today) {
        return toRows(courses, today, ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE));
    }

    /**
     * Turns selected courses into localized ten-column operational rows.
     *
     * @param courses courses already selected
     * @param today   reference day for enrollment window labels
     * @param texts   localized label and date formatter bundle
     * @return one row per course matching {@link #localizedHeaders}
     */
    public static List<List<String>> toRows(
            final List<CourseSummaryItemDto> courses,
            final LocalDate today,
            final ReportTexts texts) {
        final List<List<String>> rows = new ArrayList<>();
        final LocalDate refDay = today != null ? today : LocalDate.now(ZONE);
        final ReportTexts effectiveTexts = texts != null
                ? texts : ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);
        for (final CourseSummaryItemDto course : courses) {
            rows.add(OrganizationSummaryCellFormatter.formatRow(
                    course, refDay, effectiveTexts));
        }
        return rows;
    }

    private static List<CourseSummaryItemDto> coursesOf(
            final OrganizationSummaryFiltersDto filters) {
        return filters.getCourses() == null ? List.of() : filters.getCourses();
    }

    // True when a course starts or ends within the inclusive [from, to] period.
    static boolean startsOrEndsInPeriod(
            final LocalDate startDate, final LocalDate endDate,
            final LocalDate from, final LocalDate to) {
        return inPeriod(startDate, from, to) || inPeriod(endDate, from, to);
    }

    private static boolean inPeriod(
            final LocalDate day, final LocalDate from, final LocalDate to) {
        return day != null && !day.isBefore(from) && !day.isAfter(to);
    }

    private static ResponseStatusException badRequest(final String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
