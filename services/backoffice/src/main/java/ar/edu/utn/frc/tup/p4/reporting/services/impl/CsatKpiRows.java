package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rows of the CSAT KPI exports, the same for every file format. A value the
 * screen hides (small sample, survey still open) is an empty cell, never 0.
 */
final class CsatKpiRows {

    /** Column headers, in the order of the file. */
    static final List<String> HEADERS = List.of(
            "Curso", "Estado", "Satisfacción (%)", "Detractores (%)", "Respuestas", "Abstenciones",
            "1 estrella", "2 estrellas", "3 estrellas", "4 estrellas", "5 estrellas",
            "Alumnos habilitados", "Envíos", "Participación (%)",
            "NPS", "Promotores (%)", "Pasivos (%)", "Detractores NPS (%)", "Respuestas NPS");

    /**
     * Column headers of the PDF, in the order of the file: shorter, so the
     * nineteen columns fit a landscape page without breaking a word.
     */
    static final List<String> PRINTED_HEADERS = List.of(
            "Curso", "Estado", "Satisf. (%)", "Detract. (%)", "Resp.", "Abst.",
            "1 estr.", "2 estr.", "3 estr.", "4 estr.", "5 estr.",
            "Habilit.", "Envíos", "Particip. (%)",
            "NPS", "Prom. (%)", "Pasivos (%)", "Detract. NPS (%)", "Resp. NPS");

    /** Zero-based columns a spreadsheet stores as numbers: from 2 to 18. */
    static final Set<Integer> NUMERIC_COLUMNS = Set.of(
            2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18);

    /** Label of the consolidated row. */
    static final String PLATFORM_LABEL = "Toda la plataforma";

    /** Label of a course without a usable name, in the export of one course. */
    static final String COURSE_FALLBACK = "Curso sin nombre";

    /** Prefix of a course without a usable name, in the platform export. */
    static final String COURSE_POSITION_PREFIX = "Curso ";

    /** State whose values are shown. */
    static final String AVAILABLE = "Disponible";

    /** State below the PAR-18 threshold. */
    static final String INSUFFICIENT_SAMPLE = "Muestra insuficiente";

    /** State of a survey that is still open. */
    static final String AFTER_COURSE_CLOSE = "Disponible al cierre del curso";

    /** State without answers. */
    static final String NO_DATA = "Sin datos";

    /** Status of a KPI whose values can be shown, even with no CSAT answers. */
    private static final String AVAILABLE_STATUS = "AVAILABLE";

    /** Lowest star of the distribution. */
    private static final int FIRST_STAR = 1;

    /** Highest star of the distribution. */
    private static final int LAST_STAR = 5;

    /** Decimals of a percentage cell. */
    private static final int PCT_SCALE = 1;

    /** A hidden or missing value: an empty cell, never 0. */
    private static final String EMPTY = "";

    /** Static helpers only: it must not be instantiated. */
    private CsatKpiRows() {
    }

    /**
     * The row of one course.
     *
     * @param kpi KPIs of the course
     * @param courseName name of the course, possibly null or unusable
     * @return one row
     */
    static List<List<String>> forCourse(final CsatKpiDto kpi, final String courseName) {
        final String label = ExportCells.isUsableName(courseName) ? courseName : COURSE_FALLBACK;
        return List.of(row(kpi, label));
    }

    /**
     * The consolidated row first, then one row per course in the given order,
     * which is by course id: the rows are never ranked by a metric.
     *
     * @param kpis consolidated first, then the courses, in the service order
     * @param courseNames names by course id; unusable ones are replaced
     * @return the rows
     */
    static List<List<String>> forPlatform(final List<CsatKpiDto> kpis, final Map<String, String> courseNames) {
        final List<List<String>> rows = new ArrayList<>();
        int position = 0;
        for (CsatKpiDto kpi : kpis) {
            if (TenantContext.ALL_COURSES.equals(kpi.getCourseId())) {
                rows.add(row(kpi, PLATFORM_LABEL));
            } else {
                position++;
                final String name = courseNames.get(kpi.getCourseId());
                rows.add(row(kpi, ExportCells.isUsableName(name) ? name : COURSE_POSITION_PREFIX + position));
            }
        }
        return rows;
    }

