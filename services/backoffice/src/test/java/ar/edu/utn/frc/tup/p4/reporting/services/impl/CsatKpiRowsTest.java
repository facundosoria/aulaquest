package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.NpsKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.ParticipationKpiDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@Tag("unit")
@DisplayName("Unit tests for CsatKpiRows")
class CsatKpiRowsTest {

    private static final String UUID_ID = "3f2b6c1e-9a7d-4e21-8b5f-0c6d2a1e9f44";

    private static CsatKpiDto available(String courseId) {
        return CsatKpiDto.builder()
                .courseId(courseId)
                .distribution(Map.of(1, 1L, 2, 2L, 3, 3L, 4, 4L, 5, 5L))
                .responses(15L)
                .abstentions(2L)
                .satisfiedPct(new BigDecimal("60.04"))
                .detractorPct(new BigDecimal("20.05"))
                .participation(ParticipationKpiDto.builder()
                        .eligible(40)
                        .submissions(31)
                        .ratePct(new BigDecimal("77.5"))
                        .build())
                .nps(NpsKpiDto.builder()
                        .score(new BigDecimal("32.3"))
                        .promotersPct(new BigDecimal("48.4"))
                        .passivesPct(new BigDecimal("32.3"))
                        .detractorsPct(new BigDecimal("19.4"))
                        .responses(31)
                        .build())
                .build();
    }

    // A hidden DTO that still carries values: the rows must hide them by state.
    private static CsatKpiDto hidden(String courseId, boolean insufficient) {
        return CsatKpiDto.builder()
                .courseId(courseId)
                .distribution(Map.of(1, 9L, 5, 9L))
                .responses(3L)
                .abstentions(7L)
                .satisfiedPct(new BigDecimal("91.3"))
                .detractorPct(new BigDecimal("4.7"))
                .insufficientSample(insufficient)
                .availableAfterCourseClose(!insufficient)
                .participation(ParticipationKpiDto.builder().submissions(3).build())
                .build();
    }

    @Test
    @DisplayName("HEADERS are the nineteen columns in order, and the numeric ones are 2 to 18")
    void headers_always_areNineteenColumnsInOrder() {
        // GIVEN / WHEN / THEN
        assertEquals(List.of("Curso", "Estado", "Satisfacción (%)", "Detractores (%)", "Respuestas", "Abstenciones",
                "1 estrella", "2 estrellas", "3 estrellas", "4 estrellas", "5 estrellas",
                "Alumnos habilitados", "Envíos", "Participación (%)",
                "NPS", "Promotores (%)", "Pasivos (%)", "Detractores NPS (%)", "Respuestas NPS"), CsatKpiRows.HEADERS);
        assertEquals(Set.of(2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18), CsatKpiRows.NUMERIC_COLUMNS);
    }

    @Test
    @DisplayName("forCourse writes every value of an available course, percentages with one decimal and a dot")
    void forCourse_availableCourse_writesEveryValue() {
        // GIVEN
        CsatKpiDto kpi = available("C-1");

        // WHEN
        List<List<String>> rows = CsatKpiRows.forCourse(kpi, "Programación IV");

        // THEN
        assertEquals(List.of(List.of("Programación IV", "Disponible", "60.0", "20.1", "15", "2",
                "1", "2", "3", "4", "5", "40", "31", "77.5", "32.3", "48.4", "32.3", "19.4", "31")), rows);
    }

    @Test
    @DisplayName("forCourse writes 0 for a star without votes when the course is available")
    void forCourse_availableWithMissingStar_writesZero() {
        // GIVEN
        CsatKpiDto kpi = available("C-1");
        kpi.setDistribution(Map.of(4, 6L, 5, 9L));

        // WHEN
        List<String> row = CsatKpiRows.forCourse(kpi, "Curso A").get(0);

        // THEN
        assertEquals(List.of("0", "0", "0", "6", "9"), row.subList(6, 11));
    }

    @Test
    @DisplayName("forCourse shows the participation and the NPS of an available course without CSAT answers")
    void forCourse_availableWithoutCsat_keepsParticipationAndNpsWithEmptyStars() {
        // GIVEN: status AVAILABLE, but the template had no CSAT scale
        CsatKpiDto kpi = available("C-1");
        kpi.setStatus("AVAILABLE");
        kpi.setSatisfiedPct(null);
        kpi.setDetractorPct(null);
        kpi.setDistribution(Map.of());

        // WHEN
        List<String> row = CsatKpiRows.forCourse(kpi, "Curso A").get(0);

        // THEN: the state is available, the CSAT shares and the stars are empty (never 0), the rest is kept
        assertEquals("Disponible", row.get(1));
        assertEquals(List.of("", ""), row.subList(2, 4));
        assertEquals(List.of("", "", "", "", ""), row.subList(6, 11));
        assertEquals(List.of("40", "31", "77.5"), row.subList(11, 14));
        assertEquals(List.of("32.3", "48.4", "32.3", "19.4", "31"), row.subList(14, 19));
    }

