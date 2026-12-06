package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.KpiStatus;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Filters and sorts the CSAT KPIs by course of the platform view before they
 * are paged, so the page and its total cover every course and not one page.
 * Pure: no Spring, no I/O.
 */
final class CourseKpiPageFilter {

    /** Static rules only: it must not be instantiated. */
    private CourseKpiPageFilter() {
    }

    /**
     * Keeps the courses the request asks for and sorts them.
     *
     * @param courses KPIs of every course, already sorted by course id
     * @param request the courses, the status and the order asked for
     * @return the matching courses, in the order of the page
     */
    static List<CsatKpiDto> apply(List<CsatKpiDto> courses, CourseKpiPageRequestDto request) {
        boolean everyCourse = request.getCourseIds() == null;
        Map<String, Integer> requested = everyCourse ? Map.of() : positionsOf(request.getCourseIds());
        String status = blankToNull(request.getStatus());
        Comparator<CsatKpiDto> order = everyCourse
                ? Comparator.comparing(CsatKpiDto::getCourseId)
                : Comparator.comparing(kpi -> requested.get(kpi.getCourseId()));
        Comparator<CsatKpiDto> sort = sortOf(request.getSort());
        return courses.stream()
                .filter(kpi -> everyCourse || requested.containsKey(kpi.getCourseId()))
                .filter(kpi -> status == null || status.equalsIgnoreCase(kpi.getStatus()))
                .sorted(sort == null ? order : sort.thenComparing(order))
                .toList();
    }

    /**
     * Position of each requested course; the first time an id appears wins.
     *
     * @param courseIds the courses asked for
     * @return the position by id
     */
    private static Map<String, Integer> positionsOf(List<String> courseIds) {
        Map<String, Integer> positions = new HashMap<>();
        for (String courseId : courseIds) {
            positions.putIfAbsent(courseId.trim(), positions.size());
        }
        return positions;
    }

    /**
     * Comparator of the requested column; a hidden value goes last both ways.
     *
     * @param sort the column, optionally followed by ,asc or ,desc
     * @return the comparator, or null when no column is asked for
     */
    private static Comparator<CsatKpiDto> sortOf(String sort) {
        String value = blankToNull(sort);
        if (value == null) {
            return null;
        }
        String[] parts = value.toLowerCase(Locale.ROOT).split(",");
        boolean descending = parts.length > 1 && "desc".equals(parts[1].trim());
        return switch (parts[0].trim()) {
            case "satisfied_pct" -> nullsLast(CsatKpiDto::getSatisfiedPct, descending);
            case "detractor_pct" -> nullsLast(CsatKpiDto::getDetractorPct, descending);
            case "responses" -> nullsLast(kpi -> BigDecimal.valueOf(kpi.getResponses()), descending);
            case "abstentions" -> nullsLast(CourseKpiPageFilter::abstentionsOf, descending);
            case "nps" -> nullsLast(CourseKpiPageFilter::npsOf, descending);
            case "participation" -> nullsLast(CourseKpiPageFilter::participationOf, descending);
            case "status" -> nullsLast(CourseKpiPageFilter::statusRankOf, descending);
            default -> descending
                    ? Comparator.comparing(CsatKpiDto::getCourseId).reversed()
                    : Comparator.comparing(CsatKpiDto::getCourseId);
        };
    }

    /**
     * Compares one value, with the missing ones last in both directions.
     *
     * @param value the value of a course
     * @param descending whether the largest goes first
     * @return the comparator
     */
    private static Comparator<CsatKpiDto> nullsLast(Function<CsatKpiDto, BigDecimal> value,
                                                    boolean descending) {
        Comparator<BigDecimal> natural = descending
                ? Comparator.<BigDecimal>naturalOrder().reversed()
                : Comparator.naturalOrder();
        return Comparator.comparing(value, Comparator.nullsLast(natural));
    }

    private static BigDecimal abstentionsOf(CsatKpiDto kpi) {
        return kpi.getAbstentions() == null ? null : BigDecimal.valueOf(kpi.getAbstentions());
    }

    private static BigDecimal npsOf(CsatKpiDto kpi) {
        return kpi.getNps() == null ? null : kpi.getNps().getScore();
    }

    private static BigDecimal participationOf(CsatKpiDto kpi) {
        return kpi.getParticipation() == null ? null : kpi.getParticipation().getRatePct();
    }

    /**
     * Rank of the status, in the order of {@link KpiStatus}.
     *
     * @param kpi the KPIs of a course
     * @return the rank, or null when the status is not a known one
     */
    private static BigDecimal statusRankOf(CsatKpiDto kpi) {
        String status = kpi.getStatus();
        for (KpiStatus known : KpiStatus.values()) {
            if (known.name().equalsIgnoreCase(status)) {
                return BigDecimal.valueOf(known.ordinal());
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