    /**
     * The state of the KPIs, as the screen words it.
     *
     * @param kpi KPIs of a course or of the platform
     * @return one of the four states
     */
    static String stateOf(final CsatKpiDto kpi) {
        if (kpi.isInsufficientSample()) {
            return INSUFFICIENT_SAMPLE;
        }
        if (kpi.isAvailableAfterCourseClose()) {
            return AFTER_COURSE_CLOSE;
        }
        // An available KPI without a CSAT (NPS only, or all abstained) has no share
        // but still shows its participation and NPS.
        return kpi.getSatisfiedPct() == null && !AVAILABLE_STATUS.equals(kpi.getStatus()) ? NO_DATA : AVAILABLE;
    }

    // Only an available state fills the values; any other state leaves them
    // empty even if the DTO carried one, and the answers are always shown.
    private static List<String> row(final CsatKpiDto kpi, final String label) {
        final String state = stateOf(kpi);
        final boolean shown = AVAILABLE.equals(state);
        final List<String> cells = new ArrayList<>(HEADERS.size());
        cells.add(label);
        cells.add(state);
        cells.add(shown ? percent(kpi.getSatisfiedPct()) : EMPTY);
        cells.add(shown ? percent(kpi.getDetractorPct()) : EMPTY);
        cells.add(String.valueOf(kpi.getResponses()));
        cells.add(shown && kpi.getAbstentions() != null ? String.valueOf(kpi.getAbstentions()) : EMPTY);
        final Map<Integer, Long> distribution = kpi.getDistribution() == null ? Map.of() : kpi.getDistribution();
        for (int star = FIRST_STAR; star <= LAST_STAR; star++) {
            cells.add(shown && !distribution.isEmpty() ? String.valueOf(distribution.getOrDefault(star, 0L)) : EMPTY);
        }

        appendParticipation(cells, kpi, shown);
        appendNps(cells, kpi, shown);
        return cells;
    }

    private static void appendParticipation(final List<String> cells, final CsatKpiDto kpi, final boolean shown) {
        cells.add(shown && kpi.getParticipation() != null && kpi.getParticipation().getEligible() != null
                ? String.valueOf(kpi.getParticipation().getEligible()) : EMPTY);
        cells.add(kpi.getParticipation() != null && kpi.getParticipation().getSubmissions() != null
                ? String.valueOf(kpi.getParticipation().getSubmissions()) : EMPTY);
        cells.add(shown && kpi.getParticipation() != null && kpi.getParticipation().getRatePct() != null
                ? percent(kpi.getParticipation().getRatePct()) : EMPTY);
    }

    private static void appendNps(final List<String> cells, final CsatKpiDto kpi, final boolean shown) {
        cells.add(shown && kpi.getNps() != null && kpi.getNps().getScore() != null
                ? percent(kpi.getNps().getScore()) : EMPTY);
        cells.add(shown && kpi.getNps() != null && kpi.getNps().getPromotersPct() != null
                ? percent(kpi.getNps().getPromotersPct()) : EMPTY);
        cells.add(shown && kpi.getNps() != null && kpi.getNps().getPassivesPct() != null
                ? percent(kpi.getNps().getPassivesPct()) : EMPTY);
        cells.add(shown && kpi.getNps() != null && kpi.getNps().getDetractorsPct() != null
                ? percent(kpi.getNps().getDetractorsPct()) : EMPTY);
        cells.add(shown && kpi.getNps() != null ? String.valueOf(kpi.getNps().getResponses()) : EMPTY);
    }

    private static String percent(final BigDecimal value) {
        return value == null ? EMPTY : value.setScale(PCT_SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