    @Test
    @DisplayName("forCourse leaves the values empty, never 0, for an insufficient sample, and keeps the answers")
    void forCourse_insufficientSample_hidesValuesAndKeepsAnswers() {
        // GIVEN
        CsatKpiDto kpi = hidden("C-1", true);

        // WHEN
        List<String> row = CsatKpiRows.forCourse(kpi, "Curso A").get(0);

        // THEN
        assertEquals(List.of("Curso A", "Muestra insuficiente", "", "", "3", "", "", "", "", "", "", "", "3", "", "", "", "", "", ""), row);
    }

    @Test
    @DisplayName("forCourse leaves the values empty while the survey is still open")
    void forCourse_availableAfterCourseClose_hidesValues() {
        // GIVEN
        CsatKpiDto kpi = hidden("C-1", false);

        // WHEN
        List<String> row = CsatKpiRows.forCourse(kpi, "Curso A").get(0);

        // THEN
        assertEquals(List.of("Curso A", "Disponible al cierre del curso", "", "", "3", "", "", "", "", "", "", "", "3", "", "", "", "", "", ""), row);
    }

    @Test
    @DisplayName("forCourse says there is no data when nothing is hidden and there is no percentage")
    void forCourse_noPercentage_saysNoData() {
        // GIVEN
        CsatKpiDto kpi = CsatKpiDto.builder().courseId("C-1").responses(0L).build();

        // WHEN
        List<String> row = CsatKpiRows.forCourse(kpi, "Curso A").get(0);

        // THEN
        assertEquals(List.of("Curso A", "Sin datos", "", "", "0", "", "", "", "", "", "", "", "", "", "", "", "", "", ""), row);
    }

    @Test
    @DisplayName("forCourse leaves the abstentions and the stars empty, not 0, when an available course reports neither")
    void forCourse_availableWithoutAbstentions_leavesThemEmpty() {
        // GIVEN
        CsatKpiDto kpi = available("C-1");
        kpi.setAbstentions(null);
        kpi.setDistribution(null);

        // WHEN
        List<String> row = CsatKpiRows.forCourse(kpi, "Curso A").get(0);

        // THEN
        assertEquals("", row.get(5));
        assertEquals(List.of("", "", "", "", ""), row.subList(6, 11));
    }

    @Test
    @DisplayName("forCourse writes the fallback label for a blank, missing or UUID-shaped name")
    void forCourse_unusableName_writesTheFallback() {
        // GIVEN
        CsatKpiDto kpi = available(UUID_ID);

        // WHEN / THEN
        for (String name : new String[] {null, "", "   ", UUID_ID}) {
            assertEquals("Curso sin nombre", CsatKpiRows.forCourse(kpi, name).get(0).get(0));
        }
    }

    @Test
    @DisplayName("forPlatform writes the consolidated first and the courses in their order, labelled by position")
    void forPlatform_coursesWithoutNames_keepsTheOrderAndNumbersThem() {
        // GIVEN
        List<CsatKpiDto> kpis = List.of(available("ALL"), available("C-1"), hidden("C-2", true),
                available(UUID_ID));

        // WHEN
        List<List<String>> rows = CsatKpiRows.forPlatform(kpis, Map.of("C-2", "Programación IV", UUID_ID, UUID_ID));

        // THEN
        assertEquals(List.of("Toda la plataforma", "Curso 1", "Programación IV", "Curso 3"),
                rows.stream().map(row -> row.get(0)).toList());
        assertEquals("Muestra insuficiente", rows.get(2).get(1));
        assertEquals("", rows.get(2).get(2));
    }

    @Test
    @DisplayName("No cell of a platform export carries a course identifier")
    void forPlatform_identifiers_neverReachACell() {
        // GIVEN
        List<CsatKpiDto> kpis = List.of(available("ALL"), available(UUID_ID), available("C-7"));

        // WHEN
        List<List<String>> rows = CsatKpiRows.forPlatform(kpis, Map.of());

        // THEN
        for (List<String> row : rows) {
            for (String cell : row) {
                assertFalse(cell.contains(UUID_ID), cell);
                assertFalse(cell.contains("C-7"), cell);
            }
        }
    }

    @Test
    @DisplayName("stateOf follows the order insufficient sample, survey open, no data, available")
    void stateOf_eachCase_returnsItsState() {
        // GIVEN
        CsatKpiDto both = hidden("C-1", true);
        both.setAvailableAfterCourseClose(true);

        // WHEN / THEN
        assertEquals("Muestra insuficiente", CsatKpiRows.stateOf(both));
        assertEquals("Disponible al cierre del curso", CsatKpiRows.stateOf(hidden("C-1", false)));
        assertEquals("Sin datos", CsatKpiRows.stateOf(CsatKpiDto.builder().build()));
        assertEquals("Disponible", CsatKpiRows.stateOf(available("C-1")));
    }

    @Test
    @DisplayName("stateOf reads an available status without a satisfaction share as available, not as no data")
    void stateOf_availableStatusWithoutSatisfaction_isAvailable() {
        // GIVEN
        CsatKpiDto availableKpi = CsatKpiDto.builder().status("AVAILABLE").build();
        CsatKpiDto noDataKpi = CsatKpiDto.builder().status("NO_DATA").build();

        // WHEN
        String availableState = CsatKpiRows.stateOf(availableKpi);
        String noDataState = CsatKpiRows.stateOf(noDataKpi);

        // THEN
        assertEquals("Disponible", availableState);
        assertEquals("Sin datos", noDataState);
    }
}
